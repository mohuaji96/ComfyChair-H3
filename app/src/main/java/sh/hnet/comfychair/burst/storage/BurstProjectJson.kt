package sh.hnet.comfychair.burst.storage

import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.burst.model.*

object BurstProjectJson {

    fun serializeProject(project: BurstProject): String {
        val root = JSONObject().apply {
            put("id", project.id)
            put("name", project.name)
            put("workflowId", project.workflowId)
            put("createdAt", project.createdAt)
            put("updatedAt", project.updatedAt)
            put("archived", project.archived)
            project.coverAssetId?.let { put("coverAssetId", it) }
            if (project.seriesId.isNotBlank()) put("seriesId", project.seriesId)
            if (project.chapterId.isNotBlank()) put("chapterId", project.chapterId)
            if (project.chapterOrder != 0) put("chapterOrder", project.chapterOrder)
            project.manualStartNumber?.let { put("manualStartNumber", it) }
            put("ownWorkflow", project.ownWorkflow)
            if (project.ownParamFields.isNotEmpty()) {
                val arr = JSONArray()
                project.ownParamFields.forEach { arr.put(it) }
                put("ownParamFields", arr)
            }
            put("ownLoras", project.ownLoras)
            put("ownExtras", project.ownExtras)
            put("inheritAssets", project.inheritAssets)
            put("inheritAudios", project.inheritAudios)

            val def = JSONObject().apply {
                put("durationSeconds", project.defaultParams.durationSeconds)
                put("steps", project.defaultParams.steps)
                put("aspect", project.defaultParams.aspect)
                put("resolution", project.defaultParams.resolution)
            }
            put("defaultParams", def)

            val assetsArr = JSONArray()
            project.assets.forEach { asset ->
                assetsArr.put(JSONObject().apply {
                    put("id", asset.id)
                    put("localUri", asset.localUri)
                     put("fileName", asset.fileName)
                    if (asset.serverFileNames.isNotEmpty()) {
                        put("serverFileNames", JSONObject().apply {
                            asset.serverFileNames.forEach { (server, name) -> put(server, name) }
                        })
                    }
                    put("addedAt", asset.addedAt)
                })
            }
            put("assets", assetsArr)

            val slotsArr = JSONArray()
            project.slots.forEach { slot ->
                slotsArr.put(JSONObject().apply {
                    put("slotIndex", slot.slotIndex)
                    slot.assetId?.let { put("assetId", it) }
                    put("isAutoTailSlot", slot.isAutoTailSlot)
                })
            }
            put("slots", slotsArr)

            val publicArr = JSONArray()
            project.publicAssetIds.forEach { publicArr.put(it) }
            put("publicAssetIds", publicArr)

            // 音频与图片分开存放：字段名不同，老版本读到不认识的键会忽略，读回来照旧只有图。
            val audiosArr = JSONArray()
            project.audios.forEach { audio ->
                audiosArr.put(JSONObject().apply {
                    put("id", audio.id)
                    put("localUri", audio.localUri)
                    put("fileName", audio.fileName)
                    if (audio.durationSeconds > 0) put("durationSeconds", audio.durationSeconds)
                    if (audio.serverFileNames.isNotEmpty()) {
                        put("serverFileNames", JSONObject().apply {
                            audio.serverFileNames.forEach { (server, name) -> put(server, name) }
                        })
                    }
                    put("addedAt", audio.addedAt)
                })
            }
            put("audios", audiosArr)

            val publicAudioArr = JSONArray()
            project.publicAudioIds.forEach { publicAudioArr.put(it) }
            put("publicAudioIds", publicAudioArr)

            val extrasObj = JSONObject()
            project.extras.forEach { (k, v) -> extrasObj.put(k, v) }
            put("extras", extrasObj)

            put("declarationAuto", project.declarationAuto)

            val projectLorasArr = JSONArray()
            project.loras.forEach { lora ->
                projectLorasArr.put(JSONObject().apply {
                    put("id", lora.id)
                    put("modelName", lora.modelName)
                    put("weight", lora.weight.toDouble())
                })
            }
            put("loras", projectLorasArr)

            val segsArr = JSONArray()
            project.segments.forEach { seg ->
                segsArr.put(JSONObject().apply {
                    put("id", seg.id)
                    put("name", seg.name)
                    put("prompt", seg.prompt)
                    put("durationSeconds", seg.durationSeconds)
                    put("steps", seg.steps)
                    put("aspect", seg.aspect)
                    put("resolution", seg.resolution)
                    put("continuationMode", seg.continuationMode.wire)
            put("declarationAuto", seg.declarationAuto)
                    seg.manualVideoUri?.let { put("manualVideoUri", it) }

                    put("usePublicAssets", seg.usePublicAssets)
                    val ownAssetsArr = JSONArray()
                    seg.ownAssetIds.forEach { ownAssetsArr.put(it) }
                    put("ownAssetIds", ownAssetsArr)

                    put("usePublicAudios", seg.usePublicAudios)
                    val ownAudiosArr = JSONArray()
                    seg.ownAudioIds.forEach { ownAudiosArr.put(it) }
                    put("ownAudioIds", ownAudiosArr)

                    val lorasArr = JSONArray()
                    seg.loras.forEach { lora ->
                        lorasArr.put(JSONObject().apply {
                            put("id", lora.id)
                            put("modelName", lora.modelName)
                            put("weight", lora.weight.toDouble())
                        })
                    }
                    put("loras", lorasArr)
                })
            }
            put("segments", segsArr)
        }
        return root.toString(2)
    }

