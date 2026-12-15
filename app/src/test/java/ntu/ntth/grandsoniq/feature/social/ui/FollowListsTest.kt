package ntu.ntth.grandsoniq.feature.social.ui

import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.feature.social.viewmodel.FollowListsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowListsTest {
    @Test
    fun nameSearchMatchesVietnameseWithoutDiacritics() {
        assertTrue(searchKey("Đặng Minh Ánh").contains(searchKey("DANG Minh anh")))
    }

    @Test
    fun pendingUnfollowUpdatesCountAndKeepsTheRow() {
        val followed = User(uid = "minh", displayName = "Minh Anh")
        val before = FollowListsUiState(
            ownerUid = "me",
            viewerUid = "me",
            following = listOf(followed),
            viewerFollowing = setOf(followed.uid)
        )
        val pending = before.copy(pending = mapOf(followed.uid to false))
        assertEquals(0, pending.followingCount)
        assertEquals(before.following, pending.following)
        assertFalse(pending.isFollowing(followed.uid))

        val rolledBack = pending.copy(pending = emptyMap())
        assertEquals(1, rolledBack.followingCount)
        assertTrue(rolledBack.isFollowing(followed.uid))
    }

    @Test
    fun optimisticFollowBackIncreasesOnlyTheOwnersFollowingCount() {
        val before = FollowListsUiState(
            ownerUid = "me",
            viewerUid = "me",
            pending = mapOf("friend" to true)
        )
        assertEquals(1, before.followingCount)
        assertTrue(before.isFollowing("friend"))
        assertEquals(0, before.copy(ownerUid = "guest").followingCount)
    }
}
