package com.babyplayer.app.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * 电视端遥控器焦点高亮：获得焦点时放大并显示橙色描边。
 *
 * 必须放在 focusable / clickable 之前，onFocusChanged 才能观察到后续节点的焦点状态。
 */
@Composable
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(16.dp),
    focusedScale: Float = 1.03f,
): Modifier {
    // 手机/平板上保持原样，避免触屏界面出现焦点描边
    if (!rememberIsTv()) return this
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        label = "tvFocusScale",
    )
    return this
        .scale(scale)
        // 边框画在内容之上，避免被 Button / Card 自己的背景盖住
        .drawWithContent {
            drawContent()
            if (focused) {
                // 外层 Surface / Card 会把内容 clip 到圆角，而这里的放大效果会让
                // 边界向外溢出（宽卡片左右溢出更多），直接沿边界画 stroke 会被裁掉。
                // 所以按当前放大倍数把描边整体往内收，保证四条边和圆角都完整可见。
                val stroke = 3.dp.toPx()
                val overflowX = size.width * (scale - 1f) / 2f
                val overflowY = size.height * (scale - 1f) / 2f
                val insetX = overflowX + stroke / 2f
                val insetY = overflowY + stroke / 2f
                val ringWidth = (size.width - insetX * 2f).coerceAtLeast(0f)
                val ringHeight = (size.height - insetY * 2f).coerceAtLeast(0f)
                if (ringWidth > 0f && ringHeight > 0f) {
                    translate(left = insetX, top = insetY) {
                        val outline = shape.createOutline(
                            size = Size(ringWidth, ringHeight),
                            layoutDirection = layoutDirection,
                            density = this,
                        )
                        drawOutline(
                            outline = outline,
                            color = SunOrange,
                            style = Stroke(width = stroke),
                        )
                    }
                }
            }
        }
        .onFocusChanged {
            focused = it.isFocused
        }
}

/**
 * 当前是否运行在 Android TV / 盒子上。
 *
 * 判定依据：leanback / television 特性，或完全没有触摸屏（电视盒子、投屏棒常见）。
 */
@Composable
fun rememberIsTv(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val pm = context.packageManager
        val hasTvFeature = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
            pm.hasSystemFeature("android.hardware.type.television")
        val noTouch = !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        // 调试包允许用 `adb shell settings put global babyplayer_force_tv 1` 在手机上模拟电视，
        // 方便在没有电视设备时验证遥控器交互；正式包忽略这个开关。
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val forced = debuggable && runCatching {
            Settings.Global.getInt(context.contentResolver, "babyplayer_force_tv", 0) == 1
        }.getOrDefault(false)
        hasTvFeature || noTouch || forced
    }
}

/**
 * 电视端用的数字键盘：遥控器无法方便地调出输入法，密码用屏幕键盘输入。
 * 进入时自动把焦点放到「1」上。
 */
@Composable
fun TvNumericKeypad(
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstKey = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(160)
        runCatching { firstKey.requestFocus() }
    }
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "清除", "0", "⌫")
    Column(modifier = modifier) {
        keys.chunked(3).forEachIndexed { rowIndex, row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEachIndexed { colIndex, key ->
                    OutlinedButton(
                        onClick = {
                            when (key) {
                                "清除" -> onClear()
                                "⌫" -> onDelete()
                                else -> onDigit(key[0])
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(3.dp)
                            .height(44.dp)
                            .then(
                                if (rowIndex == 0 && colIndex == 0) {
                                    Modifier.focusRequester(firstKey)
                                } else {
                                    Modifier
                                },
                            )
                            .tvFocusRing(RoundedCornerShape(10.dp)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = WarmBrown),
                    ) {
                        Text(key, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
