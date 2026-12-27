package com.babyplayer.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babyplayer.remote.DiscoveredDevice
import com.babyplayer.remote.LanDiscovery
import com.babyplayer.remote.LanRemoteClient
import com.babyplayer.remote.RemoteCallResult
import com.babyplayer.remote.RemoteCommand
import com.babyplayer.remote.RemoteState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App 端遥控器：自动发现同一 Wi-Fi 下开启了局域网遥控的宝宝播放器，
 * 输入一次遥控码后即可像 Web 遥控页面一样控制播放。Web 端不受影响。
 */
@Composable
fun RemoteScreen(
    excludeId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) {
        context.getSharedPreferences("babyplayer_remote_client", Context.MODE_PRIVATE)
    }

    var devices by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    var searching by remember { mutableStateOf(true) }
    var searchNonce by remember { mutableStateOf(0) }
    var connecting by remember { mutableStateOf(false) }
    var searchHint by remember { mutableStateOf("正在用局域网广播搜索…") }
    var localNets by remember { mutableStateOf<List<String>>(emptyList()) }
    var manualOpen by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }

    var activeDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var activeClient by remember { mutableStateOf<LanRemoteClient?>(null) }
    var state by remember { mutableStateOf(RemoteState()) }
    var statusText by remember { mutableStateOf("正在搜索…") }
    var statusOnline by remember { mutableStateOf(false) }

    var codeDialogDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var codeInput by remember { mutableStateOf("") }
    var gateError by remember { mutableStateOf<String?>(null) }

    var savedCode by remember { mutableStateOf(prefs.getString("code", "").orEmpty()) }
    var savedDeviceId by remember { mutableStateOf(prefs.getString("device_id", "").orEmpty()) }

    var draggingSeek by remember { mutableStateOf<Float?>(null) }
    var draggingVolume by remember { mutableStateOf<Float?>(null) }
    var holdSeekUntil by remember { mutableStateOf(0L) }
    var holdVolumeUntil by remember { mutableStateOf(0L) }
    var lastLiveSeek by remember { mutableStateOf(0L) }
    var lastLiveVolume by remember { mutableStateOf(0L) }

    fun openCodeDialog(dev: DiscoveredDevice, message: String? = null) {
        codeDialogDevice = dev
        codeInput = if (dev.id.isNotBlank() && dev.id == savedDeviceId) savedCode else ""
        gateError = message
    }

    fun connectTo(dev: DiscoveredDevice, rawCode: String) {
        val code = rawCode.trim()
        if (code.isBlank()) {
            gateError = "请输入遥控码"
            return
        }
        connecting = true
        gateError = null
        statusText = "正在连接…"
        scope.launch {
            val client = LanRemoteClient(dev.host, dev.port, code)
            when (val result = withContext(Dispatchers.IO) { client.fetchState() }) {
                is RemoteCallResult.Ok -> {
                    activeDevice = dev
                    activeClient = client
                    state = result.state
                    statusText = "已连接"
                    statusOnline = true
                    savedCode = code
                    savedDeviceId = dev.id
                    prefs.edit().putString("code", code).putString("device_id", dev.id).apply()
                    codeDialogDevice = null
                    gateError = null
                }
                is RemoteCallResult.Failed -> {
                    if (result.unauthorized) {
                        openCodeDialog(dev, result.message)
                    } else {
                        Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                        statusText = result.message
                    }
                }
            }
            connecting = false
        }
    }

    fun selectDevice(dev: DiscoveredDevice) {
        if (savedCode.isNotBlank() && dev.id.isNotBlank() && dev.id == savedDeviceId) {
            connectTo(dev, savedCode)
        } else {
            openCodeDialog(dev)
        }
    }

    fun send(action: String, value: Int? = null) {
        val client = activeClient ?: return
        scope.launch {
            when (val result = withContext(Dispatchers.IO) { client.send(action, value) }) {
                is RemoteCallResult.Ok -> {
                    // 服务端回的是命令生效前的旧状态，不覆盖本地，交给轮询刷新，避免滑块回弹
                    statusText = "已连接"
                    statusOnline = true
                }
                is RemoteCallResult.Failed -> {
                    if (result.unauthorized) {
                        val dev = activeDevice
                        activeClient = null
                        activeDevice = null
                        statusOnline = false
                        statusText = "遥控码已失效"
                        if (dev != null) openCodeDialog(dev, result.message)
                    } else {
                        Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun forgetDevice() {
        activeClient = null
        activeDevice = null
        statusOnline = false
        statusText = "正在搜索…"
        searchNonce++
    }

    // 进入页面 / 点刷新时自动搜索局域网设备：先 UDP 广播，没回应就扫描网段
    LaunchedEffect(searchNonce) {
        searching = true
        searchHint = "正在用局域网广播搜索…"
        localNets = withContext(Dispatchers.IO) {
            runCatching { LanDiscovery.localNetworks().map { it.cidr } }.getOrDefault(emptyList())
        }
        var found = withContext(Dispatchers.IO) {
            runCatching {
                LanDiscovery.discover(timeoutMs = 1800L, excludeId = excludeId.ifBlank { null })
            }.getOrDefault(emptyList())
        }
        if (found.isEmpty()) {
            // 广播常被路由器 / 系统拦掉，退回扫描本机所在网段（和 Web 遥控同一条 HTTP 通道）
            searchHint = if (localNets.isEmpty()) {
                "广播没有回应，正在扫描局域网…"
            } else {
                "广播没有回应，正在扫描网段 ${localNets.joinToString(" / ")}…"
            }
            found = withContext(Dispatchers.IO) {
                runCatching {
                    LanDiscovery.scanSubnets(timeoutMs = 9000L, excludeId = excludeId.ifBlank { null })
                }.getOrDefault(emptyList())
            }
        }
        devices = found.sortedWith(
            compareBy<DiscoveredDevice> { if (it.id.isNotBlank() && it.id == savedDeviceId) 0 else 1 }
                .thenBy { it.name.lowercase() },
        )
        searching = false
        // 上次连接过的设备也在线时，直接用保存的遥控码自动重连
        if (activeDevice == null && !connecting) {
            val saved = if (savedCode.isNotBlank() && savedDeviceId.isNotBlank()) {
                devices.firstOrNull { it.id == savedDeviceId }
            } else {
                null
            }
            if (saved != null) connectTo(saved, savedCode)
        }
    }

    // 连接期间每秒轮询播放状态
    LaunchedEffect(activeClient) {
        val client = activeClient ?: return@LaunchedEffect
        while (true) {
            when (val result = withContext(Dispatchers.IO) { client.fetchState() }) {
                is RemoteCallResult.Ok -> {
                    val now = System.currentTimeMillis()
                    val keepSeek = draggingSeek != null || now < holdSeekUntil
                    val keepVolume = draggingVolume != null || now < holdVolumeUntil
                    state = mergeRemoteState(result.state, state, keepSeek, keepVolume)
                    statusText = "已连接"
                    statusOnline = true
                }
                is RemoteCallResult.Failed -> {
                    if (result.unauthorized) {
                        val dev = activeDevice
                        activeClient = null
                        activeDevice = null
                        statusOnline = false
                        statusText = "遥控码已失效"
                        if (dev != null) openCodeDialog(dev, result.message)
                        break
                    } else {
                        statusOnline = false
                        statusText = "连接断开，重连中…"
                    }
                }
            }
            delay(500L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF3DC), Color(0xFFFFE3EC)))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = WarmBrown)
                }
                Text(
                    text = "手机遥控",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = WarmBrown,
                    modifier = Modifier.weight(1f),
                )
                if (activeDevice != null) {
                    TextButton(onClick = { forgetDevice() }) {
                        Text("切换设备", color = SunOrange, fontWeight = FontWeight.Bold)
                    }
                } else {
                    IconButton(onClick = { searchNonce++ }, enabled = !searching && !connecting) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "重新搜索",
                            tint = if (searching || connecting) SoftBrown.copy(alpha = 0.4f) else SoftBrown,
                        )
                    }
                }
            }

            val device = activeDevice
            if (device == null) {
                DevicePicker(
                    devices = devices,
                    searching = searching,
                    connecting = connecting,
                    savedDeviceId = savedDeviceId,
                    hint = searchHint,
                    localNets = localNets,
                    onSelect = { selectDevice(it) },
                    onRetry = { searchNonce++ },
                    onManual = {
                        manualInput = ""
                        manualError = null
                        manualOpen = true
                    },
                )
            } else {
                RemoteControlPanel(
                    device = device,
                    state = state,
                    statusText = statusText,
                    statusOnline = statusOnline,
                    draggingSeek = draggingSeek,
                    draggingVolume = draggingVolume,
                    onSeekDrag = { value ->
                        draggingSeek = value
                        val dur = state.durationMs
                        val now = System.currentTimeMillis()
                        if (dur > 0 && now - lastLiveSeek >= 120L) {
                            lastLiveSeek = now
                            holdSeekUntil = now + 700L
                            send(RemoteCommand.SEEK_TO, (value / 1000f * dur).toInt())
                        }
                    },
                    onSeekCommit = { value ->
                        draggingSeek = null
                        holdSeekUntil = System.currentTimeMillis() + 900L
                        val dur = state.durationMs
                        if (dur > 0) send(RemoteCommand.SEEK_TO, (value / 1000f * dur).toInt())
                    },
                    onVolumeDrag = { value ->
                        draggingVolume = value
                        val now = System.currentTimeMillis()
                        if (now - lastLiveVolume >= 100L) {
                            lastLiveVolume = now
                            holdVolumeUntil = now + 600L
                            send(RemoteCommand.SET_VOLUME, value.toInt().coerceIn(0, 100))
                        }
                    },
                    onVolumeCommit = { value ->
                        draggingVolume = null
                        holdVolumeUntil = System.currentTimeMillis() + 800L
                        send(RemoteCommand.SET_VOLUME, value.toInt().coerceIn(0, 100))
                    },
                    onCommand = { action, value -> send(action, value) },
                )
            }
        }

        codeDialogDevice?.let { dev ->
            CodeDialog(
                deviceName = dev.name,
                code = codeInput,
                error = gateError,
                connecting = connecting,
                onCodeChange = {
                    codeInput = it.filter { ch -> ch.isDigit() }.take(6)
                    gateError = null
                },
                onConfirm = { connectTo(dev, codeInput) },
                onDismiss = {
                    codeDialogDevice = null
                    gateError = null
                },
            )
        }

        if (manualOpen) {
            ManualAddressDialog(
                value = manualInput,
                error = manualError,
                onValueChange = {
                    manualInput = it
                    manualError = null
                },
                onConfirm = {
                    val parsed = parseManualAddress(manualInput)
                    if (parsed == null) {
                        manualError = "请输入形如 192.168.1.23 或 192.168.1.23:8765 的地址"
                    } else {
                        manualOpen = false
                        openCodeDialog(
                            DiscoveredDevice(
                                id = "",
                                name = "手动添加的设备",
                                host = parsed.first,
                                port = parsed.second,
                            ),
                        )
                    }
                },
                onDismiss = { manualOpen = false },
            )
        }
    }
}

