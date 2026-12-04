package li.gkd.app.ui.home

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import li.gkd.app.ui.miuix.CompactLightQualifiers
import li.gkd.app.ui.miuix.setMiuixContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = CompactLightQualifiers)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class BackupOptionsDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun importOptionDoesNotDismissDialogAndEachOpenStartsWithRecordsOff() {
        val visible = mutableStateOf(true)
        val choices = mutableListOf<Boolean>()
        compose.setMiuixContent {
            if (visible.value) {
                BackupOptionsDialog(
                    title = "导入备份",
                    optionTitle = "恢复红包账本记录",
                    description = "归档无记录或记录为空时保留本机记录。",
                    primaryActionTitle = "选择备份文件",
                    onDismiss = { visible.value = false },
                    onPrimaryAction = { includeRecords ->
                        choices += includeRecords
                        visible.value = false
                    },
                )
            }
        }

        compose.onNodeWithText("恢复红包账本记录").assertIsDisplayed().performClick()
        // Toggling is an in-dialog choice, not an action that closes the dialog.
        compose.onNodeWithText("导入备份").assertIsDisplayed()
        compose.onNodeWithText("选择备份文件").performClick()
        compose.onNodeWithText("导入备份").assertDoesNotExist()

        compose.runOnIdle { visible.value = true }
        compose.onNodeWithText("导入备份").assertIsDisplayed()
        // Reopening starts from the safe default instead of retaining the prior opt-in.
        compose.onNodeWithText("选择备份文件").performClick()
        compose.runOnIdle { assertEquals(listOf(true, false), choices) }
    }

    @Test
    fun exportSaveActionReceivesTheCurrentIncludeRecordsChoice() {
        val visible = mutableStateOf(true)
        val selectedForSave = mutableListOf<Boolean>()
        compose.setMiuixContent {
            if (visible.value) {
                BackupOptionsDialog(
                    title = "导出备份",
                    optionTitle = "包含红包账本记录",
                    description = "默认不包含红包账本记录。",
                    primaryActionTitle = "分享到其他应用",
                    onDismiss = { visible.value = false },
                    onPrimaryAction = { visible.value = false },
                    secondaryActionTitle = "保存到下载",
                    onSecondaryAction = { includeRecords ->
                        selectedForSave += includeRecords
                        visible.value = false
                    },
                )
            }
        }

        compose.onNodeWithText("包含红包账本记录").assertIsDisplayed().performClick()
        compose.onNodeWithText("导出备份").assertIsDisplayed()
        compose.onNodeWithText("保存到下载").performClick()
        compose.onNodeWithText("导出备份").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(true), selectedForSave) }
    }
}
