package com.babyplayer.app.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babyplayer.app.HomeUiState
import com.babyplayer.app.R
import com.babyplayer.app.data.Thumbnail
import com.babyplayer.app.data.ThumbnailLoader
import com.babyplayer.app.data.VideoItem
import com.babyplayer.app.data.VideoProgress
import com.babyplayer.app.update.UpdateInfo
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: HomeUiState,
    onFolderPicked: (Uri) -> Unit,
    onRemoveFolder: (Uri) -> Unit,
    onRemoveAllFolders: () -> Unit,
    onToggleFolder: (Uri) -> Unit = {},
    onSelectAllFolders: () -> Unit = {},
    onStartWatching: () -> Unit,
    onRescan: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRemote: () -> Unit = {},
    onPlayAt: (Int) -> Unit,
    onOpenUpdate: (String) -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onSkipUpdate: (String) -> Unit = {},
    updateMessage: String? = null,
    updateDownloading: Boolean = false,
    updateProgress: Int = 0,
) {
    val context = LocalContext.current
    val thumbnailLoader = remember(context) { ThumbnailLoader.get(context) }
    // 电视端：进入首页时把焦点放到主操作上，遥控器可以直接按确定键开始观看
    val isTv = rememberIsTv()
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(state.loading, state.folders.isNotEmpty(), state.videos.isNotEmpty(), isTv) {
        if (isTv && !state.loading) {
            // 首帧可能还没测量完，焦点请求会被忽略，这里重试几次
            repeat(4) {
                delay(220)
                runCatching { primaryFocus.requestFocus() }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderPicked(uri)
    }
    var showPlaylist by remember { mutableStateOf(false) }
    // 播放目录列表默认收起，点「展开」后再管理文件夹
    var showFolders by remember { mutableStateOf(false) }
    // 移除文件夹：先弹确认（有密码时同时验密码），避免家长以为点不动
    var pendingRemove by remember { mutableStateOf<Uri?>(null) }
    var pendingClearAll by remember { mutableStateOf(false) }
    val pin = state.settings.parentPin
    // 勾选参与播放的目录；未保存过筛选或筛选结果为空时按全部目录处理
    val selectedFolderUris = remember(state.folders, state.selectedFolderUris) {
        val all = state.folders.map { it.uri.toString() }.toSet()
        val picked = state.selectedFolderUris.intersect(all)
        if (picked.isEmpty()) all else picked
    }
    val selectedFolderCount = selectedFolderUris.size
    fun requestRemove(uri: Uri) {
        pendingRemove = uri
    }

    // 继续观看：上次看到一半（或已看了一部分）的视频，用于首页大卡片
    val continueVideo = remember(
        state.canResume,
        state.videos,
        state.startIndex,
        state.startPositionMs,
        state.lastDurationMs,
    ) {
        val item = state.videos.getOrNull(state.startIndex)
        val nearEnd = state.lastDurationMs > 0L &&
            state.startPositionMs >= state.lastDurationMs - 5_000L
        if (!state.canResume || state.startPositionMs <= 0L || nearEnd) null else item
    }

    // 最近观看：按保存顺序取当前列表里还存在的视频
    val recentVideos = remember(state.recentUris, state.videos) {
        state.recentUris
            .mapNotNull { uri -> state.videos.firstOrNull { it.uri.toString() == uri } }
            .distinct()
            .take(12)
    }
    // 「看到一半」的视频：卡片按最近观看顺序排，显示各自的进度
    val resumable = remember(state.recentUris, state.videos, state.videoProgress) {
        state.recentUris
            .mapNotNull { uri ->
                val progress = state.videoProgress[uri]
                val item = state.videos.firstOrNull { it.uri.toString() == uri }
                if (progress != null && progress.isResumable && item != null) {
                    item to progress
                } else {
                    null
                }
            }
            .distinctBy { it.first.uri }
            .take(6)
    }
    // 「最近观看」里去掉已经在「接着看」出现过的，避免同一集重复铺两张卡
    val recentOnly = remember(recentVideos, resumable) {
        val resumedUris = resumable.map { it.first.uri }.toSet()
        recentVideos.filterNot { it.uri in resumedUris }
    }
    // 系列分组在完整列表里的起始下标，用于点击封面时定位到正确视频
    val groupOffsets = remember(state.seriesGroups) {
        var base = 0
        state.seriesGroups.map { group ->
            val offset = base
            base += group.items.size
            offset
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFFF3DC), Color(0xFFFFE3EC)),
                ),
            ),
    ) {
        // 列表铺满整屏，横屏时左右两侧留白也能上下滑动；
        // 用左右 contentPadding 把内容限制在居中的 520dp 列内（与原布局一致）。
        val sidePadding = remember(maxWidth) {
            val contentWidth = minOf(maxWidth - 48.dp, 472.dp).coerceAtLeast(0.dp)
            ((maxWidth - contentWidth) / 2).coerceAtLeast(24.dp)
        }
        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
            contentPadding = PaddingValues(
                start = sidePadding,
                end = sidePadding,
                top = 20.dp,
                bottom = 20.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Image(
                    painter = painterResource(R.drawable.mascot_panda),
                    contentDescription = null,
                    modifier = Modifier.height(96.dp),
                )
            }
            state.availableUpdate?.let { update ->
                item(key = "update_banner") {
                    UpdateBanner(
                        update = update,
                        onOpen = {
                            if (update.apkUrl != null) {
                                onDownloadUpdate()
                            } else {
                                onOpenUpdate(update.releaseUrl)
                            }
                        },
                        onSkip = { onSkipUpdate(update.versionName) },
                        message = updateMessage,
                        downloading = updateDownloading,
                        progress = updateProgress,
                    )
                }
            }
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "宝宝播放器",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = WarmBrown,
                    )
                    Text(
                        text = "把喜欢的动画装进口袋",
                        fontSize = 15.sp,
                        color = SoftBrown,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    // 当前宝宝档案：多档案时显示，点一下去设置里切换
                    if (state.settings.profiles.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(
                                text = "👶 ${state.settings.activeProfile.name}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = SoftBrown,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }

            when {
                state.loading -> {
                    item {
                        CircularProgressIndicator(color = SunOrange)
                    }
                }

                state.folders.isEmpty() -> {
                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "还没有选择动画文件夹\n选一个存放动画片的文件夹就能开始啦",
                                textAlign = TextAlign.Center,
                                color = Color(0xFF6D4C41),
                                fontSize = 15.sp,
                                lineHeight = 24.sp,
                            )
                            Spacer(Modifier.height(22.dp))
                            BigButton(
                                text = "选择动画文件夹",
                                icon = Icons.Rounded.FolderOpen,
                                onClick = { picker.launch(null) },
                                modifier = Modifier.focusRequester(primaryFocus),
                            )
                        }
                    }
                }

                else -> {
                    item(key = "folders_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "播放目录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = WarmBrown,
                                )
                                Text(
                                    text = if (showFolders) {
                                        "已选 $selectedFolderCount / ${state.folders.size} 个，点目录可勾选或取消"
                                    } else {
                                        "已选 $selectedFolderCount / ${state.folders.size} 个，点「展开」管理目录"
                                    },
                                    fontSize = 12.sp,
                                    color = SoftBrown,
                                )
                            }
                            if (showFolders && selectedFolderCount < state.folders.size) {
                                TextButton(
                                    onClick = onSelectAllFolders,
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                ) {
                                    Text("全选", color = SoftBrown, fontSize = 13.sp)
                                }
                            }
                            TextButton(
                                onClick = { showFolders = !showFolders },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            ) {
                                Text(if (showFolders) "收起" else "展开", color = SoftBrown, fontSize = 13.sp)
                            }
                        }
                    }
                    if (showFolders) {
                        items(state.folders, key = { it.uri.toString() }) { folder ->
                            val uriKey = folder.uri.toString()
                            val selected = uriKey in selectedFolderUris
                            Column {
                                FolderRow(
                                    name = folder.name,
                                    count = state.folderCounts[uriKey] ?: 0,
                                    selected = selected,
                                    onToggle = {
                                        if (selected && selectedFolderCount <= 1) {
                                            Toast.makeText(
                                                context,
                                                "至少保留一个播放目录",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            onToggleFolder(folder.uri)
                                        }
                                    },
                                    onRemove = { requestRemove(folder.uri) },
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }

                        item {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AddFolderButton(
                                    onClick = { picker.launch(null) },
                                    modifier = if (state.videos.isEmpty() && !state.scanning) {
                                        Modifier.focusRequester(primaryFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = { pendingClearAll = true },
                                        modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = null,
                                            tint = SoftBrown,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("清空全部文件夹", color = SoftBrown, fontSize = 13.sp)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }

                    if (state.scanning) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 3.dp,
                                    color = SunOrange,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("正在扫描动画…", color = Color(0xFF6D4C41), fontSize = 15.sp)
                            }
                        }
                    }

                    if (state.videos.isNotEmpty()) {
                        if (continueVideo != null) {
                            item(key = "continue_card") {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Spacer(Modifier.height(10.dp))
                                    ContinueWatchingCard(
                                        item = continueVideo,
                                        positionMs = state.startPositionMs,
                                        durationMs = state.lastDurationMs,
                                        loader = thumbnailLoader,
                                        onContinue = onStartWatching,
                                        modifier = Modifier.focusRequester(primaryFocus),
                                    )
                                }
                            }
                        } else {
                            item {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Spacer(Modifier.height(10.dp))
                                    BigButton(
                                        text = "开始观看",
                                        icon = Icons.Rounded.PlayArrow,
                                        onClick = onStartWatching,
                                        modifier = Modifier.focusRequester(primaryFocus),
                                    )
                                }
                            }
                        }

                        if (resumable.isNotEmpty()) {
                            item(key = "resume_strip") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp),
                                ) {
                                    Text(
                                        text = "接着看",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = WarmBrown,
                                        modifier = Modifier.padding(bottom = 6.dp),
                                    )
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(
                                            resumable,
                                            key = { "resume_" + it.first.uri },
                                        ) { (item, progress) ->
                                            ResumeCard(
                                                item = item,
                                                progress = progress,
                                                loader = thumbnailLoader,
                                                onPlay = {
                                                    val index = state.videos.indexOf(item)
                                                    if (index >= 0) onPlayAt(index)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (recentOnly.isNotEmpty()) {
                            item(key = "recent_strip") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp),
                                ) {
                                    Text(
                                        text = "最近观看",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = WarmBrown,
                                        modifier = Modifier.padding(bottom = 6.dp),
                                    )
                                    RecentStrip(
                                        videos = recentOnly,
                                        loader = thumbnailLoader,
                                        progressMap = state.videoProgress,
                                        onPlay = { item ->
                                            val index = state.videos.indexOf(item)
                                            if (index >= 0) onPlayAt(index)
                                        },
                                    )
                                }
                            }
                        }

                        item {
                            Text(
                                "选一个动画",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = WarmBrown,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 4.dp),
                            )
                        }

                        if (state.settings.groupBySeries && state.seriesGroups.size > 1) {
                            for ((groupIndex, group) in state.seriesGroups.withIndex()) {
                                item(key = "series_header_$groupIndex") {
                                    val offset = groupOffsets.getOrElse(groupIndex) { 0 }
                                    Text(
                                        text = "🎞 ${group.name}（${group.items.size} 集）· 从第 ${offset + 1} 个开始",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SoftBrown,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp, bottom = 2.dp),
                                    )
                                }
                                coverGridRows(
                                    videos = group.items,
                                    loader = thumbnailLoader,
                                    progressMap = state.videoProgress,
                                    startNumber = groupOffsets.getOrElse(groupIndex) { 0 },
                                    onPlayAt = { local ->
                                        onPlayAt(groupOffsets.getOrElse(groupIndex) { 0 } + local)
                                    },
                                    keyPrefix = "series_$groupIndex",
                                )
                            }
                        } else {
                            coverGridRows(
                                videos = state.videos,
                                loader = thumbnailLoader,
                                progressMap = state.videoProgress,
                                startNumber = 0,
                                onPlayAt = onPlayAt,
                                keyPrefix = "grid",
                            )
                        }

                        item(key = "playlist_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val scopeText = if (selectedFolderCount in 1 until state.folders.size) {
                                    "已选 $selectedFolderCount 个目录 · "
                                } else {
                                    ""
                                }
                                Text(
                                    "播放列表（${scopeText}共 ${state.videos.size} 个动画）",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = WarmBrown,
                                )
                                TextButton(
                                    onClick = { showPlaylist = !showPlaylist },
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                ) {
                                    Text(if (showPlaylist) "收起" else "展开", color = SoftBrown)
                                }
                            }
                        }

                        if (showPlaylist) {
                            item(key = "playlist") {
                                if (state.settings.groupBySeries) {
                                    SeriesPlaylistList(state.seriesGroups, onPlayAt = onPlayAt)
                                } else {
                                    PlaylistList(state.videos, onPlayAt = onPlayAt)
                                }
                            }
                        }

                        item(key = "rescan") {
                            TextButton(
                                onClick = onRescan,
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                            ) {
                                Text("重新扫描", color = SoftBrown)
                            }
                        }
                    } else if (!state.scanning) {
                        item {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = if (state.folders.isNotEmpty() && selectedFolderCount < state.folders.size) {
                                        "选中的目录里没有视频\n试试勾选其它目录或重新扫描"
                                    } else {
                                        "没有找到视频\n试试重新扫描或添加其它文件夹"
                                    },
                                    textAlign = TextAlign.Center,
                                    color = Color(0xFF6D4C41),
                                    fontSize = 15.sp,
                                    lineHeight = 24.sp,
                                )
                                Spacer(Modifier.height(8.dp))
                                TextButton(
                                    onClick = onRescan,
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                                ) {
                                    Text("重新扫描", color = SoftBrown)
                                }
                            }
                        }
                    }
                }
            }

            state.error?.let { message ->
                item {
                    Text(
                        text = message,
                        color = Color(0xFFD84315),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { context.findActivity()?.toggleOrientation() },
                modifier = Modifier.tvFocusRing(CircleShape),
            ) {
                Icon(
                    Icons.Rounded.ScreenRotation,
                    contentDescription = "横竖屏切换",
                    tint = SoftBrown,
                )
            }
            IconButton(
                onClick = onOpenRemote,
                modifier = Modifier.tvFocusRing(CircleShape),
            ) {
                Icon(
                    Icons.Rounded.SettingsRemote,
                    contentDescription = "遥控其他设备",
                    tint = SoftBrown,
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.tvFocusRing(CircleShape),
            ) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "家长设置",
                    tint = SoftBrown,
                )
            }
        }

        // 移除文件夹：一个弹窗里同时做「确认」和「家长密码」，不会连弹两个框
        pendingRemove?.let { uri ->
            val name = state.folders.firstOrNull { it.uri == uri }?.name.orEmpty()
            ConfirmPinDialog(
                title = "移除文件夹",
                message = if (pin == null) {
                    "确定不再播放「$name」里的动画吗？\n移除后可以重新选择别的文件夹。"
                } else {
                    "确定不再播放「$name」里的动画吗？\n请输入家长密码确认。"
                },
                expectedPin = pin,
                confirmText = "移除",
                onDismiss = { pendingRemove = null },
                onConfirm = {
                    pendingRemove = null
                    onRemoveFolder(uri)
                },
            )
        }

        if (pendingClearAll) {
            ConfirmPinDialog(
                title = "清空所有文件夹",
                message = if (pin == null) {
                    "清空后需要重新选择动画文件夹。"
                } else {
                    "清空后需要重新选择动画文件夹。\n请输入家长密码确认。"
                },
                expectedPin = pin,
                confirmText = "清空",
                onDismiss = { pendingClearAll = false },
                onConfirm = {
                    pendingClearAll = false
                    onRemoveAllFolders()
                },
            )
        }
    }
}

