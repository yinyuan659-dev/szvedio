package com.fz.yqlandroid.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fz.yqlandroid.manager.DeviceIDManager
import kotlinx.coroutines.delay

/**
 * 计算器覆盖层（伪装层）：盖在登录页和推流页上面，外观和功能是一个完整的 iOS 风格计算器。
 *
 * 隐藏入口：连续按删除键（⌫）5 次 → 进入密码输入模式（外观不变，数字照常显示）。
 * 密码输入模式：输入的数字是登录密码，按等号（=）→ 通过 onPasswordSubmit 触发登录。
 * 登录失败：显示 Error，2 秒后恢复正常计算器。
 *
 * @param mode "login" = 登录页上的计算器（连按删除进入密码模式，等号触发登录）；
 *             "streaming" = 推流页上的计算器（左上角 ≡ 进「我的」页面）。
 * @param onPasswordSubmit 密码输入模式下按等号时调用，参数是输入的密码字符串。
 * @param onMenuClick 推流页模式下点左上角 ≡ 时调用。
 * @param onRegisterClick 登录页密码模式下点「注册」时调用。
 * @param onLoginClick 登录页密码模式下点「登录」时调用（收起计算器，露出能输账号的登录页）。
 * @param loginError 登录失败时外部设为 true，计算器显示 Error + 原因编号，2 秒后自动重置。
 * @param loginErrorText 失败原因文案，换成编号用（见 errorCodeOf）。
 * @param loggingIn 登录进行中：忽略再按等号。
 */
