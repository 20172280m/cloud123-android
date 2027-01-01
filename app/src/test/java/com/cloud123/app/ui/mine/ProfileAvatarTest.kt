package com.cloud123.app.ui.mine

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ProfileAvatarTest {
    private val profile = UserProfile(uid = 42, avatarUrl = "https://cdn.test/photo?signature=private", provider = CloudProvider.PAN115)

    @Test fun navigationAndProfileEditsReuseImagesButAccountsAndNewPhotosDoNot() {
        val original = avatarKey(profile, "alice", 0)
        assertEquals(original, avatarKey(profile.copy(nickname = "新昵称"), "alice", 0))
        assertNotEquals(original, avatarKey(profile, "bob", 0))
        assertNotEquals(original, avatarKey(profile.copy(provider = CloudProvider.CLOUD123), "alice", 0))
        assertNotEquals(original, avatarKey(profile.copy(avatarUrl = "https://cdn.test/new"), "alice", 0))
        assertNotEquals(original, avatarKey(profile, "alice", 1))
        assertFalse(original.contains("private"))
    }

    @Test fun samePhotoSurvivesNavigationAndRenewedLinkUntilReplacementIsReady() = runBlocking {
        val next = CompletableDeferred<String>()
        val shown = mutableListOf<String?>()
        var reads = 0
        val avatar = AccountAvatar<String>(this, "alice", { _, _ ->
            if (++reads == 1) "old" else next.await()
        }) { shown.add(it) }
        avatar.update(profile, 0)
        yield()
        avatar.update(profile.copy(spaceUsed = 1), 0)
        val renewed = profile.copy(avatarUrl = "https://cdn.test/photo?signature=renewed")
        avatar.update(renewed, 0)
        yield()
        avatar.update(renewed, 0)
        assertEquals(listOf("old"), shown)
        next.complete("new")
        yield()
        assertEquals(2, reads)
        assertEquals(listOf("old", "new"), shown)
    }

    @Test fun failureKeepsPhotoAndNextRefreshRetriesEvenAtSameUrl() = runBlocking {
        val shown = mutableListOf<String?>()
        val responses = mutableListOf("old", null, "new")
        val avatar = AccountAvatar<String>(this, "alice", { _, _ -> responses.removeAt(0) }) { shown.add(it) }
        avatar.update(profile, 0)
        yield()
        avatar.update(profile, 1)
        yield()
        assertEquals(listOf("old"), shown)
        avatar.update(profile, 1)
        yield()
        assertEquals(listOf("old", "new"), shown)
    }

    @Test fun uidOrProviderChangeAndExplicitRemovalClearOldPixelsImmediately() = runBlocking {
        var shown: String? = null
        val avatar = AccountAvatar<String>(this, "alice", { _, _ -> "image" }) { shown = it }
        for (person in listOf(profile, profile.copy(uid = 77), profile.copy(uid = 77, provider = CloudProvider.QUARK))) {
            avatar.update(person, 0)
            assertNull(shown)
            yield()
            assertEquals("image", shown)
        }
        avatar.update(profile.copy(uid = 77, provider = CloudProvider.QUARK, avatarUrl = ""), 0)
        assertNull(shown)
    }

    @Test fun lateLoadCannotReplaceLatestPhoto() = runBlocking {
        val late = CompletableDeferred<String>()
        val shown = mutableListOf<String?>()
        val avatar = AccountAvatar<String>(this, "alice", { url, _ ->
            if (url == profile.avatarUrl) withContext(NonCancellable) { late.await() } else "new"
        }) { shown.add(it) }
        avatar.update(profile, 0)
        yield()
        avatar.update(profile.copy(avatarUrl = "https://cdn.test/new"), 0)
        yield()
        late.complete("old")
        yield()
        assertEquals(listOf("new"), shown)
    }
}