/** 手动输入的设备地址：`192.168.1.23` 或 `192.168.1.23:8765`。 */
private fun parseManualAddress(raw: String): Pair<String, Int>? {
    val text = raw.trim()
        .removePrefix("http://")
        .removePrefix("https://")
        .trimEnd('/')
    if (text.isBlank()) return null
    val colon = text.indexOf(':')
    val hostPart: String
    val port: Int
    if (colon >= 0) {
        hostPart = text.substring(0, colon)
        port = text.substring(colon + 1).trim().toIntOrNull() ?: return null
    } else {
        hostPart = text
        port = LanDiscovery.DEFAULT_HTTP_PORT
    }
    val parts = hostPart.split('.')
    val validV4 = parts.size == 4 &&
        parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    if (!validV4) return null
    if (port !in 1..65535) return null
    return hostPart to port
}

@Composable
private fun DevicePicker(
    devices: List<DiscoveredDevice>,
    searching: Boolean,
    connecting: Boolean,
    savedDeviceId: String,
    hint: String,
    localNets: List<String>,
    onSelect: (DiscoveredDevice) -> Unit,
    onRetry: () -> Unit,
    onManual: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            searching || connecting -> {
                Spacer(Modifier.height(48.dp))
                CircularProgressIndicator(color = SunOrange)
                Spacer(Modifier.height(16.dp))
                Text(
                    text = if (connecting) "正在连接…" else hint,
                    color = SoftBrown,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
            }

            devices.isEmpty() -> {
                Spacer(Modifier.height(48.dp))
                Text("没有发现设备", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WarmBrown)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "请确认两台设备连在同一个 Wi-Fi，\n并在播放设备的「家长设置 → 局域网手机遥控」里开启遥控。",
                    color = SoftBrown,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                )
                if (localNets.isNotEmpty()) {
                    Text(
                        text = "本机网段：" + localNets.joinToString(" / "),
                        color = SoftBrown.copy(alpha = 0.75f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Spacer(Modifier.height(18.dp))
                TextButton(onClick = onManual) {
                    Text("手动输入设备地址", color = SunOrange, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(containerColor = SunOrange),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("重新搜索", fontWeight = FontWeight.Bold)
                }
            }

            else -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "发现 ${devices.size} 台设备，点一下开始遥控",
                    color = SoftBrown,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(devices, key = { it.id.ifBlank { "${it.host}:${it.port}" } }) { dev ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.94f),
                            shadowElevation = 3.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(dev) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Tv,
                                    contentDescription = null,
                                    tint = SunOrange,
                                    modifier = Modifier.size(30.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = dev.name,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = WarmBrown,
                                    )
                                    Text(
                                        text = "${dev.host}:${dev.port}",
                                        fontSize = 13.sp,
                                        color = SoftBrown,
                                    )
                                }
                                if (savedDeviceId.isNotBlank() && dev.id == savedDeviceId) {
                                    Text(
                                        text = "上次连接",
                                        fontSize = 12.sp,
                                        color = SunOrange,
                                        fontWeight = FontWeight.Bold,
                                    )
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
private fun RemoteControlPanel(
    device: DiscoveredDevice,
    state: RemoteState,
    statusText: String,
    statusOnline: Boolean,
    draggingSeek: Float?,
    draggingVolume: Float?,
    onSeekDrag: (Float) -> Unit,
    onSeekCommit: (Float) -> Unit,
    onVolumeDrag: (Float) -> Unit,
    onVolumeCommit: (Float) -> Unit,
    onCommand: (String, Int?) -> Unit,
) {
    val active = state.active
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = device.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = WarmBrown,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(8.dp)
                    .background(
                        if (statusOnline) Color(0xFF4DB6AC) else Color(0xFFE57373),
                        CircleShape,
                    ),
            )
            Spacer(Modifier.width(6.dp))
            Text(statusText, fontSize = 12.sp, color = SoftBrown)
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.94f),
            shadowElevation = 3.dp,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    text = if (active) state.title.ifBlank { "正在播放" } else "设备当前没有在播放",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (active) WarmBrown else SoftBrown,
                    lineHeight = 25.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (active) {
                        val playText = if (state.playing) "正在播放" else "已暂停"
                        "第 ${state.index} / ${state.total} 个 · $playText"
                    } else {
                        "请在设备上打开动画，然后回到这里"
                    },
                    fontSize = 13.sp,
                    color = SoftBrown,
                )
                Spacer(Modifier.height(14.dp))
                val duration = state.durationMs.coerceAtLeast(0L)
                val sliderValue = draggingSeek
                    ?: if (duration > 0) (state.positionMs.toFloat() / duration * 1000f).coerceIn(0f, 1000f) else 0f
                Slider(
                    value = sliderValue,
                    onValueChange = onSeekDrag,
                    onValueChangeFinished = {
                        val value = draggingSeek ?: sliderValue
                        onSeekCommit(value)
                    },
                    valueRange = 0f..1000f,
                    enabled = active && duration > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = SunOrange,
                        activeTrackColor = SunOrange,
                        inactiveTrackColor = Color(0xFFFFE0B2),
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val curMs = if (draggingSeek != null && duration > 0) {
                        (draggingSeek / 1000f * duration).toLong()
                    } else {
                        state.positionMs
                    }
                    Text(formatRemoteMs(curMs), fontSize = 12.sp, color = SoftBrown)
                    Text(formatRemoteMs(duration), fontSize = 12.sp, color = SoftBrown)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.94f),
            shadowElevation = 3.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteRoundButton(
                        icon = Icons.Rounded.SkipPrevious,
                        label = "上一个",
                        enabled = active,
                        size = 58.dp,
                        onClick = { onCommand(RemoteCommand.PREV, null) },
                    )
                    RemoteRoundButton(
                        icon = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        label = if (state.playing) "暂停" else "播放",
                        enabled = active,
                        size = 84.dp,
                        primary = true,
                        onClick = {
                            onCommand(if (state.playing) RemoteCommand.PAUSE else RemoteCommand.PLAY, null)
                        },
                    )
                    RemoteRoundButton(
                        icon = Icons.Rounded.SkipNext,
                        label = "下一个",
                        enabled = active,
                        size = 58.dp,
                        onClick = { onCommand(RemoteCommand.NEXT, null) },
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemotePillButton("后退 10 秒", enabled = active) {
                        onCommand(RemoteCommand.SEEK_BACK, 10_000)
                    }
                    RemotePillButton("重新播放", enabled = active) {
                        onCommand(RemoteCommand.REPLAY, null)
                    }
                    RemotePillButton("前进 10 秒", enabled = active) {
                        onCommand(RemoteCommand.SEEK_FORWARD, 10_000)
                    }
                }
                Spacer(Modifier.height(12.dp))
                RemotePillButton(
                    text = when (state.loopMode) {
                        1 -> "循环播放：单集循环"
                        2 -> "循环播放：列表循环"
                        else -> "循环播放：关（点此切换）"
                    },
                    enabled = active,
                    selected = state.loopMode != 0,
                ) {
                    onCommand(RemoteCommand.CYCLE_LOOP, null)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.94f),
            shadowElevation = 3.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemoteRoundButton(
                        icon = Icons.Rounded.VolumeDown,
                        label = "减小音量",
                        enabled = active,
                        size = 46.dp,
                        onClick = { onCommand(RemoteCommand.VOLUME_DOWN, null) },
                    )
                    val volValue = draggingVolume ?: state.volumePercent.toFloat().coerceIn(0f, 100f)
                    Slider(
                        value = volValue,
                        onValueChange = onVolumeDrag,
                        onValueChangeFinished = {
                            val value = draggingVolume ?: volValue
                            onVolumeCommit(value)
                        },
                        valueRange = 0f..100f,
                        enabled = active,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = SunOrange,
                            activeTrackColor = SunOrange,
                            inactiveTrackColor = Color(0xFFFFE0B2),
                        ),
                    )
                    RemoteRoundButton(
                        icon = Icons.Rounded.VolumeUp,
                        label = "增大音量",
                        enabled = active,
                        size = 46.dp,
                        onClick = { onCommand(RemoteCommand.VOLUME_UP, null) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "音量 ${(draggingVolume ?: state.volumePercent.toFloat()).toInt()}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = WarmBrown,
                    )
                    TextButton(
                        onClick = { onCommand(RemoteCommand.MUTE_TOGGLE, null) },
                        enabled = active,
                    ) {
                        Text(
                            text = if (state.muted) "取消静音" else "静音",
                            color = if (active) SunOrange else SoftBrown,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = "设备音量上限 ${state.volumeLimitPercent}%（护耳设置），遥控不会超过上限。",
                    fontSize = 12.sp,
                    color = SoftBrown,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RemoteRoundButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    size: Dp,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (primary) SunOrange else Color(0xFFFFF7EF)
    val fg = if (primary) Color.White else WarmBrown
    Surface(
        shape = CircleShape,
        color = bg,
        shadowElevation = if (primary) 5.dp else 2.dp,
        modifier = Modifier
            .size(size)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) fg else fg.copy(alpha = 0.35f),
                modifier = Modifier.size(size * 0.46f),
            )
        }
    }
}

@Composable
private fun RemotePillButton(
    text: String,
    enabled: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) SunOrange else Color(0xFFFFF7EF),
        shadowElevation = if (selected) 4.dp else 1.dp,
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> WarmBrown.copy(alpha = 0.4f)
                selected -> Color.White
                else -> WarmBrown
            },
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** 拖动 / 提交滑块期间保留本地位置与音量，避免被轮询到的旧状态拉回。 */
private fun mergeRemoteState(
    fresh: RemoteState,
    old: RemoteState,
    keepSeek: Boolean,
    keepVolume: Boolean,
): RemoteState = fresh.copy(
    positionMs = if (keepSeek) old.positionMs else fresh.positionMs,
    durationMs = if (keepSeek) old.durationMs else fresh.durationMs,
    volumePercent = if (keepVolume) old.volumePercent else fresh.volumePercent,
    muted = if (keepVolume) old.muted else fresh.muted,
)

