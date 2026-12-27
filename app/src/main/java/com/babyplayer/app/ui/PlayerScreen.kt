package com.babyplayer.app.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.babyplayer.remote.RemoteCommand
import com.babyplayer.remote.RemoteControlHub
import com.babyplayer.remote.RemoteState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.babyplayer.app.R
import com.babyplayer.app.data.AppSettings
import com.babyplayer.app.data.LoopMode
import com.babyplayer.app.data.ScaleMode
import com.babyplayer.app.data.Thumbnail
import com.babyplayer.app.data.ThumbnailLoader
import com.babyplayer.app.data.VideoItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import java.time.LocalTime

private fun repeatModeFor(mode: LoopMode): Int = when (mode) {
    LoopMode.OFF -> Player.REPEAT_MODE_OFF
    LoopMode.ONE -> Player.REPEAT_MODE_ONE
    LoopMode.ALL -> Player.REPEAT_MODE_ALL
}

@Composable
fun PlayerScreen(
    videos: List<VideoItem>,
    folderName: String,
    startIndex: Int,
    startPositionMs: Long,
    settings: AppSettings,
    usedSecondsToday: Long,
    onProgress: (String, Long, Long) -> Unit,
    onUsage: (Long) -> Unit,
    onExit: () -> Unit,
    onPinReset: () -> Unit,
    onFactoryReset: () -> Unit,
    onSetLoopMode: (LoopMode) -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val thumbnailLoader = remember { ThumbnailLoader.get(context) }
    val isTv = rememberIsTv()
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val exitFocus = remember { FocusRequester() }
    val sleepFocus = remember { FocusRequester() }

    val pin = settings.parentPin
    val dailyLimitSec = settings.dailyLimitMinutes.toLong() * 60L

    val player = remember {
        ExoPlayer.Builder(
            context,
            buildRenderersFactory(context, settings.monoAudio, settings.limitLoudness),
        ).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            volume = settings.volumeLimitPercent / 100f
            playWhenReady = true
            // 循环模式由家长设置决定（关 / 单集循环 / 列表循环）
            repeatMode = repeatModeFor(settings.loopMode)
            setPlaybackSpeed(settings.playbackSpeed)
        }
    }

    val volumeTarget = settings.volumeLimitPercent / 100f
    // 音量渐入：开始播放 / 切换视频时从低音量缓升，避免突然大声吓到宝宝
    suspend fun fadeInVolume() {
        player.volume = 0f
        val steps = 20
        for (i in 1..steps) {
            player.volume = volumeTarget * i / steps
            delay(40L)
        }
    }

    // 睡眠定时到点：音量缓缓淡出，然后暂停
    suspend fun fadeOutAndPause() {
        val start = player.volume
        val steps = 25
        for (i in 1..steps) {
            player.volume = start * (1f - i.toFloat() / steps)
            delay(120L)
        }
        player.pause()
        player.volume = volumeTarget
    }

    val safeStartIndex = if (videos.isEmpty()) 0 else startIndex.coerceIn(0, videos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeStartIndex) { videos.size }

    var isPlaying by remember { mutableStateOf(true) }
    // 播放进度（进度条用）：positionMs 每秒刷新，拖动时用 seekRatio/seekValue 暂存
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekRatio by remember { mutableStateOf(0f) }
    var seekValue by remember { mutableStateOf(0L) }
    val progressRatio: Float =
        if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    var controlsVisible by remember { mutableStateOf(true) }
    var showExitDialog by remember { mutableStateOf(false) }
    var showExitPin by remember { mutableStateOf(false) }
    var showRestPin by remember { mutableStateOf(false) }

    // 全屏手势锁（防止宝宝乱点）
    var isLocked by remember { mutableStateOf(false) }
    var showLockPin by remember { mutableStateOf(false) }
    // 连续观看提醒
    var continuousResting by remember { mutableStateOf(false) }
    var showContinuousPin by remember { mutableStateOf(false) }
    val continuousUsed = remember { longArrayOf(0L) }
    val continuousLimitSec = settings.continuousRestMinutes.toLong() * 60L
    // 坏文件自动跳过计数，避免全部损坏时无限循环
    val skipCount = remember { intArrayOf(0) }
    // 允许观看的时间段（-1 表示不限制）
    var outsideAllowedHours by remember {
        mutableStateOf(!isWithinAllowedHours(settings, LocalTime.now().hour))
    }

    // 今日已看时长（本地累计，定期写入 DataStore）
    val totalUsed = remember { longArrayOf(usedSecondsToday) }
    val pendingFlush = remember { longArrayOf(0L) }
    var extraAllowance by remember { mutableStateOf(0L) }
    var resting by remember {
        mutableStateOf(dailyLimitSec > 0 && usedSecondsToday >= dailyLimitSec)
    }

    // 睡眠定时
    var sleepDeadlineMs by remember { mutableStateOf<Long?>(null) }
    var sleepRemainingSec by remember { mutableStateOf(0L) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var sleeping by remember { mutableStateOf(false) }
    // 长按倍速
    var fastForwarding by remember { mutableStateOf(false) }
    // 从后台 / 熄屏回来时是否需要自动恢复播放（只恢复被「离开应用」暂停的那一次）
    var pausedForBackground by remember { mutableStateOf(false) }
    // 耳机拔出后暂停：用户主动点播放前不再自动恢复
    var pausedByNoisy by remember { mutableStateOf(false) }

    // 语音口令：下一个 / 上一个 / 暂停 / 播放（可要求先说唤醒词）
    val voice = rememberVoiceControl(
        wakeWordEnabled = settings.wakeWordEnabled,
        wakeWord = settings.wakeWord,
        blocked = isLocked || resting || continuousResting || outsideAllowedHours || sleeping,
    ) { action ->
        if (!isLocked && !resting && !continuousResting && !outsideAllowedHours && !sleeping) {
            when (action) {
            VoiceAction.WAKE -> {
                // 只说了唤醒词：亮一下控制条，表示「我在听」
                controlsVisible = true
            }
            VoiceAction.NEXT -> if (videos.isNotEmpty()) {
                val next = (pagerState.currentPage + 1) % videos.size
                scope.launch { pagerState.animateScrollToPage(next) }
            }
            VoiceAction.PREV -> if (videos.isNotEmpty()) {
                val prev = (pagerState.currentPage - 1 + videos.size) % videos.size
                scope.launch { pagerState.animateScrollToPage(prev) }
            }
            VoiceAction.REPLAY -> {
                player.seekToDefaultPosition(player.currentMediaItemIndex)
                player.play()
                controlsVisible = true
            }
            VoiceAction.PAUSE -> {
                player.pause()
                controlsVisible = true
            }
            VoiceAction.VOLUME_UP -> {
                player.volume = (player.volume + 0.1f).coerceAtMost(volumeTarget)
                controlsVisible = true
            }
            VoiceAction.VOLUME_DOWN -> {
                player.volume = (player.volume - 0.1f).coerceAtLeast(0.1f)
                controlsVisible = true
            }
            VoiceAction.PLAY -> {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition(player.currentMediaItemIndex)
                }
                player.play()
                controlsVisible = true
            }
            }
        }
    }

    // ---------- 电视端遥控器操作 ----------
    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekToDefaultPosition(player.currentMediaItemIndex)
            }
            player.play()
        }
        controlsVisible = true
    }

    fun seekBy(deltaMs: Long) {
        val dur = player.duration
        val maxPos = if (dur > 0) dur else Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0L, maxPos))
        controlsVisible = true
    }

    fun goPage(offset: Int) {
        if (videos.isEmpty()) return
        val target = (pagerState.currentPage + offset).mod(videos.size)
        scope.launch { pagerState.animateScrollToPage(target) }
        controlsVisible = true
    }

    // ---------- 局域网手机遥控 ----------
    val currentSettings by rememberUpdatedState(settings)
    val currentVideos by rememberUpdatedState(videos)
    val remoteDeviceName = remember {
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "平板"
        "宝宝播放器 · $model"
    }

    fun handleRemoteCommand(command: RemoteCommand) {
        val allowed = !isLocked && !resting && !continuousResting && !outsideAllowedHours && !sleeping
        if (!allowed) return
        val limit = currentSettings.volumeLimitPercent / 100f
        when (command.action) {
            RemoteCommand.PLAY -> {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition(player.currentMediaItemIndex)
                }
                player.play()
                controlsVisible = true
            }
            RemoteCommand.PAUSE -> {
                player.pause()
                controlsVisible = true
            }
            RemoteCommand.TOGGLE -> togglePlayPause()
            RemoteCommand.NEXT -> goPage(1)
            RemoteCommand.PREV -> goPage(-1)
            RemoteCommand.REPLAY -> {
                player.seekToDefaultPosition(player.currentMediaItemIndex)
                player.play()
                controlsVisible = true
            }
            RemoteCommand.VOLUME_UP -> {
                player.volume = (player.volume + 0.1f).coerceAtMost(limit)
                controlsVisible = true
            }
            RemoteCommand.VOLUME_DOWN -> {
                player.volume = (player.volume - 0.1f).coerceAtLeast(0f)
                controlsVisible = true
            }
            RemoteCommand.SET_VOLUME -> {
                val percent = (command.value ?: 50).coerceIn(0, 100)
                player.volume = limit * percent / 100f
                controlsVisible = true
            }
            RemoteCommand.MUTE_TOGGLE -> {
                player.volume = if (player.volume > 0.001f) 0f else limit
                controlsVisible = true
            }
            RemoteCommand.SEEK_FORWARD -> seekBy((command.value ?: 10_000).toLong())
            RemoteCommand.SEEK_BACK -> seekBy(-(command.value ?: 10_000).toLong())
            RemoteCommand.SEEK_TO -> {
                val dur = player.duration
                val target = (command.value ?: 0).toLong().coerceAtLeast(0L)
                player.seekTo(if (dur > 0) target.coerceAtMost(dur) else target)
                controlsVisible = true
            }
            RemoteCommand.SET_LOOP -> {
                onSetLoopMode(if ((command.value ?: 0) != 0) LoopMode.ALL else LoopMode.OFF)
                controlsVisible = true
            }
            RemoteCommand.CYCLE_LOOP -> {
                onSetLoopMode(currentSettings.loopMode.next())
                controlsVisible = true
            }
            RemoteCommand.SET_LOOP_MODE -> {
                onSetLoopMode(LoopMode.from(command.value ?: 0))
                controlsVisible = true
            }
            RemoteCommand.TOGGLE_LOOP -> {
                onSetLoopMode(
                    if (currentSettings.loopMode == LoopMode.OFF) LoopMode.ALL else LoopMode.OFF,
                )
                controlsVisible = true
            }
        }
    }

    DisposableEffect(player) {
        val mainHandler = Handler(Looper.getMainLooper())
        val token = RemoteControlHub.install(
            dispatcher = { block -> mainHandler.post(block) },
            handler = { command -> handleRemoteCommand(command) },
        )
        onDispose { RemoteControlHub.uninstall(token) }
    }

    // 每 400ms 把当前播放状态发布给遥控服务，手机页面轮询显示
    LaunchedEffect(player) {
        while (true) {
            val index = pagerState.currentPage
            val item = currentVideos.getOrNull(index)
            val limitPercent = currentSettings.volumeLimitPercent.coerceIn(1, 100)
            val limit = limitPercent / 100f
            val volPercent = ((player.volume / limit) * 100f).roundToInt().coerceIn(0, 100)
            RemoteControlHub.updateState(
                RemoteState(
                    active = true,
                    playing = player.isPlaying,
                    title = item?.name.orEmpty(),
                    index = if (item != null) index + 1 else 0,
                    total = currentVideos.size,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L),
                    volumePercent = volPercent,
                    volumeLimitPercent = limitPercent,
                    muted = player.volume <= 0.001f,
                    deviceName = remoteDeviceName,
                    loop = currentSettings.loopMode != LoopMode.OFF,
                    loopMode = currentSettings.loopMode.value,
                ),
            )
            delay(400L)
        }
    }

    fun unlockLock() {
        if (pin != null) showLockPin = true else isLocked = false
    }

    fun unlockRest(continuous: Boolean) {
        if (pin != null) {
            if (continuous) showContinuousPin = true else showRestPin = true
        } else if (continuous) {
            continuousResting = false
            continuousUsed[0] = 0L
            player.play()
        } else {
            extraAllowance += 300L
            resting = false
            player.play()
        }
    }

    fun continueFromSleep() {
        sleeping = false
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player.play()
    }

    fun handleTvKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        // 弹窗打开时交给对话框里的控件处理
        if (showSleepDialog || showExitDialog || showExitPin || showRestPin ||
            showLockPin || showContinuousPin
        ) {
            return false
        }
        val key = event.key
        val centerOk = key == Key.DirectionCenter || key == Key.Enter ||
            key == Key.NumPadEnter || key == Key.Spacebar
        if (isLocked) {
            if (centerOk) unlockLock()
            return true
        }
        if (resting || continuousResting) {
            if (centerOk) unlockRest(continuous = continuousResting)
            return true
        }
        if (outsideAllowedHours) return true
        if (sleeping) {
            if (centerOk) continueFromSleep()
            return true
        }
        return when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                togglePlayPause()
                true
            }
            Key.DirectionLeft, Key.MediaRewind -> {
                seekBy(-10_000L)
                true
            }
            Key.DirectionRight, Key.MediaFastForward -> {
                seekBy(10_000L)
                true
            }
            Key.DirectionUp -> {
                goPage(if (settings.swipeUpIsNext) 1 else -1)
                true
            }
            Key.DirectionDown -> {
                goPage(if (settings.swipeUpIsNext) -1 else 1)
                true
            }
            Key.MediaPlayPause -> {
                togglePlayPause()
                true
            }
            Key.MediaPlay -> {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition(player.currentMediaItemIndex)
                }
                player.play()
                controlsVisible = true
                true
            }
            Key.MediaPause -> {
                player.pause()
                controlsVisible = true
                true
            }
            Key.MediaNext -> {
                goPage(1)
                true
            }
            Key.MediaPrevious -> {
                goPage(-1)
                true
            }
            else -> false
        }
    }

    // 音量上限随时生效
    LaunchedEffect(settings.volumeLimitPercent) {
        player.volume = settings.volumeLimitPercent / 100f
    }

    // 循环模式随设置生效
    LaunchedEffect(settings.loopMode) {
        player.repeatMode = repeatModeFor(settings.loopMode)
    }

    // 播放速度随设置生效
    LaunchedEffect(settings.playbackSpeed) {
        player.setPlaybackSpeed(settings.playbackSpeed)
    }

    // 睡眠定时倒计时：到点淡出音量、暂停，并允许屏幕熄灭
    LaunchedEffect(sleepDeadlineMs) {
        val deadline = sleepDeadlineMs ?: return@LaunchedEffect
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) break
            sleepRemainingSec = (remaining + 999L) / 1000L
            delay(minOf(1_000L, remaining))
        }
        sleepRemainingSec = 0L
        fadeOutAndPause()
        sleeping = true
        if (pendingFlush[0] > 0) {
            onUsage(pendingFlush[0])
            pendingFlush[0] = 0
        }
        val uri = videos.getOrNull(player.currentMediaItemIndex)?.uri?.toString()
        if (uri != null) onProgress(uri, player.currentPosition, player.duration.coerceAtLeast(0L))
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sleepDeadlineMs = null
    }

    LaunchedEffect(Unit) {
        if (videos.isEmpty()) return@LaunchedEffect
        player.setMediaItems(
            videos.map { item ->
                val builder = MediaItem.Builder().setUri(item.uri)
                // 自动挂上同名的外挂字幕（srt / vtt / ass 等）
                val subtitle = item.subtitleUri
                if (settings.autoSubtitle && subtitle != null) {
                    builder.setSubtitleConfigurations(
                        listOf(
                            MediaItem.SubtitleConfiguration.Builder(subtitle)
                                .setMimeType(subtitleMimeType(subtitle.toString()))
                                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                                .setLanguage("zh")
                                .build(),
                        ),
                    )
                }
                builder.build()
            },
            safeStartIndex,
            startPositionMs.coerceAtLeast(0L),
        )
        player.prepare()
        if (!resting && !outsideAllowedHours) {
            player.play()
            fadeInVolume()
        } else {
            player.pause()
        }
    }

    // 到了休息时间就暂停，解锁后恢复
    LaunchedEffect(resting) {
        if (resting) {
            player.pause()
        }
    }

    // 允许观看的时间段：不在时段内就暂停并显示提示，每分钟重新判断一次
    LaunchedEffect(settings.allowedStartHour, settings.allowedEndHour) {
        while (true) {
            val outside = !isWithinAllowedHours(settings, LocalTime.now().hour)
            outsideAllowedHours = outside
            if (outside) player.pause()
            delay(60_000L)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page in videos.indices && player.currentMediaItemIndex != page) {
                player.seekToDefaultPosition(page)
                if (!resting && !continuousResting && !outsideAllowedHours && !sleeping) player.play()
            }
            controlsVisible = true
        }
    }

    DisposableEffect(player) {
        var checkedInitialResume = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) pausedByNoisy = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // 续播位置离结尾很近：从头开始，避免一进来就播完
                if (playbackState == Player.STATE_READY && !checkedInitialResume) {
                    checkedInitialResume = true
                    val duration = player.duration
                    if (duration > 0 && startPositionMs > 0 &&
                        (startPositionMs >= duration - 5_000L ||
                            startPositionMs >= (duration * 0.98f).toLong())
                    ) {
                        player.seekTo(safeStartIndex, 0L)
                        positionMs = 0L
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    val index = player.currentMediaItemIndex
                    if (index in videos.indices && index != pagerState.currentPage) {
                        scope.launch { pagerState.animateScrollToPage(index) }
                    }
                    skipCount[0] = 0
                    scope.launch { fadeInVolume() }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // 坏文件自动跳过，避免卡在一个打不开的视频上
                if (videos.size <= 1) {
                    player.pause()
                    return
                }
                skipCount[0] += 1
                if (skipCount[0] > videos.size) {
                    player.pause()
                    return
                }
                Toast.makeText(context, "有一个视频打不开，已跳过", Toast.LENGTH_SHORT).show()
                val next = (pagerState.currentPage + 1) % videos.size
                scope.launch { pagerState.animateScrollToPage(next) }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (pendingFlush[0] > 0) {
                onUsage(pendingFlush[0])
                pendingFlush[0] = 0
            }
            val uri = videos.getOrNull(player.currentMediaItemIndex)?.uri?.toString()
            if (uri != null) onProgress(uri, player.currentPosition, player.duration.coerceAtLeast(0L))
            player.release()
            activity?.followSystemOrientation()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, settings.keepPlayingWhenScreenOff) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    // 熄屏继续播放：只听不看时不停，方便宝宝睡前听声音
                    if (!settings.keepPlayingWhenScreenOff) {
                        pausedForBackground = player.isPlaying
                        if (player.isPlaying) player.pause()
                    } else {
                        pausedForBackground = false
                    }
                    if (pendingFlush[0] > 0) {
                        onUsage(pendingFlush[0])
                        pendingFlush[0] = 0
                    }
                    val uri = videos.getOrNull(player.currentMediaItemIndex)?.uri?.toString()
                    if (uri != null) {
                        onProgress(uri, player.currentPosition, player.duration.coerceAtLeast(0L))
                    }
                }

                Lifecycle.Event.ON_START -> {
                    // 从后台 / 熄屏回来：如果是我暂停的、且没有休息限制/耳机断开，就自动接着播
                    if (pausedForBackground) {
                        pausedForBackground = false
                        if (!resting && !continuousResting && !outsideAllowedHours &&
                            !sleeping && !pausedByNoisy
                        ) {
                            if (player.playbackState == Player.STATE_ENDED) {
                                player.seekToDefaultPosition(player.currentMediaItemIndex)
                            }
                            player.play()
                            scope.launch { fadeInVolume() }
                        }
                    }
                }

                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 耳机拔出 / 蓝牙断开时自动暂停，避免声音突然从外放出来吓到宝宝
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    pausedForBackground = false
                    if (player.isPlaying) {
                        pausedByNoisy = true
                        player.pause()
                        controlsVisible = true
                        Toast.makeText(context, "耳机已断开，已暂停播放", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    DisposableEffect(activity) {
        val window = activity?.window
        if (window == null) {
            onDispose { }
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 每 5 秒保存一次播放进度
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) {
                val uri = videos.getOrNull(player.currentMediaItemIndex)?.uri?.toString()
                if (uri != null) {
                    onProgress(uri, player.currentPosition, player.duration.coerceAtLeast(0L))
                }
            }
        }
    }

    // 观看时长统计 + 到达上限后自动休息 + 连续观看提醒
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            // 进度条：无论是否暂停都刷新一次位置/总长
            if (!isSeeking) positionMs = player.currentPosition
            durationMs = player.duration.coerceAtLeast(0L)
            if (resting || continuousResting || outsideAllowedHours) continue
            if (!player.isPlaying) continue
            totalUsed[0] += 1
            pendingFlush[0] += 1
            if (pendingFlush[0] >= 10) {
                onUsage(pendingFlush[0])
                pendingFlush[0] = 0
            }
            if (dailyLimitSec > 0 && totalUsed[0] >= dailyLimitSec + extraAllowance) {
                player.pause()
                if (pendingFlush[0] > 0) {
                    onUsage(pendingFlush[0])
                    pendingFlush[0] = 0
                }
                resting = true
                continue
            }
            if (continuousLimitSec > 0) {
                continuousUsed[0] += 1
                if (continuousUsed[0] >= continuousLimitSec) {
                    player.pause()
                    continuousUsed[0] = 0L
                    continuousResting = true
                }
            }
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isSeeking) {
        if (controlsVisible && isPlaying && !isSeeking) {
            delay(4_000)
            controlsVisible = false
        }
    }

    BackHandler {
        if (isLocked) {
            // 锁定状态下返回键无效
        } else if (settings.childLockEnabled) {
            showExitDialog = true
        } else {
            onExit()
        }
    }

    // 电视端：控制条隐藏时由播放器根节点接管按键，显示时把焦点放到播放键上
    LaunchedEffect(
        controlsVisible,
        isTv,
        isLocked,
        resting,
        continuousResting,
        outsideAllowedHours,
        sleeping,
        showSleepDialog,
        showExitDialog,
        showExitPin,
        showRestPin,
        showLockPin,
        showContinuousPin,
    ) {
        if (!isTv) return@LaunchedEffect
        delay(100)
        if (showSleepDialog || showExitDialog || showExitPin || showRestPin ||
            showLockPin || showContinuousPin
        ) {
            return@LaunchedEffect
        }
        val blocked = isLocked || resting || continuousResting ||
            outsideAllowedHours || sleeping
        if (blocked || !controlsVisible) {
            runCatching { rootFocus.requestFocus() }
        } else {
            runCatching { playFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { handleTvKey(it) },
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            reverseLayout = !settings.swipeUpIsNext,
            userScrollEnabled = !isLocked,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            VideoPage(
                item = videos[page],
                index = page,
                total = videos.size,
                thumbnailLoader = thumbnailLoader,
                showPlayer = page == pagerState.settledPage,
                player = player,
                scaleMode = settings.scaleMode,
                onTap = { controlsVisible = !controlsVisible },
                onLongPressStart = {
                    fastForwarding = true
                    player.setPlaybackSpeed(2f)
                },
                onLongPressEnd = {
                    if (fastForwarding) {
                        fastForwarding = false
                        player.setPlaybackSpeed(settings.playbackSpeed)
                    }
                },
            )
        }

        if (fastForwarding) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 76.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("⏩ 2× 快放中", color = Color.White, fontSize = 14.sp)
            }
        }

        // 护眼暖色：给画面加一层暖色滤镜（不拦截触摸）
        if (settings.eyeCareMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFB74D).copy(alpha = 0.12f)),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && !resting,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.5f),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.55f),
                                ),
                            ),
                        ),
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            if (settings.childLockEnabled) showExitDialog = true else onExit()
                        },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(50)),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = folderName,
                        color = Color.White,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${videos.size}",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 14.sp,
                    )
                    IconButton(
                        onClick = { activity?.toggleOrientation() },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(50)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = "横竖屏切换",
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = { voice.toggle() },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(50)),
                    ) {
                        Icon(
                            imageVector = if (voice.enabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            contentDescription = if (voice.enabled) "关闭语音控制" else "开启语音控制",
                            tint = if (voice.enabled) SunOrange else Color.White,
                        )
                    }
                    IconButton(
                        onClick = {
                            isLocked = true
                            controlsVisible = false
                        },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(50)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "锁定屏幕",
                            tint = Color.White,
                        )
                    }
                }

                FilledIconButton(
                    onClick = {
                        if (player.isPlaying) {
                            player.pause()
                        } else {
                            // 播到结尾后再点播放，要先回到开头才能重新播放
                            if (player.playbackState == Player.STATE_ENDED) {
                                player.seekToDefaultPosition(player.currentMediaItemIndex)
                            }
                            player.play()
                        }
                        controlsVisible = true
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.92f),
                        contentColor = WarmBrown,
                    ),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(92.dp)
                        .focusRequester(playFocus)
                        .tvFocusRing(RoundedCornerShape(50)),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        modifier = Modifier.size(46.dp),
                    )
                }

                // 播放进度：可拖动跳转，宝宝也能一眼看到还剩多少
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 72.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .tvFocusRing(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable { onSetLoopMode(settings.loopMode.next()) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (settings.loopMode == LoopMode.ONE) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                },
                                contentDescription = "循环播放",
                                tint = if (settings.loopMode == LoopMode.OFF) {
                                    Color.White.copy(alpha = 0.6f)
                                } else {
                                    SunOrange
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = when (settings.loopMode) {
                                    LoopMode.OFF -> "循环：关"
                                    LoopMode.ONE -> "单集循环"
                                    LoopMode.ALL -> "列表循环"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .tvFocusRing(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable { showSleepDialog = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = "睡眠定时",
                                tint = if (sleepDeadlineMs != null) SunOrange else Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (sleepDeadlineMs != null) {
                                    "${formatClock(sleepRemainingSec * 1000L)} 后停止"
                                } else {
                                    "睡眠定时"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatClock(if (isSeeking) seekValue.toLong() else positionMs),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                        )
                        Text(
                            text = formatClock(durationMs),
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                        )
                    }
                    Slider(
                        value = if (isSeeking) seekRatio else progressRatio,
                        onValueChange = { ratio ->
                            isSeeking = true
                            seekRatio = ratio
                            seekValue = (ratio * durationMs).toLong()
                        },
                        onValueChangeFinished = {
                            if (durationMs > 0) player.seekTo(seekValue)
                            positionMs = seekValue
                            isSeeking = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = SunOrange,
                            activeTrackColor = SunOrange,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp),
                    )
                }

                Text(
                    text = if (isTv) {
                        "遥控器：确定 播放/暂停 · 左右 快进快退 · 上下 切换视频"
                    } else if (settings.swipeUpIsNext) {
                        "上滑看下一个 · 下滑看上一个"
                    } else {
                        "下滑看下一个 · 上滑看上一个"
                    },
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 20.dp),
                )

                if (voice.enabled) {
                    Text(
                        text = if (settings.wakeWordEnabled) {
                            "🎤 说「${settings.wakeWord}」唤醒：下一个 / 上一个 / 暂停 / 大声点 / 小声点 / 重新播放"
                        } else {
                            "🎤 正在听：下一个 / 上一个 / 暂停 / 大声点 / 小声点 / 重新播放"
                        },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 46.dp),
                    )
                }
            }
        }

        if (isLocked) {
            LockOverlay(
                hasPin = pin != null,
                isTv = isTv,
                onUnlock = {
                    if (pin != null) showLockPin = true else isLocked = false
                },
            )
        }

        if (resting) {
            RestOverlay(
                hasPin = pin != null,
                isTv = isTv,
                onUnlockWithPin = { showRestPin = true },
                onUnlockByLongPress = {
                    extraAllowance += 300L
                    resting = false
                    player.play()
                },
            )
        } else if (continuousResting) {
            RestOverlay(
                hasPin = pin != null,
                isTv = isTv,
                title = "休息一下眼睛吧",
                message = "已经连续看了 ${settings.continuousRestMinutes} 分钟啦，先看看远处放松一下，等会儿再看～",
                onUnlockWithPin = { showContinuousPin = true },
                onUnlockByLongPress = {
                    continuousResting = false
                    continuousUsed[0] = 0L
                    player.play()
                },
            )
        }

        if (outsideAllowedHours) {
            RestOverlay(
                hasPin = false,
                isTv = isTv,
                title = "现在不是看动画的时间",
                message = "家长设置的观看时间是 ${settings.allowedStartHour}:00 - ${settings.allowedEndHour}:00，" +
                    "到时间再来和小朋友玩吧～",
                showUnlock = false,
                onUnlockWithPin = { },
                onUnlockByLongPress = { },
            )
        }

        if (sleeping) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xEE101820))
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp),
                ) {
                    Text("🌙", fontSize = 68.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "晚安时间到啦",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "已经到睡觉时间，声音已自动停止，屏幕马上会熄灭。",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 23.sp,
                    )
                    if (isTv) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "按遥控器「确定」键可以继续观看",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(30.dp))
                    TextButton(
                        onClick = {
                            sleeping = false
                            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            player.play()
                        },
                    ) {
                        Text("继续观看", color = Color(0xFFFFD27F), fontSize = 15.sp)
                    }
                }
            }
        }
    }

    LaunchedEffect(showSleepDialog) {
        if (showSleepDialog && isTv) {
            delay(160)
            runCatching { sleepFocus.requestFocus() }
        }
    }
    LaunchedEffect(showExitDialog) {
        if (showExitDialog && isTv) {
            delay(160)
            runCatching { exitFocus.requestFocus() }
        }
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("睡眠定时") },
            text = {
                Column {
                    Text(
                        if (sleepDeadlineMs != null) {
                            "还有 ${formatClock(sleepRemainingSec * 1000L)} 自动停止，到点会淡出声音并暂停。"
                        } else {
                            "到时间后会自动淡出声音并暂停，适合睡前听故事。"
                        },
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    listOf(10 to "10 分钟", 15 to "15 分钟", 30 to "30 分钟", 60 to "60 分钟")
                        .forEach { (min, label) ->
                            TextButton(
                                onClick = {
                                    showSleepDialog = false
                                    sleeping = false
                                    sleepDeadlineMs = System.currentTimeMillis() + min * 60_000L
                                    sleepRemainingSec = min * 60L
                                    controlsVisible = true
                                },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            ) {
                                Text(label)
                            }
                        }
                    if (sleepDeadlineMs != null) {
                        TextButton(
                            onClick = {
                                sleepDeadlineMs = null
                                sleepRemainingSec = 0L
                                showSleepDialog = false
                            },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                        ) {
                            Text("关闭定时")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showSleepDialog = false },
                    modifier = Modifier
                        .focusRequester(sleepFocus)
                        .tvFocusRing(RoundedCornerShape(12.dp)),
                ) {
                    Text("取消")
                }
            },
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("要离开播放器吗？") },
            text = {
                Text(
                    if (settings.childLockEnabled) {
                        if (pin != null) {
                            "宝宝还在看动画哦。家长离开请输入家长密码。"
                        } else if (isTv) {
                            "宝宝还在看动画哦。家长离开请选择「退出」。"
                        } else {
                            "宝宝还在看动画哦。家长离开请长按下方「长按退出」。"
                        }
                    } else {
                        "宝宝还在看动画哦。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showExitDialog = false },
                    modifier = Modifier
                        .focusRequester(exitFocus)
                        .tvFocusRing(RoundedCornerShape(12.dp)),
                ) {
                    Text("继续观看")
                }
            },
            dismissButton = {
                Row {
                    if (settings.childLockEnabled) {
                        if (pin != null) {
                            TextButton(onClick = {
                                showExitDialog = false
                                showExitPin = true
                            }, modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp))) {
                                Text("家长密码")
                            }
                        } else if (isTv) {
                            TextButton(
                                onClick = {
                                    showExitDialog = false
                                    onExit()
                                },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            ) {
                                Text("退出")
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onLongPress = {
                                                showExitDialog = false
                                                onExit()
                                            },
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text("长按退出", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        TextButton(onClick = {
                            showExitDialog = false
                            onExit()
                        }, modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp))) {
                            Text("退出")
                        }
                    }
                }
            },
        )
    }

    if (showExitPin && pin != null) {
        PinDialog(
            expectedPin = pin,
            title = "家长验证",
            message = "输入密码后退出播放器",
            securityQuestion = settings.securityQuestion,
            securityAnswer = settings.securityAnswer,
            onDismiss = { showExitPin = false },
            onSuccess = {
                showExitPin = false
                showExitDialog = false
                onExit()
            },
            onResetPin = {
                onPinReset()
                showExitPin = false
                showExitDialog = false
                onExit()
            },
            onFactoryReset = onFactoryReset,
        )
    }

    if (showRestPin && pin != null) {
        PinDialog(
            expectedPin = pin,
            title = "家长解锁",
            message = "输入密码后再看 5 分钟",
            securityQuestion = settings.securityQuestion,
            securityAnswer = settings.securityAnswer,
            onDismiss = { showRestPin = false },
            onSuccess = {
                showRestPin = false
                extraAllowance += 300L
                resting = false
                player.play()
            },
            onResetPin = {
                onPinReset()
                showRestPin = false
                extraAllowance += 300L
                resting = false
                player.play()
            },
            onFactoryReset = onFactoryReset,
        )
    }

    if (showLockPin && pin != null) {
        PinDialog(
            expectedPin = pin,
            title = "家长解锁",
            message = "输入密码后解锁屏幕",
            securityQuestion = settings.securityQuestion,
            securityAnswer = settings.securityAnswer,
            onDismiss = { showLockPin = false },
            onSuccess = {
                showLockPin = false
                isLocked = false
            },
            onResetPin = {
                onPinReset()
                showLockPin = false
                isLocked = false
            },
            onFactoryReset = onFactoryReset,
        )
    }

    if (showContinuousPin && pin != null) {
        PinDialog(
            expectedPin = pin,
            title = "家长解锁",
            message = "输入密码后继续观看",
            securityQuestion = settings.securityQuestion,
            securityAnswer = settings.securityAnswer,
            onDismiss = { showContinuousPin = false },
            onSuccess = {
                showContinuousPin = false
                continuousResting = false
                continuousUsed[0] = 0L
                player.play()
            },
            onResetPin = {
                onPinReset()
                showContinuousPin = false
                continuousResting = false
                continuousUsed[0] = 0L
                player.play()
            },
            onFactoryReset = onFactoryReset,
        )
    }
}

