package com.babyplayer.desktop

import com.babyplayer.remote.LanAddresses
import com.babyplayer.remote.LanRemoteServer
import com.babyplayer.remote.RemoteCommand
import com.babyplayer.remote.RemoteControlHub
import com.babyplayer.remote.RemoteState
import javafx.animation.AnimationTimer
import javafx.application.Application
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.Slider
import javafx.scene.control.Tooltip
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.TransferMode
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.scene.media.MediaView
import javafx.scene.paint.Color
import javafx.stage.DirectoryChooser
import javafx.stage.FileChooser
import javafx.stage.Stage
import javafx.util.Duration
import java.io.File
import kotlin.math.roundToInt

/** 电脑版内置 JavaFX 媒体播放器可解码的格式（MP4 H.264/AAC 最稳）。 */
private val DESKTOP_PLAYABLE = setOf("mp4", "m4v", "mov", "mp3", "m4a", "aac", "wav", "aiff")

class BabyPlayerDesktopApp : Application() {
    private val settings = DesktopSettings()

    private var stage: Stage? = null
    private var mediaPlayer: MediaPlayer? = null
    private var mediaView: MediaView? = null
    private var remoteServer: LanRemoteServer? = null
    private val hubToken = Any()

    private val videos = mutableListOf<File>()
    private var currentIndex = -1

    // UI
    private val titleLabel = Label("未打开视频").apply { style = "-fx-text-fill: #e8e8e8; -fx-font-size: 15px; -fx-font-weight: bold;" }
    private val playlistView = ListView<String>()
    private val videoHolder = StackPane()
    private val playPauseButton = Button("▶ 播放")
    private val prevButton = Button("⏮ 上一个")
    private val nextButton = Button("⏭ 下一个")
    private val replayButton = Button("↺ 重播")
    private val muteButton = Button("🔊")
    private val fullScreenButton = Button("全屏")
    private val seekSlider = Slider(0.0, 1000.0, 0.0).apply { isDisable = true }
    private val timeLabel = Label("00:00 / 00:00").apply { style = "-fx-text-fill: #cfcfcf;" }
    private val volumeSlider = Slider(0.0, 100.0, 70.0)
    private val volumeLabel = Label("音量 70%").apply { style = "-fx-text-fill: #cfcfcf;" }
    private val statusLabel = Label("").apply { style = "-fx-text-fill: #9fd3ff;" }
    private val remoteLabel = Label("").apply { style = "-fx-text-fill: #cfcfcf;" }
    private val remoteToggleButton = Button("关闭遥控")
    private val remoteCodeButton = Button("更换遥控码")
    private val copyRemoteButton = Button("复制地址")

    private var scrubbing = false
    private var lastStateNanos = 0L
    private var lastSaveNanos = 0L
    private var pendingResumeMs = 0L

    override fun start(primaryStage: Stage) {
        settings.load()
        settings.ensureRemoteCode()
        settings.save()
        stage = primaryStage

        val root = BorderPane()
        root.style = "-fx-background-color: #16181d;"
        root.top = buildTopBar()
        root.center = buildCenter()
        root.right = buildPlaylistPanel()
        root.bottom = buildBottomBar()

        val scene = Scene(root, 1180.0, 740.0)
        scene.addEventFilter(KeyEvent.KEY_PRESSED) { e -> onKey(e) }
        primaryStage.title = "宝宝播放器 · 电脑版"
        primaryStage.scene = scene
        primaryStage.minWidth = 860.0
        primaryStage.minHeight = 560.0
        primaryStage.setOnCloseRequest { shutdown() }

        installRemoteControl()
        startRemoteServerIfEnabled()
        setupDragAndDrop(scene)

        volumeSlider.value = settings.volume * 100.0
        updateVolumeLabel()

        // 恢复上次播放
        val lastFile = settings.lastFile
        val lastFolder = settings.lastFolder
        if (lastFolder.isNotBlank() && File(lastFolder).isDirectory) {
            val folder = File(lastFolder)
            loadFolder(folder)
            val idx = videos.indexOfFirst { it.absolutePath == lastFile }
            if (idx >= 0) {
                pendingResumeMs = settings.lastPositionMs
                playIndex(idx)
            }
        }

        primaryStage.show()
        // 支持把文件夹或视频拖到程序图标 / 命令行传入路径打开
        parameters.raw.firstOrNull()?.takeIf { it.isNotBlank() }?.let { openSingleFileForPath(it) }
        startTimer()
    }

