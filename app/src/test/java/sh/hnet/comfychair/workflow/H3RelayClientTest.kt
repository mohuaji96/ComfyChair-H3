package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class H3RelayClientTest {

    /** Unwraps a successful answer; a failed one fails the test with its own reason. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> ok(answer: H3RelayClient.Answer<T>): T =
        (answer as H3RelayClient.Answer.Ok<T>).value

    /** What the plugin answers today: relayable templates keyed by id, so the digest comes along. */
    private val objectForm = """
        {
          "plugin": "h3-relay",
          "version": "1.1.0",
          "enabled": true,
          "templates": {"itv_h3_mobile_r2v": "9da5d11e", "ttv_h3_mobile_frames": "7c0bf93b"},
          "relayTemplates": {"itv_h3_mobile_r2v": "9da5d11e", "itv_h3_mobile_r2v_turbo": "fb9aabcf"},
          "refSlots": {"itv_h3_mobile_r2v": 9, "itv_h3_mobile_r2v_turbo": 9},
          "tailBackoffMs": [150, 250, 450, 700]
        }
    """.trimIndent()

    /** An earlier plugin answered with a bare list; a probe that only read this shape would now say "no plugin". */
    private val arrayForm = """
        {
          "plugin": "h3-relay",
          "version": "1.1.0",
          "relayTemplates": ["itv_h3_mobile_r2v", "itv_h3_mobile_r2v_turbo"],
          "refSlots": {"itv_h3_mobile_r2v": 9}
        }
    """.trimIndent()

    @Test
    fun `reads relay templates from the keyed table`() {
        val info = H3RelayClient.parse(objectForm)
        assertNotNull(info)
        // A JSON object has no order of its own; only membership is promised.
        assertEquals(setOf("itv_h3_mobile_r2v", "itv_h3_mobile_r2v_turbo"), info!!.relayTemplates.toSet())
        assertEquals(9, info.capacity("itv_h3_mobile_r2v"))
        assertEquals(9, info.capacity("itv_h3_mobile_r2v_turbo"))
        assertEquals(listOf(150L, 250L, 450L, 700L), info.tailBackoffMs)
    }

    @Test
    fun `still reads the older list form`() {
        val info = H3RelayClient.parse(arrayForm)
        assertNotNull(info)
        assertEquals(2, info!!.relayTemplates.size)
        assertEquals(9, info.capacity("itv_h3_mobile_r2v"))
    }

    @Test
    fun `rejects a version below the contract`() {
        assertNull(H3RelayClient.parse(objectForm.replace("\"1.1.0\"", "\"0.9.9\"")))
    }

    @Test
    fun `rejects the 1_0 plugin that cannot run a caller graph`() {
        // 1.0.0 answers template_unknown to the graphs this app sends, so it must never light
        // the switch up: the user would stage a chain and be refused at start instead.
        assertNull(H3RelayClient.parse(objectForm.replace("\"1.1.0\"", "\"1.0.0\"")))
    }

    @Test
    fun `rejects a switched off plugin`() {
        assertNull(H3RelayClient.parse(objectForm.replace("\"enabled\": true", "\"enabled\": false")))
    }

    @Test
    fun `rejects a server that chains nothing`() {
        assertNull(H3RelayClient.parse(objectForm.replace(
            "\"relayTemplates\": {\"itv_h3_mobile_r2v\": \"9da5d11e\", \"itv_h3_mobile_r2v_turbo\": \"fb9aabcf\"}",
            "\"relayTemplates\": {}"
        )))
        assertNull(H3RelayClient.parse(objectForm.replace("\"plugin\": \"h3-relay\"", "\"plugin\": \"other\"")))
    }

    @Test
    fun `compares versions numerically`() {
        assertTrue(H3RelayClient.atLeast("1.10.0", "1.2.0"))
        assertFalse(H3RelayClient.atLeast("1.2", "1.2.1"))
        assertTrue(H3RelayClient.atLeast("1.0.0", "1.0.0"))
        assertTrue(H3RelayClient.atLeast("1.0.1", "1.0.0"))
        assertFalse(H3RelayClient.atLeast("", "1.0.0"))
        assertFalse(H3RelayClient.atLeast("abc", "1.0.0"))
        // 带后缀的开发版插件不能被当成老版本：1.3.15-dev 的补丁号 15 不能丢
        assertTrue(H3RelayClient.atLeast("1.3.15-dev", "1.3.8"))
        assertTrue(H3RelayClient.atLeast("1.3.15-beta.2", "1.2.1"))
        assertTrue(H3RelayClient.atLeast("1.3.15+build7", "1.3.8"))
        assertTrue(H3RelayClient.atLeast("v1.3.15", "1.3.8"))
        assertFalse(H3RelayClient.atLeast("1.2.9-rc1", "1.3.8"))
    }

    // ---- chain status -----------------------------------------------------------------

    /** A chain the plugin reports mid-run: two segments done, the third being sampled. */
    private val runningChain = """
        {
          "chainId": "c-7", "prefix": "h3_seq", "state": "running",
          "segment": 3, "of": 5, "done": 2, "stage": "running",
          "pauseRequested": true, "templateId": "itv_h3_mobile_r2v",
          "claimed": false, "error": null, "failedAt": null,
          "startedAt": 1700000000000, "updatedAt": 1700000060000
        }
    """.trimIndent()

    @Test
    fun `reads a running chain`() {
        val answer = H3RelayClient.parseSummary(runningChain)
        assertTrue(answer is H3RelayClient.Answer.Ok)
        val summary = ok(answer)
        assertEquals("c-7", summary.chainId)
        assertEquals("h3_seq", summary.prefix)
        assertEquals(3, summary.current)
        assertEquals(5, summary.of)
        assertEquals(2, summary.done)
        assertTrue(summary.pauseRequested)
        assertTrue(summary.running)
        assertFalse(summary.ended)
        assertEquals("running", summary.stage)
        // A JSON null is not the string "null"; a bar that shows "失败：null" is a bug.
        assertNull(summary.error)
        assertNull(summary.failedAt)
    }

    @Test
    fun `a finished chain is ended but not running`() {
        val done = runningChain.replace("\"state\": \"running\"", "\"state\": \"done\"")
        val summary = ok(H3RelayClient.parseSummary(done))
        assertTrue(summary.ended)
        assertFalse(summary.running)
    }

    @Test
    fun `a healthy chain whose error reads as the word null still moves`() {
        // 手机上的 org.json 把 JSON null 读成字符串 "null"，JVM 上的 org.json 读成 ""。
        // 只有前者才会让进度条永远停在 0%，而单测跑的恰好是后者——所以这里直接把手机上
        // 看到的那四个字符喂进去，两种运行时的行为都得是「没有错误」。
        val phoneSaw = runningChain.replace("\"error\": null", "\"error\": \"null\"")
        val summary = ok(H3RelayClient.parseSummary(phoneSaw))
        assertEquals(3, summary.current)
        assertEquals(5, summary.of)
        assertNull(summary.error)
        assertTrue(summary.stage == "running")
    }

    @Test
    fun `a missing error key is not a refusal either`() {
        val text = "{\"chainId\": \"c-8\", \"state\": \"running\", \"segment\": 1, \"of\": 2, \"done\": 0}"
        assertEquals(2, ok(H3RelayClient.parseSummary(text)).of)
    }

    @Test
    fun `a stopped chain still reads as a chain, with its stop note kept as the reason`() {
        // 在电脑端一按停止，插件就在 error 栏里写一句停止说明。这一栏有文字不是拒绝：
        // 以前把整份摘要误当拒绝，手机上卡片停在停止前那一刻，按暂停、停止都弹
        // 「操作被服务器拒绝：」后面空着。
        val stopped = runningChain
            .replace("\"state\": \"running\"", "\"state\": \"stopped\"")
            .replace("\"error\": null", "\"error\": \"stopped by the phone\"")
        val summary = ok(H3RelayClient.parseSummary(stopped))
        assertEquals("stopped", summary.state)
        assertEquals("stopped by the phone", summary.error)
        assertTrue(summary.ended)
    }

    @Test
    fun `a failed chain keeps its failure text and is not a refusal either`() {
        // 某段报错停下时 error 栏写的是 "segment 3: …"。带链编号的就是读数，那句话是原因。
        val failed = runningChain
            .replace("\"state\": \"running\"", "\"state\": \"failed\"")
            .replace("\"error\": null", "\"error\": \"segment 3: the video was never written\"")
        val summary = ok(H3RelayClient.parseSummary(failed))
        assertEquals("failed", summary.state)
        assertEquals("segment 3: the video was never written", summary.error)
    }

    @Test
    fun `a real refusal without a chain id still refuses, even after the stop bug is fixed`() {
        // 拒绝答复从来没有链编号：控制、重跑被拒时依旧按拒绝上报。
        val text = "{\"error\": \"still_running\", \"message\": \"this chain is queued or running\"}"
        val refused = (H3RelayClient.parseSummary(text) as H3RelayClient.Answer.Rejected).refused
        assertEquals(H3RelayClient.Failure.NOT_IDLE, refused.failure)
        assertEquals("this chain is queued or running", refused.message)
    }

    @Test
    fun `a pruned chain is gone rather than refused`() {
        // The plugin forgot the chain after a restart: no reason to show an error card.
        assertTrue(H3RelayClient.parseSummary("{\"error\": \"unknown_chain\"}") is H3RelayClient.Answer.Gone)
    }

    @Test
    fun `a refusal keeps the code and the slot count`() {
        val text = "{\"error\": \"too_many_references\", \"message\": \"segment 3 would carry 10\", \"slots\": 9}"
        val refused = (H3RelayClient.parseSummary(text) as H3RelayClient.Answer.Rejected).refused
        assertEquals(H3RelayClient.Failure.TOO_MANY_REFERENCES, refused.failure)
        assertEquals(9, refused.slots)
        assertEquals("segment 3 would carry 10", refused.message)
    }

    @Test
    fun `an unreadable body is unreachable, not a refusal`() {
        assertTrue(H3RelayClient.parseSummary("<html>") is H3RelayClient.Answer.Unreachable)
    }

    @Test
    fun `maps every wire code the plugin can send`() {
        assertEquals(H3RelayClient.Failure.DISK_FULL, H3RelayClient.Failure.of("disk_full"))
        assertEquals(H3RelayClient.Failure.TEMPLATE_NO_RELAY, H3RelayClient.Failure.of("template_no_relay"))
        assertEquals(H3RelayClient.Failure.UNKNOWN_CHAIN, H3RelayClient.Failure.of("unknown_chain"))
        // A code from a newer plugin is still a refusal, just one we cannot name yet.
        assertEquals(H3RelayClient.Failure.UNKNOWN, H3RelayClient.Failure.of("something_new"))
        assertEquals(H3RelayClient.Failure.UNKNOWN, H3RelayClient.Failure.of(null))
    }

    @Test
    fun `an occupied id is a clash, not the same chain arriving twice`() {
        // The plugin answers 409 duplicate_mismatch when the id already belongs to a
        // different plan. Reading it as duplicate_chain would adopt a chain the phone
        // never asked for; the two have to stay separate reasons.
        assertEquals(H3RelayClient.Failure.DUPLICATE_MISMATCH,
            H3RelayClient.Failure.of("duplicate_mismatch"))
        assertNotEquals(H3RelayClient.Failure.DUPLICATE_CHAIN, H3RelayClient.Failure.of("duplicate_mismatch"))
    }

    @Test
    fun `a delete reports the files it kept as well as the ones it removed`() {
        val text = """
            {"chainId": "c-1", "removed": true, "files": ["a.mp4"],
             "skipped": [{"file": "b.mp4", "reason": "in_use"},
                         {"file": "c.mp4", "reason": "shared", "chainId": "c-2"}],
             "outputsRemoved": 1, "outputsKept": 2}
        """.trimIndent()
        val removed = H3RelayClient.parseRemoved(text)
        assertEquals(1, removed.files)
        assertEquals(listOf("b.mp4", "c.mp4"), removed.kept)
        assertEquals(listOf("in_use", "shared"), removed.keptBecause)
        assertTrue(removed.partial)
    }

    @Test
    fun `a plugin that only counts files still reads as a complete delete`() {
        // Older plugins answer with a number and no list. Nothing was kept as far as this
        // side can tell, and guessing otherwise would turn every delete into a warning.
        val removed = H3RelayClient.parseRemoved("{\"chainId\": \"c-1\", \"removed\": true, \"files\": [\"a.mp4\"]}")
        assertEquals(1, removed.files)
        assertTrue(removed.kept.isEmpty())
        assertFalse(removed.partial)
    }

    @Test
    fun `a re-run row says it is stale and with which seed`() {
        // 只重跑中间某一段时，后面已完成的段文件留下、起点却变了。明细要靠这两个字段说清
        // 「这一段不是原来那条线上的一段」，链级摘要只给总数，指不到具体哪段。
        val text = """
            {"chainId": "c-1", "archived": false, "segments": [
              {"index": 1, "state": "done", "video": "s1.mp4", "seed": 448213},
              {"index": 2, "state": "done", "video": "s2.mp4", "stale": true, "seed": 991}
            ]}
        """.trimIndent()
        val rows = H3RelayClient.parseDetailText(text).rows
        assertEquals(2, rows.size)
        assertFalse(rows[0].stale)
        assertEquals(448213L, rows[0].seed)
        assertTrue(rows[1].stale)
        assertEquals(991L, rows[1].seed)
    }

    @Test
    fun `a row without a seed reads as no seed rather than zero`() {
        // 0 是真种子值，不能让「没有种子」看起来像「用 0 画过」。
        val text = """{"segments": [{"index": 1, "state": "queued"}, {"index": 2, "state": "done", "seed": 0}]}"""
        val rows = H3RelayClient.parseDetailText(text).rows
        assertNull(rows[0].seed)
        assertNull(rows[1].seed)
    }

    @Test
    fun `every refusal a re-run can meet has its own name`() {
        // 这五种拒绝界面上各有各的说法，混成 UNKNOWN 就只能弹插件的英文错误码。
        assertEquals(H3RelayClient.Failure.NOT_IDLE, H3RelayClient.Failure.of("still_running"))
        assertEquals(H3RelayClient.Failure.ARCHIVED, H3RelayClient.Failure.of("archived"))
        assertEquals(H3RelayClient.Failure.PROTECTED, H3RelayClient.Failure.of("protected"))
        assertEquals(H3RelayClient.Failure.BAD_SEGMENT, H3RelayClient.Failure.of("bad_segment"))
        assertEquals(H3RelayClient.Failure.MODE_REQUIRED, H3RelayClient.Failure.of("mode_required"))
        // 归档不是失败，读成 UNKNOWN 会让卡片显示成「出错了」。
        assertNotEquals(H3RelayClient.Failure.UNKNOWN, H3RelayClient.Failure.of("archived"))
    }

    // ---- acceptance ---------------------------------------------------------------------

    @Test
    fun `acceptance echoes the project name the server settled on`() {
        val text = """
            {"accepted": true, "chainId": "c-9", "templates": ["itv_h3_mobile_r2v"],
             "project": "夜景-2", "segments": 3, "queuePosition": 1}
        """.trimIndent()
        val accepted = ok(H3RelayClient.parseAccepted(text))
        // The plugin dedupes against every chain it has ever run; the phone must not invent its own suffix.
        assertEquals("夜景-2", accepted.project)
        assertEquals("c-9", accepted.chainId)
        assertEquals(3, accepted.segments)
        assertEquals(1, accepted.queuePosition)
        assertFalse(accepted.duplicate)
    }

    @Test
    fun `a resent chain is a duplicate rather than a second chain`() {
        val text = "{\"accepted\": true, \"chainId\": \"c-9\", \"duplicate\": true, \"queuePosition\": 4}"
        val accepted = ok(H3RelayClient.parseAccepted(text))
        assertTrue(accepted.duplicate)
        assertEquals(4, accepted.queuePosition)
    }

    /**
     * 插件那边点一次「清理」，服务端一条记录都不剩。这时提交、控制、归档、删除读回来的是
     * `unknown_chain`——它不是「你这次做错了」，而是「这条链已经不在了」，界面要能分清，
     * 否则二十条记录挨个点下去都是同一句看起来像报错的码。
     */
    @Test
    fun `a wiped chain reads as gone rather than a refusal`() {
        val text = "{\"error\": \"unknown_chain\", \"message\": \"no such chain\"}"
        assertTrue(H3RelayClient.parseAccepted(text) is H3RelayClient.Answer.Gone)
    }

    @Test
    fun `a refused submit names the reason`() {
        val text = "{\"error\": \"template_no_relay\", \"message\": \"this template has no continuation mode\"}"
        val refused = (H3RelayClient.parseAccepted(text) as H3RelayClient.Answer.Rejected).refused
        assertEquals(H3RelayClient.Failure.TEMPLATE_NO_RELAY, refused.failure)
        assertNull(refused.slots)
    }

    // ---- request body -------------------------------------------------------------------

    @Test
    fun `the body carries one plan entry per segment and the user's project name`() {
        val body = H3RelayClient.chainBody(
            "h3-test-0001",
            "itv_h3_mobile_r2v",
            "夜景",
            listOf(
                H3RelayClient.Segment(
                    prompt = "一",
                    params = org.json.JSONObject().put("seconds", 6),
                    references = listOf("a.png", "b.png"),
                    seed = 42L
                ),
                H3RelayClient.Segment(
                    prompt = "二",
                    params = org.json.JSONObject().put("seconds", 6),
                    references = listOf("a.png")
                )
            )
        )
        // The plugin answers 400 bad_chain_id to a body without this, on the very first attempt.
        assertEquals("h3-test-0001", body.getString("chainId"))
        assertEquals("itv_h3_mobile_r2v", body.getString("templateId"))
        // `segments` is a number the plugin compares against `plan.length`; disagreeing is a 400.
        assertEquals(2, body.getInt("segments"))
        assertEquals(2, body.getJSONArray("plan").length())
        assertEquals("夜景", body.getJSONObject("numbering").getString("prefix"))
        val first = body.getJSONArray("plan").getJSONObject(0)
        assertEquals(42L, first.getLong("seed"))
        assertEquals(2, first.getJSONArray("references").length())
        // An unset optional must be absent, not a JSON null the plugin would reject.
        assertFalse(first.has("startImage"))
        assertFalse(first.has("graph"))
        assertFalse(body.getJSONArray("plan").getJSONObject(1).has("seed"))
    }

    @Test
    fun `the tail placeholder matches what the plugin looks for`() {
        // The plugin swaps this literal for the segment it just produced. Drifting from it means
        // every segment after the first is refused, and nothing on this side would notice.
        assertEquals("h3relay_tail", H3RelayClient.TAIL_PLACEHOLDER)
    }

    @Test
    fun `no plugin below the graph version is accepted`() {
        // 1.0.0 answers template_unknown to a chain that carries graphs, so accepting it would
        // let a whole chain be staged and only fail on start.
        assertEquals(H3RelayClient.GRAPH_MIN_VERSION, H3RelayClient.MIN_VERSION)
    }

    @Test
    fun `the segment wait is sent as a policy, and left out when the caller has none`() {
        // 插件按 policy.segmentTimeoutSec 掐掉卡住的段；没有这个字段就由插件用自己的默认值。
        val withWait = H3RelayClient.chainBody(
            "h3-test-0003", "itv_h3_mobile_r2v", "p",
            listOf(H3RelayClient.Segment("一", org.json.JSONObject())),
            segmentTimeoutSec = 3600
        )
        assertEquals(3600, withWait.getJSONObject("policy").getInt("segmentTimeoutSec"))

        val without = H3RelayClient.chainBody(
            "h3-test-0003", "itv_h3_mobile_r2v", "p",
            listOf(H3RelayClient.Segment("一", org.json.JSONObject())),
            segmentTimeoutSec = null
        )
        assertFalse(without.has("policy"))
    }

    @Test
    fun `the phone's socket id travels with the chain, and is left out when unknown`() {
        // ComfyUI 按这个号决定把执行通知与预览帧发给谁；不带就等于没人看得到。
        val named = H3RelayClient.chainBody(
            "h3-test-0004", "itv_h3_mobile_r2v", "p",
            listOf(H3RelayClient.Segment("一", org.json.JSONObject())),
            notifyClientId = "comfychair_android_abc"
        )
        assertEquals("comfychair_android_abc", named.getString("notifyClientId"))

        val anonymous = H3RelayClient.chainBody(
            "h3-test-0004", "itv_h3_mobile_r2v", "p",
            listOf(H3RelayClient.Segment("一", org.json.JSONObject())),
            notifyClientId = "  "
        )
        // An empty id must not become a field the plugin would forward as a dead socket.
        assertFalse(anonymous.has("notifyClientId"))
    }

    @Test
    fun `a whole graph is sent only when the caller has one`() {
        val graph = org.json.JSONObject().put("1", org.json.JSONObject().put("class_type", "LoadImage"))
        val body = H3RelayClient.chainBody(
            "h3-test-0002", "itv_h3_mobile_r2v", "p",
            listOf(H3RelayClient.Segment("一", org.json.JSONObject(), graph = graph))
        )
        assertEquals(
            "LoadImage",
            body.getJSONArray("plan").getJSONObject(0).getJSONObject("graph")
                .getJSONObject("1").getString("class_type")
        )
    }
}
