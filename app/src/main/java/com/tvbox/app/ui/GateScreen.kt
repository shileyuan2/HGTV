package com.tvbox.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

/**
 * 启动伪装页：看起来像电视系统的联网状态页，没有任何可聚焦控件。
 * 真实入口只认方向键序列，由 GateActivity 处理。
 */
@Composable
internal fun GateScreen() {
    var timeText by remember { mutableStateOf(currentTime()) }
    var dateText by remember { mutableStateOf(currentDate()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            timeText = currentTime()
            dateText = currentDate()
        }
    }

    Box(Modifier.fillMaxSize().background(GateBackground)) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GateLoadingRing()
            Spacer(Modifier.height(20.dp))
            Text("网络连接中…", color = GateTextSecondary, fontSize = 15.sp)
        }

        Row(
            Modifier.align(Alignment.TopEnd).padding(end = 44.dp, top = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("已连接", color = GateTextSecondary, fontSize = 14.sp)
        }

        Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 48.dp)) {
            Text(timeText, color = GateTextPrimary, fontSize = 62.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(6.dp))
            Text(dateText, color = GateTextSecondary, fontSize = 16.sp)
        }
    }
}

@Composable
private fun GateLoadingRing() {
    val transition = rememberInfiniteTransition(label = "gate-ring")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "gate-ring-angle",
    )
    Canvas(Modifier.size(34.dp)) {
        drawArc(
            color = GateTextTertiary,
            startAngle = angle,
            sweepAngle = 300f,
            useCenter = false,
            style = Stroke(width = 2.dp.toPx()),
            topLeft = Offset.Zero,
            size = size,
        )
    }
}

private fun currentTime(): String = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())

private fun currentDate(): String {
    val calendar = Calendar.getInstance()
    val weekdays = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    val weekday = weekdays[calendar.get(Calendar.DAY_OF_WEEK) - 1]
    return "${calendar.get(Calendar.MONTH) + 1}月${calendar.get(Calendar.DAY_OF_MONTH)}日 $weekday"
}

private val GateBackground = Color(0xFF0E1116)
private val GateTextPrimary = Color(0xFFE7EAF0)
private val GateTextSecondary = Color(0xFF7C8595)
private val GateTextTertiary = Color(0xFF4A5262)