    fun parseProject(jsonText: String): BurstProject {
        val root = JSONObject(jsonText)
        val id = root.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }
        // 没名字就留空，界面自己给本地化的默认名；这里写死中文会被英文界面照搬。
        val name = root.optString("name", "")
        val workflowId = root.optString("workflowId")
        val createdAt = root.optLong("createdAt", System.currentTimeMillis())
        val updatedAt = root.optLong("updatedAt", createdAt)
        val archived = root.optBoolean("archived", false)
        val coverAssetId = root.optString("coverAssetId").takeIf { it.isNotBlank() }

        val defObj = root.optJSONObject("defaultParams")
        val defaultParams = BurstDefaultParams(
            durationSeconds = defObj?.optInt("durationSeconds", 10) ?: 10,
            steps = defObj?.optInt("steps", 20) ?: 20,
            aspect = defObj?.optString("aspect", "16:9") ?: "16:9",
            resolution = defObj?.optString("resolution", "0.4 MP") ?: "0.4 MP"
        )

        val assets = mutableListOf<BurstAsset>()
        val assetsArr = root.optJSONArray("assets")
        if (assetsArr != null) {
            for (i in 0 until assetsArr.length()) {
                val item = assetsArr.optJSONObject(i) ?: continue
                assets.add(
                    BurstAsset(
                        id = item.optString("id"),
                        localUri = item.optString("localUri"),
                        fileName = item.optString("fileName"),
                        // 老项目只存过一个名字、没记是哪台服务器的，分不清就不认：代价是升上来
                        // 之后重新传一次图，比拿错名字去渲染强。
                        serverFileNames = item.optJSONObject("serverFileNames")?.let { map ->
                            map.keys().asSequence()
                                .mapNotNull { server -> map.optString(server).takeIf { it.isNotBlank() }?.let { server to it } }
                                .toMap()
                        } ?: emptyMap(),
                        addedAt = item.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val slots = mutableListOf<BurstSlot>()
        val slotsArr = root.optJSONArray("slots")
        if (slotsArr != null) {
            for (i in 0 until slotsArr.length()) {
                val item = slotsArr.optJSONObject(i) ?: continue
                slots.add(
                    BurstSlot(
                        slotIndex = item.optInt("slotIndex", i + 1),
                        assetId = item.optString("assetId").takeIf { it.isNotBlank() },
                        isAutoTailSlot = item.optBoolean("isAutoTailSlot", false)
                    )
                )
            }
        }

        val audios = mutableListOf<BurstAudio>()
        root.optJSONArray("audios")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val localUri = item.optString("localUri")
                if (localUri.isBlank()) continue
                audios.add(
                    BurstAudio(
                        id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        localUri = localUri,
                        fileName = item.optString("fileName"),
                        // 老记录没写长度就是 0：界面上只少一个秒数，不影响能不能提交。
                        durationSeconds = item.optDouble("durationSeconds", 0.0),
                        serverFileNames = item.optJSONObject("serverFileNames")?.let { map ->
                            map.keys().asSequence()
                                .mapNotNull { server -> map.optString(server).takeIf { it.isNotBlank() }?.let { server to it } }
                                .toMap()
                        } ?: emptyMap(),
                        addedAt = item.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val publicAudioIds = mutableListOf<String>()
        root.optJSONArray("publicAudioIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }?.let { publicAudioIds.add(it) }
            }
        }

        val publicAssetIds = mutableListOf<String>()
        val publicArr = root.optJSONArray("publicAssetIds")
        if (publicArr != null) {
            for (i in 0 until publicArr.length()) {
                publicArr.optString(i).takeIf { it.isNotBlank() }?.let { publicAssetIds.add(it) }
            }
        }
        // 老项目只有槽位表：按槽位顺序折成公共素材，读一次就够，之后一律以 publicAssetIds 为准。
        if (publicAssetIds.isEmpty()) {
            slots.sortedBy { it.slotIndex }.forEach { slot ->
                slot.assetId?.let { publicAssetIds.add(it) }
            }
        }

        val extras = LinkedHashMap<String, String>()
        root.optJSONObject("extras")?.let { obj ->
            obj.keys().forEach { key -> extras[key] = obj.optString(key) }
        }

        val projectLoras = mutableListOf<BurstLoRA>()
        root.optJSONArray("loras")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                projectLoras.add(
                    BurstLoRA(
                        id = obj.optString("id"),
                        modelName = obj.optString("modelName"),
                        weight = obj.optDouble("weight", 1.0).toFloat()
                    )
                )
            }
        }

        // 上一版把开关放在整条链上。老项目没有段级字段，就把链上那个值带过来当初始值，之后只认段级。
        val legacyDeclarationAuto = root.optBoolean("declarationAuto", false)
        val segments = mutableListOf<BurstSegment>()
        val segsArr = root.optJSONArray("segments")
        if (segsArr != null) {
            for (i in 0 until segsArr.length()) {
                val item = segsArr.optJSONObject(i) ?: continue
                val refAssets = mutableSetOf<String>()
                val refAssetsArr = item.optJSONArray("referencedAssetIds")
                if (refAssetsArr != null) {
                    for (j in 0 until refAssetsArr.length()) {
                        refAssets.add(refAssetsArr.optString(j))
                    }
                }

                val loras = mutableListOf<BurstLoRA>()
                val lorasArr = item.optJSONArray("loras")
                if (lorasArr != null) {
                    for (k in 0 until lorasArr.length()) {
                        val loraObj = lorasArr.optJSONObject(k) ?: continue
                        loras.add(
                            BurstLoRA(
                                id = loraObj.optString("id"),
                                modelName = loraObj.optString("modelName"),
                                weight = loraObj.optDouble("weight", 1.0).toFloat()
                            )
                        )
                    }
                }

                segments.add(
                    BurstSegment(
                        id = item.optString("id"),
                        name = item.optString("name", ""),
                        prompt = item.optString("prompt", ""),
                        durationSeconds = item.optInt("durationSeconds", defaultParams.durationSeconds),
                        steps = item.optInt("steps", defaultParams.steps),
                        aspect = item.optString("aspect", defaultParams.aspect),
                        resolution = item.optString("resolution", defaultParams.resolution),
                        continuationMode = ContinuationMode.fromWire(item.optString("continuationMode")),
                    declarationAuto = if (item.has("declarationAuto")) {
                        item.optBoolean("declarationAuto")
                    } else {
                        legacyDeclarationAuto
                    },
                        manualVideoUri = item.optString("manualVideoUri").takeIf { it.isNotBlank() },
                        referencedAssetIds = refAssets,
                        usePublicAssets = item.optBoolean("usePublicAssets", true),
                        usePublicAudios = item.optBoolean("usePublicAudios", true),
                        ownAudioIds = run {
                            val own = mutableListOf<String>()
                            item.optJSONArray("ownAudioIds")?.let { ownArr ->
                                for (j in 0 until ownArr.length()) {
                                    ownArr.optString(j).takeIf { it.isNotBlank() }?.let { own.add(it) }
                                }
                            }
                            own
                        },
                        ownAssetIds = run {
                            val own = mutableListOf<String>()
                            item.optJSONArray("ownAssetIds")?.let { ownArr ->
                                for (j in 0 until ownArr.length()) {
                                    ownArr.optString(j).takeIf { it.isNotBlank() }?.let { own.add(it) }
                                }
                            }
                            // 老项目没有 ownAssetIds，把当时勾选的素材当作本段自己的图。
                            if (own.isEmpty() && !item.has("ownAssetIds")) {
                                own.addAll(refAssets.sorted())
                            }
                            own
                        },
                        loras = loras
                    )
                )
            }
        }

        return BurstProject(
            id = id,
            name = name,
            createdAt = createdAt,
            updatedAt = updatedAt,
            workflowId = workflowId,
            defaultParams = defaultParams,
            assets = assets,
            publicAssetIds = publicAssetIds,
            audios = audios,
            publicAudioIds = publicAudioIds,
            extras = extras,
            loras = projectLoras,
            declarationAuto = root.optBoolean("declarationAuto", true),
            slots = slots,
            segments = segments,
            coverAssetId = coverAssetId,
            archived = archived,
            seriesId = root.optString("seriesId"),
            chapterId = root.optString("chapterId"),
            chapterOrder = root.optInt("chapterOrder", 0),
            manualStartNumber = if (root.has("manualStartNumber") && !root.isNull("manualStartNumber")) {
                root.optInt("manualStartNumber").takeIf { it >= 1 }
            } else null,
            // 老项目没有这些标记：全部按「项目自己的」读，与升级前行为一致。
            ownWorkflow = root.optBoolean("ownWorkflow", true),
            ownParamFields = run {
                val out = mutableSetOf<String>()
                root.optJSONArray("ownParamFields")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
                    }
                }
                out
            },
            ownLoras = root.optBoolean("ownLoras", true),
            ownExtras = root.optBoolean("ownExtras", true),
            inheritAssets = root.optBoolean("inheritAssets", false),
            inheritAudios = root.optBoolean("inheritAudios", false)
        )
    }