    // ---------------------------------------------------------------- UI 构建

    private fun buildTopBar(): HBox {
        val openFolder = Button("打开文件夹").apply { setOnAction { chooseFolder() } }
        val openFile = Button("打开文件").apply { setOnAction { chooseFile() } }
        val refresh = Button("刷新列表").apply { setOnAction { refreshFolder() } }
        val bar = HBox(8.0, openFolder, openFile, refresh, titleLabel)
        bar.alignment = Pos.CENTER_LEFT
        bar.padding = Insets(10.0, 12.0, 10.0, 12.0)
        bar.style = "-fx-background-color: #1f232b;"
        HBox.setHgrow(titleLabel, Priority.ALWAYS)
        titleLabel.maxWidth = Double.MAX_VALUE
        return bar
    }

    private fun buildCenter(): StackPane {
        val holder = videoHolder
        holder.style = "-fx-background-color: #000000;"
        val view = MediaView()
        view.setPreserveRatio(true)
        view.isSmooth = true
        mediaView = view
        holder.children.add(view)
        view.fitWidthProperty().bind(holder.widthProperty())
        view.fitHeightProperty().bind(holder.heightProperty())

        val overlay = VBox()
        overlay.alignment = Pos.BOTTOM_CENTER
        overlay.isPickOnBounds = false
        val controls = HBox(8.0)
        controls.alignment = Pos.CENTER
        controls.padding = Insets(8.0)
        controls.style = "-fx-background-color: rgba(20,22,28,0.78);"
        controls.isPickOnBounds = true

        prevButton.setOnAction { playIndex(currentIndex - 1) }
        playPauseButton.setOnAction { togglePlayPause() }
        nextButton.setOnAction { playIndex(currentIndex + 1) }
        replayButton.setOnAction { replay() }
        muteButton.setOnAction { toggleMute() }
        fullScreenButton.setOnAction { toggleFullScreen() }
        listOf(prevButton, playPauseButton, nextButton, replayButton, muteButton, fullScreenButton).forEach {
            it.style = "-fx-background-color: #2d3340; -fx-text-fill: #f0f0f0; -fx-background-radius: 6; -fx-padding: 6 12 6 12;"
        }

        seekSlider.prefWidth = 380.0
        seekSlider.setOnMousePressed { scrubbing = true }
        seekSlider.setOnMouseReleased {
            scrubbing = false
            seekTo(seekSlider.value.roundToInt().toLong())
        }

        volumeSlider.prefWidth = 110.0
        volumeSlider.valueProperty().addListener { _, _, newValue ->
            val v = (newValue.toDouble() / 100.0).coerceIn(0.0, 1.0)
            mediaPlayer?.setVolume(v)
            settings.volume = v
            updateVolumeLabel()
        }

        controls.children.addAll(prevButton, playPauseButton, nextButton, replayButton, seekSlider, timeLabel, muteButton, volumeSlider, volumeLabel, fullScreenButton)
        overlay.children.add(controls)

        holder.children.add(overlay)
        return holder
    }

