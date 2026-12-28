package com.babyplayer.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.babyplayer.app.data.AppSettings
import com.babyplayer.app.data.DailyUsage
import com.babyplayer.app.data.ChildProfile
import com.babyplayer.app.data.FolderScanner
import com.babyplayer.app.data.LoopMode
import com.babyplayer.app.data.PinAttempts
import com.babyplayer.app.data.SavedFolder
import com.babyplayer.app.data.ScaleMode
import com.babyplayer.app.data.Series
import com.babyplayer.app.data.SettingsStore
import com.babyplayer.app.data.SortMode
import com.babyplayer.app.data.ThumbnailLoader
import com.babyplayer.app.data.VideoItem
import com.babyplayer.app.data.VideoProgress
import com.babyplayer.app.data.sortedFor
import com.babyplayer.app.update.ApkUpdater
import com.babyplayer.app.update.DownloadProgress
import com.babyplayer.app.update.UpdateChecker
import com.babyplayer.app.update.UpdateInfo
import com.babyplayer.remote.LanAddresses
import com.babyplayer.remote.LanRemoteServer
import com.babyplayer.remote.RemoteControlHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

data class HomeUiState(
    val loading: Boolean = true,
    val folders: List<SavedFolder> = emptyList(),
    // uri.toString() -> 该文件夹扫描到的动画数量
    val folderCounts: Map<String, Int> = emptyMap(),
    // 家长勾选参与播放的目录 uri；空集合且 folders 非空时按「全部」处理
    val selectedFolderUris: Set<String> = emptySet(),
    val videos: List<VideoItem> = emptyList(),
    val scanning: Boolean = false,
    val error: String? = null,
    val startIndex: Int = 0,
    val startPositionMs: Long = 0L,
    // 上次观看视频的总时长，用于首页「继续观看」卡片显示剩余时间
    val lastDurationMs: Long = 0L,
    val canResume: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val usage: DailyUsage = DailyUsage(),
    val totalWatchSeconds: Long = 0L,
    // 当前宝宝档案最近观看的视频 uri（最近的在前）
    val recentUris: List<String> = emptyList(),
    // 每个视频各自的断点：uri -> 进度（用于封面上显示进度条、点开接着看）
    val videoProgress: Map<String, VideoProgress> = emptyMap(),
    // 局域网遥控服务状态
    val remoteRunning: Boolean = false,
    val remotePort: Int = 0,
    val remoteError: String? = null,
    val remoteAddresses: List<String> = emptyList(),
    /** 本机遥控服务实例 ID，App 当遥控器搜索设备时用来排除自己。 */
    val remoteInstanceId: String = "",
    // 当前安装的版本号（来自 versionName）
    val appVersionName: String = "",
    val updateChecking: Boolean = false,
    // 有可用的新版本时非空，首页显示一条提示，家长设置里可查看详情
    val availableUpdate: UpdateInfo? = null,
    // 手动检查后的即时结果（已是最新 / 检查失败），只在设置页显示
    val updateMessage: String? = null,
    // 正在应用内下载更新包
    val updateDownloading: Boolean = false,
    val updateProgress: Int = 0,
) {
    /** 按系列分组后的播放列表；未开启分组时每个视频自成一系。 */
    val seriesGroups: List<SeriesGroup>
        get() {
            if (videos.isEmpty()) return emptyList()
            if (!settings.groupBySeries) {
                return videos.map { SeriesGroup(Series.seriesName(it.name), listOf(it)) }
            }
            val ordered = LinkedHashMap<String, MutableList<VideoItem>>()
            videos.forEach { item ->
                ordered.getOrPut(Series.seriesName(item.name)) { mutableListOf() }.add(item)
            }
            return ordered.map { (name, items) -> SeriesGroup(name, items) }
        }
}

