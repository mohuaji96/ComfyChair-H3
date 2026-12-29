package sh.hnet.comfychair.burst.storage

import android.content.Context
import sh.hnet.comfychair.burst.model.*
import sh.hnet.comfychair.storage.AtomicSwap
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 连拍多项目草稿持久化存储引擎。
 *
 * 目录规范：
 * - 根目录：`filesDir/burst_projects/`
 * - 索引文件：`projects_index.json`（存放快速加载的项目摘要列表）
 * - 项目文件：`projects/<projectId>.json`（单项目完整持久化，AtomicSwap 防断电损坏）
 */
class BurstProjectStore(private val rootDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "burst_projects"))

    init {
        if (!rootDir.exists()) rootDir.mkdirs()
    }

    private val projectsDir = File(rootDir, "projects").apply { if (!exists()) mkdirs() }
    private val indexFile = File(rootDir, "projects_index.json")

    /**
     * 按目录共享的进程级锁：这个类在项目中心、编辑页、任务中心、恢复流程里各自 new 一份，
     * 各持自己的锁等于没锁——对象锁只在单实例里生效，多实例各拿一把，锁形同虚设。
     * 与 BurstTaskStore 同一种写法：锁跟着目录走，同一目录下的所有实例共用一把。
     */
    private val lock: Any = projectLocks.computeIfAbsent(rootDir.absolutePath) { Any() }

    private companion object {
        private val projectLocks = ConcurrentHashMap<String, Any>()
    }
    private var cachedSummaries: MutableList<BurstProjectSummary>? = null
    private var unreadable: List<String> = emptyList()

    // ---- 列表与索引 -------------------------------------------------------------

    /**
     * 读不出来的文件（索引或某个项目）。列表只用文件重建一遍就能继续工作，
     * 但"重建成功"和"这些文件是坏的"是两件事，前者不该把后者盖掉：
     * 悄悄换一份空列表，用户看到的是项目全没了。
     */
    fun problems(): List<String> = synchronized(lock) { unreadable }

    /** 丢掉内存里的项目列表缓存；别处（例如项目中心自己那份存储）改过盘之后调用。 */
    fun invalidateSummaries() = synchronized(lock) { cachedSummaries = null }

    fun listSummaries(): List<BurstProjectSummary> = synchronized(lock) {
        cachedSummaries?.let { return it.toList() }
        val problems = mutableListOf<String>()
        val summaries = if (indexFile.exists()) {
            runCatching {
                BurstProjectJson.parseSummaries(indexFile.readText(Charsets.UTF_8))
            }.getOrElse {
                problems.add("projects_index.json")
                // 索引坏了不代表项目坏了：从项目文件重建，列表照旧可用。
                rebuildIndexFromDisk(problems)
            }
        } else {
            rebuildIndexFromDisk(problems)
        }
        unreadable = problems.toList()
        val mutable = summaries.sortedByDescending { it.updatedAt }.toMutableList()
        cachedSummaries = mutable
        mutable.toList()
    }

    fun listProjects(): List<BurstProject> = synchronized(lock) {
        listSummaries().mapNotNull { loadProject(it.id) }
    }

    private fun rebuildIndexFromDisk(problems: MutableList<String>? = null): List<BurstProjectSummary> {
        val files = projectsDir.listFiles { f -> f.extension == "json" } ?: return emptyList()
        val list = mutableListOf<BurstProjectSummary>()
        for (f in files) {
            runCatching {
                val proj = BurstProjectJson.parseProject(f.readText(Charsets.UTF_8))
                list.add(proj.toSummary())
            }.onFailure {
                problems?.add(f.name)
            }
        }
        writeIndex(list)
        return list
    }

    private fun writeIndex(list: List<BurstProjectSummary>) {
        val temp = File(rootDir, "projects_index.json.tmp")
        temp.writeText(BurstProjectJson.serializeSummaries(list), Charsets.UTF_8)
        AtomicSwap.move(temp, indexFile)
    }

    // ---- 项目 CRUD --------------------------------------------------------------

    /**
     * 创建全新空白项目：
     * 项目素材库、参考图槽位、视频分段均为空；不带入普通模式遗留数据。
     */
    fun createBlankProject(
        name: String = "",
        defaultParams: BurstDefaultParams = BurstDefaultParams(),
        workflowId: String = ""
    ): BurstProject = synchronized(lock) {
        val now = System.currentTimeMillis()
        val project = BurstProject(
            id = UUID.randomUUID().toString(),
            name = name,
            createdAt = now,
            updatedAt = now,
            workflowId = workflowId,
            defaultParams = defaultParams,
            assets = emptyList(),
            publicAssetIds = emptyList(),
            // 两格空 LoRA 槽：与 H3 主屏一致，给一个能直接填的位置。名字留空的条目在提交
            // 前就被 mergedLoras 滤掉，不会变成一次空加载。
            loras = List(BLANK_LORA_SLOTS) { BurstLoRA(modelName = "") },
            segments = emptyList()
        )
        saveProject(project)
        project
    }

    /**
     * 记下这几张素材在服务器上的文件名，下次提交就不用再传一遍。
     *
     * 素材本身不动，只把"已经传过了"这件事写进项目：一份项目里十几张图，每次提交
     * 重传一遍既慢又容易在中途失败，而失败的那部分现在会直接拦住整条提交。
     */
    fun rememberServerNames(projectId: String, serverId: String?, names: Map<String, String>) = synchronized(lock) {
        if (names.isEmpty() || serverId.isNullOrBlank()) return@synchronized
        val project = loadProject(projectId) ?: return@synchronized
        val updated = project.assets.map { asset ->
            val serverName = names[asset.id] ?: return@map asset
            if (asset.serverFileNameOn(serverId) == serverName) asset
            else asset.withServerFileName(serverId, serverName)
        }
        if (updated == project.assets) return@synchronized
        saveProject(project.copy(assets = updated))
    }

    /**
     * 音频版的「这几条已经传过了」记录。
     *
     * 与图片分开一遍，因为两条链各有各的 id 表：混在一个方法里，一旦某条 id 两处都有，
     * 就会把图片名写到音频头上。
     */
    fun rememberAudioServerNames(projectId: String, serverId: String?, names: Map<String, String>) = synchronized(lock) {
        if (names.isEmpty() || serverId.isNullOrBlank()) return@synchronized
        val project = loadProject(projectId) ?: return@synchronized
        val updated = project.audios.map { audio ->
            val serverName = names[audio.id] ?: return@map audio
            if (audio.serverFileNameOn(serverId) == serverName) audio
            else audio.withServerFileName(serverId, serverName)
        }
        if (updated == project.audios) return@synchronized
        saveProject(project.copy(audios = updated))
    }

    fun loadProject(id: String): BurstProject? = synchronized(lock) {
        val file = File(projectsDir, "$id.json")
        if (!file.exists()) return null
        runCatching {
            BurstProjectJson.parseProject(file.readText(Charsets.UTF_8))
        }.onFailure {
            // 一份坏文件不该被当成"这个项目不存在"：界面会把它从列表里删掉似的。
            if (file.name !in unreadable) unreadable = unreadable + file.name
        }.getOrNull()
    }

    fun saveProject(project: BurstProject) = synchronized(lock) {
        val updated = project.copy(updatedAt = System.currentTimeMillis())
        val target = File(projectsDir, "${updated.id}.json")
        val temp = File(projectsDir, "${updated.id}.json.tmp")
        temp.writeText(BurstProjectJson.serializeProject(updated), Charsets.UTF_8)
        AtomicSwap.move(temp, target)

        // 同步更新内存缓存与索引文件
        val list = listSummaries().toMutableList()
        val idx = list.indexOfFirst { it.id == updated.id }
        val summary = updated.toSummary()
        if (idx >= 0) {
            list[idx] = summary
        } else {
            list.add(0, summary)
        }
        list.sortByDescending { it.updatedAt }
        cachedSummaries = list
        writeIndex(list)
    }

    /** 这个文件是否还被别的项目、剧集或章节引用；换图后据此决定能不能删旧文件。 */
    fun isFileUsedByOtherProject(path: String, exceptProjectId: String): Boolean = synchronized(lock) {
        val files = projectsDir.listFiles { f -> f.extension == "json" && f.name != "$exceptProjectId.json" }
        val usedByProject = files?.any { f ->
            val p = runCatching { BurstProjectJson.parseProject(f.readText(Charsets.UTF_8)) }.getOrNull()
            p != null && (p.assets.any { it.localUri == path } || p.audios.any { it.localUri == path })
        } == true
        if (usedByProject) return@synchronized true
        // 剧集/章节上的公共素材与音频同样在用这个文件，删项目时不能把它带走。
        loadSeries().any { s ->
            s.assets.any { it.localUri == path } ||
                s.audios.any { it.localUri == path } ||
                s.chapters.any { ch ->
                    ch.assets.any { it.localUri == path } || ch.audios.any { it.localUri == path }
                }
        }
    }

    fun deleteProject(id: String): Boolean = synchronized(lock) {
        val project = loadProject(id)
        val file = File(projectsDir, "$id.json")
        val deleted = if (file.exists()) file.delete() else false
        val list = listSummaries().toMutableList()
        val removed = list.removeAll { it.id == id }
        if (removed) {
            cachedSummaries = list
            writeIndex(list)
        }
        // 项目文件已经删掉，再清理它独占的素材文件：还被别的项目引用的、或者不在
        // burst_assets 目录里的文件一律不碰。
        if (deleted && project != null) {
            project.assets.forEach { cleanupIfUnreferenced(it.localUri, id) }
            project.audios.forEach { cleanupIfUnreferenced(it.localUri, id) }
        }
        deleted || removed
    }

    /**
     * 只在文件确实位于 `burst_assets/` 内、且已经没有任何其他项目引用时才删除。
     *
     * 删项目或删素材后调这里收尾；判断引用必须用删除前的路径原文，因为项目文件里存的
     * 就是当初写进去的那个字符串。
     */
    private fun cleanupIfUnreferenced(path: String?, exceptProjectId: String) {
        if (path.isNullOrBlank()) return
        runCatching {
            val f = File(path)
            if (!f.isFile || !f.exists()) return@runCatching
            val canonical = f.canonicalFile
            if (canonical.parentFile?.name != "burst_assets") return@runCatching
            if (isFileUsedByOtherProject(path, exceptProjectId)) return@runCatching
            if (isFileUsedByActiveTask(path)) return@runCatching
            canonical.delete()
        }
    }

    /**
     * 这个文件是否还被某条还在排队或生成中的连拍任务快照引用。
     *
     * 删草稿时不能只看别的草稿：已经交上去、还没跑完的任务自带一份项目快照
     * （素材库里存的是同一个本地路径），中途失败重交或等待重试都要靠它把图重新传一遍。
     * 只查「进行中」的快照；结束了的任务不会再读这些文件。
     */
    fun isFileUsedByActiveTask(path: String): Boolean {
        val tasksDir = File(rootDir.parentFile ?: rootDir, "burst_tasks")
        if (!tasksDir.isDirectory) return false
        val snapshots = runCatching { BurstTaskStore(tasksDir).listSnapshots() }.getOrDefault(emptyList())
        return snapshots.any { snapshot ->
            // Protect any snapshot that can still be retried/resumed and needs local assets:
            // live, paused, failed, unknown, stopped, needsReview, or completed+serverMissing.
            val stillNeedsAssets = snapshot.status !in setOf("completed", "done") || snapshot.serverMissing
            stillNeedsAssets && snapshot.snapshot?.let { project ->
                project.assets.any { it.localUri == path } || project.audios.any { it.localUri == path }
            } == true
        }
    }

    fun renameProject(id: String, newName: String): BurstProject? = synchronized(lock) {
        val project = loadProject(id) ?: return null
        // 空名字留空：界面会显示本地化的默认名，不必在数据里塞一句中文。
        val updated = project.copy(name = newName.trim())
        saveProject(updated)
        updated
    }

    /**
     * 复制一份项目。
     *
     * [fallbackName] 与 [copySuffix] 由调用方从资源里取：存储层不碰界面文案，
     * 中英文的「未命名连拍项目」「（副本）」才不会在这里被写死。
     */
    fun copyProject(
        id: String,
        newName: String? = null,
        fallbackName: String = "",
        copySuffix: String = ""
    ): BurstProject? = synchronized(lock) {
        val original = loadProject(id) ?: return null
        val now = System.currentTimeMillis()
        val newId = UUID.randomUUID().toString()

        // 素材深拷贝，换新素材 ID 并重新映射槽位和分段中的引用
        val assetIdMap = original.assets.associate { it.id to UUID.randomUUID().toString() }
        val newAssets = original.assets.map { asset ->
            asset.copy(id = assetIdMap[asset.id] ?: UUID.randomUUID().toString(), addedAt = now)
        }

        val newPublicIds = original.publicAssetIds.mapNotNull { assetIdMap[it] }

        // 音频同样是深拷贝：文件不复制（同一个本地文件两处引用没关系），但 ID 必须换，
        // 否则删掉其中一个项目的音频，另一个项目的引用会指向不存在的条目。
        val audioIdMap = original.audios.associate { it.id to UUID.randomUUID().toString() }
        val newAudios = original.audios.map { audio ->
            audio.copy(id = audioIdMap[audio.id] ?: UUID.randomUUID().toString(), addedAt = now)
        }
        val newPublicAudioIds = original.publicAudioIds.mapNotNull { audioIdMap[it] }

        val newSegments = original.segments.map { seg ->
            seg.copy(
                id = UUID.randomUUID().toString(),
                ownAssetIds = seg.ownAssetIds.mapNotNull { assetIdMap[it] },
                ownAudioIds = seg.ownAudioIds.mapNotNull { audioIdMap[it] },
                referencedAssetIds = seg.referencedAssetIds.mapNotNull { assetIdMap[it] }.toSet(),
                // 手动尾帧存的是素材 ID：跟着旧项目走的话，副本这一段永远找不到自己那张图。
                manualVideoUri = seg.manualVideoUri?.let { assetIdMap[it] },
                loras = seg.loras.map { it.copy(id = UUID.randomUUID().toString()) }
            )
        }

        val copied = original.copy(
            id = newId,
            name = newName ?: "${original.name.ifBlank { fallbackName }}$copySuffix",
            createdAt = now,
            updatedAt = now,
            // 副本排在本章末尾，起始号重新自动接续。
            chapterOrder = if (original.chapterId.isNotBlank()) {
                BurstNumbering.nextOrder(listProjects(), original.chapterId)
            } else original.chapterOrder,
            manualStartNumber = null,
            assets = newAssets,
            publicAssetIds = newPublicIds,
            audios = newAudios,
            publicAudioIds = newPublicAudioIds,
            // 封面同理：指向旧项目的素材 ID 就是个指向别人的号。
            coverAssetId = original.coverAssetId?.let { assetIdMap[it] },
            slots = emptyList(),
            loras = original.loras.map { it.copy(id = UUID.randomUUID().toString()) },
            segments = newSegments
        )

        saveProject(copied)
        copied
    }

    fun duplicateProject(
        id: String,
        newName: String? = null,
        fallbackName: String = "",
        copySuffix: String = ""
    ): BurstProject? = copyProject(id, newName, fallbackName, copySuffix)

    fun updateDefaultParams(id: String, params: BurstDefaultParams): BurstProject? = synchronized(lock) {
        val project = loadProject(id) ?: return null
        val updated = project.copy(defaultParams = params)
        saveProject(updated)
        updated
    }

    // ---- 公共素材 ---------------------------------------------------------------

    /**
     * 公共素材的名单就是顺序：下标 0 是 P1。超出 [capacity] 的部分截掉，避免画不出来的格子。
     *
     * 只动名单，不动文件：被截掉的图仍在 [BurstProject.assets] 里，已经脱离的分段照旧能读。
     */
    fun setPublicAssets(project: BurstProject, assetIds: List<String>, capacity: Int = 9): BurstProject {
        val known = project.assets.map { it.id }.toSet()
        val cleaned = assetIds.filter { it in known }.distinct().take(capacity.coerceAtLeast(0))
        val updated = project.copy(publicAssetIds = cleaned)
        saveEditedProject(updated)
        return updated
    }

    /**
     * 从公共素材里去掉一张图。
     *
     * 分段仍可能引用它（脱离过的段、或本段自己加的），所以文件不删，只从公共名单移除。
     */
    fun detachPublicAsset(project: BurstProject, assetId: String): BurstProject {
        val updated = project.copy(publicAssetIds = project.publicAssetIds - assetId)
        saveEditedProject(updated)
        return updated
    }

    /** 只改内存里的名单，不落盘：剧集 / 章节配置页复用编辑器时用，存盘由调用方接手。 */
    fun withoutPublicAsset(project: BurstProject, assetId: String): BurstProject =
        project.copy(publicAssetIds = project.publicAssetIds - assetId)

    /** 只改内存里的素材库，不落盘；规则与 removeAsset 一致，但不删文件。 */
    fun withoutAsset(project: BurstProject, assetId: String): BurstProject = project.copy(
        assets = project.assets.filter { it.id != assetId },
        publicAssetIds = project.publicAssetIds - assetId,
        segments = project.segments.map { seg ->
            if (seg.ownAssetIds.contains(assetId) ||
                seg.referencedAssetIds.contains(assetId) ||
                seg.manualVideoUri == assetId
            ) {
                seg.copy(
                    ownAssetIds = seg.ownAssetIds - assetId,
                    referencedAssetIds = seg.referencedAssetIds - assetId,
                    manualVideoUri = if (seg.manualVideoUri == assetId) null else seg.manualVideoUri
                )
            } else seg
        }
    )

    // ---- 素材库与引用维护 -------------------------------------------------------

    fun addAsset(project: BurstProject, localUri: String, fileName: String): Pair<BurstProject, BurstAsset> {
        val asset = BurstAsset(
            id = UUID.randomUUID().toString(),
            localUri = localUri,
            fileName = fileName,
            addedAt = System.currentTimeMillis()
        )
        val updated = project.copy(assets = project.assets + asset)
        saveEditedProject(updated)
        return updated to asset
    }

    /**
     * 替换素材：保持 assetId 不变，更新本地 URI 和文件名。
     * 所有引用该素材的槽位和分段同步生效。
     */
    fun replaceAsset(
        project: BurstProject,
        assetId: String,
        newLocalUri: String,
        newFileName: String
    ): BurstProject {
        val updatedAssets = project.assets.map { asset ->
            if (asset.id == assetId) {
                asset.copy(
                    localUri = newLocalUri,
                    fileName = newFileName,
                    // 换了一张图，之前那些「已经传过了」的名字全都对不上这张新图。
                    serverFileNames = emptyMap(),
                    addedAt = System.currentTimeMillis()
                )
            } else asset
        }
        val updated = project.copy(assets = updatedAssets)
        saveEditedProject(updated)
        return updated
    }

    /**
     * 检查素材被哪些公共位与分段引用。
     */
    fun checkAssetReferences(project: BurstProject, assetId: String): AssetReferences {
        val positions = project.publicAssetIds.withIndex()
            .filter { it.value == assetId }
            .map { BurstSlot(slotIndex = it.index + 1, assetId = assetId) }
        val refSegments = project.segments.filter {
            it.ownAssetIds.contains(assetId) ||
                it.manualVideoUri == assetId ||
                (it.usePublicAssets && project.publicAssetIds.contains(assetId))
        }
        return AssetReferences(
            assetId = assetId,
            referencingSlots = positions,
            referencingSegments = refSegments
        )
    }

    /**
     * 彻底删除素材：
     * 1. 从项目素材库中移除；
     * 2. 公共名单里的这一张去掉；
     * 3. 各段自己的名单里也去掉；
     * 4. 不删除分段本身。
     */
    fun removeAsset(project: BurstProject, assetId: String): BurstProject {
        val target = project.assets.firstOrNull { it.id == assetId }
        val updated = project.copy(
            assets = project.assets.filter { it.id != assetId },
            publicAssetIds = project.publicAssetIds - assetId,
            segments = project.segments.map { seg ->
                if (seg.ownAssetIds.contains(assetId) ||
                    seg.referencedAssetIds.contains(assetId) ||
                    seg.manualVideoUri == assetId
                ) {
                    seg.copy(
                        ownAssetIds = seg.ownAssetIds - assetId,
                        referencedAssetIds = seg.referencedAssetIds - assetId,
                        // 手动尾帧存的也是素材 id：不清掉，提交前检查会把这张已经不存在的图当成孤儿。
                        manualVideoUri = if (seg.manualVideoUri == assetId) null else seg.manualVideoUri
                    )
                } else seg
            }
        )
        saveEditedProject(updated)
        cleanupIfUnreferenced(target?.localUri, project.id)
        return updated
    }

    // ---- 参考音频 ---------------------------------------------------------------

    /**
     * 加一条音频进项目素材库。
     *
     * [durationSeconds] 读不出来就传 0，界面只是少一个秒数，不拦提交：音频到底多长由服务器
     * 那边解码时决定，这边记的只是给人看的一个数。
     */
    fun addAudio(
        project: BurstProject,
        localUri: String,
        fileName: String,
        durationSeconds: Double = 0.0
    ): Pair<BurstProject, BurstAudio> {
        val audio = BurstAudio(
            id = UUID.randomUUID().toString(),
            localUri = localUri,
            fileName = fileName,
            durationSeconds = durationSeconds,
            addedAt = System.currentTimeMillis()
        )
        val updated = project.copy(audios = project.audios + audio)
        saveEditedProject(updated)
        return updated to audio
    }

    /**
     * 公共音频的名单就是顺序：下标 0 是第一路音频口。
     *
     * 与图片同理，只动名单不动文件：被截掉的音频仍在素材库里，脱离过的分段照旧能读。
     */
    fun setPublicAudios(project: BurstProject, audioIds: List<String>, capacity: Int): BurstProject {
        val known = project.audios.map { it.id }.toSet()
        val cleaned = audioIds.filter { it in known }.distinct().take(capacity.coerceAtLeast(0))
        val updated = project.copy(publicAudioIds = cleaned)
        saveEditedProject(updated)
        return updated
    }

    /** 从公共音频里去掉一条；分段仍可能引用它，所以文件不删。 */
    fun detachPublicAudio(project: BurstProject, audioId: String): BurstProject {
        val updated = project.copy(publicAudioIds = project.publicAudioIds - audioId)
        saveEditedProject(updated)
        return updated
    }

    /** 只改内存里的公共音频名单，不落盘：配置页复用编辑器时用。 */
    fun withoutPublicAudio(project: BurstProject, audioId: String): BurstProject =
        project.copy(publicAudioIds = project.publicAudioIds - audioId)

    /** 换掉一条音频：ID 不变，引用它的分段跟着换。 */
    fun replaceAudio(
        project: BurstProject,
        audioId: String,
        newLocalUri: String,
        newFileName: String,
        durationSeconds: Double
    ): BurstProject {
        val updated = project.copy(
            audios = project.audios.map { audio ->
                if (audio.id == audioId) audio.copy(
                    localUri = newLocalUri,
                    fileName = newFileName,
                    durationSeconds = durationSeconds,
                    serverFileNames = emptyMap(),
                    addedAt = System.currentTimeMillis()
                ) else audio
            }
        )
        saveEditedProject(updated)
        return updated
    }

    /** 这条音频被哪些公共位与分段引用。 */
    fun checkAudioReferences(project: BurstProject, audioId: String): AssetReferences {
        val positions = project.publicAudioIds.withIndex()
            .filter { it.value == audioId }
            .map { BurstSlot(slotIndex = it.index + 1, assetId = audioId) }
        val refSegments = project.segments.filter {
            it.ownAudioIds.contains(audioId) ||
                (it.usePublicAudios && project.publicAudioIds.contains(audioId))
        }
        return AssetReferences(audioId, positions, refSegments)
    }

    /** 彻底删除一条音频：素材库、公共名单、各段自己的名单里一并去掉，并删除本地临时文件。 */
    fun removeAudio(project: BurstProject, audioId: String): BurstProject {
        val target = project.audios.firstOrNull { it.id == audioId }
        val updated = project.copy(
            audios = project.audios.filter { it.id != audioId },
            publicAudioIds = project.publicAudioIds - audioId,
            segments = project.segments.map { seg ->
                if (seg.ownAudioIds.contains(audioId)) seg.copy(ownAudioIds = seg.ownAudioIds - audioId)
                else seg
            }
        )
        saveEditedProject(updated)
        // 同一段音频可能被别的项目（或副本）引用：还有人用就只从本项目移除，不删磁盘文件。
        cleanupIfUnreferenced(target?.localUri, project.id)
        return updated
    }

    // ---- 视频分段管理 -----------------------------------------------------------

    /**
     * 新增分段规则（任务书 3.5 严格要求）：
     * 1. 继承上一段的视频参数（或首段继承项目默认参数）；
     * 2. 继承上一段的公共素材引用；
     * 3. 继承上一段的 LoRA 配置；
     * 4. 提示词必须留空；
     * 5. 分段名称自动递增（"分段 N"）；
     * 6. 严禁复制上一段提示词。
     */
    fun addSegment(project: BurstProject): Pair<BurstProject, BurstSegment> {
        val lastSeg = project.segments.lastOrNull()

        val segment = if (lastSeg != null) {
            BurstSegment(
                id = UUID.randomUUID().toString(),
                name = "",
                prompt = "", // 提示词必须留空
                durationSeconds = lastSeg.durationSeconds,
                // Never inherit MANUAL_VIDEO without its tail video; fall back to auto tail.
                continuationMode = if (lastSeg.continuationMode == ContinuationMode.MANUAL_VIDEO)
                    ContinuationMode.AUTO_TAIL else lastSeg.continuationMode,
                manualVideoUri = null,
                // 新建段默认跟随公共素材；自己加的图不继承，跟着上一段走的只有时长、衔接与 LoRA。
                usePublicAssets = true,
                ownAssetIds = emptyList(),
                // 音频同理：跟随公共音频，段级那条「换个人说话」不往下传，否则新段会莫名其妙
                // 沿用上一段别人的声音。
                usePublicAudios = true,
                ownAudioIds = emptyList(),
                loras = lastSeg.loras.map { it.copy(id = UUID.randomUUID().toString()) }
            )
        } else {
            BurstSegment(
                id = UUID.randomUUID().toString(),
                name = "",
                prompt = "",
                durationSeconds = project.defaultParams.durationSeconds,
                // 有上一项目可接时，首段默认独立生成；要接上一段由用户自己选。
                continuationMode = if (hasPredecessor(project)) ContinuationMode.NO_TAIL
                else ContinuationMode.AUTO_TAIL,
                manualVideoUri = null,
                usePublicAssets = true,
                ownAssetIds = emptyList(),
                loras = emptyList()
            )
        }

        val updated = project.copy(segments = project.segments + segment)
        saveEditedProject(updated)
        return updated to segment
    }

    fun updateSegment(project: BurstProject, segment: BurstSegment): BurstProject {
        val updatedSegs = project.segments.map { if (it.id == segment.id) segment else it }
        val updated = project.copy(segments = updatedSegs)
        saveEditedProject(updated)
        return updated
    }

    fun removeSegment(project: BurstProject, segmentId: String): BurstProject {
        val updatedSegs = project.segments.filter { it.id != segmentId }
        val updated = project.copy(segments = updatedSegs)
        saveEditedProject(updated)
        return updated
    }

    fun reorderSegments(project: BurstProject, fromIndex: Int, toIndex: Int): BurstProject {
        if (fromIndex !in project.segments.indices || toIndex !in project.segments.indices) return project
        val mutable = project.segments.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val updated = project.copy(segments = mutable)
        saveEditedProject(updated)
        return updated
    }

    /**
     * 素材批量应用（任务书 3.6）：
     * 多选分段并一次性应用所选素材，只修改目标分段，不影响其他分段。
     */
    fun batchApplyAssets(
        project: BurstProject,
        targetSegmentIds: Set<String>,
        assetIds: Set<String>
    ): BurstProject {
        val updatedSegs = project.segments.map { seg ->
            if (seg.id in targetSegmentIds) {
                // 批量塞图等于自己动手改了这一格，跟随关系随之断开，当前名单就地留下：
                // 原来跟着公共素材时，先把当前看得见的公共图全收进自己的名单，再合并新勾的，
                // 否则关掉开关的瞬间这些图就悄悄从这一段消失了。
                val carried = if (seg.usePublicAssets) project.publicAssetIds else emptyList()
                seg.copy(
                    ownAssetIds = (carried + seg.ownAssetIds + assetIds).distinct(),
                    usePublicAssets = false
                )
            } else seg
        }
        val updated = project.copy(segments = updatedSegs)
        saveEditedProject(updated)
        return updated
    }

    // ---- 剧集 / 章节 ------------------------------------------------------------

    private fun seriesDir() = File(rootDir.parentFile ?: rootDir, "burst_series")

    private fun tasksDir() = File(rootDir.parentFile ?: rootDir, "burst_tasks")

    fun seriesStore(): BurstSeriesStore = BurstSeriesStore(seriesDir())

    fun loadSeries(): List<BurstSeries> = seriesStore().loadAll()

    /** 当前服务器之外不关心；任务快照只用来读已冻结段号与进度。 */
    private fun allTaskSnapshots(): List<BurstTaskSnapshot> =
        runCatching { BurstTaskStore(tasksDir()).listSnapshots() }.getOrDefault(emptyList())

    /** 打开编辑器前把继承结果合成一份普通项目。 */
    fun resolveForEdit(project: BurstProject): BurstProject =
        BurstResolver.resolve(project, loadSeries())

    /**
     * 编辑器保存的是「合成后的有效项目」。这里把改动折回存储形态：
     * 与上次有效值不同的配置才记成本项目覆盖，上级素材不重复写进项目自己的素材表。
     */
    fun saveEditedProject(incoming: BurstProject): Boolean = synchronized(lock) {
        val stored = loadProject(incoming.id)
        if (stored == null || stored.chapterId.isBlank() || stored.seriesId.isBlank()) {
            saveProject(incoming)
            return true
        }
        val seriesList = loadSeries()
        val s = BurstResolver.findSeries(seriesList, stored.seriesId)
        val c = BurstResolver.findChapter(s, stored.chapterId)
        if (s == null || c == null) {
            saveProject(incoming)
            return true
        }
        val parent = BurstResolver.parentOf(s, c)
        val old = BurstResolver.resolve(stored, seriesList)

        var next = stored.copy(
            name = incoming.name,
            segments = incoming.segments,
            declarationAuto = incoming.declarationAuto,
            archived = incoming.archived,
            coverAssetId = incoming.coverAssetId,
            chapterOrder = incoming.chapterOrder,
            manualStartNumber = incoming.manualStartNumber
        )

        if (incoming.workflowId != old.workflowId) {
            next = next.copy(ownWorkflow = true, workflowId = incoming.workflowId)
        }

        val ownFields = next.ownParamFields.toMutableSet()
        var params = next.defaultParams
        if (incoming.defaultParams.durationSeconds != old.defaultParams.durationSeconds) {
            ownFields.add(BurstResolver.PARAM_DURATION)
            params = params.copy(durationSeconds = incoming.defaultParams.durationSeconds)
        }
        if (incoming.defaultParams.steps != old.defaultParams.steps) {
            ownFields.add(BurstResolver.PARAM_STEPS)
            params = params.copy(steps = incoming.defaultParams.steps)
        }
        if (incoming.defaultParams.aspect != old.defaultParams.aspect) {
            ownFields.add(BurstResolver.PARAM_ASPECT)
            params = params.copy(aspect = incoming.defaultParams.aspect)
        }
        if (incoming.defaultParams.resolution != old.defaultParams.resolution) {
            ownFields.add(BurstResolver.PARAM_RESOLUTION)
            params = params.copy(resolution = incoming.defaultParams.resolution)
        }
        next = next.copy(defaultParams = params, ownParamFields = ownFields)

        if (incoming.loras != old.loras) {
            next = next.copy(ownLoras = true, loras = incoming.loras)
        }
        if (incoming.extras != old.extras) {
            next = next.copy(ownExtras = true, extras = incoming.extras)
        }

        // 上级素材只借用，不写进项目自己的素材表；项目自己加的图仍留在项目里。
        val inheritedAssetIds = if (stored.inheritAssets) parent.assets.map { it.id }.toSet() else emptySet()
        next = next.copy(
            assets = incoming.assets.filterNot { it.id in inheritedAssetIds },
            publicAssetIds = incoming.publicAssetIds.filterNot { it in inheritedAssetIds }
        )
        val inheritedAudioIds = if (stored.inheritAudios) parent.audios.map { it.id }.toSet() else emptySet()
        next = next.copy(
            audios = incoming.audios.filterNot { it.id in inheritedAudioIds },
            publicAudioIds = incoming.publicAudioIds.filterNot { it in inheritedAudioIds }
        )

        saveProject(next)
        true
    }

    /** 一章内按顺序排好的项目。 */
    fun chapterProjects(chapterId: String): List<BurstProject> =
        listProjects()
            .filter { it.chapterId == chapterId }
            .sortedWith(compareBy({ it.chapterOrder }, { it.createdAt }))

    /** 一章的段号分配。 */
    fun numberingForChapter(
        chapterId: String,
        projectsOverride: List<BurstProject>? = null
    ): BurstNumbering.Result {
        val projects = projectsOverride ?: chapterProjects(chapterId)
        val frozen = BurstNumbering.frozenNumbers(allTaskSnapshots())
        return BurstNumbering.numberChapter(projects, frozen)
    }

    /** 某个项目当前的段号表：分段 id → 全章段号。 */
    fun numbersFor(project: BurstProject): Map<String, Int> {
        if (project.chapterId.isBlank()) {
            return project.segments.mapIndexed { i, s -> s.id to (i + 1) }.toMap()
        }
        val list = chapterProjects(project.chapterId)
        val merged = if (list.any { it.id == project.id }) {
            list.map { if (it.id == project.id) project else it }
        } else {
            list + project
        }
        return numberingForChapter(project.chapterId, merged).numbersFor(project.id)
    }

    fun startNumberFor(project: BurstProject): Int =
        numbersFor(project).values.minOrNull() ?: 1

    /** 拿某个项目改动后的样子去算，会不会撞上别的项目的段号。 */
    fun conflictsFor(project: BurstProject): List<BurstNumbering.Conflict> {
        if (project.chapterId.isBlank()) return emptyList()
        val list = chapterProjects(project.chapterId)
        val merged = if (list.any { it.id == project.id }) {
            list.map { if (it.id == project.id) project else it }
        } else {
            list + project
        }
        return numberingForChapter(project.chapterId, merged).conflicts
    }

    /** 上一个有分段的项目（同章上一个，或上一章最后一个）；没有就返回 null。 */
    fun previousSegmentOf(project: BurstProject): Pair<BurstProject, BurstSegment>? {
        // 空项目没有分段可接，继续往前找真正有内容的那个。
        var cur = predecessorProject(project)
        val seen = mutableSetOf<String>()
        while (cur != null && seen.add(cur.id)) {
            val last = cur.segments.lastOrNull()
            if (last != null) return cur to last
            cur = predecessorProject(cur)
        }
        return null
    }

    fun hasPredecessor(project: BurstProject): Boolean = previousSegmentOf(project) != null

    fun predecessorProject(project: BurstProject): BurstProject? {
        if (project.chapterId.isBlank() || project.seriesId.isBlank()) return null
        val s = BurstResolver.findSeries(loadSeries(), project.seriesId) ?: return null
        val chapterIdx = s.chapters.indexOfFirst { it.id == project.chapterId }
        if (chapterIdx < 0) return null
        val same = chapterProjects(project.chapterId).filter { it.id != project.id }
        val earlier = same.filter {
            it.chapterOrder < project.chapterOrder ||
                (it.chapterOrder == project.chapterOrder && it.createdAt < project.createdAt)
        }
        earlier.maxWithOrNull(compareBy({ it.chapterOrder }, { it.createdAt }))?.let { return it }
        for (i in chapterIdx - 1 downTo 0) {
            val list = chapterProjects(s.chapters[i].id)
            list.lastOrNull()?.let { return it }
        }
        return null
    }

    /** 在章节里新建项目：默认全部跟随上级，排在章节末尾。 */
    fun createProjectInChapter(
        seriesId: String,
        chapterId: String,
        name: String = "",
        defaultParams: BurstDefaultParams = BurstDefaultParams(),
        workflowId: String = ""
    ): BurstProject = synchronized(lock) {
        val order = BurstNumbering.nextOrder(listProjects(), chapterId)
        val created = createBlankProject(name = name, defaultParams = defaultParams, workflowId = workflowId)
        val updated = BurstResolver.inheritingDefaults(created).copy(
            seriesId = seriesId,
            chapterId = chapterId,
            chapterOrder = order
        )
        saveProject(updated)
        updated
    }

    /**
     * 老项目加入章节：原有配置与素材全部算项目自己的覆盖，不自动插入上级素材；
     * 首段原来的自动尾帧在独立项目里等于独立生成，迁入后改成独立，保持原有效果。
     */
    fun joinChapter(projectId: String, seriesId: String, chapterId: String): BurstProject? = synchronized(lock) {
        val p = loadProject(projectId) ?: return null
        val order = BurstNumbering.nextOrder(listProjects(), chapterId)
        val normalizedSegments = p.segments.mapIndexed { idx, seg ->
            if (idx == 0 && seg.continuationMode == ContinuationMode.AUTO_TAIL) {
                seg.copy(continuationMode = ContinuationMode.NO_TAIL)
            } else seg
        }
        val updated = BurstResolver.ownEverything(p).copy(
            seriesId = seriesId,
            chapterId = chapterId,
            chapterOrder = order,
            manualStartNumber = null,
            segments = normalizedSegments
        )
        saveProject(updated)
        updated
    }

    data class MovePreview(
        val targetSeriesId: String,
        val targetChapterId: String,
        /** 未覆盖的配置会跟着新章节变；空表示有效配置不变。 */
        val changes: List<String>,
        val conflicts: List<BurstNumbering.Conflict>
    )

    /**
     * 移动后的候选项目：从独立项目迁入章节时，原有配置全部算项目自己的覆盖、
     * 首段原自动尾帧改独立；本来就在章节里的项目只换归属，保留原有覆盖标记。
     */
    private fun movedCandidate(
        p: BurstProject,
        targetSeriesId: String,
        targetChapterId: String,
        order: Int
    ): BurstProject {
        val base = if (p.chapterId.isBlank()) {
            val normalized = p.segments.mapIndexed { idx, seg ->
                if (idx == 0 && seg.continuationMode == ContinuationMode.AUTO_TAIL) {
                    seg.copy(continuationMode = ContinuationMode.NO_TAIL)
                } else seg
            }
            BurstResolver.ownEverything(p).copy(segments = normalized, manualStartNumber = null)
        } else p
        return base.copy(
            seriesId = targetSeriesId,
            chapterId = targetChapterId,
            chapterOrder = order
        )
    }

    /** 移动前预览：继承配置会变哪几项、段号会不会撞。 */
    fun previewMove(projectId: String, targetSeriesId: String, targetChapterId: String): MovePreview? {
        val p = loadProject(projectId) ?: return null
        val seriesList = loadSeries()
        val old = BurstResolver.resolve(p, seriesList)
        val moved = movedCandidate(
            p, targetSeriesId, targetChapterId,
            BurstNumbering.nextOrder(listProjects(), targetChapterId)
        )
        val newResolved = BurstResolver.resolve(moved, seriesList)
        val changes = mutableListOf<String>()
        if (newResolved.workflowId != old.workflowId) changes.add("workflow")
        if (newResolved.defaultParams != old.defaultParams) changes.add("params")
        if (newResolved.loras != old.loras) changes.add("loras")
        if (newResolved.extras != old.extras) changes.add("extras")
        if (newResolved.assets.map { it.id } != old.assets.map { it.id } ||
            newResolved.publicAssetIds != old.publicAssetIds
        ) changes.add("assets")
        if (newResolved.audios.map { it.id } != old.audios.map { it.id } ||
            newResolved.publicAudioIds != old.publicAudioIds
        ) changes.add("audios")
        val target = chapterProjects(targetChapterId).filter { it.id != projectId } + moved
        val frozen = BurstNumbering.frozenNumbers(allTaskSnapshots())
        val conflicts = BurstNumbering.numberChapter(target, frozen).conflicts
        return MovePreview(targetSeriesId, targetChapterId, changes, conflicts)
    }

    /** 把项目移到另一章节；撞号时不移动并返回冲突。 */
    fun moveToChapter(projectId: String, targetSeriesId: String, targetChapterId: String): MoveResult = synchronized(lock) {
        val preview = previewMove(projectId, targetSeriesId, targetChapterId)
            ?: return MoveResult.Missing
        if (preview.conflicts.isNotEmpty()) return MoveResult.Conflicts(preview.conflicts)
        val p = loadProject(projectId) ?: return MoveResult.Missing
        val moved = movedCandidate(
            p, targetSeriesId, targetChapterId,
            BurstNumbering.nextOrder(listProjects(), targetChapterId)
        )
        saveProject(moved)
        MoveResult.Moved(moved, preview.changes)
    }

    sealed interface MoveResult {
        data class Moved(val project: BurstProject, val changes: List<String>) : MoveResult
        data class Conflicts(val conflicts: List<BurstNumbering.Conflict>) : MoveResult
        data object Missing : MoveResult
    }

    /**
     * 解除章节归属：先把继承到的有效配置固定进项目，再删组织关系。
     * 项目内容、任务记录、生成结果都不动。
     */
    /** 单个项目移出剧集：先把有效配置固定进项目，再清归属，生成效果不变。 */
    fun detachProject(projectId: String): BurstProject? = synchronized(lock) {
        val p = loadProject(projectId) ?: return null
        val updated = BurstResolver.materialize(p, loadSeries())
        saveProject(updated)
        updated
    }

    /** 这个项目有没有已提交过的分段（段号已冻结）。 */
    fun hasFrozenSegments(project: BurstProject): Boolean {
        val frozen = BurstNumbering.frozenNumbers(allTaskSnapshots())
        return project.segments.any { it.id in frozen }
    }

    /** 这张图是不是从剧集/章节继承来的：继承素材在项目里不能单独删改。 */
    fun isInheritedAsset(project: BurstProject, assetId: String): Boolean {
        if (project.chapterId.isBlank() || !project.inheritAssets) return false
        val s = BurstResolver.findSeries(loadSeries(), project.seriesId) ?: return false
        val c = BurstResolver.findChapter(s, project.chapterId) ?: return false
        return BurstResolver.parentOf(s, c).assets.any { it.id == assetId }
    }

    /** 这条音频是不是从剧集/章节继承来的。 */
    fun isInheritedAudio(project: BurstProject, audioId: String): Boolean {
        if (project.chapterId.isBlank() || !project.inheritAudios) return false
        val s = BurstResolver.findSeries(loadSeries(), project.seriesId) ?: return false
        val c = BurstResolver.findChapter(s, project.chapterId) ?: return false
        return BurstResolver.parentOf(s, c).audios.any { it.id == audioId }
    }

    fun detachChapter(seriesId: String, chapterId: String) = synchronized(lock) {
        val seriesList = loadSeries()
        listProjects()
            .filter { it.seriesId == seriesId && it.chapterId == chapterId }
            .forEach { p -> saveProject(BurstResolver.materialize(p, seriesList)) }
        seriesStore().deleteChapter(seriesId, chapterId)
    }

    fun detachSeries(seriesId: String) = synchronized(lock) {
        val seriesList = loadSeries()
        listProjects()
            .filter { it.seriesId == seriesId }
            .forEach { p -> saveProject(BurstResolver.materialize(p, seriesList)) }
        seriesStore().deleteSeries(seriesId)
    }

    /** 编辑器里「恢复跟随上级」：重置覆盖标记，重新合成有效项目。 */
    fun restoreFollowParent(projectId: String): BurstProject? = synchronized(lock) {
        val p = loadProject(projectId) ?: return null
        if (p.chapterId.isBlank()) return p
        val updated = BurstResolver.followParent(p)
        saveProject(updated)
        BurstResolver.resolve(updated, loadSeries())
    }

    private fun BurstProject.toSummary() = BurstProjectSummary(
        id = id,
        name = name,
        updatedAt = updatedAt,
        segmentCount = segments.size,
        assetCount = assets.size,
        slotCount = publicAssetIds.size
    )
}
