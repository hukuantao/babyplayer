package com.babyplayer.app.ui

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.nio.ByteBuffer
import java.util.ArrayList
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

/**
 * 突发音量压制：对超过阈值的采样做软压缩，广告/片头突然变响时不刺耳。
 * 只处理 16bit PCM，其它格式原样放过（返回 NOT_SET 表示不生效）。
 */
class LoudnessLimiterAudioProcessor : BaseAudioProcessor() {

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        val output = replaceOutputBuffer(remaining)
        val input = inputBuffer.asShortBuffer()
        val out = output.asShortBuffer()
        while (input.hasRemaining()) {
            out.put(softLimit(input.get()))
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun softLimit(sample: Short): Short {
        val x = sample / 32768f
        val a = abs(x)
        if (a <= THRESHOLD) return sample
        // 超过阈值的部分做 tanh 软压缩，最大不超过 1.0，避免削波破音
        val compressed = THRESHOLD + (1f - THRESHOLD) * tanh((a - THRESHOLD) / (1f - THRESHOLD))
        val signed = compressed * sign(x)
        return (signed * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }

    private companion object {
        const val THRESHOLD = 0.72f
    }
}

/**
 * 按设置组装渲染器工厂：
 * - [mono] 单声道输出（左右声道混合成一路）
 * - [limitLoudness] 突发音量压制
 * 无论开不开这两项，都打开解码器回退，让 HEVC / AV1 等格式在硬解不支持时尝试软解。
 */
fun buildRenderersFactory(
    context: Context,
    mono: Boolean,
    limitLoudness: Boolean,
): DefaultRenderersFactory {
    val factory = if (!mono && !limitLoudness) {
        DefaultRenderersFactory(context)
    } else {
        object : DefaultRenderersFactory(context) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: androidx.media3.exoplayer.audio.AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                val processors = ArrayList<AudioProcessor>()
                if (limitLoudness) processors.add(LoudnessLimiterAudioProcessor())
                if (mono) {
                    processors.add(
                        ChannelMixingAudioProcessor().apply {
                            putChannelMixingMatrix(ChannelMixingMatrix.create(2, 1))
                        },
                    )
                }
                val sink = DefaultAudioSink.Builder(context)
                    .setAudioProcessors(processors.toTypedArray())
                    .build()
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    sink,
                    eventHandler,
                    eventListener,
                    out,
                )
            }
        }
    }
    // 解码失败时允许回退到其它解码器（含软解），提高 HEVC / 冷门编码的兼容性
    factory.setEnableDecoderFallback(true)
    return factory
}
