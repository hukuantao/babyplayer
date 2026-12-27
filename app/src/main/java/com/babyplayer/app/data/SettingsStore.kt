package com.babyplayer.app.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.playerDataStore by preferencesDataStore(name = "baby_player_settings")

class SettingsStore(private val context: Context) {

    // 多文件夹：用一段 JSON 存 [{uri,name}] 列表，保持添加顺序
    private val foldersKey = stringPreferencesKey("folders_json")
    // 参与播放的目录（uri 列表 JSON）；未写入过表示默认全部目录都参与播放
    private val selectedFoldersKey = stringPreferencesKey("selected_folder_uris_json")
    // 旧版单文件夹键（保留用于兼容迁移）
    private val legacyFolderUriKey = stringPreferencesKey("folder_uri")
    private val legacyFolderNameKey = stringPreferencesKey("folder_name")

    private val scaleModeKey = stringPreferencesKey("scale_mode")
    private val volumeLimitKey = longPreferencesKey("volume_limit_percent")
    private val dailyLimitKey = longPreferencesKey("daily_limit_minutes")
    private val childLockKey = booleanPreferencesKey("child_lock_enabled")
    private val parentPinKey = stringPreferencesKey("parent_pin")
    private val pinQuestionKey = stringPreferencesKey("parent_pin_question")
    private val pinAnswerKey = stringPreferencesKey("parent_pin_answer")
    private val loopPlaylistKey = booleanPreferencesKey("loop_playlist")
    private val loopModeKey = intPreferencesKey("loop_mode")
    private val swipeUpNextKey = booleanPreferencesKey("swipe_up_is_next")
    private val continuousRestKey = longPreferencesKey("continuous_rest_minutes")
    private val eyeCareKey = booleanPreferencesKey("eye_care_mode")
    private val playbackSpeedKey = longPreferencesKey("playback_speed_percent")
    private val monoAudioKey = booleanPreferencesKey("mono_audio")
    private val limitLoudnessKey = booleanPreferencesKey("limit_loudness")
    private val screenOffPlayKey = booleanPreferencesKey("keep_playing_screen_off")
    private val allowedStartKey = longPreferencesKey("allowed_start_hour")
    private val allowedEndKey = longPreferencesKey("allowed_end_hour")
    private val groupBySeriesKey = booleanPreferencesKey("group_by_series")
    private val profilesKey = stringPreferencesKey("profiles_json")
    private val activeProfileKey = stringPreferencesKey("active_profile_id")
    private val autoSubtitleKey = booleanPreferencesKey("auto_subtitle")
    private val wakeWordEnabledKey = booleanPreferencesKey("wake_word_enabled")
    private val wakeWordKey = stringPreferencesKey("wake_word")
    private val sortModeKey = stringPreferencesKey("sort_mode")
    private val remoteEnabledKey = booleanPreferencesKey("lan_remote_enabled")
    private val remoteCodeKey = stringPreferencesKey("lan_remote_code")
    private val distanceGuardEnabledKey = booleanPreferencesKey("distance_guard_enabled")
    private val distanceGuardThresholdKey = longPreferencesKey("distance_guard_threshold_cm")
    private val distanceGuardHoldKey = longPreferencesKey("distance_guard_hold_seconds")
    private val skippedUpdateVersionKey = stringPreferencesKey("skipped_update_version")
    private val lastUpdateCheckKey = longPreferencesKey("last_update_check_ms")

    // 档案相关的进度 / 时长键按档案 id 分开存，避免两个宝宝互相覆盖
    private fun profileKey(base: String, profileId: String) =
        if (profileId == DEFAULT_PROFILE_ID) base else "${base}__$profileId"

    private fun uriKeyFor(profileId: String) =
        stringPreferencesKey(profileKey("last_video_uri", profileId))

    private fun positionKeyFor(profileId: String) =
        longPreferencesKey(profileKey("last_position", profileId))

    private fun durationKeyFor(profileId: String) =
        longPreferencesKey(profileKey("last_duration", profileId))

    private fun usageDateKeyFor(profileId: String) =
        stringPreferencesKey(profileKey("usage_date", profileId))

