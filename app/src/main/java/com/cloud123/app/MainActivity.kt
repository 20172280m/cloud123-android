package com.cloud123.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.DisplayRefreshController
import com.cloud123.app.core.OfflineLinkInbox
import com.cloud123.app.core.SharedLinkInbox
import com.cloud123.app.core.SharedUploadInbox
import com.cloud123.app.core.ThemeMode
import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.ui.AppRoot
import com.cloud123.app.ui.theme.Cloud123Theme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleSharedUpload(intent)
        setContent {
            val dark = when (AppearanceStore.mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val highRefreshRevision = DisplayPrefs.highRefreshRevision
            val forceHighRefresh = remember(highRefreshRevision) {
                DisplayPrefs.forceHighRefreshRate(this@MainActivity)
            }
            val view = LocalView.current
            SideEffect {
                val activity = view.context.findActivity()
                activity?.window?.let { window ->
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                DisplayRefreshController.apply(activity, forceHighRefresh)
            }
            Cloud123Theme(darkTheme = dark) {
                AppRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DisplayRefreshController.apply(this, DisplayPrefs.forceHighRefreshRate(this))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            DisplayRefreshController.apply(this, DisplayPrefs.forceHighRefreshRate(this))
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedUpload(intent)
    }

    /** 收集分享上传、123 分享链接与浏览器跳转的 magnet 磁力链接。 */
    private fun handleSharedUpload(intent: Intent?) {
        if (intent == null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (intent.action == Intent.ACTION_VIEW &&
            intent.data?.scheme.equals("magnet", ignoreCase = true)
        ) {
            val raw = intent.dataString ?: intent.data?.toString().orEmpty()
            if (!OfflineLinkInbox.offer(raw)) {
                android.widget.Toast.makeText(
                    this,
                    "磁力链接无效或缺少参数",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
            return
        }
        if (intent.action == Intent.ACTION_SEND &&
            intent.type?.substringBefore(';')?.equals("text/plain", ignoreCase = true) == true
        ) {
            val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            if (parseSharedLink(sharedText) != null) {
                SharedLinkInbox.offer(sharedText)
                return
            }
            if (OfflineLinkInbox.offerFromText(sharedText)) {
                return
            }
        }
        val candidates = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.streamExtra()) + intent.clipDataUris()
            Intent.ACTION_SEND_MULTIPLE -> intent.streamListExtra() + intent.clipDataUris()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }.distinct()
        // A file:// Uri is not an authorization to read another app's private paths.
        // Accept provider Uris only; ACTION_VIEW's manifest filter is content-only as well.
        val uris = candidates.filter { it.scheme.equals("content", ignoreCase = true) }
        if (uris.isNotEmpty()) SharedUploadInbox.offer(uris)
        if (uris.size < candidates.size) {
            android.widget.Toast.makeText(
                this,
                "已忽略不安全的本地路径；请通过文件管理器分享 content URI。",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun Intent.streamExtra(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) {
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun Intent.streamListExtra(): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION") getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }

    private fun Intent.clipDataUris(): List<Uri> = buildList {
        val clip = clipData ?: return@buildList
        repeat(clip.itemCount) { index -> clip.getItemAt(index).uri?.let(::add) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
