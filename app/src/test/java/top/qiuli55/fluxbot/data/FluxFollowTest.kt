package top.qiuli55.fluxbot.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FluxFollowTest {
    private fun card(revision: Long = 7) = JSONObject("""
        {"work_id":"work-1","bot_id":"bot-1","revision":$revision,"state":"waiting_user","title":"修复草稿丢失","actions":["open_flux","unfollow"],"progress":{"done":2,"total":3},"flux_follow":{"link_ref":"link_demo_41","binding_generation":3,"source_revision":12,"sync":"fresh","open_ref":"open_demo_03","last_confirmed_at":"2026-12-21T09:02:00Z","delivery":"delivered"}}
    """.trimIndent())

    @Test
    fun parsesFrozenCardAndAllowsOnlyFreshServerAction() {
        val work = parseRemoteWork(card())!!
        assertEquals(12L, work.fluxFollow?.sourceRevision)
        assertTrue(canOpenFlux(work))
        assertFalse(canOpenFlux(work.copy(actions = listOf("unfollow"))))
        assertFalse(canOpenFlux(work.copy(fluxFollow = work.fluxFollow!!.copy(sync = "stale", openRef = ""))))
        assertEquals("flux://work/open?ref=open_demo_03", fluxOpenUri(work.fluxFollow!!.openRef))
    }

    @Test
    fun keepsOneCardAcrossReplayAndOutOfOrderSnapshots() {
        val merged = listOf(card(), card(8), card(8), card(), card(11)).fold(emptyList<RemoteWork>(), ::mergeWork)
        assertEquals(1, merged.size)
        assertEquals(11L, merged.single().revision)
    }

    @Test
    fun revokedSnapshotRedactsBodyAndRejectsLateOldRevision() {
        val revoked = card(12).apply {
            getJSONObject("flux_follow").put("sync", "revoked")
        }
        val current = mergeWork(listOf(parseRemoteWork(card())!!), revoked)
        assertEquals("", current.single().title)
        assertEquals("revoked", current.single().state)
        assertTrue(current.single().actions.isEmpty())
        assertNull(current.single().result)
        assertFalse(canOpenFlux(current.single()))
        assertEquals(12L, mergeWork(current, card(11)).single().revision)
    }

    @Test
    fun malformedOrUnknownSyncDoesNotProduceAnOpenLink() {
        assertNull(parseFluxFollow(card().getJSONObject("flux_follow").put("sync", "connected")))
        assertNull(parseFluxFollow(card().getJSONObject("flux_follow").put("binding_generation", -1)))
    }

    @Test
    fun offlineMergeDropsSensitiveFieldsAndOnlyKeepsUnfollow() {
        val initial = card().apply {
            put("result", JSONObject().put("summary", "敏感结果"))
        }
        val stale = card(8).apply {
            getJSONObject("flux_follow").put("sync", "stale")
        }
        val work = mergeWork(listOf(parseRemoteWork(initial)!!), stale).single()
        assertEquals("", work.title)
        assertNull(work.result)
        assertNull(work.progress)
        assertEquals(listOf("unfollow"), work.actions)
        assertFalse(canOpenFlux(work))
    }
}