    private fun usageSecondsKeyFor(profileId: String) =
        longPreferencesKey(profileKey("usage_seconds", profileId))

    private fun totalWatchKeyFor(profileId: String) =
        longPreferencesKey(profileKey("total_watch_seconds", profileId))

    private fun recentKeyFor(profileId: String) =
        stringPreferencesKey(profileKey("recent_video_uris", profileId))

    /** 每个视频各自的断点（uri -> 进度），用于「每集独立续播」。 */
    private fun videoProgressKeyFor(profileId: String) =
        stringPreferencesKey(profileKey("video_progress_map", profileId))

    private fun currentProfileId(prefs: Preferences): String =
        prefs[activeProfileKey]?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID

    private fun parseProfiles(raw: String?): List<ChildProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: "宝宝"
                ChildProfile(id, name)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeProfiles(list: List<ChildProfile>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("name", p.name))
        }
        return arr.toString()
    }

    private fun readProfiles(prefs: Preferences): List<ChildProfile> {
        val parsed = parseProfiles(prefs[profilesKey])
        return parsed.ifEmpty { listOf(ChildProfile(DEFAULT_PROFILE_ID, "宝宝")) }
    }

    private fun parseFolders(raw: String?): List<SavedFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val uri = obj.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                SavedFolder(Uri.parse(uri), obj.optString("name"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeFolders(list: List<SavedFolder>): String {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().put("uri", f.uri.toString()).put("name", f.name))
        }
        return arr.toString()
    }

    private fun parseStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 读取文件夹列表：优先新 JSON，若为空则回退到旧版单文件夹，便于平滑升级。 */
    private fun readFolders(prefs: Preferences): List<SavedFolder> {
        val parsed = parseFolders(prefs[foldersKey])
        if (parsed.isNotEmpty()) return parsed
        val legacyUri = prefs[legacyFolderUriKey] ?: return emptyList()
        return listOf(SavedFolder(Uri.parse(legacyUri), prefs[legacyFolderNameKey].orEmpty()))
    }

    val folders: Flow<List<SavedFolder>> = context.playerDataStore.data.map { readFolders(it) }

    /** 家长勾选参与播放的目录 uri；null 表示还没有筛选过（默认全部）。 */
    val selectedFolders: Flow<Set<String>?> = context.playerDataStore.data.map { prefs ->
        prefs[selectedFoldersKey]?.let { parseStringList(it).toSet() }
    }

    /** 某个宝宝档案的播放进度（每个宝宝各自续播）。 */
    fun progress(profileId: String): Flow<Progress> = context.playerDataStore.data.map { prefs ->
        Progress(
            prefs[uriKeyFor(profileId)],
            prefs[positionKeyFor(profileId)] ?: 0L,
            prefs[durationKeyFor(profileId)] ?: 0L,
        )
    }

    val settings: Flow<AppSettings> = context.playerDataStore.data.map { prefs ->
        AppSettings(
            scaleMode = if (prefs[scaleModeKey] == "zoom") ScaleMode.ZOOM else ScaleMode.FIT,
            volumeLimitPercent = (prefs[volumeLimitKey] ?: 70L).toInt().coerceIn(0, 100),
            dailyLimitMinutes = (prefs[dailyLimitKey] ?: 0L).toInt().coerceAtLeast(0),
            childLockEnabled = prefs[childLockKey] ?: true,
            parentPin = prefs[parentPinKey]?.takeIf { it.isNotBlank() },
            securityQuestion = prefs[pinQuestionKey]?.takeIf { it.isNotBlank() },
            securityAnswer = prefs[pinAnswerKey]?.takeIf { it.isNotBlank() },
            loopMode = prefs[loopModeKey]?.let { LoopMode.from(it) }
                ?: LoopMode.from(prefs[loopPlaylistKey] ?: true),
            swipeUpIsNext = prefs[swipeUpNextKey] ?: true,
            continuousRestMinutes = (prefs[continuousRestKey] ?: 20L).toInt().coerceAtLeast(0),
            eyeCareMode = prefs[eyeCareKey] ?: false,
            playbackSpeed = (prefs[playbackSpeedKey] ?: 100L).toInt().coerceIn(50, 200) / 100f,
            monoAudio = prefs[monoAudioKey] ?: false,
            limitLoudness = prefs[limitLoudnessKey] ?: false,
            keepPlayingWhenScreenOff = prefs[screenOffPlayKey] ?: false,
            allowedStartHour = (prefs[allowedStartKey] ?: -1L).toInt(),
            allowedEndHour = (prefs[allowedEndKey] ?: -1L).toInt(),
            profiles = readProfiles(prefs),
            activeProfileId = currentProfileId(prefs),
            groupBySeries = prefs[groupBySeriesKey] ?: false,
            autoSubtitle = prefs[autoSubtitleKey] ?: true,
            wakeWordEnabled = prefs[wakeWordEnabledKey] ?: false,
            wakeWord = prefs[wakeWordKey]?.takeIf { it.isNotBlank() } ?: "小宝宝",
            sortMode = when (prefs[sortModeKey]) {
                "newest" -> SortMode.NEWEST
                "oldest" -> SortMode.OLDEST
                else -> SortMode.NAME
            },
            remoteEnabled = prefs[remoteEnabledKey] ?: false,
            remoteCode = prefs[remoteCodeKey].orEmpty(),
            distanceGuardEnabled = prefs[distanceGuardEnabledKey] ?: false,
            distanceGuardThresholdCm = (prefs[distanceGuardThresholdKey] ?: 40L).toInt().coerceIn(20, 300),
            distanceGuardHoldSeconds = (prefs[distanceGuardHoldKey] ?: 4L).toInt().coerceIn(2, 10),
            skippedUpdateVersion = prefs[skippedUpdateVersionKey]?.takeIf { it.isNotBlank() },
            lastUpdateCheckMs = prefs[lastUpdateCheckKey] ?: 0L,
        )
    }

    /** 某个宝宝档案今日的观看时长。 */
    fun usage(profileId: String): Flow<DailyUsage> = context.playerDataStore.data.map { prefs ->
        DailyUsage(
            prefs[usageDateKeyFor(profileId)].orEmpty(),
            prefs[usageSecondsKeyFor(profileId)] ?: 0L,
        )
    }

    /** 某个宝宝档案的累计观看总时长（跨天不清零，用于观看报告）。 */
    fun totalWatchSeconds(profileId: String): Flow<Long> = context.playerDataStore.data.map { prefs ->
        prefs[totalWatchKeyFor(profileId)] ?: 0L
    }

    /** 某个宝宝档案最近观看过的视频 uri（最近的在前，最多 20 个）。 */
    fun recentUris(profileId: String): Flow<List<String>> = context.playerDataStore.data.map { prefs ->
        parseStringList(prefs[recentKeyFor(profileId)])
    }

    /** 每个视频各自的断点：uri -> 进度（按档案隔离）。 */
    fun videoProgressMap(profileId: String): Flow<Map<String, VideoProgress>> =
        context.playerDataStore.data.map { prefs ->
            parseProgressMap(prefs[videoProgressKeyFor(profileId)])
        }

    private fun parseProgressMap(raw: String?): Map<String, VideoProgress> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { uri ->
                    val entry = obj.optJSONObject(uri) ?: return@forEach
                    put(
                        uri,
                        VideoProgress(
                            uri = uri,
                            positionMs = entry.optLong("position"),
                            durationMs = entry.optLong("duration"),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun serializeProgressMap(map: Map<String, VideoProgress>): String {
        val obj = JSONObject()
        map.forEach { (uri, p) ->
            obj.put(
                uri,
                JSONObject().put("position", p.positionMs).put("duration", p.durationMs),
            )
        }
        return obj.toString()
    }

    suspend fun addFolder(uri: Uri, name: String) {
        context.playerDataStore.edit { prefs ->
            val current = readFolders(prefs).toMutableList()
            if (current.none { it.uri == uri }) {
                current.add(SavedFolder(uri, name))
            }
            prefs[foldersKey] = serializeFolders(current)
            // 已经手动筛选过播放目录时，新添加的目录默认也勾选上
            prefs[selectedFoldersKey]?.let { raw ->
                val selected = parseStringList(raw).toMutableSet()
                selected.add(uri.toString())
                prefs[selectedFoldersKey] = JSONArray(selected.toList()).toString()
            }
            prefs.remove(legacyFolderUriKey)
            prefs.remove(legacyFolderNameKey)
        }
    }

    suspend fun removeFolder(uri: Uri) {
        context.playerDataStore.edit { prefs ->
            val current = readFolders(prefs).filter { it.uri != uri }
            prefs[foldersKey] = serializeFolders(current)
            prefs[selectedFoldersKey]?.let { raw ->
                val selected = parseStringList(raw)
                    .filter { it != uri.toString() }
                    .toSet()
                if (selected.isEmpty()) {
                    // 选中的都被移除了，回退到「全部目录」默认状态
                    prefs.remove(selectedFoldersKey)
                } else {
                    prefs[selectedFoldersKey] = JSONArray(selected.toList()).toString()
                }
            }
        }
    }

    suspend fun clearFolders() {
        context.playerDataStore.edit { prefs ->
            prefs.remove(foldersKey)
            prefs.remove(selectedFoldersKey)
            prefs.remove(legacyFolderUriKey)
            prefs.remove(legacyFolderNameKey)
        }
    }

    /** 保存参与播放的目录集合。 */
    suspend fun setSelectedFolders(uris: Set<String>) {
        context.playerDataStore.edit { prefs ->
            prefs[selectedFoldersKey] = JSONArray(uris.toList()).toString()
        }
    }

    suspend fun saveProgress(
        videoUri: String,
        positionMs: Long,
        durationMs: Long = 0L,
        profileId: String? = null,
    ) {
        context.playerDataStore.edit { prefs ->
            val pid = profileId ?: currentProfileId(prefs)
            prefs[uriKeyFor(pid)] = videoUri
            prefs[positionKeyFor(pid)] = positionMs
            // duration <= 0 表示播放器还没拿到时长，保留上次记录
            if (durationMs > 0) prefs[durationKeyFor(pid)] = durationMs
            // 最近观看：把当前视频提到最前，最多保留 20 条
            val recentKey = recentKeyFor(pid)
            val current = parseStringList(prefs[recentKey])
            val updated = (listOf(videoUri) + current.filter { it != videoUri }).take(20)
            prefs[recentKey] = JSONArray(updated).toString()
            // 每个视频各自记住断点：看完了就从表里去掉，封面不再显示进度条
            val mapKey = videoProgressKeyFor(pid)
            val progressMap = parseProgressMap(prefs[mapKey]).toMutableMap()
            progressMap.remove(videoUri)
            val finished = durationMs > 0 && positionMs >= durationMs - 5_000L
            if (!finished && positionMs > 0L) {
                progressMap[videoUri] = VideoProgress(videoUri, positionMs, durationMs)
            }
            // 只保留最近的 300 条，避免 DataStore 无限增长
            val trimmed = if (progressMap.size > 300) {
                progressMap.entries.drop(progressMap.size - 300).associate { it.key to it.value }
            } else {
                progressMap
            }
            if (trimmed.isEmpty()) {
                prefs.remove(mapKey)
            } else {
                prefs[mapKey] = serializeProgressMap(trimmed)
            }
        }
    }

    suspend fun setScaleMode(mode: ScaleMode) {
        context.playerDataStore.edit { prefs ->
            prefs[scaleModeKey] = if (mode == ScaleMode.ZOOM) "zoom" else "fit"
        }
    }

    suspend fun setVolumeLimitPercent(percent: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[volumeLimitKey] = percent.coerceIn(0, 100).toLong()
        }
    }

    suspend fun setDailyLimitMinutes(minutes: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[dailyLimitKey] = minutes.coerceAtLeast(0).toLong()
        }
    }

    suspend fun setChildLockEnabled(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[childLockKey] = enabled
        }
    }

    /**
     * 设置 / 清除家长密码。
     * 清除时一并清掉密保问题；设置时同步保存密保问题与答案（答案会去掉首尾空白并转小写）。
     */
    suspend fun setParentPin(pin: String?, question: String? = null, answer: String? = null) {
        context.playerDataStore.edit { prefs ->
            if (pin.isNullOrBlank()) {
                prefs.remove(parentPinKey)
                prefs.remove(pinQuestionKey)
                prefs.remove(pinAnswerKey)
            } else {
                prefs[parentPinKey] = pin
                val q = question?.trim().orEmpty()
                val a = normalizeSecurityAnswer(answer)
                if (q.isBlank() || a.isBlank()) {
                    prefs.remove(pinQuestionKey)
                    prefs.remove(pinAnswerKey)
                } else {
                    prefs[pinQuestionKey] = q
                    prefs[pinAnswerKey] = a
                }
            }
        }
    }

    suspend fun setLoopMode(mode: LoopMode) {
        context.playerDataStore.edit { prefs ->
            prefs[loopModeKey] = mode.value
            prefs[loopPlaylistKey] = mode == LoopMode.ALL
        }
    }

    suspend fun setLoopPlaylist(enabled: Boolean) =
        setLoopMode(if (enabled) LoopMode.ALL else LoopMode.OFF)

    suspend fun setSwipeUpIsNext(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[swipeUpNextKey] = enabled
        }
    }

    suspend fun setContinuousRestMinutes(minutes: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[continuousRestKey] = minutes.coerceAtLeast(0).toLong()
        }
    }

    suspend fun setEyeCareMode(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[eyeCareKey] = enabled
        }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.playerDataStore.edit { prefs ->
            prefs[playbackSpeedKey] = (speed * 100).toInt().coerceIn(50, 200).toLong()
        }
    }

    suspend fun setMonoAudio(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[monoAudioKey] = enabled
        }
    }

    suspend fun setLimitLoudness(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[limitLoudnessKey] = enabled
        }
    }

    suspend fun setKeepPlayingScreenOff(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[screenOffPlayKey] = enabled
        }
    }

    /** 允许观看的时间段；start/end 都为 -1 表示不限制。 */
    suspend fun setAllowedHours(startHour: Int, endHour: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[allowedStartKey] = startHour.toLong()
            prefs[allowedEndKey] = endHour.toLong()
        }
    }

    /** 在指定日期上累加观看秒数；日期变化会自动从 0 重新开始。 */
    suspend fun addUsageSeconds(date: String, seconds: Long, profileId: String? = null) {
        if (seconds <= 0) return
        context.playerDataStore.edit { prefs ->
            val pid = profileId ?: currentProfileId(prefs)
            val dateKey = usageDateKeyFor(pid)
            val secondsKey = usageSecondsKeyFor(pid)
            val current = if (prefs[dateKey] == date) prefs[secondsKey] ?: 0L else 0L
            prefs[dateKey] = date
            prefs[secondsKey] = current + seconds
            val totalKey = totalWatchKeyFor(pid)
            prefs[totalKey] = (prefs[totalKey] ?: 0L) + seconds
        }
    }

    suspend fun resetUsage(date: String, profileId: String? = null) {
        context.playerDataStore.edit { prefs ->
            val pid = profileId ?: currentProfileId(prefs)
            prefs[usageDateKeyFor(pid)] = date
            prefs[usageSecondsKeyFor(pid)] = 0L
        }
    }

    suspend fun setGroupBySeries(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[groupBySeriesKey] = enabled
        }
    }

    suspend fun setAutoSubtitle(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[autoSubtitleKey] = enabled
        }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[wakeWordEnabledKey] = enabled
        }
    }

    suspend fun setWakeWord(word: String) {
        context.playerDataStore.edit { prefs ->
            val clean = word.trim().take(8)
            if (clean.isBlank()) prefs.remove(wakeWordKey) else prefs[wakeWordKey] = clean
        }
    }

    suspend fun setSortMode(mode: SortMode) {
        context.playerDataStore.edit { prefs ->
            prefs[sortModeKey] = when (mode) {
                SortMode.NEWEST -> "newest"
                SortMode.OLDEST -> "oldest"
                SortMode.NAME -> "name"
            }
        }
    }

    /** 开关局域网遥控；首次开启时自动生成 4 位遥控码。 */
    suspend fun setRemoteEnabled(enabled: Boolean) {
        context.playerDataStore.edit { prefs ->
            prefs[remoteEnabledKey] = enabled
            if (enabled && prefs[remoteCodeKey].isNullOrBlank()) {
                prefs[remoteCodeKey] = generateRemoteCode()
            }
        }
    }

    /** 换一个遥控码，旧手机端需要重新输入。 */
    suspend fun regenerateRemoteCode() {
        context.playerDataStore.edit { prefs ->
            prefs[remoteCodeKey] = generateRemoteCode()
        }
    }

    /** 距离保护开关。 */
    suspend fun setDistanceGuardEnabled(enabled: Boolean) {
        context.playerDataStore.edit { prefs -> prefs[distanceGuardEnabledKey] = enabled }
    }

    /** 距离保护触发距离（20～300 厘米）。 */
    suspend fun setDistanceGuardThresholdCm(cm: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[distanceGuardThresholdKey] = cm.coerceIn(20, 300).toLong()
        }
    }

    /** 黑屏时长按停止保护的秒数（2～10 秒）。 */
    suspend fun setDistanceGuardHoldSeconds(seconds: Int) {
        context.playerDataStore.edit { prefs ->
            prefs[distanceGuardHoldKey] = seconds.coerceIn(2, 10).toLong()
        }
    }

    /** 家长选择「忽略这个版本」，之后不再提示同一个版本。 */
    suspend fun skipUpdateVersion(version: String) {
        context.playerDataStore.edit { prefs ->
            prefs[skippedUpdateVersionKey] = version
        }
    }

    /** 记录本次检查更新的时间。 */
    suspend fun markUpdateChecked(atMs: Long = System.currentTimeMillis()) {
        context.playerDataStore.edit { prefs ->
            prefs[lastUpdateCheckKey] = atMs
        }
    }

    /** 新增一个宝宝档案，返回新档案 id。 */
    suspend fun addProfile(name: String): String {
        val id = "p" + System.currentTimeMillis().toString(36)
        context.playerDataStore.edit { prefs ->
            val current = readProfiles(prefs).toMutableList()
            current.add(ChildProfile(id, name.ifBlank { "宝宝" }))
            prefs[profilesKey] = serializeProfiles(current)
        }
        return id
    }

    suspend fun renameProfile(id: String, name: String) {
        if (name.isBlank()) return
        context.playerDataStore.edit { prefs ->
            val current = readProfiles(prefs).map {
                if (it.id == id) it.copy(name = name) else it
            }
            prefs[profilesKey] = serializeProfiles(current)
        }
    }

    /** 删除档案；默认档案不能删，删除当前档案时会切回默认档案。 */
    suspend fun removeProfile(id: String) {
        if (id == DEFAULT_PROFILE_ID) return
        context.playerDataStore.edit { prefs ->
            val current = readProfiles(prefs).filter { it.id != id }
            prefs[profilesKey] = serializeProfiles(current.ifEmpty {
                listOf(ChildProfile(DEFAULT_PROFILE_ID, "宝宝"))
            })
            if (currentProfileId(prefs) == id) {
                prefs[activeProfileKey] = DEFAULT_PROFILE_ID
            }
        }
    }

    suspend fun setActiveProfile(id: String) {
        context.playerDataStore.edit { prefs ->
            prefs[activeProfileKey] = id
        }
    }

    /** 恢复出厂设置：清空所有设置、进度、观看记录与文件夹授权记录。 */
    suspend fun factoryReset() {
        context.playerDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        const val DEFAULT_PROFILE_ID = "default"

        fun generateRemoteCode(): String = (1000 + kotlin.random.Random.nextInt(9000)).toString()

        fun normalizeSecurityAnswer(answer: String?): String =
            answer.orEmpty().trim().lowercase().replace(Regex("\\s+"), "")
    }
}
