package com.vivitv.app.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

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
    val eofReached: Boolean = false
)

/**
 * Wraps libmpv (via dev.jdtech.mpv:libmpv) with:
 * - Hardware decoding via Android MediaCodec with automatic software fallback
 * - Android TV MediaSession (HDMI-CEC remotes & Google Assistant) + AudioFocus
 * - Persistent language & subtitle size preferences
 */
class MpvPlayerController(
    private val context: Context,
    private val onSkipNext: () -> Unit = {},
    private val onSkipPrev: () -> Unit = {}
) : MPVLib.EventObserver {

    private val prefs = PlayerPrefs(context)
    private val _state = MutableStateFlow(PlayerUiState(subtitleSize = prefs.subtitleSize))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var initialized = false
    private var openPfd: ParcelFileDescriptor? = null
    private val mpvExecutor = Executors.newSingleThreadExecutor()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSession? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (initialized) MPVLib.setPropertyBoolean("pause", true)
            }
        }
    }

    fun initialize() {
        if (initialized) return
        MPVLib.create(context.applicationContext)
        MPVLib.setOptionString("profile", "fast")
        MPVLib.setOptionString("vo", "gpu")
        MPVLib.setOptionString("gpu-context", "android")
        MPVLib.setOptionString("opengl-es", "yes")
        MPVLib.setOptionString("hwdec", "mediacodec,mediacodec-copy")
        MPVLib.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        MPVLib.setOptionString("ao", "audiotrack,opensles")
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
        MPVLib.setOptionString("force-window", "yes")
        MPVLib.init()

        MPVLib.addObserver(this)
        MPVLib.observeProperty("time-pos", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration", MPVLib.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("eof-reached", MPVLib.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("video-codec", MPVLib.MPV_FORMAT_STRING)
        MPVLib.observeProperty("audio-codec-name", MPVLib.MPV_FORMAT_STRING)

        setupMediaSession()
        requestAudioFocus()
        initialized = true
    }

    private fun setupMediaSession() {
        mediaSession = MediaSession(context.applicationContext, "ViviTV").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (initialized) {
                        requestAudioFocus()
                        MPVLib.setPropertyBoolean("pause", false)
                    }
                }
                override fun onPause() {
                    if (initialized) MPVLib.setPropertyBoolean("pause", true)
                }
                override fun onFastForward() = seekRelative(10)
                override fun onRewind() = seekRelative(-10)
                override fun onSeekTo(pos: Long) = seekAbsolute(pos / 1000.0)
                override fun onSkipToNext() = onSkipNext()
                override fun onSkipToPrevious() = onSkipPrev()
            })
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
        if (!initialized) initialize()
        MPVLib.attachSurface(surface)
        MPVLib.setOptionString("force-window", "yes")
        MPVLib.setPropertyString("vo", "gpu")
    }

    fun setSurfaceSize(width: Int, height: Int) {
        if (!initialized) return
        MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
    }

    fun detachSurface() {
        if (!initialized) return
        MPVLib.setPropertyString("vo", "null")
        MPVLib.detachSurface()
    }

    fun loadUri(uriString: String, startPositionMs: Long = 0L) {
        if (!initialized) initialize()
        closeCurrentFd()
        requestAudioFocus()

        val uri = Uri.parse(uriString)
        val mpvTarget = if (uri.scheme == "content") {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                openPfd = pfd
                "fd://${pfd.fd}"
            } else {
                Log.e("MpvPlayerController", "Could not open file descriptor for $uriString")
                return
            }
        } else {
            uriString
        }

        if (startPositionMs > 5_000L) {
            MPVLib.setOptionString("start", "+${startPositionMs / 1000.0}")
        } else {
            MPVLib.setOptionString("start", "0")
        }

        MPVLib.command(arrayOf("loadfile", mpvTarget, "replace"))
        MPVLib.setPropertyBoolean("pause", false)
    }

    fun togglePlayPause() {
        if (!initialized) return
        val paused = MPVLib.getPropertyBoolean("pause") ?: false
        if (paused) requestAudioFocus()
        MPVLib.setPropertyBoolean("pause", !paused)
    }

    fun seekRelative(seconds: Int) {
        if (!initialized) return
        mpvExecutor.execute {
            if (initialized) {
                MPVLib.command(arrayOf("seek", seconds.toString(), "relative+keyframes"))
            }
        }
    }

    fun seekAbsolute(seconds: Double) {
        if (!initialized) return
        val clamped = seconds.coerceAtLeast(0.0)
        mpvExecutor.execute {
            if (initialized) {
                MPVLib.command(arrayOf("seek", clamped.toString(), "absolute+keyframes"))
            }
        }
    }

    fun setPlaybackSpeed(speed: Double) {
        if (!initialized) return
        MPVLib.setPropertyDouble("speed", speed)
        _state.value = _state.value.copy(playbackSpeed = speed)
        updateMediaSessionState(_state.value.isPlaying, _state.value.positionSec)
    }

    fun setSubtitleSize(size: Int) {
        prefs.subtitleSize = size
        _state.value = _state.value.copy(subtitleSize = size)
        if (initialized) {
            MPVLib.setPropertyString("sub-font-size", size.toString())
        }
    }

    fun setPreferredAudioLang(lang: String) {
        prefs.preferredAudioLang = lang
        if (initialized) {
            MPVLib.setOptionString("alang", lang)
        }
    }

    fun setPreferredSubLang(lang: String) {
        prefs.preferredSubLang = lang
        if (initialized) {
            MPVLib.setOptionString("slang", lang)
        }
    }

    fun getPreferredAudioLang(): String = prefs.preferredAudioLang
    fun getPreferredSubLang(): String = prefs.preferredSubLang

    fun getVideoStreamInfo(): VideoStreamInfo {
        if (!initialized) return VideoStreamInfo()
        val w = MPVLib.getPropertyInt("video-params/w") ?: 0
        val h = MPVLib.getPropertyInt("video-params/h") ?: 0
        val fps = MPVLib.getPropertyDouble("container-fps") ?: 0.0
        val vCodec = MPVLib.getPropertyString("video-codec") ?: "Unknown"
        val hw = MPVLib.getPropertyString("hwdec-current")?.takeIf { it.isNotBlank() && it != "no" } ?: "Software"
        val aCodec = MPVLib.getPropertyString("audio-codec-name") ?: "Unknown"
        val ch = MPVLib.getPropertyString("audio-params/channels") ?: ""
        return VideoStreamInfo(w, h, fps, vCodec, hw, aCodec, ch)
    }

    fun selectAudioTrack(trackId: Int) {
        if (!initialized) return
        MPVLib.setPropertyInt("aid", trackId)
        refreshTracks()
    }

    fun selectSubtitleTrack(trackId: Int?) {
        if (!initialized) return
        if (trackId == null) {
            MPVLib.setPropertyString("sid", "no")
        } else {
            MPVLib.setPropertyInt("sid", trackId)
        }
        refreshTracks()
    }

    fun refreshTracks() {
        if (!initialized) return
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

    fun release() {
        if (!initialized) return
        initialized = false
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        abandonAudioFocus()
        mpvExecutor.shutdownNow()
        MPVLib.removeObserver(this)
        MPVLib.destroy()
        closeCurrentFd()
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
            "time-pos" -> _state.value = _state.value.copy(positionSec = value)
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
        if (eventId == MPVLib.MPV_EVENT_FILE_LOADED) {
            refreshTracks()
            updateMediaSessionState(_state.value.isPlaying, _state.value.positionSec)
        }
    }
}