@Composable
private fun ManualAddressDialog(
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text("手动添加设备", color = WarmBrown, fontWeight = FontWeight.ExtraBold)
        },
        text = {
            Column {
                Text(
                    text = "在播放设备的「家长设置 → 局域网手机遥控」里能看到它的局域网地址，例如 192.168.1.23 或 192.168.1.23:8765。",
                    fontSize = 13.sp,
                    color = SoftBrown,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    placeholder = { Text("192.168.1.23") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(error, color = Color(0xFFD84315), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("下一步", color = SunOrange, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = SoftBrown)
            }
        },
    )
}

@Composable
private fun CodeDialog(
    deviceName: String,
    code: String,
    error: String?,
    connecting: Boolean,
    onCodeChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text("输入遥控码", color = WarmBrown, fontWeight = FontWeight.ExtraBold)
        },
        text = {
            Column {
                Text(
                    text = "在「$deviceName」的 家长设置 → 局域网手机遥控 里可以看到 4 位遥控码。",
                    fontSize = 13.sp,
                    color = SoftBrown,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = onCodeChange,
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    placeholder = { Text("••••") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(error, color = Color(0xFFD84315), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !connecting) {
                Text(
                    text = if (connecting) "连接中…" else "连接",
                    color = SunOrange,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = SoftBrown)
            }
        },
    )
}

private fun formatRemoteMs(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