/** 首页「继续观看」大卡片：封面 + 进度条 + 剩余时长，点一下接着上次的位置播。 */
@Composable
private fun ContinueWatchingCard(
    item: VideoItem,
    positionMs: Long,
    durationMs: Long,
    loader: ThumbnailLoader,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbnail by produceState<Thumbnail?>(
        initialValue = null,
        item.uri,
        item.lastModified,
        item.size,
    ) {
        value = loader.load(item.uri.toString(), item.lastModified, item.size)
    }
    val ratio = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
    val title = item.name.substringBeforeLast('.').ifBlank { item.name }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.White.copy(alpha = 0.94f),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = modifier
                .tvFocusRing(RoundedCornerShape(24.dp))
                .clickable { onContinue() }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(132.dp)
                    .aspectRatio(1.25f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF3E2723)),
            ) {
                thumbnail?.let { thumb ->
                    Image(
                        bitmap = thumb.bitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                        .background(SunOrange.copy(alpha = 0.92f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "继续观看",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "继续观看",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SunOrange,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = WarmBrown,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFFE0B2)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .height(6.dp)
                            .background(SunOrange, RoundedCornerShape(50)),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        durationMs > 0 && remainingMs > 0 ->
                            "已看 ${formatClock(positionMs)} · 还剩 ${formatClock(remainingMs)}"
                        durationMs > 0 -> "已看 ${formatClock(positionMs)} / ${formatClock(durationMs)}"
                        else -> "上次看到 ${formatClock(positionMs)}"
                    },
                    fontSize = 12.sp,
                    color = SoftBrown,
                )
            }
        }
    }
}

