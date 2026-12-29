package sh.hnet.comfychair.burst.storage

import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstAudio
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstSeries

/** 剧集与章节的持久化格式，与项目同一套字段写法。 */
object BurstSeriesJson {

    fun serializeAll(list: List<BurstSeries>): String {
        val arr = JSONArray()
        list.forEach { arr.put(serializeSeries(it)) }
        return arr.toString(2)
    }

    fun parseAll(text: String): List<BurstSeries> {
        val arr = JSONArray(text)
        val out = mutableListOf<BurstSeries>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            runCatching { parseSeries(obj) }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun serializeSeries(s: BurstSeries): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("createdAt", s.createdAt)
        put("updatedAt", s.updatedAt)
        put("workflowId", s.workflowId)
        put("defaultParams", paramsToJson(s.defaultParams))
        put("assets", assetsToJson(s.assets))
        put("publicAssetIds", idsToJson(s.publicAssetIds))
        put("audios", audiosToJson(s.audios))
        put("publicAudioIds", idsToJson(s.publicAudioIds))
        put("loras", lorasToJson(s.loras))
        put("extras", extrasToJson(s.extras))
        val chapters = JSONArray()
        s.chapters.forEach { chapters.put(serializeChapter(it)) }
        put("chapters", chapters)
    }

    private fun serializeChapter(c: BurstChapter): JSONObject = JSONObject().apply {
        put("id", c.id)
        put("name", c.name)
        if (c.workflowId.isNotBlank()) put("workflowId", c.workflowId)
        c.defaultParams?.let { put("defaultParams", paramsToJson(it)) }
        put("assets", assetsToJson(c.assets))
        put("publicAssetIds", idsToJson(c.publicAssetIds))
        put("audios", audiosToJson(c.audios))
        put("publicAudioIds", idsToJson(c.publicAudioIds))
        c.loras?.let { put("loras", lorasToJson(it)) }
        c.extras?.let { put("extras", extrasToJson(it)) }
    }