@Composable
fun CalculatorOverlay(
    mode: String,
    onPasswordSubmit: (String) -> Unit = {},
    onMenuClick: () -> Unit = {},
    onRegisterClick: () -> Unit = {},
    onLoginClick: () -> Unit = {},
    loginError: Boolean = false,
    loginErrorText: String = "",
    loggingIn: Boolean = false,
    onErrorShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    // 设备 ID（密码模式下显示，和注册页用的是同一个）
    val deviceId = remember { DeviceIDManager.getDeviceID(context) }
    var showDeviceIdDialog by remember { mutableStateOf(false) }

    // ---- 计算器核心状态 ----
    var display by remember { mutableStateOf("0") }
    var operand1 by remember { mutableStateOf<Double?>(null) }
    var operator by remember { mutableStateOf<String?>(null) }
    var resetOnNext by remember { mutableStateOf(false) }
    var lastEquals by remember { mutableStateOf<Pair<String, Double>?>(null) }

    // ---- 隐藏入口状态 ----
    var deleteCount by remember { mutableIntStateOf(0) }
    var passwordMode by remember { mutableStateOf(false) }
    var passwordBuffer by remember { mutableStateOf("") }
    // 正在登录：按一次等号就登录，登录期间再按等号一律忽略，
    //   否则连按会重复发起登录、把上一个连接踢掉，表现为「登录后又掉线」
    var submitting by remember { mutableStateOf(false) }

    // 登录失败 → 显示 Error
    LaunchedEffect(loginError) {
        if (loginError) {
            submitting = false
            display = errorCodeOf(loginErrorText)
            delay(2000)
            display = "0"
            passwordMode = false
            passwordBuffer = ""
            deleteCount = 0
            operand1 = null
            operator = null
            resetOnNext = false
            lastEquals = null
            onErrorShown()
        }
    }
    // 登录流程结束（成功跳走 / 失败）后解除连按锁
    LaunchedEffect(loggingIn) { if (!loggingIn) submitting = false }

    fun resetDeleteCount() { deleteCount = 0 }

    fun appendDigit(d: String) {
        resetDeleteCount()
        if (passwordMode) {
            passwordBuffer += d
            display = passwordBuffer
            return
        }
        if (display == "Error") { display = "0"; return }
        if (resetOnNext) { display = "0"; resetOnNext = false }
        display = if (display == "0" && d != ".") d
                  else if (d == "." && display.contains(".")) display
                  else display + d
    }

    fun pressOperator(op: String) {
        resetDeleteCount()
        if (passwordMode) return
        if (display == "Error") return
        lastEquals = null
        val cur = display.toDoubleOrNull() ?: return
        if (operand1 != null && operator != null && !resetOnNext) {
            val r = calculate(operand1!!, cur, operator!!)
            display = formatResult(r)
            operand1 = r
        } else {
            operand1 = cur
        }
        operator = op
        resetOnNext = true
    }

    fun pressEquals() {
        if (passwordMode) {
            if (submitting || loggingIn) return   // 正在登录，忽略连按等号
            if (passwordBuffer.isNotEmpty()) {
                submitting = true
                onPasswordSubmit(passwordBuffer)
            }
            return
        }
        if (display == "Error") return
        val cur = display.toDoubleOrNull() ?: return
        if (operator != null && operand1 != null) {
            val r = calculate(operand1!!, cur, operator!!)
            display = formatResult(r)
            lastEquals = operator!! to cur
            operand1 = r
            operator = null
            resetOnNext = true
        } else if (lastEquals != null) {
            val (op, v) = lastEquals!!
            val r = calculate(cur, v, op)
            display = formatResult(r)
            operand1 = r
            resetOnNext = true
        }
    }

    fun pressClear() {
        // ⌫ 删除键：密码模式和正常模式都要处理
        if (passwordMode) {
            if (passwordBuffer.isNotEmpty()) {
                passwordBuffer = passwordBuffer.dropLast(1)
                display = if (passwordBuffer.isEmpty()) "0" else passwordBuffer
            }
            return
        }
        deleteCount++
        if (deleteCount >= 5) {
            // 进入密码输入模式
            passwordMode = true
            passwordBuffer = ""
            display = "0"
            deleteCount = 0
            operand1 = null
            operator = null
            resetOnNext = false
            lastEquals = null
            return
        }
        if (display == "Error") { display = "0"; return }
        if (display.length > 1) {
            display = display.dropLast(1)
        } else {
            display = "0"
        }
    }

    fun pressToggleSign() {
        resetDeleteCount()
        if (passwordMode || display == "Error") return
        if (display != "0") {
            display = if (display.startsWith("-")) display.drop(1) else "-$display"
        }
    }

    fun pressPercent() {
        resetDeleteCount()
        if (passwordMode || display == "Error") return
        val v = display.toDoubleOrNull() ?: return
        display = formatResult(v / 100.0)
        resetOnNext = true
    }

    // ---- UI ----
    val bgColor = Color(0xFF000000)
    val displayFontSize = when {
        display.length <= 6 -> 72.sp
        display.length <= 9 -> 52.sp
        else -> 36.sp
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // 顶部栏：左上角菜单（推流页）/ 右上角注册（登录页密码模式）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 16.dp),
            ) {
                if (mode == "streaming") {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = "菜单",
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .align(Alignment.CenterStart)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onMenuClick() }
                    )
                }
                // 登录页密码模式下右上角显示「登录」「注册」。
                //   「登录」打开能输账号的登录页：卸载重装后本机没有保存的账号，计算器里只能输密码，进不去
                if (mode == "login" && passwordMode) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        for ((label, action) in listOf("登录" to onLoginClick, "注册" to onRegisterClick)) {
                            Text(
                                text = label,
                                color = Color(0xFFFF9500),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(
                                    enabled = !submitting && !loggingIn,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { action() }
                            )
                        }
                    }
                }
            }

            // 登录页密码模式下显示设备 ID（点击看完整 + 复制）
            if (mode == "login" && passwordMode) {
                Text(
                    text = "设备ID: ${deviceId.take(12)}…（点击复制）",
                    color = Color(0xFF808080),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 2.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showDeviceIdDialog = true }
                )
            }

            // 显示屏
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Text(
                    text = display,
                    color = Color.White,
                    fontSize = displayFontSize,
                    fontWeight = FontWeight.Light,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 按钮区域
            val btnSpacing = 12.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(btnSpacing)
            ) {
                val rows = listOf(
                    listOf("⌫" to "func", "±" to "func", "%" to "func", "÷" to "op"),
                    listOf("7" to "num", "8" to "num", "9" to "num", "×" to "op"),
                    listOf("4" to "num", "5" to "num", "6" to "num", "−" to "op"),
                    listOf("1" to "num", "2" to "num", "3" to "num", "+" to "op"),
                    listOf("⌨" to "func", "0" to "num", "." to "num", "=" to "op"),
                )
                for (row in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(btnSpacing)
                    ) {
                        for ((label, type) in row) {
                            val btnBg = when (type) {
                                "op" -> Color(0xFFFF9500)
                                "func" -> Color(0xFF505050)
                                else -> Color(0xFF333333)
                            }
                            val txtColor = when (type) {
                                "func" -> Color.White
                                else -> Color.White
                            }
                            val txtSize = when (type) {
                                "op" -> 32.sp
                                "func" -> if (label == "⌫") 24.sp else 22.sp
                                else -> 28.sp
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .background(btnBg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        when (label) {
                                            "0","1","2","3","4","5","6","7","8","9" -> appendDigit(label)
                                            "." -> appendDigit(".")
                                            "+" -> pressOperator("+")
                                            "−" -> pressOperator("-")
                                            "×" -> pressOperator("×")
                                            "÷" -> pressOperator("÷")
                                            "=" -> pressEquals()
                                            "⌫" -> pressClear()
                                            "±" -> pressToggleSign()
                                            "%" -> pressPercent()
                                            "⌨" -> { /* 键盘切换占位，不做任何事 */ }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = txtColor,
                                    fontSize = txtSize,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    // 设备 ID 弹框：完整 ID + 复制
    if (showDeviceIdDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceIdDialog = false },
            title = { Text("设备ID") },
            text = { Text(deviceId) },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(deviceId))
                    android.widget.Toast.makeText(context, "设备ID已复制", android.widget.Toast.LENGTH_SHORT).show()
                    showDeviceIdDialog = false
                }) { Text("复制", color = Color(0xFFFF9500), fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { showDeviceIdDialog = false }) { Text("关闭") }
            }
        )
    }
}

