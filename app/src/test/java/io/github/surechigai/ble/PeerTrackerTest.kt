package io.github.surechigai.ble

import io.github.surechigai.core.MeshConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PeerTrackerTest {

    private val t0 = 1_000_000L

    @Test
    fun smallerTokenInitiatesFirstEncounter() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        assertNotNull(tracker.pickCandidate("aaaaaaaa", 0, t0))
        assertNull(tracker.pickCandidate("cccccccc", 0, t0))
    }

    @Test
    fun largerTokenFallsBackAfterTimeout() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        val later = t0 + MeshConfig.PEER_INITIATE_FALLBACK_MS
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", later)
        assertNotNull(tracker.pickCandidate("cccccccc", 0, later))
    }

    @Test
    fun receiveOnlyDeviceAlwaysInitiates() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        assertNotNull(tracker.pickCandidate(null, 0, t0))
    }

    @Test
    fun noResyncUntilContentChangesOrIntervalPasses() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        tracker.onSynced("bbbbbbbb", "addr", contentVersion = 5, nowMs = t0)

        val soon = t0 + MeshConfig.PEER_CHANGED_RESYNC_MIN_MS
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", soon)
        assertNull(tracker.pickCandidate("aaaaaaaa", 5, soon))
        assertNotNull(tracker.pickCandidate("aaaaaaaa", 6, soon))

        val late = t0 + MeshConfig.PEER_RESYNC_INTERVAL_MS
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", late)
        assertNotNull(tracker.pickCandidate("aaaaaaaa", 5, late))
    }

    @Test
    fun syncAsServerAlsoCountsAsSynced() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr1", "dev", t0)
        // Peer connected to us (as client) from a different address but sent its token.
        tracker.onSynced("bbbbbbbb", "addr2", contentVersion = 1, nowMs = t0 + 1)
        assertNull(tracker.pickCandidate("cccccccc", 1, t0 + 2))
        assertNull(tracker.pickCandidate("aaaaaaaa", 1, t0 + 2))
    }

    @Test
    fun failuresBackOff() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        val peer = tracker.pickCandidate("aaaaaaaa", 0, t0)!!
        tracker.onFailed(peer, t0)
        assertNull(tracker.pickCandidate("aaaaaaaa", 0, t0 + 1_000))
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0 + 5_000)
        assertNotNull(tracker.pickCandidate("aaaaaaaa", 0, t0 + 5_000))
    }

    @Test
    fun stalePeersAreNotCandidatesAndLeaveNearbyCount() {
        val tracker = PeerTracker<String>()
        tracker.onAdvertisementSeen("bbbbbbbb", "addr", "dev", t0)
        tracker.onAdvertisementSeen("dddddddd", "addr2", "dev2", t0)
        assertEquals(2, tracker.nearbyCount(t0))
        val later = t0 + MeshConfig.PEER_CONNECTABLE_WINDOW_MS + 1
        assertNull(tracker.pickCandidate("aaaaaaaa", 0, later))
        assertEquals(0, tracker.nearbyCount(t0 + MeshConfig.NEARBY_WINDOW_MS + 1))
    }

    @Test
    fun serviceDataRoundTrips() {
        val token = "0a1b2c3d"
        assertEquals(token, BleIds.decodeToken(BleIds.encodeServiceData(token)))
        assertNull(BleIds.decodeToken(byteArrayOf(9, 1, 2, 3, 4)))
        assertNull(BleIds.decodeToken(null))
    }
}