    fun serializeSummaries(summaries: List<BurstProjectSummary>): String {
        val array = JSONArray()
        summaries.forEach { s ->
            array.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("updatedAt", s.updatedAt)
                put("segmentCount", s.segmentCount)
                put("assetCount", s.assetCount)
                put("slotCount", s.slotCount)
            })
        }
        return array.toString(2)
    }

    fun parseSummaries(jsonText: String): List<BurstProjectSummary> {
        val list = mutableListOf<BurstProjectSummary>()
        val array = JSONArray(jsonText)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            list.add(
                BurstProjectSummary(
                    id = item.optString("id"),
                    name = item.optString("name"),
                    updatedAt = item.optLong("updatedAt"),
                    segmentCount = item.optInt("segmentCount"),
                    assetCount = item.optInt("assetCount"),
                    slotCount = item.optInt("slotCount")
                )
            )
        }
        return list
    }

    fun serializeSnapshot(snapshot: BurstTaskSnapshot): String {
        return JSONObject().apply {
            put("id", snapshot.id)
            put("taskId", snapshot.taskId)
            put("name", snapshot.name)
            put("projectName", snapshot.projectName)
            put("projectId", snapshot.projectId)
            put("createdAt", snapshot.createdAt)
            put("submittedAt", snapshot.submittedAt)
            put("templateId", snapshot.templateId)
            put("totalSegments", snapshot.totalSegments)
            put("currentSegment", snapshot.currentSegment)
            put("progress", snapshot.progress)
            put("status", snapshot.status)
            if (snapshot.serverId.isNotBlank()) put("serverId", snapshot.serverId)
            snapshot.errorMessage?.let { put("errorMessage", it) }
            put("rawChainPayload", snapshot.rawChainPayload)
            snapshot.currentPromptId?.let { put("currentPromptId", it) }
            snapshot.currentStep?.let { put("currentStep", it) }
            snapshot.totalSteps?.let { put("totalSteps", it) }
            if (snapshot.archived) put("archived", true)
            if (snapshot.serverMissing) put("serverMissing", true)
            put("lastSyncAt", snapshot.lastSyncAt)
            snapshot.spot?.let { put("spot", it) }
            put("queuedSec", snapshot.queuedSec)
            put("runningSec", snapshot.runningSec)
            put("staleSegments", snapshot.staleSegments)
            if (snapshot.segmentStartNumber != 1) put("segmentStartNumber", snapshot.segmentStartNumber)
            if (snapshot.seriesId.isNotBlank()) put("seriesId", snapshot.seriesId)
            if (snapshot.chapterId.isNotBlank()) put("chapterId", snapshot.chapterId)
            if (snapshot.seriesName.isNotBlank()) put("seriesName", snapshot.seriesName)
            if (snapshot.chapterName.isNotBlank()) put("chapterName", snapshot.chapterName)
            snapshot.errorCode?.let { put("errorCode", it) }
            // 重新提交要用的整份项目：素材、参数、每段提示词都在里面，分段表也随之回来。
            // 以前不存，于是「重新提交快照」永远只能说「这条记录里没有快照」。
            snapshot.snapshot?.let { project ->
                put("project", JSONObject(serializeProject(project)))
            }
        }.toString(2)
    }

    fun parseSnapshot(jsonText: String): BurstTaskSnapshot {
        val obj = JSONObject(jsonText)
        val id = obj.optString("id").ifBlank { obj.optString("taskId") }
        val name = obj.optString("name").ifBlank { obj.optString("projectName") }
        // 读不出来就当没有：这一份是记录，不是项目本身，坏了不该让整个任务列表都读不出来。
        val project = obj.optJSONObject("project")?.let {
            runCatching { parseProject(it.toString()) }.getOrNull()
        }
        return BurstTaskSnapshot(
            id = id,
            name = name,
            projectId = obj.optString("projectId"),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            submittedAt = obj.optLong("submittedAt", System.currentTimeMillis()),
            templateId = obj.optString("templateId"),
            totalSegments = obj.optInt("totalSegments"),
            currentSegment = obj.optInt("currentSegment", 1),
            progress = obj.optInt("progress", 0),
            status = obj.optString("status", "running"),
            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
            rawChainPayload = obj.optString("rawChainPayload"),
            currentPromptId = obj.optString("currentPromptId").takeIf { it.isNotBlank() },
            currentStep = if (obj.has("currentStep")) obj.optInt("currentStep") else null,
            totalSteps = if (obj.has("totalSteps")) obj.optInt("totalSteps") else null,
            archived = obj.optBoolean("archived", false),
            serverMissing = obj.optBoolean("serverMissing", false),
            lastSyncAt = obj.optLong("lastSyncAt", 0L),
            spot = obj.optString("spot").takeIf { it.isNotBlank() },
            queuedSec = obj.optInt("queuedSec", 0),
            runningSec = obj.optInt("runningSec", 0),
            staleSegments = obj.optInt("staleSegments", 0),
            segmentStartNumber = obj.optInt("segmentStartNumber", 1).coerceAtLeast(1),
            seriesId = obj.optString("seriesId"),
            chapterId = obj.optString("chapterId"),
            seriesName = obj.optString("seriesName"),
            chapterName = obj.optString("chapterName"),
            errorCode = obj.optString("errorCode").takeIf { it.isNotBlank() },
            // 老记录没有这一项：空串表示「不确定是哪台服务器」，不做归属拦截。
            serverId = obj.optString("serverId"),
            segments = project?.segments ?: emptyList(),
            snapshot = project
        )
    }
}
