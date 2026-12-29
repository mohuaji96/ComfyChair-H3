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

    /** 这个文件是否还被别的项目或音频引用；换图后据此决定能不能删旧文件。 */
    fun isFileUsedByOtherProject(path: String, exceptProjectId: String): Boolean = synchronized(lock) {
        val files = projectsDir.listFiles { f -> f.extension == "json" && f.name != "$exceptProjectId.json" } ?: return@synchronized false
        files.any { f ->
            val p = runCatching { BurstProjectJson.parseProject(f.readText(Charsets.UTF_8)) }.getOrNull()
            p != null && (p.assets.any { it.localUri == path } || p.audios.any { it.localUri == path })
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
        saveProject(updated)
        return updated
    }

    /**
     * 从公共素材里去掉一张图。
     *
     * 分段仍可能引用它（脱离过的段、或本段自己加的），所以文件不删，只从公共名单移除。
     */
    fun detachPublicAsset(project: BurstProject, assetId: String): BurstProject {
        val updated = project.copy(publicAssetIds = project.publicAssetIds - assetId)
        saveProject(updated)
        return updated
    }

    // ---- 素材库与引用维护 -------------------------------------------------------

    fun addAsset(project: BurstProject, localUri: String, fileName: String): Pair<BurstProject, BurstAsset> {
        val asset = BurstAsset(
            id = UUID.randomUUID().toString(),
            localUri = localUri,
            fileName = fileName,
            addedAt = System.currentTimeMillis()
        )
        val updated = project.copy(assets = project.assets + asset)
        saveProject(updated)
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
        saveProject(updated)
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
        saveProject(updated)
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
        saveProject(updated)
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
        saveProject(updated)
        return updated
    }

    /** 从公共音频里去掉一条；分段仍可能引用它，所以文件不删。 */
    fun detachPublicAudio(project: BurstProject, audioId: String): BurstProject {
        val updated = project.copy(publicAudioIds = project.publicAudioIds - audioId)
        saveProject(updated)
        return updated
    }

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
        saveProject(updated)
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
        saveProject(updated)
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
                continuationMode = ContinuationMode.AUTO_TAIL,
                manualVideoUri = null,
                usePublicAssets = true,
                ownAssetIds = emptyList(),
                loras = emptyList()
            )
        }

        val updated = project.copy(segments = project.segments + segment)
        saveProject(updated)
        return updated to segment
    }

    fun updateSegment(project: BurstProject, segment: BurstSegment): BurstProject {
        val updatedSegs = project.segments.map { if (it.id == segment.id) segment else it }
        val updated = project.copy(segments = updatedSegs)
        saveProject(updated)
        return updated
    }

    fun removeSegment(project: BurstProject, segmentId: String): BurstProject {
        val updatedSegs = project.segments.filter { it.id != segmentId }
        val updated = project.copy(segments = updatedSegs)
        saveProject(updated)
        return updated
    }

    fun reorderSegments(project: BurstProject, fromIndex: Int, toIndex: Int): BurstProject {
        if (fromIndex !in project.segments.indices || toIndex !in project.segments.indices) return project
        val mutable = project.segments.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val updated = project.copy(segments = mutable)
        saveProject(updated)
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
        saveProject(updated)
        return updated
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
