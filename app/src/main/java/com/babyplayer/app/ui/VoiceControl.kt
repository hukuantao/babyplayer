package com.babyplayer.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** 语音口令对应的动作。 */
enum class VoiceAction { NEXT, PREV, REPLAY, PAUSE, VOLUME_UP, VOLUME_DOWN, PLAY, WAKE }

/** 语音控制的对外状态。 */
data class VoiceControlState(
    val enabled: Boolean,
    val available: Boolean,
    val toggle: () -> Unit,
)

/**
 * 极简语音口令控制：持续监听，把中文口令映射成「下一个 / 上一个 / 暂停 / 播放」。
 * 可以要求先说唤醒词（例如「小宝宝」），说完后的一小段时间内可以直接下命令。
 */
@Composable
fun rememberVoiceControl(
    wakeWordEnabled: Boolean = false,
    wakeWord: String = "小宝宝",
    /** 为 true 时暂停监听并忽略口令（锁屏、休息、睡眠、非允许时段）。 */
    blocked: Boolean = false,
    onAction: (VoiceAction) -> Unit,
): VoiceControlState {
    val context = LocalContext.current
    val latestAction by rememberUpdatedState(onAction)
    var enabled by remember { mutableStateOf(false) }
    val available = remember {
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (available) {
                enabled = true
            } else {
                toast(context, "这台设备没有可用的语音识别服务")
            }
        } else {
            toast(context, "需要麦克风权限才能用语音控制")
        }
    }

    DisposableEffect(enabled, available, wakeWordEnabled, wakeWord, blocked) {
        if (enabled && available && !blocked) {
            val gate = WakeWordGate(if (wakeWordEnabled) wakeWord else null)
            val session = VoiceCommandSession(
                context = context,
                resolve = { gate.consume(it) },
                onAction = { latestAction(it) },
            )
            session.start()
            onDispose { session.destroy() }
        } else {
            onDispose { }
        }
    }

    return remember(enabled, available, blocked) {
        VoiceControlState(
            enabled = enabled && available && !blocked,
            available = available,
            toggle = {
                if (enabled) {
                    enabled = false
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        if (available) {
                            enabled = true
                        } else {
                            toast(context, "这台设备没有可用的语音识别服务")
                        }
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
        )
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/** 说过唤醒词之后，可以直接下命令的时间窗口。 */
private const val AWAKE_WINDOW_MS = 8_000L

/**
 * 唤醒词门控：
 * - 没开唤醒词时，所有口令都直接生效；
 * - 开了唤醒词后，只有「说了唤醒词」或「刚刚说过唤醒词（8 秒内）」的口令才生效。
 * 「小宝宝 下一个」这种一句话同时说唤醒词和命令的也能识别。
 */
internal class WakeWordGate(private val wakeWord: String?) {

    private var awakeUntilMs = 0L

    fun consume(raw: String?, nowMs: Long = System.currentTimeMillis()): VoiceAction? {
        if (raw.isNullOrBlank()) return null
        if (wakeWord.isNullOrBlank()) return mapVoiceCommand(raw)

        val text = normalize(raw)
        val word = normalize(wakeWord)
        if (word.isNotEmpty()) {
            val index = text.indexOf(word)
            if (index >= 0) {
                awakeUntilMs = nowMs + AWAKE_WINDOW_MS
                val rest = text.substring(index + word.length)
                return mapVoiceCommand(rest) ?: VoiceAction.WAKE
            }
        }

        if (nowMs <= awakeUntilMs) {
            val action = mapVoiceCommand(raw) ?: return null
            awakeUntilMs = nowMs + AWAKE_WINDOW_MS
            return action
        }
        return null
    }
}

private fun normalize(raw: String): String = raw.lowercase()
    .replace(" ", "")
    .replace("，", "")
    .replace(",", "")
    .replace("。", "")
    .replace("、", "")
    .replace("！", "")
    .replace("!", "")

/** 把识别文本映射成口令。顺序：先判断上/下一个，再判断暂停，最后判断播放。 */
internal fun mapVoiceCommand(raw: String?): VoiceAction? {
    if (raw.isNullOrBlank()) return null
    val text = normalize(raw)
    return when {
        containsAny(text, "下一个", "下一集", "下一首", "换下一个", "换一个", "下一个视频", "next") ->
            VoiceAction.NEXT
        containsAny(text, "上一个", "上一集", "上一首", "前一个", "上一个视频", "previous") ->
            VoiceAction.PREV
        containsAny(text, "重新播放", "重播", "从头", "再放一遍", "重新开始", "replay") ->
            VoiceAction.REPLAY
        containsAny(text, "暂停", "停一下", "别放了", "别放", "pause", "停") ->
            VoiceAction.PAUSE
        containsAny(text, "大点声", "大声点", "音量大", "声音大", "调大声", "大声", "louder") ->
            VoiceAction.VOLUME_UP
        containsAny(text, "小点声", "小声点", "音量小", "声音小", "调小声", "小声", "quieter") ->
            VoiceAction.VOLUME_DOWN
        containsAny(text, "继续", "播放", "开始播放", "放吧", "play") ->
            VoiceAction.PLAY
        else -> null
    }
}

private fun containsAny(text: String, vararg words: String): Boolean =
    words.any { text.contains(it) }

/** 常驻监听一轮，识别结束自动重新开始，直到 destroy()。 */
private class VoiceCommandSession(
    private val context: Context,
    private val resolve: (String?) -> VoiceAction?,
    private val onAction: (VoiceAction) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var active = false
    private var recognizer: SpeechRecognizer? = null

    private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onError(error: Int) {
            scheduleRestart()
        }

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val action = list?.firstNotNullOfOrNull { resolve(it) }
            if (action != null) {
                main.post { onAction(action) }
            }
            scheduleRestart()
        }

        override fun onPartialResults(partialResults: Bundle?) {}
    }

    fun start() {
        if (active) return
        active = true
        recognizer = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).also {
                it.setRecognitionListener(listener)
            }
        }.getOrNull()
        if (recognizer == null) {
            active = false
            return
        }
        listen()
    }

    fun destroy() {
        active = false
        main.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun listen() {
        if (!active) return
        runCatching { recognizer?.startListening(intent) }
            .onFailure { scheduleRestart() }
    }

    private fun scheduleRestart() {
        if (!active) return
        main.postDelayed({
            if (active) listen()
        }, 400L)
    }
}
