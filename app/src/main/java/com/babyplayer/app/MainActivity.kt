package com.babyplayer.app

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.babyplayer.app.ui.BabyPlayerTheme
import com.babyplayer.app.ui.HomeScreen
import com.babyplayer.app.ui.ParentSettingsScreen
import com.babyplayer.app.ui.PinDialog
import com.babyplayer.app.ui.PlayerScreen
import com.babyplayer.app.ui.RemoteScreen
import com.babyplayer.app.distance.DistanceGuardPrefs
import com.babyplayer.app.distance.GuardRuntime
import com.babyplayer.app.distance.GuardService
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            BabyPlayerTheme {
                BabyPlayerApp()
            }
        }
    }
}

@Composable
private fun BabyPlayerApp() {
    val viewModel: MainViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf("home") }
    var gateForSettings by rememberSaveable { mutableStateOf(false) }

    val today = LocalDate.now().toString()
    val usedToday = if (state.usage.date == today) state.usage.seconds else 0L

    // 距离保护：把家长设置同步给摄像头服务，并只在播放页且有权限时运行
    val guardEnabled = state.settings.distanceGuardEnabled
    val guardThresholdCm = state.settings.distanceGuardThresholdCm
    val guardHoldSeconds = state.settings.distanceGuardHoldSeconds
    val guardState by GuardRuntime.state.collectAsStateWithLifecycle()
    LaunchedEffect(guardThresholdCm, guardHoldSeconds) {
        val prefs = DistanceGuardPrefs(context)
        prefs.distanceThresholdCm = guardThresholdCm
        prefs.holdToStopSeconds = guardHoldSeconds
    }
    DisposableEffect(guardEnabled, screen, state.videos.isNotEmpty()) {
        val hasCamera = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        val canRun = guardEnabled && screen == "player" && state.videos.isNotEmpty() &&
            hasCamera && Settings.canDrawOverlays(context)
        if (canRun) {
            GuardService.start(context)
        } else {
            GuardService.stop(context)
        }
        onDispose { GuardService.stop(context) }
    }

    // 用浏览器打开 Release 页 / APK 下载地址；打不开时给个提示，避免点了没反应
    val openUpdateUrl: (String) -> Unit = { url ->
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.isSuccess
        if (!opened) Toast.makeText(context, "无法打开浏览器，请手动访问 GitHub 下载", Toast.LENGTH_LONG).show()
    }

    // 首页「去更新」的下载进度、权限提示与失败原因也要弹出提示，避免点了没反应
    var lastUpdateToast by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(state.updateMessage) {
        val msg = state.updateMessage
        // 下载进度会每 250ms 刷新一次，只显示在页面内，不再反复弹 Toast
        if (screen == "home" && !viewModel.state.value.updateDownloading &&
            !msg.isNullOrBlank() && msg != lastUpdateToast
        ) {
            lastUpdateToast = msg
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    // 每次启动 / 回到前台都重新扫描文件夹，自动发现新增的动画
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && screen == "home") {
                viewModel.onForeground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val selectedFolders = state.folders.filter { folder ->
        state.selectedFolderUris.isEmpty() || folder.uri.toString() in state.selectedFolderUris
    }.ifEmpty { state.folders }
    val playlistTitle = when {
        selectedFolders.size <= 1 -> selectedFolders.firstOrNull()?.name.orEmpty()
        selectedFolders.size == state.folders.size -> "播放列表 · ${selectedFolders.size} 个文件夹"
        else -> "播放列表 · 已选 ${selectedFolders.size} 个目录"
    }

    when {
        screen == "player" && state.videos.isNotEmpty() -> {
            PlayerScreen(
                videos = state.videos,
                folderName = playlistTitle,
                startIndex = state.startIndex,
                startPositionMs = state.startPositionMs,
                settings = state.settings,
                usedSecondsToday = usedToday,
                onProgress = viewModel::saveProgress,
                onUsage = { seconds -> viewModel.addUsageSeconds(seconds) },
                onExit = { screen = "home" },
                onPinReset = { viewModel.setParentPin(null, null, null) },
                onFactoryReset = {
                    viewModel.factoryReset()
                    screen = "home"
                },
                onSetLoopMode = { viewModel.setLoopMode(it) },
            )
        }

        screen == "settings" -> {
            BackHandler { screen = "home" }
            ParentSettingsScreen(
                settings = state.settings,
                usedSecondsToday = usedToday,
                totalWatchSeconds = state.totalWatchSeconds,
                onSetEyeCare = { viewModel.setEyeCareMode(it) },
                onSetScaleMode = { viewModel.setScaleMode(it) },
                onSetLoopMode = { viewModel.setLoopMode(it) },
                onSetSwipeUpNext = { viewModel.setSwipeUpIsNext(it) },
                onSetVolumeLimit = { viewModel.setVolumeLimitPercent(it) },
                onSetDailyLimit = { viewModel.setDailyLimitMinutes(it) },
                onSetContinuousRest = { viewModel.setContinuousRestMinutes(it) },
                onSetChildLock = { viewModel.setChildLockEnabled(it) },
                onSetPin = { pin, question, answer ->
                    viewModel.setParentPin(pin, question, answer)
                },
                onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                onSetMonoAudio = { viewModel.setMonoAudio(it) },
                onSetLimitLoudness = { viewModel.setLimitLoudness(it) },
                onSetKeepPlayingScreenOff = { viewModel.setKeepPlayingScreenOff(it) },
                onSetAllowedHours = { s, e -> viewModel.setAllowedHours(s, e) },
                onSetGroupBySeries = { viewModel.setGroupBySeries(it) },
                onSetSortMode = { viewModel.setSortMode(it) },
                onSetAutoSubtitle = { viewModel.setAutoSubtitle(it) },
                onSetWakeWordEnabled = { viewModel.setWakeWordEnabled(it) },
                onSetWakeWord = { viewModel.setWakeWord(it) },
                onAddProfile = { viewModel.addProfile(it) },
                onRenameProfile = { id, name -> viewModel.renameProfile(id, name) },
                onRemoveProfile = { viewModel.removeProfile(it) },
                onSetActiveProfile = { viewModel.setActiveProfile(it) },
                onResetUsage = { viewModel.resetTodayUsage() },
                onFactoryReset = {
                    viewModel.factoryReset()
                    screen = "home"
                },
                remoteRunning = state.remoteRunning,
                remotePort = state.remotePort,
                remoteError = state.remoteError,
                remoteAddresses = state.remoteAddresses,
                onSetRemoteEnabled = { viewModel.setRemoteEnabled(it) },
                onRegenerateRemoteCode = { viewModel.regenerateRemoteCode() },
                onSetDistanceGuardEnabled = { viewModel.setDistanceGuardEnabled(it) },
                onSetDistanceGuardThresholdCm = { viewModel.setDistanceGuardThresholdCm(it) },
                onSetDistanceGuardHoldSeconds = { viewModel.setDistanceGuardHoldSeconds(it) },
                guardState = guardState,
                appVersionName = state.appVersionName,
                updateChecking = state.updateChecking,
                updateMessage = state.updateMessage,
                availableUpdate = state.availableUpdate,
                updateDownloading = state.updateDownloading,
                updateProgress = state.updateProgress,
                onCheckUpdate = { viewModel.checkForUpdate(manual = true) },
                onOpenUpdate = openUpdateUrl,
                onDownloadUpdate = { viewModel.downloadUpdate() },
                onSkipUpdate = { viewModel.skipUpdateVersion(it) },
                onBack = { screen = "home" },
            )
        }

        screen == "remote" -> {
            BackHandler { screen = "home" }
            RemoteScreen(
                excludeId = state.remoteInstanceId,
                onBack = { screen = "home" },
            )
        }

        else -> {
            HomeScreen(
                state = state,
                onFolderPicked = viewModel::addFolder,
                onRemoveFolder = viewModel::removeFolder,
                onRemoveAllFolders = viewModel::removeAllFolders,
                onToggleFolder = viewModel::toggleFolderSelection,
                onSelectAllFolders = viewModel::selectAllFolders,
                onStartWatching = { screen = "player" },
                onRescan = viewModel::rescan,
                onPlayAt = { index ->
                    viewModel.playAt(index)
                    screen = "player"
                },
                onOpenSettings = {
                    if (state.settings.parentPin != null) {
                        gateForSettings = true
                    } else {
                        screen = "settings"
                    }
                },
                onOpenRemote = { screen = "remote" },
                onOpenUpdate = openUpdateUrl,
                onDownloadUpdate = { viewModel.downloadUpdate() },
                onSkipUpdate = { viewModel.skipUpdateVersion(it) },
                updateMessage = state.updateMessage,
                updateDownloading = state.updateDownloading,
                updateProgress = state.updateProgress,
            )
        }
    }

    val pin = state.settings.parentPin
    if (gateForSettings && pin != null) {
        PinDialog(
            expectedPin = pin,
            securityQuestion = state.settings.securityQuestion,
            securityAnswer = state.settings.securityAnswer,
            onDismiss = { gateForSettings = false },
            onSuccess = {
                gateForSettings = false
                screen = "settings"
            },
            onResetPin = {
                viewModel.setParentPin(null, null, null)
                gateForSettings = false
                screen = "settings"
                Toast.makeText(context, "家长密码已重置，请重新设置", Toast.LENGTH_LONG).show()
            },
            onFactoryReset = {
                viewModel.factoryReset()
                gateForSettings = false
                screen = "home"
                Toast.makeText(context, "已恢复出厂设置", Toast.LENGTH_LONG).show()
            },
        )
    }
}
