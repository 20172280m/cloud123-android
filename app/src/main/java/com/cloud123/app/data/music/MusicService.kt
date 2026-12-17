package com.cloud123.app.data.music

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.MainActivity
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.data.AudioTagRepository
import com.cloud123.app.data.MediaSourceRepository
import com.cloud123.app.ui.preview.decodeText
import com.cloud123.app.ui.preview.downloadUrlBytes
import kotlinx.coroutines.*
import com.cloud123.app.data.music.MusicDeck as Deck

/** 一个前台服务拥有唯一的播放器。曲目切换时取消上一首的地址解析、封面和歌词请求。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MusicService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var trackJob: Job? = null
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private var active: Song? = null
    private var requested = true
    private var candidates: List<String> = emptyList()
    private var candidateIndex = 0
    private var metadataRefreshAttempted = false
    private var candidateRefreshJob: Job? = null
    private var playbackGeneration = 0L
    private var readySignal: CompletableDeferred<Unit>? = null
    private val channel = "cloud123_music_playback"
    private val notificationId = 12304
    private val sessionActions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or
        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "音乐播放", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "cloud123_music").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = Deck.resume()
                override fun onPause() = Deck.pause()
                override fun onSkipToNext() = Deck.skip(1)
                override fun onSkipToPrevious() = Deck.skip(-1)
                override fun onStop() = Deck.close()
                override fun onSeekTo(pos: Long) = Deck.seek(pos)
            })
            isActive = true
        }
        ServiceCompat.startForeground(
            this,
            notificationId,
            notification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        // 播放专用客户端：接口的 20 秒读超时对慢速 CDN 流太短，拉长并禁止 gzip 改写流。
        val playbackHttp = AppGraph.http.newBuilder()
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
        val http = OkHttpDataSource.Factory(playbackHttp).setDefaultRequestProperties(
            DeviceIdentity.headers() + mapOf(
                "Referer" to "https://www.123pan.com/", "Accept" to "*/*",
                "Accept-Encoding" to "identity"))
        player = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (active == null) return
                    when (playbackState) {
                        Player.STATE_ENDED -> Deck.skip(1, automatic = true)
                        Player.STATE_BUFFERING -> Deck.loading = true
                        Player.STATE_READY -> {
                            Deck.loading = false
                            readySignal?.complete(Unit)
                            publish()
                        }
                    }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (active == null) return
                    Deck.playing = isPlaying
                    publish()
                }
                override fun onPlayerError(error: PlaybackException) {
                    val song = active ?: return
                    if (error.errorCode in 2000..2999) {
                        if (candidateIndex + 1 < candidates.size) {
                            candidateIndex++
                            startPlayback(song, candidates[candidateIndex])
                        } else {
                            refreshPlaybackCandidates(song, playbackGeneration)
                        }
                    } else {
                        fail("播放失败，检查网络或音频格式后重试（${error.errorCodeName}）")
                    }
                }
            })
        }
        Deck.service = this
        scope.launch {
            while (isActive) {
                delay(350)
                if (active != null) {
                    Deck.position = player.currentPosition.coerceAtLeast(0L)
                    Deck.duration = player.duration.coerceAtLeast(0L)
                    Deck.tick()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val song = Deck.current
        if (song == null) finishPlayback()
        else when (intent?.action) {
            "prev" -> Deck.skip(-1)
            "next" -> Deck.skip(1)
            "play" -> Deck.toggle()
            "close" -> Deck.close()
            else -> if (active != song) load(song)
        }
        return START_NOT_STICKY
    }

    internal fun load(song: Song) {
        playbackGeneration++
        candidateRefreshJob?.cancel()
        candidateRefreshJob = null
        metadataRefreshAttempted = false
        candidates = emptyList()
        candidateIndex = 0
        readySignal = CompletableDeferred()
        trackJob?.cancel()
        active = null
        player.stop()
        player.clearMediaItems()
        active = song
        requested = true
        Deck.playing = false
        Deck.loading = true
        Deck.readingLyrics = true
        publish()
        trackJob = scope.launch {
            try {
                val token = AppGraph.auth.requireToken()
                candidates = MediaSourceRepository.playbackUrls(song.file)
                ensureActive()
                AppGraph.auth.ensureCurrent(token)
                val url = candidates.first()
                startPlayback(song, url)
                val tagsJob = async {
                    // 等播放器先拿到流再读标签，避免和播放抢同一签名直链的连接。
                    withTimeoutOrNull(8_000) { readySignal?.await() }
                    AudioTagRepository.read(song.file, url).also { Deck.tags = it; publish() }
                }
                Deck.lyrics = try {
                    val sidecar = song.lrc?.let { lyric ->
                        withContext(Dispatchers.IO) {
                            val lyricUrl = MediaSourceRepository.freshDownloadUrl(lyric)
                            val data = downloadUrlBytes(lyricUrl, 512L * 1024)
                            val text = decodeText(data).let { if ('\uFFFD' in it) String(data, charset("GB18030")) else it }
                            MusicLibrary.lyrics(text)
                        }
                    }.orEmpty()
                    // 无同名 .lrc 或读取失败时，用音频内嵌歌词。
                    sidecar.ifEmpty { MusicLibrary.lyrics(tagsJob.await().lyrics) }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    runCatching { MusicLibrary.lyrics(tagsJob.await().lyrics) }.getOrDefault(emptyList())
                }
                Deck.readingLyrics = false
            } catch (e: CancellationException) { throw e } catch (_: Exception) { fail("无法读取音频，请稍后重试") }
        }
    }

    private fun refreshPlaybackCandidates(song: Song, generation: Long) {
        if (candidateRefreshJob?.isActive == true) return
        if (metadataRefreshAttempted) {
            fail("播放失败，检查网络或音频格式后重试")
            return
        }
        metadataRefreshAttempted = true
        candidateRefreshJob?.cancel()
        candidateRefreshJob = scope.launch {
            try {
                // Preserve the 1.1.30 recovery path: after cached/direct and dispatch URLs fail,
                // force a fresh info lookup so an expired cached URL cannot hide a new direct URL.
                val refreshed = MediaSourceRepository.playbackUrls(song.file, forceRefresh = true)
                if (generation != playbackGeneration || active != song) return@launch
                val freshUrls = MediaSourceRepository.newPlaybackCandidates(candidates, refreshed)
                if (freshUrls.isEmpty()) {
                    fail("播放失败，检查网络或音频格式后重试")
                } else {
                    candidateIndex = candidates.size
                    candidates = candidates + freshUrls
                    startPlayback(song, candidates[candidateIndex])
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (generation == playbackGeneration && active == song) {
                    fail("播放失败，检查网络或音频格式后重试")
                }
            }
        }
    }

    private fun startPlayback(song: Song, url: String) {
        Deck.loading = true
        Deck.error = ""
        player.stop()
        player.clearMediaItems()
        // Signed CDN URLs need not end in .flac. Use the actual filename, not the URL suffix.
        player.setMediaItem(MediaItem.Builder().setUri(url)
            .setMimeType(MusicFormats.playbackMimeType(song.file.name)).build())
        player.prepare()
        player.playWhenReady = requested
    }

    private fun fail(message: String) {
        Deck.loading = false
        Deck.readingLyrics = false
        Deck.playing = false
        Deck.error = message
        publish()
    }

    internal fun pauseTrack() { requested = false; player.pause(); publish() }
    internal fun resumeTrack() {
        requested = true
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }
    internal fun seekTrack(ms: Long) { player.seekTo(ms); publish() }
    internal fun finishPlayback() {
        playbackGeneration++
        candidateRefreshJob?.cancel()
        candidateRefreshJob = null
        active = null
        if (Deck.service === this) Deck.service = null
        scope.cancel()
        player.stop()
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publish() {
        val song = active ?: return
        val state = when {
            Deck.error.isNotBlank() -> PlaybackState.STATE_ERROR
            Deck.loading -> PlaybackState.STATE_BUFFERING
            player.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, Deck.tags.title.ifBlank { song.title })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, Deck.tags.artist.ifBlank { song.artist })
            .putString(MediaMetadata.METADATA_KEY_ALBUM, Deck.tags.album.ifBlank { song.album })
            .putLong(MediaMetadata.METADATA_KEY_DURATION, player.duration.coerceAtLeast(0L)).build())
        session.setPlaybackState(PlaybackState.Builder().setActions(sessionActions)
            .setState(state, player.currentPosition, if (player.isPlaying) 1f else 0f).build())
        getSystemService(NotificationManager::class.java).notify(notificationId, notification())
    }

    private fun notification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun button(requestCode: Int, action: String, title: String, icon: Int): Notification.Action {
            val intent = PendingIntent.getService(this, requestCode, Intent(this, MusicService::class.java).setAction(action), flags)
            return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), title, intent).build()
        }
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return Notification.Builder(this, channel)
            .setSmallIcon(com.cloud123.app.R.drawable.ic_stat_123)
            .setContentTitle(Deck.tags.title.ifBlank { Deck.current?.title ?: "音乐库" })
            .setContentText(Deck.error.ifBlank { Deck.tags.artist.ifBlank { Deck.current?.artist.orEmpty() } })
            .setContentIntent(PendingIntent.getActivity(this, notificationId, open, flags))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(button(1, "prev", "上一首", android.R.drawable.ic_media_previous))
            .addAction(if (Deck.playing) button(2, "play", "暂停", android.R.drawable.ic_media_pause)
                else button(2, "play", "继续", android.R.drawable.ic_media_play))
            .addAction(button(3, "next", "下一首", android.R.drawable.ic_media_next))
            .addAction(button(4, "close", "关闭", android.R.drawable.ic_menu_close_clear_cancel))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        active = null
        scope.cancel()
        if (Deck.service === this) { Deck.service = null; Deck.close() }
        player.release()
        session.release()
        super.onDestroy()
    }
}