    private fun buildPlaylistPanel(): VBox {
        playlistView.style = "-fx-control-inner-background: #1c2027; -fx-text-fill: #e8e8e8; -fx-background-color: #1c2027;"
        playlistView.setCellFactory {
            object : ListCell<String>() {
                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty || item == null) null else item
                    style = if (empty) "" else "-fx-text-fill: #e8e8e8; -fx-padding: 4 6 4 6;"
                }
            }
        }
        playlistView.selectionModel.selectedIndexProperty().addListener { _, _, newIndex ->
            val i = newIndex?.toInt() ?: -1
            if (i >= 0 && i != currentIndex && i < videos.size) {
                pendingResumeMs = 0L
                playIndex(i)
            }
        }
        val header = Label("播放列表").apply { style = "-fx-text-fill: #e8e8e8; -fx-font-weight: bold;" }
        val box = VBox(6.0, header, playlistView)
        VBox.setVgrow(playlistView, Priority.ALWAYS)
        box.padding = Insets(8.0)
        box.prefWidth = 280.0
        box.style = "-fx-background-color: #1c2027;"
        return box
    }

    private fun buildBottomBar(): HBox {
        remoteToggleButton.setOnAction { toggleRemote() }
        remoteCodeButton.setOnAction {
            settings.regenerateRemoteCode()
            settings.save()
            updateRemoteLabel()
        }
        copyRemoteButton.setOnAction { copyRemoteInfo() }
        listOf(remoteToggleButton, remoteCodeButton, copyRemoteButton).forEach {
            it.style = "-fx-background-color: #2d3340; -fx-text-fill: #f0f0f0; -fx-background-radius: 6; -fx-padding: 4 10 4 10;"
        }
        val bar = HBox(10.0, statusLabel, remoteLabel, remoteToggleButton, remoteCodeButton, copyRemoteButton)
        bar.alignment = Pos.CENTER_LEFT
        bar.padding = Insets(8.0, 12.0, 8.0, 12.0)
        bar.style = "-fx-background-color: #1f232b;"
        return bar
    }

    // ---------------------------------------------------------------- 文件与播放

    private fun chooseFolder() {
        val chooser = DirectoryChooser()
        chooser.title = "选择动画文件夹"
        settings.lastFolder.takeIf { it.isNotBlank() }?.let { dir ->
            File(dir).takeIf { it.isDirectory }?.let { chooser.initialDirectory = it }
        }
        val dir = chooser.showDialog(stage) ?: return
        loadFolder(dir)
        if (videos.isNotEmpty()) {
            pendingResumeMs = 0L
            playIndex(0)
        }
    }

    private fun chooseFile() {
        val chooser = FileChooser()
        chooser.title = "选择视频文件"
        chooser.extensionFilters.add(
            FileChooser.ExtensionFilter("视频文件", "*.mp4", "*.m4v", "*.mov", "*.mkv", "*.avi", "*.webm", "*.flv", "*.ts", "*.mp3", "*.m4a"),
        )
        settings.lastFolder.takeIf { it.isNotBlank() }?.let { dir ->
            File(dir).takeIf { it.isDirectory }?.let { chooser.initialDirectory = it }
        }
        val file = chooser.showOpenDialog(stage) ?: return
        val folder = file.parentFile
        if (folder != null) {
            loadFolder(folder)
            val idx = videos.indexOfFirst { it.absolutePath == file.absolutePath }
            pendingResumeMs = 0L
            if (idx >= 0) playIndex(idx) else openSingleFile(file)
        }
    }

    private fun refreshFolder() {
        val folder = settings.lastFolder.takeIf { it.isNotBlank() }?.let { File(it) } ?: return
        if (!folder.isDirectory) return
        val current = videos.getOrNull(currentIndex)?.absolutePath
        loadFolder(folder)
        val idx = videos.indexOfFirst { it.absolutePath == current }
        if (idx >= 0) {
            currentIndex = idx
            playlistView.selectionModel.select(idx)
            updateTitle()
        }
    }

    private fun loadFolder(folder: File) {
        videos.clear()
        videos.addAll(loadVideosFromFolder(folder))
        settings.lastFolder = folder.absolutePath
        settings.save()
        updatePlaylistView()
    }

    private fun updatePlaylistView() {
        playlistView.items.setAll(videos.mapIndexed { i, f -> "${i + 1}. ${f.name}" })
        if (currentIndex in videos.indices) {
            playlistView.selectionModel.select(currentIndex)
            playlistView.scrollTo(currentIndex)
        }
    }

    private fun openSingleFile(file: File) {
        videos.clear()
        videos.add(file)
        updatePlaylistView()
        playIndex(0)
    }

    private fun playIndex(index: Int) {
        if (videos.isEmpty()) return
        val size = videos.size
        val target = if (settings.loopPlaylist) ((index % size) + size) % size else index.coerceIn(0, size - 1)
        if (target !in videos.indices) return
        disposePlayer()
        currentIndex = target
        val file = videos[target]
        if (file.extension.lowercase() !in DESKTOP_PLAYABLE) {
            showPlaybackError("电脑版内置播放器暂不支持 .${file.extension} 格式，请转成 MP4（H.264 + AAC）后再播放。")
            updateTitle()
            return
        }
        val player = try {
            val media = Media(file.toURI().toString())
            MediaPlayer(media)
        } catch (e: Exception) {
            showPlaybackError("无法打开 ${file.name}：${e.message ?: "未知错误"}")
            updateTitle()
            return
        }
        mediaPlayer = player
        mediaView?.mediaPlayer = player
        player.volume = (volumeSlider.value / 100.0).coerceIn(0.0, 1.0)
        player.setMute(muteButton.text == "🔇")
        player.setOnEndOfMedia { onMediaEnded() }
        player.setOnError { Platform.runLater { showPlaybackError("播放出错：${player.error?.message ?: "无法解码该视频"}") } }
        player.setOnPlaying { updatePlayPauseButton(true) }
        player.setOnPaused { updatePlayPauseButton(false) }
        player.setOnStopped { updatePlayPauseButton(false) }
        player.setOnReady {
            val resume = pendingResumeMs
            pendingResumeMs = 0L
            val total = player.totalDuration.toMillisSafe()
            if (resume in 1..(total - 1000).coerceAtLeast(1)) player.seek(Duration.millis(resume.toDouble()))
            player.play()
        }
        settings.lastFile = file.absolutePath
        settings.lastPositionMs = 0L
        settings.save()
        seekSlider.isDisable = false
        if (playlistView.selectionModel.selectedIndex != target) {
            playlistView.selectionModel.select(target)
        }
        playlistView.scrollTo(target)
        updateTitle()
        updatePlayPauseButton(true)
        statusLabel.text = ""
    }

    private fun openSingleFileForPath(path: String) {
        val file = File(path)
        if (file.isDirectory) {
            loadFolder(file)
            if (videos.isNotEmpty()) playIndex(0)
        } else if (file.isFile) {
            loadFolder(file.parentFile ?: return)
            val idx = videos.indexOfFirst { it.absolutePath == file.absolutePath }
            if (idx >= 0) playIndex(idx) else openSingleFile(file)
        }
    }

    private fun disposePlayer() {
        savePositionNow()
        val old = mediaPlayer
        mediaPlayer = null
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.dispose() }
        }
        mediaView?.mediaPlayer = null
    }

    private fun onMediaEnded() {
        if (settings.loopMode == 1 && videos.isNotEmpty()) {
            pendingResumeMs = 0L
            playIndex(currentIndex)
            return
        }
        val hasNext = currentIndex + 1 < videos.size
        if (hasNext) {
            pendingResumeMs = 0L
            playIndex(currentIndex + 1)
        } else if (settings.loopMode == 2 && videos.isNotEmpty()) {
            pendingResumeMs = 0L
            playIndex(0)
        } else {
            updatePlayPauseButton(false)
        }
    }

    private fun togglePlayPause() {
        val player = mediaPlayer ?: return
        if (player.status == MediaPlayer.Status.PLAYING) player.pause() else player.play()
    }

    private fun replay() {
        val player = mediaPlayer ?: return
        player.seek(Duration.ZERO)
        player.play()
    }

    private fun toggleMute() {
        val player = mediaPlayer ?: return
        val muted = !player.isMute
        player.setMute(muted)
        muteButton.text = if (muted) "🔇" else "🔊"
    }

    private fun seekTo(ms: Long) {
        val player = mediaPlayer ?: return
        val total = player.totalDuration.toMillisSafe()
        val clamped = ms.coerceIn(0L, if (total > 0) total else ms.coerceAtLeast(0L))
        player.seek(Duration.millis(clamped.toDouble()))
    }

    private fun seekBy(deltaMs: Long) {
        val player = mediaPlayer ?: return
        seekTo(player.currentTime.toMillisSafe() + deltaMs)
    }

    private fun setVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        volumeSlider.value = clamped.toDouble()
    }

    private fun changeVolume(delta: Int) {
        setVolumePercent(volumeSlider.value.roundToInt() + delta)
    }

    private fun toggleFullScreen() {
        val s = stage ?: return
        s.isFullScreen = !s.isFullScreen
        fullScreenButton.text = if (s.isFullScreen) "退出全屏" else "全屏"
    }

    private fun onKey(e: KeyEvent) {
        when (e.code) {
            KeyCode.SPACE -> { togglePlayPause(); e.consume() }
            KeyCode.LEFT -> { seekBy(-10_000); e.consume() }
            KeyCode.RIGHT -> { seekBy(10_000); e.consume() }
            KeyCode.UP -> { changeVolume(5); e.consume() }
            KeyCode.DOWN -> { changeVolume(-5); e.consume() }
            KeyCode.N -> { playIndex(currentIndex + 1); e.consume() }
            KeyCode.P -> { playIndex(currentIndex - 1); e.consume() }
            KeyCode.M -> { toggleMute(); e.consume() }
            KeyCode.F -> { toggleFullScreen(); e.consume() }
            KeyCode.ESCAPE -> if (stage?.isFullScreen == true) { toggleFullScreen(); e.consume() }
            else -> {}
        }
    }

    private fun setupDragAndDrop(scene: Scene) {
        scene.setOnDragOver { e ->
            if (e.dragboard.hasFiles()) e.acceptTransferModes(TransferMode.COPY)
            e.consume()
        }
        scene.setOnDragDropped { e ->
            val file = e.dragboard.files.firstOrNull()
            if (file != null) openSingleFileForPath(file.absolutePath)
            e.setDropCompleted(true)
            e.consume()
        }
    }

    // ---------------------------------------------------------------- 遥控服务

    private fun installRemoteControl() {
        RemoteControlHub.install(
            dispatcher = { runnable -> Platform.runLater(runnable) },
            handler = { command -> handleRemoteCommand(command) },
        )
    }

    private fun startRemoteServerIfEnabled() {
        if (!settings.remoteEnabled) {
            updateRemoteLabel()
            return
        }
        val code = settings.ensureRemoteCode()
        val server = LanRemoteServer(
            preferredPort = LanRemoteServer.DEFAULT_PORT,
            codeProvider = { settings.remoteCode },
            stateProvider = { RemoteControlHub.currentState() },
            commandSink = { command -> RemoteControlHub.send(command) },
            deviceNameProvider = { "宝宝播放器 · 电脑" },
        )
        remoteServer = server
        Thread({
            server.start()
            Platform.runLater { updateRemoteLabel() }
        }, "babyplayer-desktop-remote-start").apply { isDaemon = true }.start()
        updateRemoteLabel()
    }

    private fun toggleRemote() {
        val enable = !settings.remoteEnabled
        settings.remoteEnabled = enable
        settings.save()
        if (enable) {
            settings.ensureRemoteCode()
            startRemoteServerIfEnabled()
        } else {
            remoteServer?.stop()
            remoteServer = null
            updateRemoteLabel()
        }
    }

    private fun updateRemoteLabel() {
        val server = remoteServer
        val running = server?.running == true
        remoteToggleButton.text = if (settings.remoteEnabled) "关闭遥控" else "开启遥控"
        remoteCodeButton.isVisible = settings.remoteEnabled
        copyRemoteButton.isVisible = settings.remoteEnabled
        remoteLabel.text = if (running) {
            val port = server?.actualPort ?: LanRemoteServer.DEFAULT_PORT
            val ips = LanAddresses.ipv4()
            val addr = if (ips.isEmpty()) "http://<本机IP>:$port" else ips.joinToString(" / ") { "http://$it:$port" }
            "遥控地址：$addr    遥控码：${settings.remoteCode}"
        } else if (settings.remoteEnabled) {
            "遥控服务启动中… ${server?.error.orEmpty()}"
        } else {
            "局域网遥控已关闭"
        }
    }

    private fun copyRemoteInfo() {
        val port = remoteServer?.actualPort ?: LanRemoteServer.DEFAULT_PORT
        val ip = LanAddresses.ipv4().firstOrNull() ?: "<本机IP>"
        val text = "http://$ip:$port 遥控码：${settings.remoteCode}"
        runCatching {
            val clipboard = javafx.scene.input.Clipboard.getSystemClipboard()
            val content = javafx.scene.input.ClipboardContent()
            content.putString(text)
            clipboard.setContent(content)
            statusLabel.text = "已复制：$text"
        }
    }

    private fun handleRemoteCommand(command: RemoteCommand) {
        val player = mediaPlayer
        when (command.action) {
            RemoteCommand.PLAY -> player?.play()
            RemoteCommand.PAUSE -> player?.pause()
            RemoteCommand.TOGGLE -> togglePlayPause()
            RemoteCommand.NEXT -> { pendingResumeMs = 0L; playIndex(currentIndex + 1) }
            RemoteCommand.PREV -> { pendingResumeMs = 0L; playIndex(currentIndex - 1) }
            RemoteCommand.VOLUME_UP -> changeVolume(5)
            RemoteCommand.VOLUME_DOWN -> changeVolume(-5)
            RemoteCommand.SET_VOLUME -> command.value?.let { setVolumePercent(it) }
            RemoteCommand.SEEK_FORWARD -> seekBy(command.value?.toLong() ?: 10_000L)
            RemoteCommand.SEEK_BACK -> seekBy(-(command.value?.toLong() ?: 10_000L))
            RemoteCommand.SEEK_TO -> command.value?.let { seekTo(it.toLong()) }
            RemoteCommand.REPLAY -> replay()
            RemoteCommand.MUTE_TOGGLE -> toggleMute()
            RemoteCommand.SET_LOOP -> {
                settings.loopMode = if ((command.value ?: 0) != 0) 2 else 0
                publishRemoteState()
            }
            RemoteCommand.CYCLE_LOOP -> {
                settings.loopMode = (settings.loopMode + 1) % 3
                publishRemoteState()
            }
            RemoteCommand.SET_LOOP_MODE -> {
                settings.loopMode = command.value ?: 0
                publishRemoteState()
            }
            RemoteCommand.TOGGLE_LOOP -> {
                settings.loopMode = if (settings.loopMode == 0) 2 else 0
                publishRemoteState()
            }
        }
    }

    private fun publishRemoteState() {
        val player = mediaPlayer
        val file = videos.getOrNull(currentIndex)
        val total = player?.totalDuration?.toMillisSafe() ?: 0L
        val pos = player?.currentTime?.toMillisSafe() ?: 0L
        val volumePercent = volumeSlider.value.roundToInt().coerceIn(0, 100)
        RemoteControlHub.updateState(
            RemoteState(
                active = player != null,
                playing = player?.status == MediaPlayer.Status.PLAYING,
                title = file?.name.orEmpty(),
                index = if (currentIndex >= 0) currentIndex + 1 else 0,
                total = videos.size,
                positionMs = pos,
                durationMs = total,
                volumePercent = volumePercent,
                volumeLimitPercent = 100,
                muted = player?.isMute == true,
                deviceName = "宝宝播放器 · 电脑版",
                loop = settings.loopMode != 0,
                loopMode = settings.loopMode,
            ),
        )
    }

    // ---------------------------------------------------------------- 定时刷新

    private fun startTimer() {
        object : AnimationTimer() {
            override fun handle(now: Long) {
                tick(now)
            }
        }.start()
    }

    private fun tick(now: Long) {
        val player = mediaPlayer
        if (player != null) {
            val total = player.totalDuration.toMillisSafe()
            val pos = player.currentTime.toMillisSafe()
            if (!scrubbing) {
                seekSlider.isDisable = total <= 0
                if (total > 0) {
                    seekSlider.value = (pos.toDouble() / total.toDouble() * 1000.0).coerceIn(0.0, 1000.0)
                }
            }
            timeLabel.text = "${formatTime(pos)} / ${formatTime(total)}"
            updatePlayPauseButton(player.status == MediaPlayer.Status.PLAYING)
        } else {
            seekSlider.isDisable = true
            seekSlider.value = 0.0
            timeLabel.text = "00:00 / 00:00"
        }
        if (now - lastStateNanos > 400_000_000L) {
            lastStateNanos = now
            publishRemoteState()
            updateRemoteLabel()
        }
        if (now - lastSaveNanos > 5_000_000_000L) {
            lastSaveNanos = now
            savePositionNow()
        }
    }

    private fun savePositionNow() {
        val player = mediaPlayer ?: return
        val pos = player.currentTime.toMillisSafe()
        val total = player.totalDuration.toMillisSafe()
        if (total > 0 && pos >= 0) {
            // 播放到末尾时下次从头开始
            settings.lastPositionMs = if (pos > total - 2000) 0L else pos
        }
        settings.save()
    }

    private fun updateTitle() {
        val file = videos.getOrNull(currentIndex)
        titleLabel.text = if (file != null) {
            "${file.name}  （${currentIndex + 1}/${videos.size}）"
        } else {
            "未打开视频"
        }
    }

    private fun updatePlayPauseButton(playing: Boolean) {
        playPauseButton.text = if (playing) "⏸ 暂停" else "▶ 播放"
    }

    private fun updateVolumeLabel() {
        val percent = volumeSlider.value.roundToInt().coerceIn(0, 100)
        volumeLabel.text = "音量 $percent%"
    }

    private fun showPlaybackError(message: String) {
        statusLabel.text = message
        val alert = Alert(Alert.AlertType.WARNING)
        alert.title = "宝宝播放器"
        alert.headerText = null
        alert.contentText = message
        alert.initOwner(stage)
        alert.show()
    }

    private fun shutdown() {
        savePositionNow()
        remoteServer?.stop()
        remoteServer = null
        RemoteControlHub.uninstall(hubToken)
        disposePlayer()
        settings.save()
    }
}

private fun Duration.toMillisSafe(): Long {
    return if (isUnknown || isIndefinite) 0L else runCatching { toMillis().toLong() }.getOrDefault(0L).coerceAtLeast(0L)
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

fun main(args: Array<String>) {
    Application.launch(BabyPlayerDesktopApp::class.java, *args)
}
