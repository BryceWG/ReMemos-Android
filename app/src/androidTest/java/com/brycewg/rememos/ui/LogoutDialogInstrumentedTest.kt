package com.brycewg.rememos.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.data.local.ReMemosDatabase
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.ui.navigation.RootOverlayHost
import com.brycewg.rememos.ui.settings.AccountSettingsPage
import com.brycewg.rememos.ui.theme.ReMemosTheme
import com.brycewg.rememos.ui.theme.ThemePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LogoutDialogInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val databaseName = "rememos_logout_test_${System.nanoTime()}.db"
    private lateinit var database: ReMemosDatabase
    private var logoutCalls = 0

    @Before
    fun setUp() {
        database = Room.databaseBuilder(context, ReMemosDatabase::class.java, databaseName)
            .setDriver(BundledSQLiteDriver())
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun confirmingDialogLogsOut() {
        showPage()
        compose.onNodeWithText("退出登录").performClick()
        compose.onNodeWithText(DIALOG_TEXT, substring = true).assertIsDisplayed()
        assertEquals(0, logoutCalls)

        // The dialog adds its title and confirm button; the button is the last match.
        val matches = compose.onAllNodesWithText("退出登录")
        matches[matches.fetchSemanticsNodes().lastIndex].performClick()
        compose.waitUntil(5_000) { logoutCalls == 1 }
    }

    @Test
    fun cancellingDialogKeepsSession() {
        showPage()
        compose.onNodeWithText("退出登录").performClick()
        compose.onNodeWithText("取消").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(DIALOG_TEXT, substring = true).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(0, logoutCalls)
    }

    private fun showPage() {
        val drafts = EditorDraftRepository(database.draftDao())
        compose.setContent {
            ReMemosTheme(preferences = ThemePreferences()) {
                RootOverlayHost {
                    AccountSettingsPage(
                        account = AccountInfo(serverUrl = "https://memos.example.com", username = "tester"),
                        drafts = drafts,
                        onLogout = {
                            logoutCalls++
                            LogoutResult.Success
                        },
                        onBack = {},
                    )
                }
            }
        }
    }

    private companion object {
        const val DIALOG_TEXT = "退出后将清除本机保存的访问令牌"
    }
}
