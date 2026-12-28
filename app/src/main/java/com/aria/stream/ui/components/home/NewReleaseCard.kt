package com.aria.stream.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.floatingMaterial
import com.aria.stream.updates.ApkInstaller
import com.aria.stream.updates.AvailableUpdate
import com.aria.stream.updates.InstallOutcome
import com.aria.stream.updates.UpdateChecker
import com.aria.stream.updates.UpdateDownloader
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface NewReleaseState {
    data object Hidden : NewReleaseState
    data object Available : NewReleaseState
    data class Downloading(val percent: Int) : NewReleaseState
    data class Ready(val file: File) : NewReleaseState
    data class NeedsPermission(val file: File) : NewReleaseState
    data class Error(
        val message: String,
        val detail: String? = null,
        val file: File? = null
    ) : NewReleaseState
}

private val NewReleaseStateSaver = listSaver<NewReleaseState, String>(
    save = { state ->
        when (state) {
            NewReleaseState.Hidden -> listOf("hidden")
            NewReleaseState.Available -> listOf("available")
            is NewReleaseState.Downloading -> listOf("downloading", state.percent.toString())
            is NewReleaseState.Ready -> listOf("ready", state.file.absolutePath)
            is NewReleaseState.NeedsPermission -> listOf("needs_permission", state.file.absolutePath)
            is NewReleaseState.Error -> listOf(
                "error",
                state.message,
                state.detail.orEmpty(),
                state.file?.absolutePath.orEmpty()
            )
        }
    },
    restore = { values ->
        when (values.firstOrNull()) {
            "available" -> NewReleaseState.Available
            "downloading" -> NewReleaseState.Downloading(
                values.getOrNull(1)?.toIntOrNull() ?: 0
            )
            "ready" -> values.getOrNull(1)
                ?.let { NewReleaseState.Ready(File(it)) }
                ?: NewReleaseState.Hidden
            "needs_permission" -> values.getOrNull(1)
                ?.let { NewReleaseState.NeedsPermission(File(it)) }
                ?: NewReleaseState.Hidden
            "error" -> NewReleaseState.Error(
                message = values.getOrNull(1) ?: "تعذر التحميل، حاول مرة أخرى",
                detail = values.getOrNull(2)?.takeIf { it.isNotEmpty() },
                file = values.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { File(it) }
            )
            else -> NewReleaseState.Hidden
        }
    }
)