/** 首页的一个系列分组（同一部动画的若干集）。 */
data class SeriesGroup(
    val name: String,
    val items: List<VideoItem>,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)
    private val _state = MutableStateFlow(HomeUiState())
    val state = _state.asStateFlow()

    private var scanJob: Job? = null
    private var lastScanStartMs = 0L
    private var remoteServer: LanRemoteServer? = null
    // uri.toString() -> 该目录扫描到的全部视频（不受勾选影响，切换勾选时就地过滤）
    private var folderVideos: Map<String, List<VideoItem>> = emptyMap()

    private val appVersion: String = runCatching {
        application.packageManager.getPackageInfo(application.packageName, 0).versionName
    }.getOrNull().orEmpty()

    init {
        _state.update { it.copy(appVersionName = appVersion) }
        viewModelScope.launch { restore() }
        viewModelScope.launch {
            settings.settings.collect { s -> _state.update { it.copy(settings = s) } }
        }
        // 观看时长按当前宝宝档案分开统计：切换档案时重新订阅
        viewModelScope.launch {
            settings.settings
                .map { it.activeProfileId }
                .distinctUntilChanged()
                .flatMapLatest { pid -> settings.usage(pid) }
                .collect { u -> _state.update { it.copy(usage = u) } }
        }
        viewModelScope.launch {
            settings.settings
                .map { it.activeProfileId }
                .distinctUntilChanged()
                .flatMapLatest { pid -> settings.totalWatchSeconds(pid) }
                .collect { t -> _state.update { it.copy(totalWatchSeconds = t) } }
        }
        viewModelScope.launch {
            settings.settings
                .map { it.activeProfileId }
                .distinctUntilChanged()
                .flatMapLatest { pid -> settings.recentUris(pid) }
                .collect { r -> _state.update { it.copy(recentUris = r) } }
        }
        // 每个视频各自的断点，用于封面进度条与「点开接着看」
        viewModelScope.launch {
            settings.settings
                .map { it.activeProfileId }
                .distinctUntilChanged()
                .flatMapLatest { pid -> settings.videoProgressMap(pid) }
                .collect { m -> _state.update { it.copy(videoProgress = m) } }
        }
        // 排序方式变了就地重排，不用重新扫描
        viewModelScope.launch {
            settings.settings
                .map { it.sortMode }
                .distinctUntilChanged()
                .collect { mode -> resortVideos(mode) }
        }
        // 局域网遥控：家长设置开启后启动手机遥控服务，关闭后停止
        viewModelScope.launch {
            settings.settings
                .map { it.remoteEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) startRemoteServer() else stopRemoteServer()
                }
        }
        // 自动检查更新：启动后隔一会儿查一次，6 小时内不重复查
        viewModelScope.launch {
            delay(1500)
            val last = settings.settings.first().lastUpdateCheckMs
            if (System.currentTimeMillis() - last > AUTO_CHECK_INTERVAL_MS) checkForUpdate()
        }
    }

    /** 检查 GitHub Releases 是否有新版本；[manual] 为 true 时把结果反馈到设置页。 */
    fun checkForUpdate(manual: Boolean = false) {
        if (_state.value.updateChecking) return
        if (!manual && appVersion.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(updateChecking = true, updateMessage = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) { UpdateChecker.check(appVersion) }
            }
            settings.markUpdateChecked()
            result.fold(
                onSuccess = { info ->
                    val skipped = _state.value.settings.skippedUpdateVersion
                    val show = info != null && info.versionName != skipped
                    _state.update {
                        it.copy(
                            updateChecking = false,
                            availableUpdate = if (show) info else null,
                            updateMessage = when {
                                !manual -> null
                                info == null -> "已是最新版本（v$appVersion）"
                                !show -> "v${info.versionName} 已忽略，可稍后再检查"
                                else -> null
                            },
                        )
                    }
                },
                onFailure = { error ->
                    _state.update {
                        it.copy(
                            updateChecking = false,
                            updateMessage = if (manual) {
                                "检查失败：${error.message ?: "网络不可用"}"
                            } else {
                                it.updateMessage
                            },
                        )
                    }
                },
            )
        }
    }

    /** 家长选择忽略这个版本，之后不再提示；下次发版仍会提示。 */
    fun skipUpdateVersion(version: String) =
        viewModelScope.launch {
            settings.skipUpdateVersion(version)
            _state.update { it.copy(availableUpdate = null, updateMessage = null) }
        }

    /** 关掉首页的更新提示（只在本次会话隐藏，不写入忽略）。 */
    fun dismissUpdate() = _state.update { it.copy(availableUpdate = null) }

    /**
     * 应用内下载并安装更新：下载 APK 到 cache，再调起系统安装器覆盖安装。
     * 没授予「安装未知应用」权限时先跳到系统设置页。
     */
    fun downloadUpdate() {
        val info = _state.value.availableUpdate ?: return
        if (_state.value.updateDownloading) return
        val app = getApplication<Application>()
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            _state.update { it.copy(updateMessage = "这个版本没有提供安装包，请到 Release 页手动下载") }
            return
        }
        if (!ApkUpdater.canInstall(app)) {
            ApkUpdater.openInstallPermissionSettings(app)
            _state.update {
                it.copy(updateMessage = "请先打开「允许安装未知应用」，返回后再点一次下载安装")
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    updateDownloading = true,
                    updateProgress = 0,
                    updateMessage = "正在下载 v${info.versionName}…",
                )
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    ApkUpdater.download(app, url, info.versionName, info.apkSha256) { progress ->
                        _state.update {
                            it.copy(
                                updateProgress = progress.percent,
                                updateMessage = formatDownloadProgress(info.versionName, progress),
                            )
                        }
                    }
                }
            }
            result.fold(
                onSuccess = { apk ->
                    val launched = ApkUpdater.install(app, apk)
                    _state.update {
                        it.copy(
                            updateDownloading = false,
                            updateProgress = 100,
                            updateMessage = if (launched) {
                                "下载完成，请在系统弹窗中确认安装"
                            } else {
                                "下载完成，但无法调起安装器，请到设置里手动安装"
                            },
                        )
                    }
                },
                onFailure = { error ->
                    _state.update {
                        it.copy(
                            updateDownloading = false,
                            updateProgress = 0,
                            updateMessage = "下载失败：${error.message ?: "网络不可用"}",
                        )
                    }
                },
            )
        }
    }

    /** 按当前排序方式重排已有列表，保持「上次观看」定位不丢。 */
    private fun resortVideos(mode: SortMode) {
        _state.update { current ->
            if (current.videos.isEmpty()) return@update current
            val currentUri = current.videos.getOrNull(current.startIndex)?.uri?.toString()
            val sorted = current.videos.sortedFor(mode)
            val newIndex = sorted.indexOfFirst { it.uri.toString() == currentUri }
            current.copy(
                videos = sorted,
                startIndex = if (newIndex >= 0) newIndex else 0,
            )
        }
    }

    /** 把保存的勾选集合和当前目录列表对齐；从未筛选或全部失效时默认全部参与播放。 */
    private fun resolveSelection(folders: List<SavedFolder>, saved: Set<String>?): Set<String> {
        val all = folders.map { it.uri.toString() }.toSet()
        if (saved == null) return all
        val picked = saved.intersect(all)
        return if (picked.isEmpty()) all else picked
    }

    /** 按新的勾选集合就地过滤播放列表，保持当前视频的续播定位。 */
    private fun rebuildVideos(selection: Set<String>) {
        val current = _state.value
        val currentUri = current.videos.getOrNull(current.startIndex)?.uri?.toString()
        val filtered = folderVideos.filterKeys { it in selection }.values.flatten()
            .sortedFor(current.settings.sortMode)
        val index = filtered.indexOfFirst { it.uri.toString() == currentUri }
        _state.value = current.copy(
            selectedFolderUris = selection,
            videos = filtered,
            startIndex = if (index >= 0) index else 0,
            startPositionMs = if (index >= 0) current.startPositionMs else 0L,
            lastDurationMs = if (index >= 0) current.lastDurationMs else 0L,
            canResume = index >= 0,
            error = null,
        )
    }

    private suspend fun restore() {
        val app = getApplication<Application>()
        val folders = settings.folders.first()
        if (folders.isEmpty()) {
            _state.update { it.copy(loading = false) }
            return
        }
        val valid = folders.filter { f ->
            app.contentResolver.persistedUriPermissions.any {
                it.uri == f.uri && it.isReadPermission
            }
        }
        // 清理已失效授权的文件夹
        folders.filter { it !in valid }.forEach {
            settings.removeFolder(it.uri)
            FolderScanner.clearCache(app, it.uri)
        }
        if (valid.isEmpty()) {
            _state.update {
                it.copy(
                    loading = false,
                    error = "文件夹授权已失效，请重新选择动画文件夹",
                )
            }
            return
        }
        // 先用上次的扫描缓存把首页铺出来，真正的扫描放后台，启动不用干等
        val cachedByFolder = LinkedHashMap<String, List<VideoItem>>()
        val counts = LinkedHashMap<String, Int>()
        valid.forEach { folder ->
            val vids = FolderScanner.loadCache(app, folder.uri).orEmpty()
                .map { v -> v.copy(folderName = folder.name) }
            counts[folder.uri.toString()] = vids.size
            cachedByFolder[folder.uri.toString()] = vids
        }
        folderVideos = cachedByFolder
        val savedSelection = settings.selectedFolders.first()
        val selection = resolveSelection(valid, savedSelection)
        // 保存的勾选里有已经移除的目录时顺手归一化，避免以后新增目录时算错默认勾选
        if (savedSelection != null && savedSelection != selection) {
            settings.setSelectedFolders(selection)
        }
        val cached = cachedByFolder.filterKeys { it in selection }.values.flatten()
        val pid = settings.settings.first().activeProfileId
        val saved = settings.progress(pid).first()
        val mode = settings.settings.first().sortMode
        val ordered = cached.sortedFor(mode)
        val savedIndex = ordered.indexOfFirst { it.uri.toString() == saved.videoUri }
        _state.update {
            it.copy(
                loading = false,
                folders = valid,
                folderCounts = counts,
                selectedFolderUris = selection,
                videos = ordered,
                scanning = true,
                error = null,
                startIndex = if (savedIndex >= 0) savedIndex else 0,
                startPositionMs = if (savedIndex >= 0) saved.positionMs else 0L,
                lastDurationMs = if (savedIndex >= 0) saved.durationMs else 0L,
                canResume = savedIndex >= 0,
            )
        }
        startScan(valid)
    }

    /** 启动 / 切换文件夹后的扫描任务；同一时间只保留一个。 */
    private fun startScan(folders: List<SavedFolder>, force: Boolean = true) {
        if (folders.isEmpty()) return
        if (!force && scanJob?.isActive == true) return
        scanJob?.cancel()
        lastScanStartMs = System.currentTimeMillis()
        _state.update { it.copy(scanning = true, error = null, folders = folders) }
        scanJob = viewModelScope.launch { scanAll(folders) }
    }

    /** 回到前台时刷新：启动时 restore 已经扫过的话，2 秒内不重复扫描。 */
    fun onForeground() {
        if (scanJob?.isActive == true) return
        if (System.currentTimeMillis() - lastScanStartMs < 2_000L) return
        startScan(_state.value.folders, force = true)
    }

    /** 添加一个动画文件夹（可多次添加，累加成播放列表）。 */
    fun addFolder(uri: Uri) {
        val app = getApplication<Application>()
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // Some providers do not support persistable permissions.
        }
        val name = folderName(uri)
        viewModelScope.launch {
            settings.addFolder(uri, name)
            val folders = settings.folders.first()
            val savedSelection = settings.selectedFolders.first()
            val selection = resolveSelection(folders, savedSelection)
            if (savedSelection != null && savedSelection != selection) {
                settings.setSelectedFolders(selection)
            }
            _state.update {
                it.copy(
                    loading = false,
                    folders = folders,
                    selectedFolderUris = selection,
                    error = null,
                )
            }
            startScan(folders)
        }
    }

    fun removeFolder(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            settings.removeFolder(uri)
            FolderScanner.clearCache(app, uri)
            val folders = settings.folders.first()
            if (folders.isEmpty()) {
                scanJob?.cancel()
                folderVideos = emptyMap()
                _state.update {
                    it.copy(
                        folders = emptyList(),
                        folderCounts = emptyMap(),
                        selectedFolderUris = emptySet(),
                        videos = emptyList(),
                        scanning = false,
                        canResume = false,
                        error = null,
                    )
                }
            } else {
                val savedSelection = settings.selectedFolders.first()
                val selection = resolveSelection(folders, savedSelection)
                if (savedSelection != null && savedSelection != selection) {
                    settings.setSelectedFolders(selection)
                }
                _state.update {
                    it.copy(
                        folders = folders,
                        selectedFolderUris = selection,
                    )
                }
                startScan(folders)
            }
        }
    }

    /** 清空所有文件夹，回到「重新选择文件夹」的初始状态。 */
    fun removeAllFolders() {
        val app = getApplication<Application>()
        val oldFolders = _state.value.folders
        viewModelScope.launch {
            settings.clearFolders()
            oldFolders.forEach { FolderScanner.clearCache(app, it.uri) }
            scanJob?.cancel()
            folderVideos = emptyMap()
            _state.update {
                it.copy(
                    folders = emptyList(),
                    folderCounts = emptyMap(),
                    selectedFolderUris = emptySet(),
                    videos = emptyList(),
                    scanning = false,
                    canResume = false,
                    error = null,
                )
            }
        }
    }

    fun rescan() {
        startScan(_state.value.folders, force = true)
    }

    /** 勾选 / 取消某个目录参与播放；至少保留一个目录。 */
    fun toggleFolderSelection(uri: Uri) {
        val key = uri.toString()
        val current = _state.value
        val all = current.folders.map { it.uri.toString() }.toSet()
        if (key !in all) return
        val selected = if (current.selectedFolderUris.isEmpty()) {
            all
        } else {
            current.selectedFolderUris.intersect(all)
        }
        val next = if (key in selected) {
            if (selected.size <= 1) return
            selected - key
        } else {
            selected + key
        }
        rebuildVideos(next)
        viewModelScope.launch { settings.setSelectedFolders(next) }
    }

    /** 一键勾选全部目录。 */
    fun selectAllFolders() {
        val all = _state.value.folders.map { it.uri.toString() }.toSet()
        if (all.isEmpty()) return
        rebuildVideos(all)
        viewModelScope.launch { settings.setSelectedFolders(all) }
    }

    private suspend fun scanAll(folders: List<SavedFolder>) {
        val app = getApplication<Application>()
        val byFolder = LinkedHashMap<String, List<VideoItem>>()
        val all = ArrayList<VideoItem>()
        val counts = LinkedHashMap<String, Int>()
        for (folder in folders) {
            currentCoroutineContext().ensureActive()
            val vids = FolderScanner.scan(app, folder.uri)
                .map { it.copy(folderName = folder.name) }
            FolderScanner.saveCache(app, folder.uri, vids)
            counts[folder.uri.toString()] = vids.size
            byFolder[folder.uri.toString()] = vids
            all.addAll(vids)
        }
        currentCoroutineContext().ensureActive()
        folderVideos = byFolder
        if (all.isEmpty()) {
            _state.update {
                it.copy(
                    scanning = false,
                    folders = folders,
                    folderCounts = counts,
                    videos = emptyList(),
                    canResume = false,
                    error = "没有找到视频文件",
                )
            }
            return
        }
        val pid = settings.settings.first().activeProfileId
        val saved = settings.progress(pid).first()
        val mode = settings.settings.first().sortMode
        val currentSelection = _state.value.selectedFolderUris
        val selection = resolveSelection(
            folders,
            currentSelection.ifEmpty { settings.selectedFolders.first() },
        )
        val persistedSelection = settings.selectedFolders.first()
        if (persistedSelection != null && persistedSelection != selection) {
            settings.setSelectedFolders(selection)
        }
        // 扫描结果先按勾选目录和家长选的排序方式整理，再定位断点
        val filtered = byFolder.filterKeys { it in selection }.values.flatten().sortedFor(mode)
        val savedIndex = filtered.indexOfFirst { it.uri.toString() == saved.videoUri }
        _state.update { current ->
            val same = current.videos.size == filtered.size &&
                current.videos.indices.all { i ->
                    val a = current.videos[i]
                    val b = filtered[i]
                    a.uri == b.uri && a.name == b.name && a.size == b.size &&
                        a.lastModified == b.lastModified &&
                        a.subtitleUri == b.subtitleUri &&
                        a.folderName == b.folderName
                }
            current.copy(
                scanning = false,
                folders = folders,
                folderCounts = counts,
                selectedFolderUris = selection,
                // 内容没变化时保留原列表对象，避免封面全部重新加载
                videos = if (same) current.videos else filtered,
                error = null,
                startIndex = if (savedIndex >= 0) savedIndex else 0,
                startPositionMs = if (savedIndex >= 0) saved.positionMs else 0L,
                lastDurationMs = if (savedIndex >= 0) saved.durationMs else 0L,
                canResume = savedIndex >= 0,
            )
        }
    }

    fun saveProgress(videoUri: String, positionMs: Long, durationMs: Long) {
        viewModelScope.launch { settings.saveProgress(videoUri, positionMs, durationMs) }
        val videos = _state.value.videos
        val index = videos.indexOfFirst { it.uri.toString() == videoUri }
        if (index >= 0) {
            _state.value = _state.value.copy(
                startIndex = index,
                startPositionMs = positionMs,
                lastDurationMs = if (durationMs > 0) durationMs else _state.value.lastDurationMs,
            )
        }
    }

    /** 从指定视频开始播放（宝宝在封面墙点选）；这一集看过一半就接着上次的位置。 */
    fun playAt(index: Int) {
        val state = _state.value
        val item = state.videos.getOrNull(index) ?: return
        val saved = state.videoProgress[item.uri.toString()]
        val resumeMs = if (saved != null && saved.isResumable) saved.positionMs else 0L
        val durationMs = saved?.durationMs ?: 0L
        _state.value = state.copy(
            startIndex = index,
            startPositionMs = resumeMs,
            lastDurationMs = durationMs,
            canResume = true,
        )
        viewModelScope.launch {
            settings.saveProgress(item.uri.toString(), resumeMs, durationMs)
        }
    }

    fun setSortMode(mode: SortMode) = viewModelScope.launch { settings.setSortMode(mode) }

    // ---- 局域网手机遥控 ----

    private suspend fun startRemoteServer() {
        stopRemoteServer()
        if (settings.settings.first().remoteCode.isBlank()) settings.regenerateRemoteCode()
        val server = LanRemoteServer(
            preferredPort = LanRemoteServer.DEFAULT_PORT,
            codeProvider = { _state.value.settings.remoteCode },
            stateProvider = { RemoteControlHub.currentState() },
            commandSink = { command -> RemoteControlHub.send(command) },
            deviceNameProvider = {
                val model = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "安卓设备"
                "宝宝播放器 · $model"
            },
        )
        val started = withContext(Dispatchers.IO) { server.start() }
        if (started) {
            remoteServer = server
            _state.update {
                it.copy(
                    remoteRunning = true,
                    remotePort = server.actualPort,
                    remoteError = null,
                    remoteAddresses = LanAddresses.ipv4(),
                    remoteInstanceId = server.instanceId,
                )
            }
        } else {
            _state.update {
                it.copy(
                    remoteRunning = false,
                    remotePort = 0,
                    remoteError = server.error ?: "遥控服务启动失败",
                    remoteAddresses = emptyList(),
                    remoteInstanceId = "",
                )
            }
        }
    }

    private fun stopRemoteServer() {
        runCatching { remoteServer?.stop() }
        remoteServer = null
        _state.update {
            it.copy(
                remoteRunning = false,
                remotePort = 0,
                remoteError = null,
                remoteAddresses = emptyList(),
                remoteInstanceId = "",
            )
        }
    }

    fun setRemoteEnabled(enabled: Boolean) =
        viewModelScope.launch { settings.setRemoteEnabled(enabled) }

    fun regenerateRemoteCode() =
        viewModelScope.launch { settings.regenerateRemoteCode() }

    // ---- 距离保护 ----

    fun setDistanceGuardEnabled(enabled: Boolean) =
        viewModelScope.launch { settings.setDistanceGuardEnabled(enabled) }

    fun setDistanceGuardThresholdCm(cm: Int) =
        viewModelScope.launch { settings.setDistanceGuardThresholdCm(cm) }

    fun setDistanceGuardHoldSeconds(seconds: Int) =
        viewModelScope.launch { settings.setDistanceGuardHoldSeconds(seconds) }

    // ---- 家长设置 ----

    fun setScaleMode(mode: ScaleMode) = viewModelScope.launch { settings.setScaleMode(mode) }

    fun setVolumeLimitPercent(percent: Int) =
        viewModelScope.launch { settings.setVolumeLimitPercent(percent) }

    fun setDailyLimitMinutes(minutes: Int) =
        viewModelScope.launch { settings.setDailyLimitMinutes(minutes) }

    fun setChildLockEnabled(enabled: Boolean) =
        viewModelScope.launch { settings.setChildLockEnabled(enabled) }

    fun setParentPin(pin: String?, question: String? = null, answer: String? = null) =
        viewModelScope.launch { settings.setParentPin(pin, question, answer) }

    fun setLoopMode(mode: LoopMode) =
        viewModelScope.launch { settings.setLoopMode(mode) }

    fun setLoopPlaylist(enabled: Boolean) =
        setLoopMode(if (enabled) LoopMode.ALL else LoopMode.OFF)

    fun setSwipeUpIsNext(enabled: Boolean) =
        viewModelScope.launch { settings.setSwipeUpIsNext(enabled) }

    fun setContinuousRestMinutes(minutes: Int) =
        viewModelScope.launch { settings.setContinuousRestMinutes(minutes) }

    fun setEyeCareMode(enabled: Boolean) =
        viewModelScope.launch { settings.setEyeCareMode(enabled) }

    fun setPlaybackSpeed(speed: Float) =
        viewModelScope.launch { settings.setPlaybackSpeed(speed) }

    fun setMonoAudio(enabled: Boolean) =
        viewModelScope.launch { settings.setMonoAudio(enabled) }

    fun setLimitLoudness(enabled: Boolean) =
        viewModelScope.launch { settings.setLimitLoudness(enabled) }

    fun setKeepPlayingScreenOff(enabled: Boolean) =
        viewModelScope.launch { settings.setKeepPlayingScreenOff(enabled) }

    fun setAllowedHours(startHour: Int, endHour: Int) =
        viewModelScope.launch { settings.setAllowedHours(startHour, endHour) }

    fun addUsageSeconds(seconds: Long) =
        viewModelScope.launch {
            settings.addUsageSeconds(
                LocalDate.now().toString(),
                seconds,
                _state.value.settings.activeProfileId,
            )
        }

    fun resetTodayUsage() =
        viewModelScope.launch {
            settings.resetUsage(
                LocalDate.now().toString(),
                _state.value.settings.activeProfileId,
            )
        }

    // ---- 系列分组 / 宝宝档案 ----

    fun setGroupBySeries(enabled: Boolean) =
        viewModelScope.launch { settings.setGroupBySeries(enabled) }

    fun setAutoSubtitle(enabled: Boolean) =
        viewModelScope.launch { settings.setAutoSubtitle(enabled) }

    fun setWakeWordEnabled(enabled: Boolean) =
        viewModelScope.launch { settings.setWakeWordEnabled(enabled) }

    fun setWakeWord(word: String) =
        viewModelScope.launch { settings.setWakeWord(word) }

    fun addProfile(name: String) = viewModelScope.launch { settings.addProfile(name) }

    fun renameProfile(id: String, name: String) =
        viewModelScope.launch { settings.renameProfile(id, name) }

    fun removeProfile(id: String) = viewModelScope.launch {
        val wasActive = _state.value.settings.activeProfileId == id
        settings.removeProfile(id)
        if (wasActive) repositionFromSaved()
    }

    fun setActiveProfile(id: String) = viewModelScope.launch {
        settings.setActiveProfile(id)
        repositionFromSaved()
    }

    /** 切换宝宝档案后，直接用当前列表按新档案的进度重新定位断点，无需重扫。 */
    private suspend fun repositionFromSaved() {
        val pid = settings.settings.first().activeProfileId
        val saved = settings.progress(pid).first()
        _state.update { current ->
            val idx = current.videos.indexOfFirst { it.uri.toString() == saved.videoUri }
            current.copy(
                startIndex = if (idx >= 0) idx else 0,
                startPositionMs = if (idx >= 0) saved.positionMs else 0L,
                lastDurationMs = if (idx >= 0) saved.durationMs else 0L,
                canResume = idx >= 0,
            )
        }
    }

    /** 恢复出厂设置：清空所有设置 / 进度 / 观看记录，以及封面和扫描缓存。 */
    fun factoryReset() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val oldFolders = _state.value.folders
            scanJob?.cancel()
            settings.factoryReset()
            folderVideos = emptyMap()
            com.babyplayer.app.distance.DistanceGuardPrefs(app).clear()
            // 密码错误计数也一起清掉，重置后家长能正常输入新密码
            PinAttempts.reset(app)
            // 先切到空首页，让旧的封面加载任务随页面销毁，再清缓存
            _state.value = HomeUiState(loading = false)
            oldFolders.forEach { FolderScanner.clearCache(app, it.uri) }
            runCatching { ThumbnailLoader.get(app).clearDiskCache() }
        }
    }

    private fun folderName(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val tail = docId.substringAfterLast(':').substringAfterLast('/')
        return tail.ifBlank { "动画文件夹" }
    }

    override fun onCleared() {
        runCatching { remoteServer?.stop() }
        remoteServer = null
        super.onCleared()
    }

    companion object {
        // 自动检查更新的最小间隔：6 小时
        private const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}

/** 下载进度提示：百分比 · 实时速度 · 预计剩余时间。 */
private fun formatDownloadProgress(version: String, progress: DownloadProgress): String {
    val builder = StringBuilder("正在下载 v")
        .append(version)
        .append("… ")
        .append(progress.percent)
        .append('%')
    if (progress.bytesPerSecond > 0L) {
        builder.append(" · ").append(formatDownloadSpeed(progress.bytesPerSecond))
        if (progress.totalBytes > 0L && progress.downloadedBytes < progress.totalBytes) {
            val remain = progress.totalBytes - progress.downloadedBytes
            val seconds = remain / progress.bytesPerSecond
            if (seconds >= 1L) {
                builder.append(" · 约剩 ")
                if (seconds >= 60L) {
                    builder.append(seconds / 60L).append(" 分 ").append(seconds % 60L).append(" 秒")
                } else {
                    builder.append(seconds).append(" 秒")
                }
            }
        }
    }
    return builder.toString()
}

private fun formatDownloadSpeed(bytesPerSecond: Long): String =
    if (bytesPerSecond >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1048576.0)
    } else {
        "${bytesPerSecond / 1024L} KB/s"
    }