/** 首页「最近观看」横向列表。 */
@Composable
private fun RecentStrip(
    videos: List<VideoItem>,
    loader: ThumbnailLoader,
    progressMap: Map<String, VideoProgress> = emptyMap(),
    onPlay: (VideoItem) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(videos, key = { it.uri.toString() }) { item ->
            RecentCard(
                item = item,
                progress = progressMap[item.uri.toString()],
                loader = loader,
                onPlay = { onPlay(item) },
            )
        }
    }
}

@Composable
private fun RecentCard(
    item: VideoItem,
    progress: VideoProgress?,
    loader: ThumbnailLoader,
    onPlay: () -> Unit,
) {
    val thumbnail by produceState<Thumbnail?>(
        initialValue = null,
        item.uri,
        item.lastModified,
        item.size,
    ) {
        value = loader.load(item.uri.toString(), item.lastModified, item.size)
    }
    Column(
        modifier = Modifier
            .width(140.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.85f))
            .tvFocusRing(RoundedCornerShape(14.dp))
            .clickable { onPlay() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.35f)
                .background(Color(0xFF3E2723)),
        ) {
            thumbnail?.let { thumb ->
                Image(
                    bitmap = thumb.bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp),
            )
            if (progress != null && progress.isResumable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.35f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.ratio)
                            .fillMaxHeight()
                            .background(SunOrange),
                    )
                }
            }
        }
        Text(
            text = item.name.substringBeforeLast('.').ifBlank { item.name },
            color = Color(0xFF4E342E),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

/** 「接着看」横排卡片：封面 + 进度条 + 还剩多久。 */
@Composable
private fun ResumeCard(
    item: VideoItem,
    progress: VideoProgress,
    loader: ThumbnailLoader,
    onPlay: () -> Unit,
) {
    val thumbnail by produceState<Thumbnail?>(
        initialValue = null,
        item.uri,
        item.lastModified,
        item.size,
    ) {
        value = loader.load(item.uri.toString(), item.lastModified, item.size)
    }
    val remainingMs = (progress.durationMs - progress.positionMs).coerceAtLeast(0L)
    Column(
        modifier = Modifier
            .width(168.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.92f))
            .tvFocusRing(RoundedCornerShape(16.dp))
            .clickable { onPlay() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.45f)
                .background(Color(0xFF3E2723)),
        ) {
            thumbnail?.let { thumb ->
                Image(
                    bitmap = thumb.bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp),
            )
            if (progress.durationMs > 0) {
                Text(
                    text = "还剩 ${formatClock(remainingMs)}",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.Black.copy(alpha = 0.4f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.ratio)
                        .fillMaxHeight()
                        .background(SunOrange),
                )
            }
        }
        Text(
            text = item.name.substringBeforeLast('.').ifBlank { item.name },
            color = Color(0xFF4E342E),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

/**
 * 封面墙按行铺进 LazyColumn：每行 3 个，行本身是懒加载的一项，
 * 动画上百个时不会一次性把封面全组合出来。
 */
private fun LazyListScope.coverGridRows(
    videos: List<VideoItem>,
    loader: ThumbnailLoader,
    progressMap: Map<String, VideoProgress>,
    startNumber: Int,
    onPlayAt: (Int) -> Unit,
    keyPrefix: String,
) {
    videos.chunked(3).forEachIndexed { rowIndex, rowItems ->
        item(key = "${keyPrefix}_row_$rowIndex") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEachIndexed { column, item ->
                    val currentIndex = rowIndex * 3 + column
                    VideoCover(
                        item = item,
                        index = startNumber + currentIndex,
                        progress = progressMap[item.uri.toString()],
                        loader = loader,
                        onPlay = { onPlayAt(currentIndex) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun VideoCover(
    item: VideoItem,
    index: Int,
    progress: VideoProgress?,
    loader: ThumbnailLoader,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbnail by produceState<Thumbnail?>(
        initialValue = null,
        item.uri,
        item.lastModified,
        item.size,
    ) {
        value = loader.load(item.uri.toString(), item.lastModified, item.size)
    }
    val loading = thumbnail == null
    // 骨架微光：缩略图还没抽出来时给一点点呼吸感，避免一片死黑
    val shimmer by rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0.12f,
        targetValue = 0.26f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shimmerAlpha",
    )
    Box(
        modifier = modifier
            .aspectRatio(1.35f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF3E2723))
            .tvFocusRing(RoundedCornerShape(14.dp))
            .clickable { onPlay() },
    ) {
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = shimmer)),
            )
        }
        thumbnail?.let { thumb ->
            Image(
                bitmap = thumb.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .size(22.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "${index + 1}",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        // 时长角标
        val durationMs = thumbnail?.durationMs ?: 0L
        if (durationMs > 0) {
            Text(
                text = formatClock(durationMs),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier
                .align(Alignment.Center)
                .size(30.dp),
        )
        Text(
            text = item.name.substringBeforeLast('.').ifBlank { item.name },
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                    ),
                )
                .padding(
                    start = 6.dp,
                    end = 6.dp,
                    top = 4.dp,
                    bottom = if (progress != null && progress.isResumable) 7.dp else 4.dp,
                ),
        )
        // 看到一半的动画：底部一条细进度，宝宝一眼看出哪集还没看完
        if (progress != null && progress.isResumable) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = 0.35f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.ratio)
                        .fillMaxHeight()
                        .background(SunOrange),
                )
            }
        }
    }
}

