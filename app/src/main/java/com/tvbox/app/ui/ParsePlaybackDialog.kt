package com.tvbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tvbox.app.ui.theme.TvColors

/**
 * 解析播放：粘贴视频站播放页 → 选一条解析接口 → 换出直链直接播放。
 * 交互全部自绘，遥控器上焦点一眼可辨。
 */
@Composable
internal fun ParsePlaybackDialog(state: TvBoxUiState, actions: TvBoxViewModel) {
    if (!state.parseDialogVisible) return
    var pageUrl by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var newEndpoint by remember { mutableStateOf("") }
    val urlFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { urlFocus.requestFocus() } }

    Dialog(
        onDismissRequest = actions::closeParseDialog,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth(fraction = 0.9f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("解析播放", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "把视频网站的播放页链接交给解析接口，换出 m3u8/mp4 直链后直接播放。解析接口失效时换下一条试试。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = pageUrl,
                    onValueChange = { pageUrl = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(urlFocus),
                    singleLine = true,
                    enabled = !state.parseResolving,
                    label = { Text("视频页地址") },
                    placeholder = { Text("https://v.qq.com/x/cover/xxxx.html") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                )

                Text("解析接口", style = MaterialTheme.typography.titleMedium)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.parseApis.forEach { api ->
                        ParseApiRow(
                            name = api.name,
                            endpoint = api.endpoint,
                            builtin = api.builtin,
                            selected = api.id == state.parseApiSelectedId,
                            onClick = { actions.selectParseApi(api.id) },
                            onRemove = { actions.removeParseApi(api.id) },
                        )
                    }
                    if (state.parseApis.isEmpty()) {
                        Text("还没有解析接口，在下面添加一条", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Text("添加解析接口", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        modifier = Modifier.widthIn(min = 160.dp, max = 220.dp),
                        singleLine = true,
                        label = { Text("名称") },
                    )
                    OutlinedTextField(
                        value = newEndpoint,
                        onValueChange = { newEndpoint = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("接口地址") },
                        placeholder = { Text("https://xxx/?url={url}") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    ParseDialogButton(
                        text = "添加",
                        primary = false,
                        enabled = newEndpoint.isNotBlank() && !state.parseResolving,
                    ) {
                        actions.addParseApi(newName, newEndpoint)
                        newName = ""
                        newEndpoint = ""
                    }
                }

                state.parseError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                state.parseMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
                if (state.parseResolving) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在解析…", style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ParseDialogButton(
                        text = "关闭",
                        primary = false,
                        enabled = !state.parseResolving,
                        modifier = Modifier.weight(1f),
                        onClick = actions::closeParseDialog,
                    )
                    ParseDialogButton(
                        text = if (state.parseResolving) "解析中…" else "开始解析",
                        primary = true,
                        enabled = !state.parseResolving && pageUrl.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = { actions.resolveAndPlay(pageUrl) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ParseApiRow(
    name: String,
    endpoint: String,
    builtin: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val accent = TvColors.Accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    focused -> accent.copy(alpha = 0.55f)
                    selected -> accent.copy(alpha = 0.22f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
            )
            .border(
                2.dp,
                when {
                    focused -> Color.White
                    selected -> accent
                    else -> Color.Transparent
                },
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selected) {
                    Text("已选", style = MaterialTheme.typography.labelSmall, color = accent)
                }
                if (builtin) {
                    Text("内置", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                endpoint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!builtin) {
            ParseDialogButton(
                text = "删除",
                primary = false,
                enabled = true,
                compact = true,
                onClick = onRemove,
            )
        }
    }
}

/** 与更新弹窗同一个思路：大焦点框、白描边、主题色底，电视上远看也分得清。 */
@Composable
private fun ParseDialogButton(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val accent = TvColors.Accent
    val idle = if (primary) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .heightIn(min = if (compact) 44.dp else 56.dp)
            .clip(shape)
            .background(if (focused) accent else idle)
            .border(3.dp, if (focused) Color.White else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 22.dp, vertical = if (compact) 8.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (focused) Color.White else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
    }
}
