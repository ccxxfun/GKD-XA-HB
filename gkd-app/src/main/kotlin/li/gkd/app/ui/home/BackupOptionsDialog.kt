package li.gkd.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import li.gkd.app.ui.component.PerfAlertDialog
import li.gkd.app.ui.component.TextSwitch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * Backup record options are transient: each time this dialog is opened, records are excluded
 * unless the user explicitly opts in. The selected value is handed to the action callback.
 */
@Composable
internal fun BackupOptionsDialog(
    title: String,
    optionTitle: String,
    description: String,
    primaryActionTitle: String,
    onPrimaryAction: (includeRecords: Boolean) -> Unit,
    onDismiss: () -> Unit,
    secondaryActionTitle: String? = null,
    onSecondaryAction: ((includeRecords: Boolean) -> Unit)? = null,
) {
    var includeRecords by remember { mutableStateOf(false) }

    PerfAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column {
                Text(text = description)
                TextSwitch(
                    title = optionTitle,
                    checked = includeRecords,
                    onCheckedChange = { includeRecords = it },
                )
                if (secondaryActionTitle != null && onSecondaryAction != null) {
                    TextButton(
                        text = secondaryActionTitle,
                        onClick = { onSecondaryAction(includeRecords) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                text = primaryActionTitle,
                onClick = { onPrimaryAction(includeRecords) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        },
        dismissButton = {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        },
    )
}