@Composable
fun NewReleaseCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dismissed by rememberSaveable { mutableStateOf(false) }
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var state by rememberSaveable(stateSaver = NewReleaseStateSaver) {
        mutableStateOf<NewReleaseState>(NewReleaseState.Hidden)
    }

    LaunchedEffect(Unit) {
        val found = UpdateChecker.check(context)
        update = found
        if (found == null) {
            state = NewReleaseState.Hidden
        } else if (state is NewReleaseState.Hidden) {
            state = NewReleaseState.Available
        }
    }

    fun startDownload() {
        val current = update ?: return
        state = NewReleaseState.Downloading(0)
        scope.launch {
            try {
                val file = UpdateDownloader.download(context, current) { downloaded, total ->
                    val percent = if (total > 0L) {
                        ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    state = NewReleaseState.Downloading(percent)
                }
                state = NewReleaseState.Ready(file)
            } catch (e: Exception) {
                state = NewReleaseState.Error(message = "تعذر التحميل، حاول مرة أخرى")
            }
        }
    }

    fun requestInstall(file: File) {
        if (!ApkInstaller.canInstall(context)) {
            state = NewReleaseState.NeedsPermission(file)
            ApkInstaller.openInstallPermissionSettings(context)
            return
        }
        when (val outcome = ApkInstaller.install(context, file)) {
            InstallOutcome.Started -> state = NewReleaseState.Ready(file)
            InstallOutcome.NeedsPermission -> {
                state = NewReleaseState.NeedsPermission(file)
                ApkInstaller.openInstallPermissionSettings(context)
            }
            is InstallOutcome.Failed -> state = NewReleaseState.Error(
                message = "تعذر التحميل، حاول مرة أخرى",
                detail = outcome.reason,
                file = file
            )
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val current = state
        if (current is NewReleaseState.NeedsPermission && ApkInstaller.canInstall(context)) {
            when (val outcome = ApkInstaller.install(context, current.file)) {
                InstallOutcome.Started -> state = NewReleaseState.Ready(current.file)
                InstallOutcome.NeedsPermission ->
                    state = NewReleaseState.NeedsPermission(current.file)
                is InstallOutcome.Failed -> state = NewReleaseState.Error(
                    message = "تعذر التحميل، حاول مرة أخرى",
                    detail = outcome.reason,
                    file = current.file
                )
            }
        }
    }

    val currentUpdate = update
    if (dismissed || currentUpdate == null || state is NewReleaseState.Hidden) return

    val shape = RoundedCornerShape(18.dp)
    val cardColor = MaterialTheme.colorScheme.surface
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .floatingMaterial(shape = shape, color = cardColor, borderColor = borderColor)
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "نسخة جديدة متاحة",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = releaseSecondaryLine(currentUpdate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        when (val current = state) {
            is NewReleaseState.Available -> {
                ReleaseCardActions(
                    onLater = { dismissed = true },
                    primaryLabel = "تحميل",
                    onPrimary = { startDownload() },
                    showDownloadIcon = true
                )
            }
            is NewReleaseState.Downloading -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "جارٍ التحميل ${current.percent}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((current.percent / 100f).coerceIn(0f, 1f))
                                .height(4.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
            is NewReleaseState.Ready -> {
                ReleaseCardActions(
                    onLater = { dismissed = true },
                    primaryLabel = "تثبيت",
                    onPrimary = { requestInstall(current.file) },
                    showDownloadIcon = false
                )
            }
            is NewReleaseState.NeedsPermission -> {
                ReleaseCardActions(
                    onLater = { dismissed = true },
                    primaryLabel = "تثبيت",
                    onPrimary = { requestInstall(current.file) },
                    showDownloadIcon = false
                )
            }
            is NewReleaseState.Error -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = current.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                    current.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AriaTextButton(onClick = { dismissed = true }) {
                            Text(text = "لاحقًا", style = MaterialTheme.typography.labelMedium)
                        }
                        AriaTextButton(
                            onClick = {
                                val file = current.file
                                if (file != null) requestInstall(file) else startDownload()
                            }
                        ) {
                            Text(text = "إعادة المحاولة", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            NewReleaseState.Hidden -> Unit
        }
    }
}

@Composable
private fun ReleaseCardActions(
    onLater: () -> Unit,
    primaryLabel: String,
    onPrimary: () -> Unit,
    showDownloadIcon: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AriaTextButton(onClick = onLater) {
            Text(text = "لاحقًا", style = MaterialTheme.typography.labelMedium)
        }
        AriaButton(onClick = onPrimary, shape = RoundedCornerShape(50)) {
            if (showDownloadIcon) {
                Icon(
                    imageVector = AriaIcons.Download,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(text = primaryLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun releaseSecondaryLine(update: AvailableUpdate): String {
    val versionPart = if (update.versionLabel.isNotBlank()) {
        "الإصدار ${update.versionLabel}"
    } else {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(update.publishedAtMillis))
    }
    val sizePart = if (update.sizeBytes > 0L) {
        val mb = update.sizeBytes / (1024.0 * 1024.0)
        val formatted = if (mb >= 10.0) {
            String.format(Locale.US, "%.0f", mb)
        } else {
            String.format(Locale.US, "%.1f", mb)
        }
        "$formatted م.ب"
    } else {
        ""
    }
    return if (sizePart.isBlank()) versionPart else "$versionPart • $sizePart"
}
