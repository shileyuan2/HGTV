package com.tvbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn
import com.tvbox.app.conflux.ConfluxLog
import com.tvbox.app.conflux.ConfluxPackage
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.theme.TvColors

/** Conflux 扩展源管理：装订阅、开/关单个扩展、删扩展。手机与电视同一套。 */
@Composable
internal fun ConfluxManagerScreen(state: TvBoxUiState, actions: TvBoxViewModel) {
    var subscriptionUrl by remember { mutableStateOf("") }
    var pasteDialogVisible by remember { mutableStateOf(false) }
    var logDialogVisible by remember { mutableStateOf(false) }
    val packages = state.confluxPackages

    if (pasteDialogVisible) {
        PasteJsonDialog(
            onDismiss = { pasteDialogVisible = false },
            onConfirm = { text ->
                pasteDialogVisible = false
                actions.installConfluxFromText(text)
            },
        )
    }

    if (logDialogVisible) {
        val clipboard = LocalClipboardManager.current
        val logText = remember(logDialogVisible) { ConfluxLog.dump().ifBlank { "还没有日志，先去首页点一下扩展源再回来。" } }
        AlertDialog(
            onDismissRequest = { logDialogVisible = false },
            title = { Text("扩展运行日志") },
            text = {
                Text(
                    logText,
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(logText))
                    logDialogVisible = false
                }) { Text("复制") }
            },
            dismissButton = {
                TextButton(onClick = {
                    ConfluxLog.clear()
                    logDialogVisible = false
                }) { Text("清空") }
            },
        )
    }

    PageSurface { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Conflux 扩展源", style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsActionButton("运行日志", { logDialogVisible = true })
                    SettingsActionButton("粘贴 JSON", { pasteDialogVisible = true }, enabled = !state.confluxBusy)
                    SettingsActionButton("从文件安装", { actions.requestConfluxImportFile() }, enabled = !state.confluxBusy)
                    SettingsActionButton("返回", { actions.closeConfluxManager() })
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "已装 ${packages.size} 个扩展。装好后会作为独立数据源出现在首页数据源列表里；" +
                    "电视和手机都能用，关掉不影响原来的 CMS 源。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = subscriptionUrl,
                    onValueChange = { subscriptionUrl = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("订阅地址（json 链接）") },
                )
                SettingsActionButton(
                    text = if (state.confluxBusy) "安装中…" else "从地址安装",
                    onClick = { actions.installConfluxFromUrl(subscriptionUrl) },
                    enabled = !state.confluxBusy && subscriptionUrl.isNotBlank(),
                )
            }
            state.confluxMessage?.let { message ->
                Spacer(Modifier.height(8.dp))
                Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(14.dp))
            if (packages.isEmpty()) {
                Text(
                    "还没有扩展。点右上角「从文件安装」选订阅 JSON，或粘贴订阅地址安装。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(packages, key = { it.id }) { pkg ->
                        ConfluxPackageRow(
                            pkg = pkg,
                            onToggle = { enabled -> actions.setConfluxPackageEnabled(pkg.id, enabled) },
                            onDelete = { actions.removeConfluxPackage(pkg.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfluxPackageRow(
    pkg: ConfluxPackage,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clip(shape)
            .background(
                if (focused) TvColors.Accent.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            )
            .border(
                2.dp,
                if (focused) TvColors.Accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable { onToggle(!pkg.enabled) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                pkg.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(pkg.version.takeIf { it.isNotBlank() }?.let { "v$it" }, pkg.capabilityLabel)
                    .filterNotNull().joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "删除",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { onDelete() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
        Switch(checked = pkg.enabled, onCheckedChange = { onToggle(it) })
    }
}

@Composable
private fun PasteJsonDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 620.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("粘贴订阅 JSON", style = MaterialTheme.typography.titleMedium)
                Text(
                    "浏览器能打开但应用里下载不了时，把订阅内容整段复制过来粘贴到这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 260.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                    label = { Text("JSON 内容") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsActionButton("安装", { onConfirm(text) }, enabled = text.isNotBlank())
                    SettingsActionButton("取消", onDismiss)
                }
            }
        }
    }
}
