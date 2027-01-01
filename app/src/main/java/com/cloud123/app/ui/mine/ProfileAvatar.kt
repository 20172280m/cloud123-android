package com.cloud123.app.ui.mine

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okio.ByteString.Companion.encodeUtf8

internal fun avatarKey(profile: UserProfile, owner: String, revision: Long): String {
    val identity = listOf(owner, profile.provider.id, profile.stableUid, profile.avatarUrl, revision.toString())
    return "avatar:" + identity.joinToString("\u0000").encodeUtf8().sha256().hex()
}

/** 由当前账号的 MineViewModel 持有。切换页面不取消加载，也不依赖公共图片缓存留住上一帧。 */
internal class AccountAvatar<T : Any>(
    private val scope: CoroutineScope,
    private val owner: String,
    private val load: suspend (url: String, key: String) -> T?,
    private val display: (T?) -> Unit,
) {
    private var account: Pair<CloudProvider, String>? = null
    private var displayedKey: String? = null
    private var requestedKey: String? = null
    private var job: Job? = null

    fun update(profile: UserProfile, revision: Long) {
        val identity = profile.provider to profile.stableUid
        val key = if (profile.avatarUrl.isBlank()) null else avatarKey(profile, owner, revision)
        if (key == requestedKey && job?.isActive == true) return
        job?.cancel()
        requestedKey = key
        // 地址续签、头像更新时保留同一人的旧图。换号或移除头像必须立即清空。
        if (account != identity || key == null) {
            account = identity
            if (displayedKey != null) display(null)
            displayedKey = null
        }
        if (key == null || key == displayedKey) return
        job = scope.launch {
            val image = load(profile.avatarUrl, key) ?: return@launch
            ensureActive()
            displayedKey = key
            display(image)
        }
    }
}

internal suspend fun loadAvatar(context: Context, url: String, key: String): ImageBitmap? {
    val request = ImageRequest.Builder(context).data(url).size(256, 256)
        .memoryCacheKey(key).diskCacheKey(key).crossfade(false).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    return (result.drawable as? BitmapDrawable)?.bitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
}

@Composable
internal fun ProfileAvatar(image: ImageBitmap) {
    Image(image, "头像", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}
