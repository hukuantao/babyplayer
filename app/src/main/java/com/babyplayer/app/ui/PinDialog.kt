package com.babyplayer.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babyplayer.app.data.PinAttempts
import com.babyplayer.app.data.SettingsStore
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * 家长密码验证弹窗。校验通过回调 [onSuccess]，输入错误在内部提示。
 *
 * 忘记密码时可以用密保问题验证并回调 [onResetPin]（由调用方清除密码并继续原操作）；
 * 没有设置过密保问题的旧数据，可以通过 [onFactoryReset] 清空应用数据后重新开始。
 */
@Composable
fun PinDialog(
    expectedPin: String,
    title: String = "家长验证",
    message: String? = "请输入家长密码",
    securityQuestion: String? = null,
    securityAnswer: String? = null,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    onResetPin: (() -> Unit)? = null,
    onFactoryReset: (() -> Unit)? = null,
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 0 = 输入密码，1 = 回答密保问题，2 = 确认恢复出厂
    var mode by remember { mutableStateOf(0) }
    var answerInput by remember { mutableStateOf("") }
    var answerError by remember { mutableStateOf<String?>(null) }
    val isTv = rememberIsTv()
    val context = LocalContext.current
    // 锁定截止时间（毫秒时间戳），到期自动解锁并刷新提示
    var lockUntil by remember { mutableStateOf(0L) }
    var nowTick by remember { mutableStateOf(0L) }
    LaunchedEffect(lockUntil) {
        while (lockUntil > System.currentTimeMillis()) {
            delay(500)
            nowTick = System.currentTimeMillis()
        }
        if (lockUntil > 0L) {
            lockUntil = 0L
            nowTick = System.currentTimeMillis()
            // 解锁后把「请 N 秒后再试」的旧提示清掉，否则会一直挂在输入框下面
            error = null
        }
    }
    val lockedRemain = (lockUntil - nowTick).coerceAtLeast(0L)
    val locked = lockedRemain > 0L
    val lockText = remember(locked, lockedRemain) {
        if (!locked) null else {
            val seconds = (lockedRemain + 999L) / 1000L
            if (seconds >= 60L) {
                "密码错误次数太多，请 ${(seconds + 59L) / 60L} 分钟后再试"
            } else {
                "密码错误次数太多，请 $seconds 秒后再试"
            }
        }
    }

    val canRecover = !securityQuestion.isNullOrBlank() &&
        !securityAnswer.isNullOrBlank() &&
        onResetPin != null
    val canFactoryReset = onFactoryReset != null
    // 打开弹窗时如果还在锁定期内，直接把剩余时间接上
    LaunchedEffect(Unit) {
        val remain = PinAttempts.lockRemainingMs(context)
        if (remain > 0L) {
            nowTick = System.currentTimeMillis()
            lockUntil = nowTick + remain
        }
    }

    fun submit() {
        if (locked) {
            error = lockText
            return
        }
        if (input == expectedPin) {
            PinAttempts.reset(context)
            onSuccess()
        } else {
            val warn = PinAttempts.recordFailure(context)
            if (warn != null) {
                lockUntil = System.currentTimeMillis() + PinAttempts.lockRemainingMs(context)
                nowTick = System.currentTimeMillis()
                error = warn
            } else {
                error = "密码不对，再试一次"
            }
        }
    }

    if (mode == 1) {
        AlertDialog(
            onDismissRequest = { mode = 0 },
            title = { Text("找回家长密码") },
            text = {
                Column {
                    Text("回答设置密码时填写的密保问题：", fontSize = 14.sp, color = SoftBrown)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = securityQuestion.orEmpty(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = WarmBrown,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = answerInput,
                        onValueChange = { v ->
                            answerInput = v.take(40)
                            answerError = null
                        },
                        singleLine = true,
                        label = { Text("密保答案") },
                        isError = answerError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (answerError != null) {
                        Text(answerError!!, color = Color(0xFFD84315), fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    onClick = {
                        val entered = SettingsStore.normalizeSecurityAnswer(answerInput)
                        if (entered.isNotBlank() &&
                            entered == SettingsStore.normalizeSecurityAnswer(securityAnswer)
                        ) {
                            onResetPin?.invoke()
                        } else {
                            answerError = "答案不对，再想想"
                        }
                    },
                ) {
                    Text("验证并重置密码")
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    onClick = { mode = 0 },
                ) { Text("返回") }
            },
        )
        return
    }

    if (mode == 2) {
        AlertDialog(
            onDismissRequest = { mode = 0 },
            title = { Text("恢复出厂设置") },
            text = {
                Column {
                    Text(
                        "当前密码没有设置密保问题，无法找回。\n\n恢复出厂设置会清空所有设置、播放记录、观看时长和文件夹列表，且无法恢复，之后需要重新选择动画文件夹。",
                        fontSize = 14.sp,
                        color = SoftBrown,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    onClick = { onFactoryReset?.invoke() },
                ) {
                    Text("清空并重置", color = Color(0xFFD84315))
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    onClick = { mode = 0 },
                ) { Text("取消") }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (message != null) {
                    Text(message, fontSize = 14.sp, color = SoftBrown)
                    Spacer(Modifier.height(10.dp))
                }
                if (isTv) {
                    Text(
                        if (locked) "暂时不能输入" else "已输入 ${input.length} 位",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                    Spacer(Modifier.height(6.dp))
                    TvNumericKeypad(
                        onDigit = { ch ->
                            if (!locked && input.length < 8) {
                                input += ch
                                error = null
                            }
                        },
                        onDelete = {
                            if (!locked) {
                                input = input.dropLast(1)
                                error = null
                            }
                        },
                        onClear = {
                            if (!locked) {
                                input = ""
                                error = null
                            }
                        },
                    )
                } else {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { v ->
                            if (!locked) {
                                input = v.filter { it.isDigit() }.take(8)
                                error = null
                            }
                        },
                        singleLine = true,
                        label = { Text("家长密码") },
                        enabled = !locked,
                        isError = error != null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val shown = if (locked) lockText else error
                if (shown != null) {
                    Text(shown, color = Color(0xFFD84315), fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                onClick = { submit() },
            ) { Text("确定") }
        },
        dismissButton = {
            Row {
                if (canRecover || canFactoryReset) {
                    TextButton(
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                        onClick = {
                            error = null
                            // 电视遥控器打不了中文密保答案，直接走「恢复出厂设置」这条能走通的路
                            mode = when {
                                isTv && canFactoryReset -> 2
                                canRecover -> 1
                                else -> 2
                            }
                        },
                    ) {
                        Text("忘记密码？", color = Color(0xFFD84315))
                    }
                }
                TextButton(
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                    onClick = onDismiss,
                ) { Text("取消") }
            }
        },
    )
}

/**
 * 移除 / 清空类操作的一次性确认弹窗。
 *
 * 把「确认」和「家长密码」合成同一个弹窗，避免连续弹两个框让家长以为点不动；
 * 密码输入正确时自动确认，键盘遮住按钮也能完成操作。
 */
@Composable
fun ConfirmPinDialog(
    title: String,
    message: String,
    expectedPin: String?,
    confirmText: String = "确定",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val isTv = rememberIsTv()
    val context = LocalContext.current
    var lockUntil by remember { mutableStateOf(0L) }
    var nowTick by remember { mutableStateOf(0L) }
    LaunchedEffect(lockUntil) {
        while (lockUntil > System.currentTimeMillis()) {
            delay(500)
            nowTick = System.currentTimeMillis()
        }
        if (lockUntil > 0L) {
            lockUntil = 0L
            nowTick = System.currentTimeMillis()
            error = null
        }
    }
    LaunchedEffect(Unit) {
        val remain = PinAttempts.lockRemainingMs(context)
        if (remain > 0L) {
            nowTick = System.currentTimeMillis()
            lockUntil = nowTick + remain
        }
    }
    val lockedRemain = (lockUntil - nowTick).coerceAtLeast(0L)
    val locked = lockedRemain > 0L
    val lockText = if (!locked) {
        null
    } else {
        val seconds = (lockedRemain + 999L) / 1000L
        if (seconds >= 60L) {
            "密码错误次数太多，请 ${(seconds + 59L) / 60L} 分钟后再试"
        } else {
            "密码错误次数太多，请 $seconds 秒后再试"
        }
    }

    fun submit() {
        if (locked) {
            error = lockText
            return
        }
        when {
            expectedPin == null -> onConfirm()
            input == expectedPin -> {
                PinAttempts.reset(context)
                onConfirm()
            }
            else -> {
                val warn = PinAttempts.recordFailure(context)
                if (warn != null) {
                    nowTick = System.currentTimeMillis()
                    lockUntil = nowTick + PinAttempts.lockRemainingMs(context)
                    error = warn
                } else {
                    error = "密码不对，再试一次"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(message, fontSize = 14.sp, color = SoftBrown)
                if (expectedPin != null) {
                    Spacer(Modifier.height(12.dp))
                    if (isTv) {
                        Text(
                            if (locked) "暂时不能输入" else "已输入 ${input.length} 位",
                            fontSize = 13.sp,
                            color = SoftBrown,
                        )
                        Spacer(Modifier.height(6.dp))
                        TvNumericKeypad(
                            onDigit = { ch ->
                                if (!locked && input.length < 8) {
                                    input += ch
                                    error = null
                                    // 位数对上就直接确认，不用再找「确定」按钮
                                    if (input.length == expectedPin.length && input == expectedPin) {
                                        PinAttempts.reset(context)
                                        onConfirm()
                                    }
                                }
                            },
                            onDelete = {
                                if (!locked) {
                                    input = input.dropLast(1)
                                    error = null
                                }
                            },
                            onClear = {
                                if (!locked) {
                                    input = ""
                                    error = null
                                }
                            },
                        )
                    } else {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { v ->
                                if (!locked) {
                                    val digits = v.filter { it.isDigit() }.take(8)
                                    input = digits
                                    error = null
                                    // 位数对上就直接确认，不用再找「确定」按钮
                                    if (digits.length == expectedPin.length && digits == expectedPin) {
                                        PinAttempts.reset(context)
                                        onConfirm()
                                    }
                                }
                            },
                            singleLine = true,
                            label = { Text("家长密码") },
                            enabled = !locked,
                            isError = error != null,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val shown = if (locked) lockText else error
                    if (shown != null) {
                        Text(shown, color = Color(0xFFD84315), fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                onClick = { submit() },
            ) {
                Text(confirmText, color = Color(0xFFD84315))
            }
        },
        dismissButton = {
            TextButton(
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                onClick = onDismiss,
            ) { Text("取消") }
        },
    )
}

private val PresetSecurityQuestions = listOf(
    "宝宝最喜欢看的动画是什么？",
    "家长小时候上学的学校叫什么？",
    "家长最喜欢吃的一道菜是什么？",
)

/**
 * 设置 / 修改家长密码（输入两次），同时设置忘记密码时用的密保问题。
 */
@Composable
fun SetPinDialog(
    title: String = "设置家长密码",
    initialQuestion: String? = null,
    onDismiss: () -> Unit,
    onSave: (pin: String, question: String, answer: String) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val questions = remember(initialQuestion) {
        if (initialQuestion != null && initialQuestion !in PresetSecurityQuestions) {
            listOf(initialQuestion) + PresetSecurityQuestions
        } else {
            PresetSecurityQuestions
        }
    }
    var question by remember { mutableStateOf(initialQuestion ?: PresetSecurityQuestions.first()) }
    var answer by remember { mutableStateOf("") }
    val isTv = rememberIsTv()
    // 电视上不用输入法：用屏幕数字键盘分别录入两个密码框，0 = 新密码，1 = 再输入一次
    var tvField by remember { mutableStateOf(0) }

    fun submit() {
        when {
            first.length < 4 -> error = "密码至少 4 位数字"
            first != second -> error = "两次输入不一致"
            // 电视上无法输入中文密保答案，允许跳过，后续用「恢复出厂设置」找回
            !isTv && answer.isBlank() -> error = "请填写密保答案，忘记密码时要用"
            else -> onSave(first, question, answer)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // 小屏手机上问题列表 + 答案输入框可能超出一屏，允许在弹窗内滚动
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("设置一个 4~8 位数字密码，只有家长能进入设置。", fontSize = 14.sp, color = SoftBrown)
                Spacer(Modifier.height(10.dp))
                if (isTv) {
                    Row {
                        listOf("新密码" to first, "再输入一次" to second).forEachIndexed { index, pair ->
                            FilterChip(
                                selected = tvField == index,
                                onClick = { tvField = index },
                                label = {
                                    Text(
                                        "${pair.first} ${if (pair.second.isEmpty()) "未输入" else "${pair.second.length} 位"}",
                                        fontSize = 13.sp,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SunOrange,
                                    selectedLabelColor = Color.White,
                                ),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .tvFocusRing(RoundedCornerShape(8.dp)),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TvNumericKeypad(
                        onDigit = { ch ->
                            if (tvField == 0) {
                                if (first.length < 8) first += ch
                            } else {
                                if (second.length < 8) second += ch
                            }
                            error = null
                        },
                        onDelete = {
                            if (tvField == 0) first = first.dropLast(1) else second = second.dropLast(1)
                            error = null
                        },
                        onClear = {
                            if (tvField == 0) first = "" else second = ""
                            error = null
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "电视上不支持输入中文密保答案，已跳过。\n忘记密码时可选「恢复出厂设置」找回。",
                        fontSize = 13.sp,
                        color = SoftBrown,
                    )
                } else {
                    OutlinedTextField(
                        value = first,
                        onValueChange = { v ->
                            first = v.filter { it.isDigit() }.take(8)
                            error = null
                        },
                        singleLine = true,
                        label = { Text("新密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = second,
                        onValueChange = { v ->
                            second = v.filter { it.isDigit() }.take(8)
                            error = null
                        },
                        singleLine = true,
                        label = { Text("再输入一次") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("密保问题（忘记密码时用来找回，答案不区分大小写）", fontSize = 13.sp, color = SoftBrown)
                    Spacer(Modifier.height(4.dp))
                    questions.forEach { q ->
                        FilterChip(
                            selected = question == q,
                            onClick = {
                                question = q
                                error = null
                            },
                            label = { Text(q, fontSize = 13.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SunOrange,
                                selectedLabelColor = Color.White,
                            ),
                            modifier = Modifier
                                .padding(vertical = 2.dp)
                                .tvFocusRing(RoundedCornerShape(8.dp)),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { v ->
                            answer = v.take(40)
                            error = null
                        },
                        singleLine = true,
                        label = { Text("密保答案") },
                        isError = error != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error != null) {
                    Text(error!!, color = Color(0xFFD84315), fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                onClick = { submit() },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(
                modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp)),
                onClick = onDismiss,
            ) { Text("取消") }
        },
    )
}