// ---- 计算辅助 ----

// 登录失败原因 → 计算器上显示的短码，客户报修时报这个数字就知道是哪种：
//   1 密码错　2 账号和这台手机对不上　3 本机没有保存账号（点「登录」输入账号）　4 账号被封
//   5 节点繁忙　6 要更新 App　7 账号不存在　8 输错太多次被临时锁定　9 网络 / 服务器连不上　0 其它
private fun errorCodeOf(msg: String): String = "Error" + when {
    msg.contains("账号未保存") -> "3"
    msg.contains("次数过多") || msg.contains("锁定") -> "8"   // 文案里也有「密码错误」，要排在 1 前面
    msg.contains("密码错误") -> "1"
    msg.contains("不匹配") || msg.contains("其他账号") || msg.contains("其他手机") -> "2"
    msg.contains("封禁") -> "4"
    msg.contains("节点繁忙") -> "5"
    msg.contains("更新") -> "6"
    msg.contains("账号不存在") -> "7"
    msg.contains("网络") || msg.contains("请求失败") -> "9"
    else -> "0"
}

private fun calculate(a: Double, b: Double, op: String): Double {
    return when (op) {
        "+" -> a + b
        "-" -> a - b
        "×" -> a * b
        "÷" -> if (b == 0.0) Double.NaN else a / b
        else -> b
    }
}

private fun formatResult(v: Double): String {
    if (v.isNaN() || v.isInfinite()) return "Error"
    // 整数不显示小数点
    return if (v == v.toLong().toDouble() && v in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
        v.toLong().toString()
    } else {
        // 最多 8 位小数，去尾零
        "%.8f".format(v).trimEnd('0').trimEnd('.')
    }
}
