package com.vivitv.app.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class MpvTrack(
    val id: Int,
    val title: String,
    val lang: String?,
    val codec: String?,
    val selected: Boolean
)

data class VideoStreamInfo(
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val videoCodec: String = "Unknown",
    val hwdec: String = "Software",
    val audioCodec: String = "Unknown",
    val audioChannels: String = ""
)

data class PlayerUiState(
    val isPlaying: Boolean = true,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val playbackSpeed: Double = 1.0,
    val subtitleSize: Int = 44,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioTracks: List<MpvTrack> = emptyList(),
    val subtitleTracks: List<MpvTrack> = emptyList(),
    val streamInfo: VideoStreamInfo = VideoStreamInfo(),
    val eofReached: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Thread-safe, ANR-proof wrapper around libmpv (dev.jdtech.mpv:libmpv).
 *
 * Key guarantees:
 * - ALL blocking MPVLib JNI calls run on a dedicated single-threaded executor (never on the UI thread).
 * - Rapid seeks are coalesced so scrubbing never queues a backlog or triggers Android ANRs.
 * - loadUri waits until the SurfaceView is attached (eliminating double-loadfile freezes on resume).
 * - Uses fast keyframe seeking (`hr-seek=no`, `relative+keyframes`, `absolute+keyframes`) for instant USB seeking.
 */
class MpvPlayerController(
    private val context: Context,
    private val onSkipNext: () -> Unit = {},
    private val onSkipPrev: () -> Unit = {}
) : MPVLib.EventObserver, MPVLib.LogObserver {

    companion object {
        // MPVLib holds a single process-wide native mpv_handle.
        // Serializing ALL create/command/destroy calls on one shared single-threaded executor
        // guarantees the previous video's MPVLib.destroy() always finishes before the next
        // video calls MPVLib.create(), eliminating EXIT_SELF status=1 crashes.
        private val sharedMpvExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ViviMpvThread").apply { isDaemon = true }
        }
        private var globalMpvAlive = false
    }

    private val prefs = PlayerPrefs(context)
    private val _state = MutableStateFlow(PlayerUiState(subtitleSize = prefs.subtitleSize))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val released = AtomicBoolean(false)

    // Only accessed on mpvExecutor
    private var initialized = false
    private var surfaceAttached = false
    private var pendingLoad: Pair<String, Long>? = null
    private var pendingResumeSec: Double? = null
    private var currentLoadedUri: String? = null
    private var currentStartMs: Long = 0L
    private var fileLoadedSuccessfully = false
    private var triedFallback = false
    private var openPfd: ParcelFileDescriptor? = null
    private var lastTimePosUpdateMs: Long = 0L

    // Coalesced pending seek so rapid scrub presses only execute the latest seek
    private sealed class PendingSeek {
        data class Relative(val deltaSec: Int) : PendingSeek()
        data class Absolute(val posSec: Double) : PendingSeek()
    }
    private val latestSeek = AtomicReference<PendingSeek?>(null)
    private val seekScheduled = AtomicBoolean(false)

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSession? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> setPaused(true)
        }
    }

    private fun runOnMpv(block: () -> Unit) {
        if (released.get()) return
        runCatching {
            sharedMpvExecutor.execute {
                if (!released.get()) {
                    try {
                        block()
                    } catch (e: Exception) {
                        Log.e("MpvPlayerController", "mpv command error", e)
                    }
                }
            }
        }
    }

    private fun ensureInitializedLocked() {
        if (initialized) return
        if (globalMpvAlive) {
            runCatching { MPVLib.destroy() }
            globalMpvAlive = false
        }
        MPVLib.create(context.applicationContext)
        globalMpvAlive = true
        MPVLib.setOptionString("profile", "fast")
        // Do NOT set vo=gpu before Surface is attached (prevents EGL_BAD_NATIVE_WINDOW)
        MPVLib.setOptionString("vo", "null")
        MPVLib.setOptionString("gpu-context", "android")
        MPVLib.setOptionString("opengl-es", "yes")
        // auto-safe tries MediaCodec hardware decoding and cleanly falls back to FFmpeg software decoding
        MPVLib.setOptionString("hwdec", "auto-safe")
        MPVLib.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        MPVLib.setOptionString("ao", "audiotrack,opensles")
        // Fast USB keyframe seeking & modest cache to prevent resume/scrub freezes
        MPVLib.setOptionString("hr-seek", "no")
        MPVLib.setOptionString("demuxer-max-bytes", "32MiB")
        MPVLib.setOptionString("demuxer-readahead-secs", "5")
        MPVLib.setOptionString("sub-auto", "fuzzy")
        MPVLib.setOptionString("sub-ass", "yes")
        MPVLib.setOptionString("sub-font-size", prefs.subtitleSize.toString())
        if (prefs.preferredAudioLang.isNotBlank()) {
            MPVLib.setOptionString("alang", prefs.preferredAudioLang)
        }
        if (prefs.preferredSubLang.isNotBlank()) {
            MPVLib.setOptionString("slang", prefs.preferredSubLang)
        }
        MPVLib.setOptionString("keep-open", "yes")
        MPVLib.init()
        initialized = true

        MPVLib.addObserver(this)
        MPVLib.addLogObserver(this)
        MPVLib.observeProperty("time-pos", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("eof-reached", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("video-codec", MPVLib.MPV_FORMAT_STRING)
        MPVLib.observeProperty("audio-codec-name", MPVLib.MPV_FORMAT_STRING)

        runCatching { setupMediaSession() }
        runCatching { requestAudioFocus() }
    }

    private fun setupMediaSession() {
        val mainHandler = Handler(Looper.getMainLooper())
        mediaSession = MediaSession(context.applicationContext, "ViviTV").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = setPaused(false)
                override fun onPause() = setPaused(true)
                override fun onFastForward() = seekRelative(10)
                override fun onRewind() = seekRelative(-10)
                override fun onSeekTo(pos: Long) = seekAbsolute(pos / 1000.0)
                override fun onSkipToNext() = onSkipNext()
                override fun onSkipToPrevious() = onSkipPrev()
            }, mainHandler)
            isActive = true
        }
    }

    private fun updateMediaSessionState(playing: Boolean, positionSec: Double) {
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val pbState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                (positionSec * 1000).toLong(),
                _state.value.playbackSpeed.toFloat()
            )
            .build()
        mediaSession?.setPlaybackState(pbState)
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            audioFocusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    fun attachSurface(surface: Surface) {
        runOnMpv {
            ensureInitializedLocked()
            MPVLib.attachSurface(surface)
            MPVLib.setOptionString("force-window", "yes")
            MPVLib.setPropertyString("vo", "gpu")
            surfaceAttached = true
            pendingLoad?.let { (uri, startMs) ->
                pendingLoad = null
                loadUriLocked(uri, startMs)
            }
        }
    }

    fun setSurfaceSize(width: Int, height: Int) {
        runOnMpv {
            if (!initialized) return@runOnMpv
            MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
        }
    }

    fun detachSurface() {
        runOnMpv {
            if (!initialized) return@runOnMpv
            surfaceAttached = false
            MPVLib.setPropertyString("vo", "null")
            MPVLib.detachSurface()
        }
    }

    fun loadUri(uriString: String, startPositionMs: Long = 0L) {
        runOnMpv {
            ensureInitializedLocked()
            if (!surfaceAttached) {
                pendingLoad = uriString to startPositionMs
                return@runOnMpv
            }
            if (currentLoadedUri == uriString) return@runOnMpv
            loadUriLocked(uriString, startPositionMs)
        }
    }

    private fun loadUriLocked(uriString: String, startPositionMs: Long, forceFdAndSoftware: Boolean = false) {
        closeCurrentFd()
        requestAudioFocus()
        currentLoadedUri = uriString
        currentStartMs = startPositionMs
        fileLoadedSuccessfully = false
        if (!forceFdAndSoftware) {
            triedFallback = false
        }
        _state.value = _state.value.copy(
            eofReached = false,
            errorMessage = null,
            positionSec = (startPositionMs / 1000.0).coerceAtLeast(0.0)
        )

        val uri = Uri.parse(uriString)
        val needsFd = forceFdAndSoftware ||
            uri.scheme == "content" ||
            uriString.contains(":") ||
            uriString.contains("#") ||
            uriString.contains("?") ||
            uriString.contains("%")

        val mpvTarget = when {
            uri.scheme == "content" -> {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    openPfd = pfd
                    "fd://${pfd.fd}"
                } else {
                    _state.value = _state.value.copy(errorMessage = "Could not open file descriptor")
                    return
                }
            }
            needsFd -> {
                val file = java.io.File(uriString)
                if (!file.exists()) {
                    _state.value = _state.value.copy(errorMessage = "File not found: ${file.name}")
                    return
                }
                val pfd = runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
                if (pfd != null) {
                    openPfd = pfd
                    "fd://${pfd.fd}"
                } else {
                    uriString
                }
            }
            else -> uriString
        }

        if (forceFdAndSoftware) {
            Log.w("MpvPlayerController", "Retrying $uriString with hwdec=no and fd:// fallback")
            MPVLib.setPropertyString("hwdec", "no")
        } else {
            MPVLib.setPropertyString("hwdec", "auto-safe")
        }

        // Never use startup option "start=+..." (can wedge MediaCodec on mid-stream resume).
        // Always load cleanly from 0, then seek cleanly once MPV_EVENT_FILE_LOADED fires.
        MPVLib.setOptionString("start", "0")
        pendingResumeSec = if (startPositionMs > 5_000L) startPositionMs / 1000.0 else null

        MPVLib.command(arrayOf("loadfile", mpvTarget, "replace"))
        MPVLib.setPropertyBoolean("pause", false)
    }

    fun setPaused(paused: Boolean) {
        _state.value = _state.value.copy(isPlaying = !paused)
        runOnMpv {
            if (!initialized) return@runOnMpv
            if (!paused) requestAudioFocus()
            MPVLib.setPropertyBoolean("pause", paused)
        }
    }

    fun togglePlayPause() {
        setPaused(_state.value.isPlaying)
    }

    fun seekRelative(seconds: Int) {
        // Coalesce consecutive relative skips into one clean seek
        latestSeek.getAndUpdate { prev ->
            when (prev) {
                is PendingSeek.Relative -> PendingSeek.Relative(prev.deltaSec + seconds)
                else -> PendingSeek.Relative(seconds)
            }
        }
        scheduleSeekDrain()
    }

    fun seekAbsolute(seconds: Double) {
        latestSeek.set(PendingSeek.Absolute(seconds.coerceAtLeast(0.0)))
        scheduleSeekDrain()
    }

    private fun scheduleSeekDrain() {
        if (!seekScheduled.compareAndSet(false, true)) return
        runOnMpv {
            try {
                while (true) {
                    val req = latestSeek.getAndSet(null) ?: break
                    if (!initialized) break
                    when (req) {
                        is PendingSeek.Relative -> {
                            MPVLib.command(arrayOf("seek", req.deltaSec.toString(), "relative+keyframes"))
                        }
                        is PendingSeek.Absolute -> {
                            MPVLib.command(arrayOf("seek", req.posSec.toString(), "absolute+keyframes"))
                        }
                    }
                }
            } finally {
                seekScheduled.set(false)
                if (latestSeek.get() != null) scheduleSeekDrain()
            }
        }
    }

    fun setPlaybackSpeed(speed: Double) {
        _state.value = _state.value.copy(playbackSpeed = speed)
        runOnMpv {
            if (!initialized) return@runOnMpv
            MPVLib.setPropertyDouble("speed", speed)
            updateMediaSessionState(_state.value.isPlaying, _state.value.positionSec)
        }
    }

    fun setSubtitleSize(size: Int) {
        prefs.subtitleSize = size
        _state.value = _state.value.copy(subtitleSize = size)
        runOnMpv {
            if (initialized) {
                MPVLib.setPropertyString("sub-font-size", size.toString())
            }
        }
    }

    fun selectAudioTrack(trackId: Int) {
        runOnMpv {
            if (!initialized) return@runOnMpv
            MPVLib.setPropertyInt("aid", trackId)
            refreshTracksLocked()
        }
    }

    fun selectSubtitleTrack(trackId: Int?) {
        runOnMpv {
            if (!initialized) return@runOnMpv
            if (trackId == null) {
                MPVLib.setPropertyString("sid", "no")
            } else {
                MPVLib.setPropertyInt("sid", trackId)
            }
            refreshTracksLocked()
        }
    }

    fun refreshTracksAndInfo() {
        runOnMpv {
            if (!initialized) return@runOnMpv
            refreshTracksLocked()
            refreshStreamInfoLocked()
        }
    }

    private fun refreshTracksLocked() {
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        val audio = mutableListOf<MpvTrack>()
        val subs = mutableListOf<MpvTrack>()

        for (i in 0 until count) {
            val type = MPVLib.getPropertyString("track-list/$i/type") ?: continue
            val id = MPVLib.getPropertyInt("track-list/$i/id") ?: continue
            val title = MPVLib.getPropertyString("track-list/$i/title")
            val lang = MPVLib.getPropertyString("track-list/$i/lang")
            val codec = MPVLib.getPropertyString("track-list/$i/codec")
            val selected = MPVLib.getPropertyBoolean("track-list/$i/selected") ?: false

            val displayTitle = buildString {
                if (!title.isNullOrBlank()) append(title)
                else if (!lang.isNullOrBlank()) append(lang.uppercase())
                else append("Track $id")
                if (!codec.isNullOrBlank()) append(" (${codec.uppercase()})")
            }

            val track = MpvTrack(id, displayTitle, lang, codec, selected)
            when (type) {
                "audio" -> audio += track
                "sub" -> subs += track
            }
        }
        _state.value = _state.value.copy(audioTracks = audio, subtitleTracks = subs)
    }

    private fun refreshStreamInfoLocked() {
        val w = MPVLib.getPropertyInt("video-params/w") ?: 0
        val h = MPVLib.getPropertyInt("video-params/h") ?: 0
        val fps = MPVLib.getPropertyDouble("container-fps") ?: 0.0
        val vCodec = MPVLib.getPropertyString("video-codec") ?: "Unknown"
        val hw = MPVLib.getPropertyString("hwdec-current")?.takeIf { it.isNotBlank() && it != "no" } ?: "Software"
        val aCodec = MPVLib.getPropertyString("audio-codec-name") ?: "Unknown"
        val ch = MPVLib.getPropertyString("audio-params/channels") ?: ""
        _state.value = _state.value.copy(
            streamInfo = VideoStreamInfo(w, h, fps, vCodec, hw, aCodec, ch)
        )
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        latestSeek.set(null)
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        abandonAudioFocus()

        // Destroy mpv on the shared single thread so Main UI thread never blocks AND
        // the next video's MPVLib.create() is strictly queued after this destroy() completes.
        runCatching {
            sharedMpvExecutor.execute {
                if (initialized) {
                    initialized = false
                    surfaceAttached = false
                    runCatching { MPVLib.removeObserver(this) }
                    runCatching { MPVLib.removeLogObserver(this) }
                    if (globalMpvAlive) {
                        runCatching { MPVLib.destroy() }
                        globalMpvAlive = false
                    }
                    closeCurrentFd()
                }
            }
        }
    }

    private fun closeCurrentFd() {
        try {
            openPfd?.close()
        } catch (_: Exception) {
        }
        openPfd = null
    }

    override fun eventProperty(property: String) {}
    override fun eventProperty(property: String, value: Long) {}

    override fun eventProperty(property: String, value: Double) {
        when (property) {
            "time-pos" -> {
                val now = System.currentTimeMillis()
                if (now - lastTimePosUpdateMs >= 250L) {
                    lastTimePosUpdateMs = now
                    _state.value = _state.value.copy(positionSec = value)
                }
            }
            "duration" -> _state.value = _state.value.copy(durationSec = value)
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "pause" -> {
                val playing = !value
                _state.value = _state.value.copy(isPlaying = playing)
                updateMediaSessionState(playing, _state.value.positionSec)
            }
            "eof-reached" -> _state.value = _state.value.copy(eofReached = value)
        }
    }

    override fun eventProperty(property: String, value: String) {
        when (property) {
            "video-codec" -> _state.value = _state.value.copy(videoCodec = value)
            "audio-codec-name" -> _state.value = _state.value.copy(audioCodec = value)
        }
    }

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MPV_EVENT_FILE_LOADED -> {
                runOnMpv {
                    fileLoadedSuccessfully = true
                    val resumeSec = pendingResumeSec
                    if (resumeSec != null && initialized) {
                        pendingResumeSec = null
                        MPVLib.command(arrayOf("seek", resumeSec.toString(), "absolute+keyframes"))
                    }
                    if (initialized) {
                        refreshTracksLocked()
                        refreshStreamInfoLocked()
                    }
                }
                updateMediaSessionState(_state.value.isPlaying, _state.value.positionSec)
            }
            MPVLib.MPV_EVENT_END_FILE -> {
                runOnMpv {
                    val uri = currentLoadedUri
                    if (!fileLoadedSuccessfully && !triedFallback && uri != null && initialized) {
                        triedFallback = true
                        loadUriLocked(uri, currentStartMs, forceFdAndSoftware = true)
                    } else if (!fileLoadedSuccessfully && triedFallback) {
                        _state.value = _state.value.copy(errorMessage = "Unable to decode this video file")
                    }
                }
            }
        }
    }

    override fun logMessage(prefix: String, level: Int, text: String) {
        if (level <= MPVLib.MPV_LOG_LEVEL_WARN) {
            Log.w("ViviMpv", "[$prefix] $text")
        }
    }
}
