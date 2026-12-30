package com.example.ui.components

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.diagnostics.CrashReportInfo
import com.example.core.storage.TextPreviewSource
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.launch

/**
 * Subtle, non-blocking dismissible banner shown at the top of Monitor / Logs
 * when an unread crash report was recorded by [com.example.core.diagnostics.CrashGuard].
 */
@Composable
fun CrashReportBanner(
    report: CrashReportInfo?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (report == null) return
    val sem = LocalTelemetryColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showDialog by remember(report.fileName) { mutableStateOf(false) }
    var copiedHint by remember(report.fileName) { mutableStateOf(false) }

    fun copyReport() {
        scope.launch {
            clipboard.setClipEntry(
                ClipEntry(ClipData.newPlainText("MtkRescue Crash Report", report.fullText))
            )
            copiedHint = true
        }
    }

    fun shareReport() {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "MtkRescue Crash Report (${report.fileName})")
                putExtra(Intent.EXTRA_TEXT, report.fullText)
            }
            context.startActivity(Intent.createChooser(send, "Share crash report"))
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("crash_report_banner"),
        shape = RoundedCornerShape(12.dp),
        color = sem.dangerContainer,
        border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                    tint = sem.danger,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Previous session crash recorded",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = sem.danger,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = report.summaryLine,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = sem.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("crash_banner_dismiss_icon")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss crash notice",
                        tint = sem.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { showDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("crash_banner_view_button")
                ) {
                    Text("View", color = sem.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                TextButton(
                    onClick = { copyReport() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("crash_banner_copy_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = sem.textPrimary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (copiedHint) "Copied" else "Copy", color = sem.textPrimary, fontSize = 12.sp)
                }
                TextButton(
                    onClick = { shareReport() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("crash_banner_share_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = sem.textPrimary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share", color = sem.textPrimary, fontSize = 12.sp)
                }
            }
        }
    }

    if (showDialog) {
        TextPreviewSheet(
            title = "Crash Report • ${report.fileName}",
            source = TextPreviewSource.InMemoryText(
                text = report.fullText,
                displayName = report.fileName
            ),
            onDismiss = { showDialog = false }
        )
    }
}