    private fun parseSeries(obj: JSONObject): BurstSeries {
        val chapters = mutableListOf<BurstChapter>()
        obj.optJSONArray("chapters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                chapters.add(parseChapter(c))
            }
        }
        return BurstSeries(
            id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            name = obj.optString("name", ""),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
            workflowId = obj.optString("workflowId", ""),
            defaultParams = obj.optJSONObject("defaultParams")?.let { parseParams(it) } ?: BurstDefaultParams(),
            assets = parseAssets(obj.optJSONArray("assets")),
            publicAssetIds = parseIds(obj.optJSONArray("publicAssetIds")),
            audios = parseAudios(obj.optJSONArray("audios")),
            publicAudioIds = parseIds(obj.optJSONArray("publicAudioIds")),
            loras = parseLoras(obj.optJSONArray("loras")),
            extras = parseExtras(obj.optJSONObject("extras")),
            chapters = chapters
        )
    }

    private fun parseChapter(obj: JSONObject): BurstChapter = BurstChapter(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        name = obj.optString("name", ""),
        workflowId = obj.optString("workflowId", ""),
        defaultParams = obj.optJSONObject("defaultParams")?.let { parseParams(it) },
        assets = parseAssets(obj.optJSONArray("assets")),
        publicAssetIds = parseIds(obj.optJSONArray("publicAssetIds")),
        audios = parseAudios(obj.optJSONArray("audios")),
        publicAudioIds = parseIds(obj.optJSONArray("publicAudioIds")),
        loras = if (obj.has("loras")) parseLoras(obj.optJSONArray("loras")) else null,
        extras = if (obj.has("extras")) parseExtras(obj.optJSONObject("extras")) else null
    )

    private fun paramsToJson(p: BurstDefaultParams): JSONObject = JSONObject().apply {
        put("durationSeconds", p.durationSeconds)
        put("steps", p.steps)
        put("aspect", p.aspect)
        put("resolution", p.resolution)
    }

    private fun parseParams(o: JSONObject): BurstDefaultParams = BurstDefaultParams(
        durationSeconds = o.optInt("durationSeconds", 10),
        steps = o.optInt("steps", 20),
        aspect = o.optString("aspect", "16:9"),
        resolution = o.optString("resolution", "0.4 MP")
    )

    private fun idsToJson(ids: List<String>): JSONArray {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        return arr
    }

    private fun parseIds(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    private fun serverNamesToJson(names: Map<String, String>): JSONObject = JSONObject().apply {
        names.forEach { (server, name) -> put(server, name) }
    }

    private fun parseServerNames(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        return obj.keys().asSequence()
            .mapNotNull { key -> obj.optString(key).takeIf { it.isNotBlank() }?.let { key to it } }
            .toMap()
    }

    private fun assetsToJson(assets: List<BurstAsset>): JSONArray {
        val arr = JSONArray()
        assets.forEach { asset ->
            arr.put(JSONObject().apply {
                put("id", asset.id)
                put("localUri", asset.localUri)
                put("fileName", asset.fileName)
                if (asset.serverFileNames.isNotEmpty()) put("serverFileNames", serverNamesToJson(asset.serverFileNames))
                put("addedAt", asset.addedAt)
            })
        }
        return arr
    }

    private fun parseAssets(arr: JSONArray?): List<BurstAsset> {
        if (arr == null) return emptyList()
        val out = mutableListOf<BurstAsset>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val localUri = item.optString("localUri")
            if (localUri.isBlank()) continue
            out.add(
                BurstAsset(
                    id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    localUri = localUri,
                    fileName = item.optString("fileName"),
                    serverFileNames = parseServerNames(item.optJSONObject("serverFileNames")),
                    addedAt = item.optLong("addedAt", System.currentTimeMillis())
                )
            )
        }
        return out
    }

    private fun audiosToJson(audios: List<BurstAudio>): JSONArray {
        val arr = JSONArray()
        audios.forEach { audio ->
            arr.put(JSONObject().apply {
                put("id", audio.id)
                put("localUri", audio.localUri)
                put("fileName", audio.fileName)
                if (audio.durationSeconds > 0) put("durationSeconds", audio.durationSeconds)
                if (audio.serverFileNames.isNotEmpty()) put("serverFileNames", serverNamesToJson(audio.serverFileNames))
                put("addedAt", audio.addedAt)
            })
        }
        return arr
    }

    private fun parseAudios(arr: JSONArray?): List<BurstAudio> {
        if (arr == null) return emptyList()
        val out = mutableListOf<BurstAudio>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val localUri = item.optString("localUri")
            if (localUri.isBlank()) continue
            out.add(
                BurstAudio(
                    id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    localUri = localUri,
                    fileName = item.optString("fileName"),
                    durationSeconds = item.optDouble("durationSeconds", 0.0),
                    serverFileNames = parseServerNames(item.optJSONObject("serverFileNames")),
                    addedAt = item.optLong("addedAt", System.currentTimeMillis())
                )
            )
        }
        return out
    }

    private fun lorasToJson(loras: List<BurstLoRA>): JSONArray {
        val arr = JSONArray()
        loras.forEach { lora ->
            arr.put(JSONObject().apply {
                put("id", lora.id)
                put("modelName", lora.modelName)
                put("weight", lora.weight.toDouble())
            })
        }
        return arr
    }

    private fun parseLoras(arr: JSONArray?): List<BurstLoRA> {
        if (arr == null) return emptyList()
        val out = mutableListOf<BurstLoRA>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                BurstLoRA(
                    id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    modelName = o.optString("modelName"),
                    weight = o.optDouble("weight", 1.0).toFloat()
                )
            )
        }
        return out
    }

    private fun extrasToJson(extras: Map<String, String>): JSONObject = JSONObject().apply {
        extras.forEach { (k, v) -> put(k, v) }
    }

    private fun parseExtras(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = linkedMapOf<String, String>()
        obj.keys().forEach { k -> out[k] = obj.optString(k) }
        return out
    }
}