@Composable
private fun FolderRow(
    name: String,
    count: Int,
    selected: Boolean,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) Color.White.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.55f),
        shadowElevation = if (selected) 2.dp else 0.dp,
        border = if (selected) BorderStroke(2.dp, SunOrange.copy(alpha = 0.55f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .tvFocusRing(RoundedCornerShape(20.dp))
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = SunOrange,
                    uncheckedColor = SoftBrown,
                ),
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(Color(0xFFFFE0B2), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "🎬", fontSize = 22.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = Color(0xFF4E342E),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        count <= 0 -> "还没有扫描到动画"
                        selected -> "$count 个动画 · 参与播放"
                        else -> "$count 个动画 · 不播放"
                    },
                    fontSize = 13.sp,
                    color = if (selected) SoftBrown else SoftBrown.copy(alpha = 0.75f),
                )
            }
            // 移除按钮：文字 + 图标，比光秃秃一个 X 更明显，家长不会以为点不动
            TextButton(
                onClick = onRemove,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "移除文件夹",
                    tint = Color(0xFFD84315),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text("移除", color = Color(0xFFD84315), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PlaylistList(videos: List<VideoItem>, onPlayAt: (Int) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        var lastFolder = ""
        videos.forEachIndexed { index, item ->
            if (item.folderName.isNotEmpty() && item.folderName != lastFolder) {
                lastFolder = item.folderName
                Text(
                    text = "📁 ${item.folderName}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SoftBrown,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .tvFocusRing(RoundedCornerShape(12.dp))
                    .clickable { onPlayAt(index) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(Color(0xFFFFE0B2), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${index + 1}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = WarmBrown,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = item.name.substringBeforeLast('.').ifBlank { item.name },
                    fontSize = 14.sp,
                    color = Color(0xFF4E342E),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SeriesPlaylistList(
    groups: List<com.babyplayer.app.SeriesGroup>,
    onPlayAt: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        var runningIndex = 0
        groups.forEach { group ->
            Text(
                text = "🎞 ${group.name}（${group.items.size} 集）",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SoftBrown,
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
            )
            group.items.forEach { item ->
                runningIndex++
                val itemIndex = runningIndex - 1
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .tvFocusRing(RoundedCornerShape(12.dp))
                        .clickable { onPlayAt(itemIndex) }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(Color(0xFFFFE0B2), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$runningIndex",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = WarmBrown,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = item.name.substringBeforeLast('.').ifBlank { item.name },
                        fontSize = 14.sp,
                        color = Color(0xFF4E342E),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AddFolderButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .tvFocusRing(RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White.copy(alpha = 0.9f),
            contentColor = SoftBrown,
        ),
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("添加文件夹", fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BigButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .tvFocusRing(RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SunOrange),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/** 首页顶部的「发现新版本」提示条：更新或忽略，不打断宝宝看动画。 */
@Composable
private fun UpdateBanner(
    update: UpdateInfo,
    onOpen: () -> Unit,
    onSkip: () -> Unit,
    message: String? = null,
    downloading: Boolean = false,
    progress: Int = 0,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFFFEFD8),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "发现新版本 v${update.versionName}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4E342E),
                    )
                    Text(
                        message ?: "点「去更新」自动下载并安装",
                        fontSize = 12.sp,
                        color = if (message != null) Color(0xFFB9420B) else SoftBrown,
                    )
                }
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    enabled = !downloading,
                    onClick = onSkip,
                ) {
                    Text("忽略", color = SoftBrown, fontSize = 13.sp)
                }
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    enabled = !downloading,
                    onClick = onOpen,
                ) {
                    Text(
                        if (downloading) "下载中 $progress%" else "去更新",
                        color = Color(0xFFE8590C),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
            if (downloading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = Color(0xFFE8590C),
                    trackColor = Color(0xFFFFD9B3),
                )
            }
            if (update.notes.isNotBlank()) {
                var showNotes by remember { mutableStateOf(false) }
                TextButton(
                    onClick = { showNotes = !showNotes },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (showNotes) "收起更新内容" else "查看更新内容",
                        color = SoftBrown,
                        fontSize = 12.sp,
                    )
                }
                if (showNotes) {
                    MarkdownText(
                        markdown = update.notes,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        color = Color(0xFF4E342E),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
