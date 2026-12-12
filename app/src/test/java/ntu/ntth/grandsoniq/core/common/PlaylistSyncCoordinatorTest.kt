package ntu.ntth.grandsoniq.core.common

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSyncCoordinatorTest {

    @Test
    fun `notifyPlaylistDeleted records deleted id and emits event immediately`() = runBlocking {
        val coordinator = PlaylistSyncCoordinator()
        assertFalse(coordinator.isDeleted("pl_1"))

        // Start collection eagerly before emitting because deletedPlaylistEvents has replay = 0.
        val eventDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(2_000L) {
                coordinator.deletedPlaylistEvents.first()
            }
        }
        coordinator.notifyPlaylistDeleted(" pl_1 ")

        assertTrue(coordinator.isDeleted("pl_1"))
        assertTrue("pl_1" in coordinator.deletedPlaylistIds.value)
        assertEquals("pl_1", eventDeferred.await())
    }
}