@Composable
private fun RestOverlay(
    hasPin: Boolean,
    isTv: Boolean = false,
    title: String = "今天已经看够啦",
    message: String = "让眼睛休息一下，明天再来和小朋友玩吧～",
    showUnlock: Boolean = true,
    onUnlockWithPin: () -> Unit,
    onUnlockByLongPress: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF2C3E50), Color(0xFF1A252F)),
                ),
            )
            .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Text(text = "🌙", fontSize = 68.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 23.sp,
            )
            Spacer(Modifier.height(30.dp))
            if (!showUnlock) {
                // 时间段限制：只能等，不提供解锁入口
            } else if (hasPin) {
                TextButton(onClick = onUnlockWithPin) {
                    Text("家长解锁", color = Color(0xFFFFD27F), fontSize = 15.sp)
                }
            } else {
                Box(
                    modifier = Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(onLongPress = { onUnlockByLongPress() })
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        if (isTv) "按遥控器确定键再解锁 5 分钟" else "长按此处再解锁 5 分钟",
                        color = Color(0xFFFFD27F),
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun LockOverlay(
    hasPin: Boolean,
    isTv: Boolean = false,
    onUnlock: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.002f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { },
                    onLongPress = { onUnlock() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 40.dp)
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isTv) {
                        if (hasPin) "已锁定 · 按确定键输入家长密码" else "已锁定 · 按确定键解锁"
                    } else if (hasPin) {
                        "已锁定 · 长按解锁（需家长密码）"
                    } else {
                        "已锁定 · 长按解锁"
                    },
                    color = Color.White,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun VideoPage(
    item: VideoItem,
    index: Int,
    total: Int,
    thumbnailLoader: ThumbnailLoader,
    showPlayer: Boolean,
    player: ExoPlayer,
    scaleMode: ScaleMode,
    onTap: () -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressEnd: () -> Unit,
) {
    val thumbnail by produceState<Thumbnail?>(
        initialValue = null,
        item.uri,
        item.lastModified,
        item.size,
    ) {
        value = thumbnailLoader.load(item.uri.toString(), item.lastModified, item.size)
    }

    val thumbScale = if (scaleMode == ScaleMode.ZOOM) ContentScale.Crop else ContentScale.Fit

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(player) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                    val releasedBeforeLongPress = withTimeoutOrNull(
                        viewConfiguration.longPressTimeoutMillis,
                    ) {
                        up = waitForUpOrCancellation()
                        true
                    }
                    if (releasedBeforeLongPress == null) {
                        // 长按：2 倍速快放，松手恢复
                        onLongPressStart()
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            onLongPressEnd()
                        }
                    } else if (up != null) {
                        // 等第二下点击，区分单击（控制条）与双击（快进 10 秒）
                        val secondUpPosition = withTimeoutOrNull(
                            viewConfiguration.doubleTapTimeoutMillis,
                        ) {
                            val secondDown = awaitFirstDown(requireUnconsumed = false)
                            if ((secondDown.position - down.position).getDistance() >
                                viewConfiguration.touchSlop
                            ) {
                                null
                            } else {
                                waitForUpOrCancellation()?.position
                            }
                        }
                        if (secondUpPosition != null) {
                            val offset = secondUpPosition
                        val dur = player.duration
                        val maxPos = if (dur > 0) dur else Long.MAX_VALUE
                        val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                        val target = (player.currentPosition + delta).coerceIn(0L, maxPos)
                        player.seekTo(target)
                        } else {
                            onTap()
                        }
                    }
                }
            },
    ) {
        thumbnail?.let { thumb ->
            Image(
                bitmap = thumb.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = thumbScale,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (showPlayer) {
            AndroidView(
                factory = { ctx ->
                    LayoutInflater.from(ctx)
                        .inflate(R.layout.view_player, null) as PlayerView
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = if (scaleMode == ScaleMode.ZOOM) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    // 字幕默认贴在最底下，会被控制条的进度条压住，抬高一些并加描边。
                    view.subtitleView?.apply {
                        setBottomPaddingFraction(0.22f)
                        setStyle(
                            CaptionStyleCompat(
                                android.graphics.Color.WHITE,
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                null,
                            ),
                        )
                    }
                },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)),
                        ),
                    )
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Column {
                    Text(
                        text = item.name.substringBeforeLast('.').ifBlank { item.name },
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${index + 1} / $total",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

internal fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/** 当前小时是否在家长允许的观看时间段内；start/end 为 -1 表示不限制。 */
internal fun isWithinAllowedHours(settings: AppSettings, hour: Int): Boolean {
    val start = settings.allowedStartHour
    val end = settings.allowedEndHour
    if (start < 0 || end < 0 || start == end) return true
    return if (start < end) {
        hour in start until end
    } else {
        // 跨零点，例如 19:00 - 21:00 之外的时间段 21 -> 7
        hour >= start || hour < end
    }
}

/** 按字幕文件后缀给出 media3 需要的 MIME 类型。 */
internal fun subtitleMimeType(uri: String): String {
    return when (uri.substringAfterLast('.', "").lowercase()) {
        "vtt" -> androidx.media3.common.MimeTypes.TEXT_VTT
        "ass", "ssa" -> androidx.media3.common.MimeTypes.TEXT_SSA
        "ttml", "dfxp" -> androidx.media3.common.MimeTypes.APPLICATION_TTML
        else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
    }
}
