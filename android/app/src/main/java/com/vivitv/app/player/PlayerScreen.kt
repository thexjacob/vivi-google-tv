package com.vivitv.app.player

import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.vivitv.app.PlaybackSession
import com.vivitv.app.ui.DotsVerticalIcon
import com.vivitv.app.ui.NextTrackVectorIcon
import com.vivitv.app.ui.PrevTrackVectorIcon
import com.vivitv.app.ui.formatSize
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.app.ui.theme.ViviFocusBorder
import com.vivitv.core.PlaylistSummary
import com.vivitv.core.VideoBookmark
import kotlinx.coroutines.delay

private enum class SideMenuPage {
    ROOT,
    AUDIO,
    SUBTITLES,
    SPEED,
    BOOKMARKS,
    PLAYLIST,
    INFO,
    QUEUE
}

@Composable
fun PlayerScreen(
    session: PlaybackSession,
    playlists: List<PlaylistSummary>,
    bookmarks: List<VideoBookmark>,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onAddCurrentToPlaylist: (playlistId: String, mediaId: String) -> Unit,
    onAddBookmark: (mediaId: String, positionMs: Long, label: String) -> Unit,
    onDeleteBookmark: (mediaId: String, bookmarkId: String) -> Unit,
    onSaveProgress: (mediaId: String, positionMs: Long, durationMs: Long, videoCodec: String?, audioCodec: String?) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val currentItem = session.currentItem ?: return
    val controller = remember { MpvPlayerController(context, onSkipNext = onNext, onSkipPrev = onPrev) }
    val playerState by controller.state.collectAsState()

    var osdVisible by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf<SideMenuPage?>(null) }
    var hudText by remember { mutableStateOf("") }
    var hudVisible by remember { mutableStateOf(false) }
    var hudTick by remember { mutableIntStateOf(0) }
    var osdInteractionTick by remember { mutableIntStateOf(0) }
    var scrubPreviewSec by remember { mutableStateOf<Double?>(null) }

    fun showHud(msg: String) {
        hudText = msg
        hudVisible = true
        hudTick++
    }

    val playerRootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }

    // Keep TV screen awake during playback
    DisposableEffect(Unit) {
        val window = (context as? ComponentActivity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            val st = controller.state.value
            onSaveProgress(
                currentItem.id,
                (st.positionSec * 1000).toLong(),
                (st.durationSec * 1000).toLong(),
                st.videoCodec,
                st.audioCodec
            )
            controller.release()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(currentItem.id, session.startFromBeginning) {
        val startMs = if (session.startFromBeginning) 0L else currentItem.positionMs
        controller.loadUri(currentItem.uri, startMs)
    }

    // Focus routing when OSD or side drawer opens/closes
    LaunchedEffect(osdVisible, menuPage) {
        when {
            menuPage != null -> {
                delay(60)
                runCatching { drawerFocus.requestFocus() }
            }
            osdVisible -> {
                delay(50)
                runCatching { playPauseFocus.requestFocus() }
            }
            else -> {
                runCatching { playerRootFocus.requestFocus() }
            }
        }
    }

    // Auto-hide controls after 20s of inactivity
    LaunchedEffect(osdVisible, menuPage, osdInteractionTick) {
        if (osdVisible && menuPage == null) {
            delay(20_000)
            osdVisible = false
        }
    }

    // Always auto-hide brief HUD badge after 900ms (resets cleanly on every press)
    LaunchedEffect(hudTick) {
        if (hudTick > 0) {
            delay(900)
            hudVisible = false
        }
    }

    // Hide HUD badge immediately if full controls or menu open
    LaunchedEffect(osdVisible, menuPage) {
        if (osdVisible || menuPage != null) {
            hudVisible = false
        }
    }

    // Commit debounced scrub preview if user stops pressing Left/Right
    LaunchedEffect(scrubPreviewSec) {
        val target = scrubPreviewSec ?: return@LaunchedEffect
        delay(380)
        controller.seekAbsolute(target)
        scrubPreviewSec = null
    }

    // Auto-advance playlist on EOF
    LaunchedEffect(playerState.eofReached) {
        if (playerState.eofReached && session.currentIndex < session.queue.lastIndex) {
            onSaveProgress(
                currentItem.id,
                (playerState.durationSec * 1000).toLong(),
                (playerState.durationSec * 1000).toLong(),
                playerState.videoCodec,
                playerState.audioCodec
            )
            onNext()
        }
    }

    fun handleBack(): Boolean {
        val page = menuPage
        return when {
            page != null && page != SideMenuPage.ROOT && page != SideMenuPage.QUEUE -> {
                menuPage = SideMenuPage.ROOT
                true
            }
            page != null -> {
                menuPage = null
                true
            }
            osdVisible -> {
                osdVisible = false
                true
            }
            else -> {
                onClose()
                true
            }
        }
    }

    BackHandler { handleBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerRootFocus)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    if (osdVisible) osdInteractionTick++
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            controller.togglePlayPause()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            controller.seekRelative(10)
                            showHud("+10s")
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            controller.seekRelative(-10)
                            showHud("-10s")
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (!osdVisible && menuPage == null) {
                                controller.seekRelative(-10)
                                showHud("-10s")
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!osdVisible && menuPage == null) {
                                controller.seekRelative(10)
                                showHud("+10s")
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!osdVisible && menuPage == null) {
                                osdVisible = true
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_BACK -> {
                            if (menuPage != null || osdVisible) {
                                handleBack()
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        // Native SurfaceView for libmpv
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            controller.attachSurface(holder.surface)
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            controller.setSurfaceSize(width, height)
                        }
                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            controller.detachSurface()
                        }
                    })
                }
            }
        )

        // Error message overlay if playback failed even after software + fd:// fallback
        playerState.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xDD14161D))
                    .border(1.5.dp, ViviColors.OfflineRed, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Text(err, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Animated Center HUD Badge (+/-10s or Bookmark saved)
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.88f, animationSpec = tween(120)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.92f, animationSpec = tween(160)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC0A0B0E))
                    .border(1.5.dp, ViviColors.Orange, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(hudText, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Animated Top Title Scrim (minimal: title only)
        AnimatedVisibility(
            visible = osdVisible && menuPage == null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { -it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = 36.dp, vertical = 26.dp)
            ) {
                Text(
                    text = currentItem.title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Animated Bottom Controls (matches player.jpg 1:1: inline timestamps + centered transport + far-right 3-dot)
        AnimatedVisibility(
            visible = osdVisible || menuPage != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000))))
                    .padding(horizontal = 36.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val displayPos = scrubPreviewSec ?: playerState.positionSec
                val progress = if (playerState.durationSec > 0.0) {
                    (displayPos / playerState.durationSec).toFloat().coerceIn(0f, 1f)
                } else 0f
                var seekBarFocused by remember { mutableStateOf(false) }
                val barHeight by animateDpAsState(if (seekBarFocused) 7.dp else 5.dp, label = "barH")
                val thumbSize by animateDpAsState(if (seekBarFocused) 18.dp else 14.dp, label = "thumbS")

                // Inline Timestamps + Seek Bar (00:42:18  [━━━━━●──────]  02:14:05)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = formatSeconds(displayPos),
                        color = if (scrubPreviewSec != null) ViviColors.Orange else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )

                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .focusRequester(seekBarFocus)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (seekBarFocused) Color(0x22F97316) else Color.Transparent)
                            .onFocusChanged { seekBarFocused = it.isFocused }
                            .focusable()
                            .onPreviewKeyEvent { keyEvent ->
                                if (!seekBarFocused) return@onPreviewKeyEvent false
                                val native = keyEvent.nativeKeyEvent
                                if (native.action == KeyEvent.ACTION_DOWN) {
                                    val step = if (native.repeatCount >= 5) 30.0 else 10.0
                                    val maxDur = playerState.durationSec.coerceAtLeast(0.0)
                                    when (native.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            val base = scrubPreviewSec ?: playerState.positionSec
                                            scrubPreviewSec = (base - step).coerceIn(0.0, maxDur)
                                            osdInteractionTick++
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            val base = scrubPreviewSec ?: playerState.positionSec
                                            scrubPreviewSec = (base + step).coerceIn(0.0, maxDur)
                                            osdInteractionTick++
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            scrubPreviewSec?.let { controller.seekAbsolute(it); scrubPreviewSec = null }
                                            runCatching { playPauseFocus.requestFocus() }
                                            osdInteractionTick++
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                            val pending = scrubPreviewSec
                                            if (pending != null) {
                                                controller.seekAbsolute(pending)
                                                scrubPreviewSec = null
                                            } else {
                                                controller.togglePlayPause()
                                            }
                                            osdInteractionTick++
                                            true
                                        }
                                        else -> false
                                    }
                                } else if (native.action == KeyEvent.ACTION_UP &&
                                    (native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || native.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                                ) {
                                    scrubPreviewSec?.let {
                                        controller.seekAbsolute(it)
                                        scrubPreviewSec = null
                                    }
                                    true
                                } else false
                            }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val trackWidth = (maxWidth - thumbSize).coerceAtLeast(0.dp)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(barHeight)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ViviColors.Orange,
                            trackColor = Color(0x55FFFFFF)
                        )
                        Box(
                            modifier = Modifier
                                .offset(x = trackWidth * progress)
                                .size(thumbSize)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }

                    Text(
                        text = formatSeconds(playerState.durationSec),
                        color = Color(0xDDFFFFFF),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Centered Transport Row + Far-Right 3-Dot Menu
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MinimalVectorButton(onUp = { runCatching { seekBarFocus.requestFocus() } }, onClick = onPrev) {
                            PrevTrackVectorIcon(22.dp, Color.White)
                        }
                        CutoutSkipButton("-10", onUp = { runCatching { seekBarFocus.requestFocus() } }, onClick = { controller.seekRelative(-10) })
                        PlayPauseCircleButton(
                            isPlaying = playerState.isPlaying,
                            modifier = Modifier.focusRequester(playPauseFocus),
                            onUp = { runCatching { seekBarFocus.requestFocus() } },
                            onClick = { controller.togglePlayPause() }
                        )
                        CutoutSkipButton("+10", onUp = { runCatching { seekBarFocus.requestFocus() } }, onClick = { controller.seekRelative(10) })
                        MinimalVectorButton(onUp = { runCatching { seekBarFocus.requestFocus() } }, onClick = onNext) {
                            NextTrackVectorIcon(22.dp, Color.White)
                        }
                    }

                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (session.queue.size > 1) {
                            IconControlButton(
                                icon = "≡",
                                onUp = { runCatching { seekBarFocus.requestFocus() } },
                                onClick = { menuPage = SideMenuPage.QUEUE }
                            )
                        }
                        MinimalVectorButton(
                            onUp = { runCatching { seekBarFocus.requestFocus() } },
                            onClick = {
                                controller.refreshTracksAndInfo()
                                menuPage = if (menuPage == SideMenuPage.ROOT) null else SideMenuPage.ROOT
                            }
                        ) {
                            DotsVerticalIcon(22.dp, Color.White)
                        }
                    }
                }
            }
        }

        // Animated Floating Top-Right Options Drawer (matches player.jpg 1:1)
        AnimatedVisibility(
            visible = menuPage != null,
            enter = slideInHorizontally(tween(220)) { it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(180)) { it } + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 24.dp, end = 28.dp, bottom = 120.dp)
        ) {
            val page = menuPage ?: SideMenuPage.ROOT
            Column(
                modifier = Modifier
                    .width(310.dp)
                    .wrapContentHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xE81C1A19))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = when (page) {
                        SideMenuPage.ROOT -> "Options"
                        SideMenuPage.AUDIO -> "Audio & Language"
                        SideMenuPage.SUBTITLES -> "Subtitles"
                        SideMenuPage.SPEED -> "Playback Speed"
                        SideMenuPage.BOOKMARKS -> "Bookmarks"
                        SideMenuPage.PLAYLIST -> "Save to Playlist"
                        SideMenuPage.INFO -> "Video Information"
                        SideMenuPage.QUEUE -> "Queue"
                    },
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    when (page) {
                        SideMenuPage.ROOT -> {
                            item {
                                DrawerRow("Audio & Language", modifier = Modifier.focusRequester(drawerFocus)) {
                                    controller.refreshTracksAndInfo()
                                    menuPage = SideMenuPage.AUDIO
                                }
                            }
                            item {
                                DrawerRow("Subtitles") {
                                    controller.refreshTracksAndInfo()
                                    menuPage = SideMenuPage.SUBTITLES
                                }
                            }
                            item {
                                DrawerRow("Playback Speed (${playerState.playbackSpeed}x)") {
                                    menuPage = SideMenuPage.SPEED
                                }
                            }
                            item {
                                DrawerRow("Bookmarks (${bookmarks.size})") {
                                    menuPage = SideMenuPage.BOOKMARKS
                                }
                            }
                            item {
                                DrawerRow("Save to Playlist") {
                                    menuPage = SideMenuPage.PLAYLIST
                                }
                            }
                            item {
                                DrawerRow("Restart from Beginning") {
                                    controller.seekAbsolute(0.0)
                                    menuPage = null
                                    osdVisible = false
                                }
                            }
                            item {
                                DrawerRow("Video Information") {
                                    controller.refreshTracksAndInfo()
                                    menuPage = SideMenuPage.INFO
                                }
                            }
                        }

                        SideMenuPage.AUDIO -> {
                            if (playerState.audioTracks.isEmpty()) {
                                item { Text("No audio tracks found", color = ViviColors.TextSecondary, fontSize = 13.sp) }
                            } else {
                                itemsIndexed(playerState.audioTracks) { idx, track ->
                                    DrawerRow(
                                        label = track.title,
                                        selected = track.selected,
                                        modifier = if (idx == 0) Modifier.focusRequester(drawerFocus) else Modifier
                                    ) {
                                        controller.selectAudioTrack(track.id)
                                    }
                                }
                            }
                        }

                        SideMenuPage.SUBTITLES -> {
                            item {
                                DrawerRow(
                                    label = "Off",
                                    selected = playerState.subtitleTracks.none { it.selected },
                                    modifier = Modifier.focusRequester(drawerFocus)
                                ) {
                                    controller.selectSubtitleTrack(null)
                                }
                            }
                            itemsIndexed(playerState.subtitleTracks) { _, track ->
                                DrawerRow(label = track.title, selected = track.selected) {
                                    controller.selectSubtitleTrack(track.id)
                                }
                            }
                            item {
                                Text(
                                    "SUBTITLE SIZE",
                                    color = ViviColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                            }
                            val sizes = listOf("Small" to 34, "Medium" to 44, "Large" to 56, "XL" to 68)
                            itemsIndexed(sizes) { _, (name, sz) ->
                                DrawerRow(label = name, selected = playerState.subtitleSize == sz) {
                                    controller.setSubtitleSize(sz)
                                }
                            }
                        }

                        SideMenuPage.SPEED -> {
                            val speeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
                            itemsIndexed(speeds) { idx, spd ->
                                DrawerRow(
                                    label = if (spd == 1.0) "1.0x  (Normal)" else "${spd}x",
                                    selected = kotlin.math.abs(playerState.playbackSpeed - spd) < 0.01,
                                    modifier = if (idx == 0) Modifier.focusRequester(drawerFocus) else Modifier
                                ) {
                                    controller.setPlaybackSpeed(spd)
                                }
                            }
                        }

                        SideMenuPage.BOOKMARKS -> {
                            item {
                                val currentTs = formatSeconds(playerState.positionSec)
                                DrawerRow(
                                    label = "+ Add Bookmark ($currentTs)",
                                    selected = true,
                                    modifier = Modifier.focusRequester(drawerFocus)
                                ) {
                                    val posMs = (playerState.positionSec * 1000).toLong()
                                    onAddBookmark(currentItem.id, posMs, "Bookmark $currentTs")
                                    showHud("Saved $currentTs")
                                }
                            }
                            itemsIndexed(bookmarks) { _, bm ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DrawerRow(
                                        label = "${formatSeconds(bm.positionMs / 1000.0)}  •  ${bm.label}",
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        controller.seekAbsolute(bm.positionMs / 1000.0)
                                        menuPage = null
                                        osdVisible = false
                                    }
                                    DrawerRow(label = "✕", modifier = Modifier.width(44.dp)) {
                                        onDeleteBookmark(currentItem.id, bm.id)
                                    }
                                }
                            }
                        }

                        SideMenuPage.PLAYLIST -> {
                            if (playlists.isEmpty()) {
                                item {
                                    Text(
                                        "No playlists yet — create one in Playlists.",
                                        color = ViviColors.TextSecondary,
                                        fontSize = 13.sp
                                    )
                                }
                            } else {
                                itemsIndexed(playlists) { idx, pl ->
                                    DrawerRow(
                                        label = "+ ${pl.name} (${pl.itemCount})",
                                        modifier = if (idx == 0) Modifier.focusRequester(drawerFocus) else Modifier
                                    ) {
                                        onAddCurrentToPlaylist(pl.id, currentItem.id)
                                        showHud("Added to ${pl.name}")
                                        menuPage = null
                                    }
                                }
                            }
                        }

                        SideMenuPage.INFO -> {
                            item {
                                val streamInfo = playerState.streamInfo
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(drawerFocus)
                                        .focusable()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0x18FFFFFF))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    InfoLine("File", currentItem.filename)
                                    if (streamInfo.width > 0 && streamInfo.height > 0) {
                                        InfoLine("Resolution", "${streamInfo.width} × ${streamInfo.height}")
                                    }
                                    if (streamInfo.fps > 0.0) {
                                        InfoLine("Frame Rate", "%.2f fps".format(streamInfo.fps))
                                    }
                                    InfoLine("Video Codec", streamInfo.videoCodec)
                                    InfoLine("Decoder", streamInfo.hwdec)
                                    InfoLine("Audio", listOf(streamInfo.audioCodec, streamInfo.audioChannels).filter { it.isNotBlank() }.joinToString(" • "))
                                    InfoLine("Size", formatSize(currentItem.sizeBytes))
                                    InfoLine("Path", currentItem.uri)
                                }
                            }
                        }

                        SideMenuPage.QUEUE -> {
                            itemsIndexed(session.queue) { idx, item ->
                                DrawerRow(
                                    label = "${idx + 1}. ${item.title}",
                                    selected = idx == session.currentIndex,
                                    modifier = if (idx == 0) Modifier.focusRequester(drawerFocus) else Modifier
                                ) {
                                    onSelectQueueIndex(idx)
                                    menuPage = null
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayPauseCircleButton(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onUp: () -> Unit = {},
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.14f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "playScale"
    )
    Box(
        modifier = modifier
            .scale(scale)
            .size(54.dp)
            .clip(CircleShape)
            .background(ViviColors.Orange)
            .then(if (focused) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                ) {
                    onUp()
                    true
                } else false
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            if (isPlaying) {
                // Crisp pure-white Pause bars
                val barWidth = size.width * 0.28f
                val gap = size.width * 0.22f
                val leftX = (size.width - (barWidth * 2 + gap)) / 2f
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(leftX, size.height * 0.1f),
                    size = Size(barWidth, size.height * 0.8f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(leftX + barWidth + gap, size.height * 0.1f),
                    size = Size(barWidth, size.height * 0.8f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            } else {
                // Crisp pure-white Play triangle
                val path = Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.12f)
                    lineTo(size.width * 0.88f, size.height * 0.5f)
                    lineTo(size.width * 0.22f, size.height * 0.88f)
                    close()
                }
                drawPath(path = path, color = Color.White)
            }
        }
    }
}

@Composable
private fun CutoutSkipButton(
    label: String,
    modifier: Modifier = Modifier,
    onUp: () -> Unit = {},
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "skipScale"
    )
    Box(
        modifier = modifier
            .scale(scale)
            .height(42.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (focused) Color(0x33F97316) else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 1.5.dp,
                color = if (focused) ViviColors.Orange else Color(0xAAFFFFFF),
                shape = RoundedCornerShape(999.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                ) {
                    onUp()
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MinimalVectorButton(
    modifier: Modifier = Modifier,
    onUp: () -> Unit = {},
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.18f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "vecScale"
    )
    Box(
        modifier = modifier
            .scale(scale)
            .size(44.dp)
            .clip(CircleShape)
            .background(if (focused) Color(0x33F97316) else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, ViviColors.Orange, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                ) {
                    onUp()
                    true
                } else false
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun IconControlButton(
    icon: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onUp: () -> Unit = {},
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.14f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "btnScale"
    )
    val size = if (primary) 52.dp else 44.dp
    val bg = when {
        primary -> ViviColors.Orange
        focused -> Color(0x44FFFFFF)
        else -> Color(0x22FFFFFF)
    }

    Box(
        modifier = modifier
            .scale(scale)
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .then(if (focused) Modifier.border(ViviFocusBorder, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                ) {
                    onUp()
                    true
                } else false
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(icon, color = Color.White, fontSize = if (primary) 20.sp else 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DrawerRow(
    label: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f),
        label = "rowScale"
    )
    val bg = when {
        focused -> Color(0x669A4315)
        selected -> ViviColors.Orange
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(if (focused) Modifier.border(2.dp, ViviColors.Orange, RoundedCornerShape(10.dp)) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = ViviColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = Color.White, fontSize = 13.sp)
    }
}

private fun formatSeconds(sec: Double): String {
    val total = sec.toLong().coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return "%02d:%02d:%02d".format(h, m, s)
}
