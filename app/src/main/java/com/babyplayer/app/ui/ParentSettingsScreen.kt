package com.babyplayer.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.babyplayer.app.data.AppSettings
import com.babyplayer.app.data.LoopMode
import com.babyplayer.app.data.ScaleMode
import com.babyplayer.app.data.SortMode
import com.babyplayer.app.data.ThumbnailLoader
import com.babyplayer.app.distance.GuardUiState
import com.babyplayer.app.update.UpdateInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 家长设置页：缩放、音量上限、每日时长、儿童锁、家长密码、今日用量。
 * 所有修改即时保存。使用 LazyColumn，只有屏幕内的卡片会被组合。
 */
@Composable
fun ParentSettingsScreen(
    settings: AppSettings,
    usedSecondsToday: Long,
    totalWatchSeconds: Long,
    onSetEyeCare: (Boolean) -> Unit,
    onSetScaleMode: (ScaleMode) -> Unit,
    onSetLoopMode: (LoopMode) -> Unit,
    onSetSwipeUpNext: (Boolean) -> Unit,
    onSetVolumeLimit: (Int) -> Unit,
    onSetDailyLimit: (Int) -> Unit,
    onSetContinuousRest: (Int) -> Unit,
    onSetChildLock: (Boolean) -> Unit,
    onSetPin: (String?, String?, String?) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetMonoAudio: (Boolean) -> Unit,
    onSetLimitLoudness: (Boolean) -> Unit,
    onSetKeepPlayingScreenOff: (Boolean) -> Unit,
    onSetAllowedHours: (Int, Int) -> Unit,
    onSetGroupBySeries: (Boolean) -> Unit,
    onSetSortMode: (SortMode) -> Unit,
    onSetAutoSubtitle: (Boolean) -> Unit,
    onSetWakeWordEnabled: (Boolean) -> Unit,
    onSetWakeWord: (String) -> Unit,
    onAddProfile: (String) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onRemoveProfile: (String) -> Unit,
    onSetActiveProfile: (String) -> Unit,
    onResetUsage: () -> Unit,
    onFactoryReset: () -> Unit,
    remoteRunning: Boolean = false,
    remotePort: Int = 0,
    remoteError: String? = null,
    remoteAddresses: List<String> = emptyList(),
    onSetRemoteEnabled: (Boolean) -> Unit = {},
    onRegenerateRemoteCode: () -> Unit = {},
    onSetDistanceGuardEnabled: (Boolean) -> Unit = {},
    onSetDistanceGuardThresholdCm: (Int) -> Unit = {},
    onSetDistanceGuardHoldSeconds: (Int) -> Unit = {},
    guardState: GuardUiState = GuardUiState(),
    appVersionName: String = "",
    updateChecking: Boolean = false,
    updateMessage: String? = null,
    availableUpdate: UpdateInfo? = null,
    updateDownloading: Boolean = false,
    updateProgress: Int = 0,
    onCheckUpdate: () -> Unit = {},
    onOpenUpdate: (String) -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onSkipUpdate: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    var showSetPin by remember { mutableStateOf(false) }
    var showFactoryReset by remember { mutableStateOf(false) }
    val isTv = rememberIsTv()
    val backFocus = remember { FocusRequester() }
    val context = LocalContext.current
    var cameraGranted by remember { mutableStateOf(hasCameraPermission(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> cameraGranted = granted }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationGranted = granted }
    val guardLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(guardLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = hasCameraPermission(context)
                overlayGranted = Settings.canDrawOverlays(context)
                notificationGranted = hasNotificationPermission(context)
            }
        }
        guardLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { guardLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        if (isTv) {
            delay(250)
            runCatching { backFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFFF3DC), Color(0xFFFFE3EC))),
            ),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
                .systemBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 20.dp,
                vertical = 12.dp,
            ),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .focusRequester(backFocus)
                            .tvFocusRing(RoundedCornerShape(50)),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = WarmBrown,
                        )
                    }
                    Text(
                        "家长设置",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = WarmBrown,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // 画面缩放
            item(key = "scale") {
                SectionCard("画面缩放") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChoiceChip(
                            label = "适应画面",
                            selected = settings.scaleMode == ScaleMode.FIT,
                            onClick = { onSetScaleMode(ScaleMode.FIT) },
                        )
                        ChoiceChip(
                            label = "裁剪铺满",
                            selected = settings.scaleMode == ScaleMode.ZOOM,
                            onClick = { onSetScaleMode(ScaleMode.ZOOM) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (settings.scaleMode == ScaleMode.FIT) {
                            "完整显示动画，两侧或上下可能留黑边。"
                        } else {
                            "铺满整个屏幕，会裁掉画面边缘一点点。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 循环播放：关闭 / 单集循环 / 列表循环
            item(key = "loop") {
                SectionCard("循环播放") {
                    val options = listOf(
                        LoopMode.OFF to "关闭",
                        LoopMode.ONE to "单集循环",
                        LoopMode.ALL to "列表循环",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        options.forEach { (mode, label) ->
                            ChoiceChip(
                                label = label,
                                selected = settings.loopMode == mode,
                                onClick = { onSetLoopMode(mode) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (settings.loopMode) {
                            LoopMode.OFF -> "当前：播完最后一集就停下。"
                            LoopMode.ONE -> "当前：同一集反复播放，适合宝宝最爱的一集。"
                            LoopMode.ALL -> "当前：全部动画播完会自动回到第一个继续播。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 上下滑动方向
            item(key = "swipe") {
                SectionCard("上下滑动方向") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChoiceChip(
                            label = "上滑看下一个",
                            selected = settings.swipeUpIsNext,
                            onClick = { onSetSwipeUpNext(true) },
                        )
                        ChoiceChip(
                            label = "下滑看下一个",
                            selected = !settings.swipeUpIsNext,
                            onClick = { onSetSwipeUpNext(false) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (settings.swipeUpIsNext) {
                            "上滑 = 下一个，下滑 = 上一个。"
                        } else {
                            "下滑 = 下一个，上滑 = 上一个。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 音量上限
            item(key = "volume") {
                SectionCard("音量上限（护耳）") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .tvFocusRing(RoundedCornerShape(12.dp))
                            .clickable { onSetEyeCare(!settings.eyeCareMode) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("最大音量", fontSize = 15.sp, color = Color(0xFF4E342E))
                        Text(
                            "${settings.volumeLimitPercent}%",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SunOrange,
                        )
                    }
                    Slider(
                        value = settings.volumeLimitPercent.toFloat(),
                        onValueChange = { onSetVolumeLimit(it.roundToInt()) },
                        valueRange = 30f..100f,
                        steps = 13,
                        colors = SliderDefaults.colors(
                            thumbColor = SunOrange,
                            activeTrackColor = SunOrange,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusRing(RoundedCornerShape(12.dp)),
                    )
                    Text(
                        "限制播放器的最大音量，保护宝宝听力，默认 70%。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 每日观看时长
            item(key = "daily_limit") {
                SectionCard("每日观看时长") {
                    val options = listOf(
                        0 to "不限",
                        15 to "15分",
                        30 to "30分",
                        45 to "45分",
                        60 to "1小时",
                        90 to "1.5小时",
                        120 to "2小时",
                    )
                    FlowRowOfChips(
                        options = options,
                        selectedMinutes = settings.dailyLimitMinutes,
                        onSelect = onSetDailyLimit,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "今日已观看 ${formatDuration(usedSecondsToday)}",
                            fontSize = 14.sp,
                            color = Color(0xFF4E342E),
                        )
                        TextButton(modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)), onClick = onResetUsage) {
                            Text("重置今日", color = SoftBrown)
                        }
                    }
                    Text(
                        if (settings.dailyLimitMinutes == 0) {
                            "当前不限制观看时长。"
                        } else {
                            "看满 ${settings.dailyLimitMinutes} 分钟后会暂停并提示休息，需要家长解锁才能继续。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 观看报告
            item(key = "report") {
                SectionCard("观看报告") {
                    Text("今日已看：${formatDuration(usedSecondsToday)}", fontSize = 15.sp, color = Color(0xFF4E342E))
                    Spacer(Modifier.height(6.dp))
                    Text("累计已看：${formatDuration(totalWatchSeconds)}", fontSize = 15.sp, color = Color(0xFF4E342E))
                    Spacer(Modifier.height(6.dp))
                    Text("记录宝宝用这个播放器的总观看时长，帮助家长了解使用情况。", fontSize = 13.sp, color = SoftBrown)
                }
            }

            // 护眼暖色模式
            item(key = "eye_care") {
                SectionCard("护眼暖色模式") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("画面调暖、减少蓝光", fontSize = 15.sp, color = Color(0xFF4E342E))
                            Text("开启后画面偏暖，睡前观看更护眼。", fontSize = 13.sp, color = SoftBrown)
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = settings.eyeCareMode,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = SunOrange,
                            ),
                        )
                    }
                }
            }

            // 连续观看提醒
            item(key = "continuous_rest") {
                SectionCard("连续观看提醒（护眼）") {
                    val options = listOf(
                        0 to "不限",
                        10 to "10分",
                        15 to "15分",
                        20 to "20分",
                        30 to "30分",
                    )
                    FlowRowOfChips(
                        options = options,
                        selectedMinutes = settings.continuousRestMinutes,
                        onSelect = onSetContinuousRest,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (settings.continuousRestMinutes == 0) {
                            "当前不提醒，连续看多久都不会自动暂停。"
                        } else {
                            "连续看满 ${settings.continuousRestMinutes} 分钟后会暂停，提示宝宝休息眼睛（休息后再看会重新计时）。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 播放速度
            item(key = "speed") {
                SectionCard("播放速度") {
                    val options = listOf(0.75f to "0.75×", 1f to "1×", 1.25f to "1.25×", 1.5f to "1.5×")
                    options.chunked(2).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowItems.forEach { (speed, label) ->
                                ChoiceChip(
                                    label = label,
                                    selected = kotlin.math.abs(settings.playbackSpeed - speed) < 0.01f,
                                    onClick = { onSetPlaybackSpeed(speed) },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        "节奏慢一点宝宝更容易跟上；调快可以让长动画短一些。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 声音细节
            item(key = "sound") {
                SectionCard("声音细节") {
                    SwitchRow(
                        title = "单声道输出",
                        subtitle = "左右声道合成一路，用单边耳机或小喇叭时更清楚。",
                        checked = settings.monoAudio,
                        onCheckedChange = onSetMonoAudio,
                    )
                    Spacer(Modifier.height(10.dp))
                    SwitchRow(
                        title = "突发音量压制",
                        subtitle = "广告或片头突然变响时自动压低，保护宝宝耳朵。",
                        checked = settings.limitLoudness,
                        onCheckedChange = onSetLimitLoudness,
                    )
                    Spacer(Modifier.height(10.dp))
                    SwitchRow(
                        title = "熄屏继续播放",
                        subtitle = "关上屏幕后声音继续，适合睡前只听不看。",
                        checked = settings.keepPlayingWhenScreenOff,
                        onCheckedChange = onSetKeepPlayingScreenOff,
                    )
                }
            }

            // 允许观看的时间段
            item(key = "allowed_hours") {
                SectionCard("允许观看的时间段") {
                    val start = settings.allowedStartHour
                    val end = settings.allowedEndHour
                    Text(
                        if (start < 0 || end < 0) "当前：不限制时间" else "当前：$start:00 - $end:00",
                        fontSize = 15.sp,
                        color = Color(0xFF4E342E),
                    )
                    Spacer(Modifier.height(8.dp))
                    val ranges = listOf(
                        Triple(-1, -1, "不限制"),
                        Triple(7, 9, "7-9点"),
                        Triple(8, 11, "8-11点"),
                        Triple(9, 12, "9-12点"),
                        Triple(15, 18, "15-18点"),
                        Triple(18, 20, "18-20点"),
                        Triple(19, 21, "19-21点"),
                        Triple(20, 22, "20-22点"),
                    )
                    // 时间段标签比时长选项长，一行放 4 个会被挤成竖排文字，改成 3 个一行
                    ranges.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { (s, e, label) ->
                                ChoiceChip(
                                    label = label,
                                    selected = start == s && end == e,
                                    onClick = { onSetAllowedHours(s, e) },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        if (start < 0 || end < 0) {
                            "开启后，只在设定的时间段内能看动画，其它时间会提示宝宝休息。"
                        } else {
                            "每天 $start:00 - $end:00 之外的时间，播放器会暂停并提示宝宝休息。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 儿童锁
            item(key = "child_lock") {
                SectionCard("儿童锁") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .tvFocusRing(RoundedCornerShape(12.dp))
                            .clickable { onSetChildLock(!settings.childLockEnabled) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("锁住返回键", fontSize = 15.sp, color = Color(0xFF4E342E))
                            Text(
                                "开启后，宝宝按返回不会直接退出播放，需要长按或家长密码才能离开。",
                                fontSize = 13.sp,
                                color = SoftBrown,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = settings.childLockEnabled,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = SunOrange,
                            ),
                        )
                    }
                }
            }

            // 宝宝档案
            item(key = "profiles") {
                SectionCard("宝宝档案") {
                    settings.profiles.forEach { profile ->
                        val active = profile.id == settings.activeProfileId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = (if (active) "✅ " else "👶 ") + profile.name,
                                fontSize = 15.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = Color(0xFF4E342E),
                                modifier = Modifier.weight(1f),
                            )
                            if (!active) {
                                TextButton(
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                    onClick = { onSetActiveProfile(profile.id) },
                                ) {
                                    Text("切换", color = SunOrange, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (profile.id != "default") {
                                TextButton(
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                    onClick = { onRemoveProfile(profile.id) },
                                ) {
                                    Text("删除", color = SoftBrown)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    var newName by remember { mutableStateOf("") }
                    var renaming by remember { mutableStateOf(false) }
                    if (renaming) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newName,
                                onValueChange = { newName = it.take(12) },
                                singleLine = true,
                                label = { Text("宝宝名字") },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                onClick = {
                                    if (newName.isNotBlank()) {
                                        onAddProfile(newName.trim())
                                        newName = ""
                                        renaming = false
                                    }
                                },
                            ) {
                                Text("保存", color = SunOrange, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        TextButton(
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            onClick = { renaming = true },
                        ) {
                            Text("+ 添加宝宝档案", color = SoftBrown)
                        }
                    }
                    Text(
                        "每个宝宝有各自的观看时长和上次看到哪里，切换后互不影响。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 系列自动分组
            item(key = "series") {
                SectionCard("系列自动分组") {
                    SwitchRow(
                        title = "按系列归并同名动画",
                        subtitle = "开启后，像「小猪佩奇 01」「小猪佩奇 02」这样的文件会在播放列表里归到同一部动画下。",
                        checked = settings.groupBySeries,
                        onCheckedChange = onSetGroupBySeries,
                    )
                }
            }

            // 动画排序方式
            item(key = "sort_mode") {
                SectionCard("动画排序方式") {
                    val options = listOf(
                        SortMode.NAME to "按名称",
                        SortMode.NEWEST to "最新在前",
                        SortMode.OLDEST to "最早在前",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        options.forEach { (mode, label) ->
                            ChoiceChip(
                                label = label,
                                selected = settings.sortMode == mode,
                                onClick = { onSetSortMode(mode) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (settings.sortMode) {
                            SortMode.NAME -> "当前：按名称自然排序，「第2集」排在「第10集」前面。"
                            SortMode.NEWEST -> "当前：最近放进文件夹的排在前面，新下的动画一眼就能看到。"
                            SortMode.OLDEST -> "当前：最早的排在前面，适合按下载顺序从头看。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 字幕
            item(key = "subtitle") {
                SectionCard("字幕") {
                    SwitchRow(
                        title = "自动加载同名字幕",
                        subtitle = "文件夹里如果有和视频同名的 .srt / .vtt / .ass 字幕，播放时会自动显示。",
                        checked = settings.autoSubtitle,
                        onCheckedChange = onSetAutoSubtitle,
                    )
                }
            }

            // 语音唤醒词
            item(key = "wake_word") {
                SectionCard("语音唤醒词") {
                    SwitchRow(
                        title = "先说唤醒词再下命令",
                        subtitle = "开启后，要先说唤醒词（默认「小宝宝」），再说「下一个」之类的口令，避免电视里的声音误触发。",
                        checked = settings.wakeWordEnabled,
                        onCheckedChange = onSetWakeWordEnabled,
                    )
                    if (settings.wakeWordEnabled) {
                        var wordDraft by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = wordDraft,
                                onValueChange = { wordDraft = it.take(8) },
                                singleLine = true,
                                label = { Text("唤醒词") },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (wordDraft.isNotBlank()) onSetWakeWord(wordDraft.trim())
                                },
                            ) {
                                Text("保存", color = SunOrange, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            "当前唤醒词：「${settings.wakeWord}」，说完后 8 秒内可以直接下命令。",
                            fontSize = 13.sp,
                            color = SoftBrown,
                        )
                    }
                }
            }

            // 局域网手机遥控
            item(key = "lan_remote") {
                SectionCard("局域网手机遥控") {
                    SwitchRow(
                        title = "允许手机遥控本设备",
                        subtitle = "手机连同一个 Wi-Fi，用浏览器打开下方地址，即可暂停、切换上一个/下一个、调音量",
                        checked = settings.remoteEnabled,
                        onCheckedChange = onSetRemoteEnabled,
                    )
                    if (settings.remoteEnabled) {
                        Spacer(Modifier.height(8.dp))
                        if (remoteRunning) {
                            Text("遥控地址（手机浏览器打开）", fontSize = 13.sp, color = SoftBrown)
                            val portText = if (remotePort > 0) remotePort.toString() else "8765"
                            val addresses = if (remoteAddresses.isEmpty()) {
                                listOf("设备当前没有连上 Wi-Fi")
                            } else {
                                remoteAddresses
                            }
                            addresses.forEach { ip ->
                                Text(
                                    "http://$ip:$portText",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SunOrange,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "遥控码：${settings.remoteCode}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = WarmBrown,
                            )
                            Text(
                                "手机打开地址后输入遥控码即可连接。手机遥控不会超过「音量上限（护耳）」里设置的音量。",
                                fontSize = 13.sp,
                                color = SoftBrown,
                            )
                        } else {
                            Text(
                                remoteError ?: "遥控服务正在启动…",
                                fontSize = 13.sp,
                                color = Color(0xFFD84315),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = onRegenerateRemoteCode) {
                            Text("更换遥控码", color = SunOrange, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 距离保护
            item(key = "distance_guard") {
                SectionCard("距离保护") {
                    SwitchRow(
                        title = "开启距离保护",
                        subtitle = "播放动画时用前置摄像头检测距离，孩子凑近屏幕会自动黑屏；家长长按黑屏画面可停止保护",
                        checked = settings.distanceGuardEnabled,
                        onCheckedChange = onSetDistanceGuardEnabled,
                    )
                    if (settings.distanceGuardEnabled) {
                        Spacer(Modifier.height(10.dp))
                        PermissionRow(
                            title = "相机权限",
                            granted = cameraGranted,
                            onGrant = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                        )
                        PermissionRow(
                            title = "悬浮窗权限",
                            granted = overlayGranted,
                            onGrant = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}"),
                                        ),
                                    )
                                }
                            },
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            PermissionRow(
                                title = "通知权限",
                                granted = notificationGranted,
                                onGrant = {
                                    notificationLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    )
                                },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "触发距离：${settings.distanceGuardThresholdCm} 厘米",
                            fontSize = 15.sp,
                            color = Color(0xFF4E342E),
                        )
                        Slider(
                            value = settings.distanceGuardThresholdCm.toFloat(),
                            onValueChange = {
                                onSetDistanceGuardThresholdCm(
                                    (it / 5f).roundToInt() * 5,
                                )
                            },
                            valueRange = 20f..300f,
                            steps = 55,
                            colors = SliderDefaults.colors(
                                thumbColor = SunOrange,
                                activeTrackColor = SunOrange,
                            ),
                        )
                        Text(
                            "孩子脸部距离小于该值时开始黑屏；需拉开约 10 厘米并保持 1 秒后恢复。",
                            fontSize = 13.sp,
                            color = SoftBrown,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "长按停止时间：${settings.distanceGuardHoldSeconds} 秒",
                            fontSize = 15.sp,
                            color = Color(0xFF4E342E),
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRowOfChips(
                            options = (2..10).map { it to "${it} 秒" },
                            selectedMinutes = settings.distanceGuardHoldSeconds,
                            onSelect = onSetDistanceGuardHoldSeconds,
                        )
                        Text(
                            "黑屏期间需持续按住画面的时长，设置得越长，孩子越不容易误触关闭保护。",
                            fontSize = 13.sp,
                            color = SoftBrown,
                        )
                        Spacer(Modifier.height(8.dp))
                        val guardStatus = when {
                            guardState.error != null -> "保护已停止：${guardState.error}"
                            guardState.blocked -> "孩子距离过近，屏幕已变黑"
                            guardState.running && guardState.distanceCm != null ->
                                "正在保护 · 当前约 ${guardState.distanceCm} 厘米"
                            guardState.running -> "正在保护 · 正在寻找人脸…"
                            !cameraGranted || !overlayGranted -> "请先授予相机和悬浮窗权限"
                            else -> "进入播放页后开始保护"
                        }
                        Text(
                            guardStatus,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (guardState.error != null) Color(0xFFD84315) else WarmBrown,
                        )
                    }
                }
            }

            // 家长密码
            item(key = "pin") {
                SectionCard("家长密码") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (settings.parentPin == null) "当前：未设置" else "当前：已设置",
                            fontSize = 15.sp,
                            color = Color(0xFF4E342E),
                        )
                        Row {
                            if (settings.parentPin != null) {
                                TextButton(modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)), onClick = { onSetPin(null, null, null) }) {
                                    Text("清除", color = SoftBrown)
                                }
                            }
                            TextButton(modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)), onClick = { showSetPin = true }) {
                                Text(
                                    if (settings.parentPin == null) "设置密码" else "修改密码",
                                    color = SunOrange,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    Text(
                        "设置密码后，进入家长设置、退出播放器时都需要输入密码。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                    Text(
                        if (settings.securityQuestion != null) {
                            "密保问题：${settings.securityQuestion}（忘记密码时在验证弹窗点「忘记密码？」找回）"
                        } else {
                            "还没有设置密保问题，忘记密码时只能恢复出厂；点「修改密码」可以补上。"
                        },
                        fontSize = 13.sp,
                        color = SoftBrown,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)), onClick = { showFactoryReset = true }) {
                            Text("恢复出厂设置", color = Color(0xFFD84315), fontSize = 13.sp)
                        }
                    }
                }
            }

            // 封面缓存
            item(key = "cache") {
                SectionCard("封面缓存") {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    val loader = remember(context) { ThumbnailLoader.get(context) }
                    var cacheSize by remember { mutableStateOf(0L) }
                    LaunchedEffect(Unit) { cacheSize = loader.diskCacheSize() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "已占用 ${formatBytes(cacheSize)}",
                            fontSize = 15.sp,
                            color = Color(0xFF4E342E),
                        )
                        TextButton(modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)), onClick = {
                            scope.launch {
                                loader.clearDiskCache()
                                cacheSize = loader.diskCacheSize()
                            }
                        }) {
                            Text("清理", color = SunOrange, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        "首页封面会缓存在手机里，动画变多后占空间可以清理一下，下次进首页会重新生成。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                }
            }

            // 关于与更新
            item(key = "about") {
                SectionCard("关于与更新") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "当前版本 v${appVersionName.ifBlank { "—" }}",
                            fontSize = 15.sp,
                            color = Color(0xFF4E342E),
                        )
                        TextButton(
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            enabled = !updateChecking,
                            onClick = onCheckUpdate,
                        ) {
                            Text(
                                if (updateChecking) "检查中…" else "检查更新",
                                color = SunOrange,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (availableUpdate != null) {
                        Text(
                            "发现新版本 v${availableUpdate.versionName}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE8590C),
                        )
                        if (availableUpdate.notes.isNotBlank()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFFBF7F0),
                            ) {
                                MarkdownText(
                                    markdown = availableUpdate.notes,
                                    modifier = Modifier.padding(12.dp),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        if (updateMessage != null) {
                            Text(
                                updateMessage,
                                fontSize = 13.sp,
                                color = if (updateDownloading) SunOrange else SoftBrown,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                enabled = !updateDownloading,
                                onClick = { onSkipUpdate(availableUpdate.versionName) },
                            ) {
                                Text("忽略这个版本", color = SoftBrown, fontSize = 13.sp)
                            }
                            if (availableUpdate.apkUrl != null) {
                                TextButton(
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                    enabled = !updateDownloading,
                                    onClick = onDownloadUpdate,
                                ) {
                                    Text(
                                        if (updateDownloading) {
                                            "下载中 $updateProgress%"
                                        } else {
                                            "下载并安装"
                                        },
                                        color = SunOrange,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                TextButton(
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                    onClick = { onOpenUpdate(availableUpdate.releaseUrl) },
                                ) {
                                    Text("打开发布页", color = SunOrange, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Text(
                            updateMessage ?: "启动时会自动检查新版本，有新功能会在这里提示。",
                            fontSize = 13.sp,
                            color = SoftBrown,
                        )
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showSetPin) {
        SetPinDialog(
            initialQuestion = settings.securityQuestion,
            onDismiss = { showSetPin = false },
            onSave = { pin, question, answer ->
                onSetPin(pin, question, answer)
                showSetPin = false
            },
        )
    }

    if (showFactoryReset) {
        ConfirmPinDialog(
            title = "恢复出厂设置",
            message = "将清空所有设置、播放记录、观看时长和文件夹列表，且无法恢复。\n确定要清空吗？",
            expectedPin = settings.parentPin,
            confirmText = "清空并重置",
            onDismiss = { showFactoryReset = false },
            onConfirm = {
                showFactoryReset = false
                onFactoryReset()
            },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.9f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = WarmBrown,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        // 单选芯片被 Row 挤窄时文字会竖排，限制单行并省略，保持一排整齐
        label = { Text(label, fontSize = 14.sp, maxLines = 1, softWrap = false) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = SunOrange,
            selectedLabelColor = Color.White,
        ),
        modifier = modifier.tvFocusRing(RoundedCornerShape(50)),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .tvFocusRing(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = Color(0xFF4E342E))
            Text(subtitle, fontSize = 13.sp, color = SoftBrown)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = SunOrange,
            ),
        )
    }
}

@Composable
private fun FlowRowOfChips(
    options: List<Pair<Int, String>>,
    selectedMinutes: Int,
    onSelect: (Int) -> Unit,
) {
    // 简单的两行换行布局，避免依赖实验性 FlowRow。
    options.chunked(4).forEach { rowItems ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            rowItems.forEach { (minutes, label) ->
                ChoiceChip(
                    label = label,
                    selected = selectedMinutes == minutes,
                    onClick = { onSelect(minutes) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

private fun formatDuration(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return if (m > 0) "${m} 分 ${s} 秒" else "${s} 秒"
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onGrant: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 14.sp, color = Color(0xFF4E342E))
        if (granted) {
            Text("已授权", fontSize = 13.sp, color = Color(0xFF2E7D32))
        } else {
            TextButton(onClick = onGrant) {
                Text("去授权", color = SunOrange, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

private fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
