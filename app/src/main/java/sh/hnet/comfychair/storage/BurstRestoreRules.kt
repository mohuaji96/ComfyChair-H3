package sh.hnet.comfychair.storage

import java.io.File
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot

/**
 * 备份导入时对连拍数据的处置规则。
 *
 * 备份文件来自外部，里面的素材路径与任务状态都是「另一台手机的说法」。这两条判定要能单独
 * 验证，所以与读写文件的代码分开放在这里。
 */
internal object BurstRestoreRules {

    /**
     * 一个项目里只留本机确实有的素材，其余引用（公共素材、分段自带图、手动尾帧、封面）一并去掉。
     *
     * [folder] 是本机素材目录，[kept] 是这次真正写进来的文件名。素材的路径必须既是这个目录里的
     * 一层文件名、又确实在 [kept] 里，否则整项不留 —— 备份里的路径可以指向本机任何可读文件。
     */
    fun scrubOwnedAssets(project: BurstProject, folder: File, kept: Set<String>): BurstProject {
        val assets = project.assets.filter { asset ->
            try {
                val file = File(asset.localUri).canonicalFile
                file.name in kept && file.parentFile?.canonicalPath == folder.canonicalPath
            } catch (e: Exception) {
                false
            }
        }
        val ids = assets.map { it.id }.toSet()
        // 音频与图存在同一个目录里，判定规则一模一样：路径必须是本目录的一层文件名、且在 kept 里。
        val audios = project.audios.filter { audio ->
            try {
                val file = File(audio.localUri).canonicalFile
                file.name in kept && file.parentFile?.canonicalPath == folder.canonicalPath
            } catch (e: Exception) {
                false
            }
        }
        val audioIds = audios.map { it.id }.toSet()
        return project.copy(
            assets = assets,
            publicAssetIds = project.publicAssetIds.filter { it in ids },
            audios = audios,
            publicAudioIds = project.publicAudioIds.filter { it in audioIds },
            segments = project.segments.map { segment ->
                segment.copy(
                    ownAssetIds = segment.ownAssetIds.filter { it in ids },
                    ownAudioIds = segment.ownAudioIds.filter { it in audioIds },
                    referencedAssetIds = segment.referencedAssetIds.filter { it in ids }.toSet(),
                    // 手动尾帧存的是素材 ID，不是路径。
                    manualVideoUri = segment.manualVideoUri?.takeIf { it in ids }
                )
            },
            slots = project.slots.map { slot -> slot.copy(assetId = slot.assetId?.takeIf { it in ids }) },
            coverAssetId = project.coverAssetId?.takeIf { it in ids }
        )
    }

    /** 剧集与章节上的公共素材/音频同样只留本机确实恢复出来的文件。 */
    fun scrubSeriesAssets(
        series: sh.hnet.comfychair.burst.model.BurstSeries,
        folder: File,
        kept: Set<String>
    ): sh.hnet.comfychair.burst.model.BurstSeries {
        fun owned(path: String): Boolean = try {
            val file = File(path).canonicalFile
            file.name in kept && file.parentFile?.canonicalPath == folder.canonicalPath
        } catch (e: Exception) {
            false
        }
        fun scrubAssets(assets: List<sh.hnet.comfychair.burst.model.BurstAsset>, publicIds: List<String>): Pair<List<sh.hnet.comfychair.burst.model.BurstAsset>, List<String>> {
            val filtered = assets.filter { owned(it.localUri) }
            val ids = filtered.map { it.id }.toSet()
            return filtered to publicIds.filter { it in ids }
        }
        fun scrubAudios(audios: List<sh.hnet.comfychair.burst.model.BurstAudio>, publicIds: List<String>): Pair<List<sh.hnet.comfychair.burst.model.BurstAudio>, List<String>> {
            val filtered = audios.filter { owned(it.localUri) }
            val ids = filtered.map { it.id }.toSet()
            return filtered to publicIds.filter { it in ids }
        }
        val (sAssets, sPublic) = scrubAssets(series.assets, series.publicAssetIds)
        val (sAudios, sPublicAudios) = scrubAudios(series.audios, series.publicAudioIds)
        return series.copy(
            assets = sAssets,
            publicAssetIds = sPublic,
            audios = sAudios,
            publicAudioIds = sPublicAudios,
            chapters = series.chapters.map { ch ->
                val (cAssets, cPublic) = scrubAssets(ch.assets, ch.publicAssetIds)
                val (cAudios, cPublicAudios) = scrubAudios(ch.audios, ch.publicAudioIds)
                ch.copy(
                    assets = cAssets,
                    publicAssetIds = cPublic,
                    audios = cAudios,
                    publicAudioIds = cPublicAudios
                )
            }
        )
    }

    /**
     * 换一台手机之后，另一台在跑的任务在本地没有任何东西可以接着跑；留着「进行中」会让后台
     * 监视永远不退出，所以统一记成「不清楚」，交给界面等用户决定。
     */
    /** 把任务和它里面素材记录上的服务器编号换成本机的编号。 */
    fun remapServers(snapshot: BurstTaskSnapshot, mapping: Map<String, String>): BurstTaskSnapshot {
        if (mapping.isEmpty()) return snapshot
        fun remapNames(names: Map<String, String>): Map<String, String> =
            names.mapKeys { (k, _) -> mapping[k] ?: k }
        return snapshot.copy(
            serverId = mapping[snapshot.serverId] ?: snapshot.serverId,
            snapshot = snapshot.snapshot?.let { p ->
                p.copy(
                    assets = p.assets.map { it.copy(serverFileNames = remapNames(it.serverFileNames)) },
                    audios = p.audios.map { it.copy(serverFileNames = remapNames(it.serverFileNames)) }
                )
            }
        )
    }

    fun normalizeImportedTask(snapshot: BurstTaskSnapshot): BurstTaskSnapshot =
        if (snapshot.status in BurstTaskSnapshot.LIVE_STATUSES) {
            snapshot.copy(status = "unknown", lastSyncAt = 0L, spot = null, errorCode = null)
        } else snapshot
}
