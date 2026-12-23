package com.brycewg.rememos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.ui.shell.NavigationBarScrollTracker
import com.brycewg.rememos.ui.shell.ShellDrawerLayer
import com.brycewg.rememos.ui.theme.ReMemosTheme
import com.brycewg.rememos.ui.theme.ThemePreferences
import com.brycewg.rememos.ui.theme.TypographyPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(AndroidJUnit4::class)
class UiPolishInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun textScaleFollowsUiFontSizeImmediately() {
        val uiFontSize = mutableIntStateOf(13)
        var titleSize = 0f
        var noteSize = 0f
        compose.setContent {
            ReMemosTheme(
                preferences = ThemePreferences(),
                typographyPreferences = TypographyPreferences(uiFontSize = uiFontSize.value, noteFontSize = 20),
            ) {
                titleSize = MiuixTheme.textStyles.title1.fontSize.value
                noteSize = com.brycewg.rememos.ui.theme.noteContentTextStyle().fontSize.value
                Box(modifier = Modifier.size(1.dp))
            }
        }
        compose.waitForIdle()
        assertEquals(26f, titleSize, 0.01f)
        assertEquals(20f, noteSize, 0.01f)

        compose.runOnIdle { uiFontSize.intValue = 18 }
        compose.waitForIdle()
        assertEquals(36f, titleSize, 0.01f)
        assertEquals(20f, noteSize, 0.01f)
    }

    @Test
    fun navigationVisibilityFollowsVerticalScrollDirection() {
        compose.setContent {
            ReMemosTheme(preferences = ThemePreferences()) {
                val thresholdPx = with(LocalDensity.current) { 24.dp.toPx() }
                val tracker = remember(thresholdPx) { NavigationBarScrollTracker(thresholdPx) }
                var visible by remember { mutableStateOf(true) }
                val connection = remember(tracker) {
                    object : NestedScrollConnection {
                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource,
                        ): Offset {
                            tracker.onVerticalScroll(consumed.y)?.let { visible = it }
                            return Offset.Zero
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = if (visible) "nav-visible" else "nav-hidden",
                        style = MiuixTheme.textStyles.body1,
                        modifier = Modifier.testTag("state"),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("list")
                            .nestedScroll(connection),
                    ) {
                        items((0 until 80).toList()) { index ->
                            Text(
                                text = "Item $index",
                                style = MiuixTheme.textStyles.body1,
                                modifier = Modifier.height(48.dp),
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("state").assertTextEquals("nav-visible")
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("state").assertTextEquals("nav-hidden")
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag("state").assertTextEquals("nav-visible")
    }

    @Test
    fun drawerLayerBlocksUnderlyingClicksAndCapsWidthAt360dp() {
        var underneathClicked = false
        var open by mutableStateOf(false)
        val closeCalls = mutableIntStateOf(0)
        compose.setContent {
            ReMemosTheme(preferences = ThemePreferences()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Button(
                        onClick = { underneathClicked = true },
                        modifier = Modifier.testTag("under"),
                    ) {
                        Text(text = "under", style = MiuixTheme.textStyles.body2)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("floating-nav"),
                    )
                    ShellDrawerLayer(
                        visible = open,
                        onDismiss = {
                            closeCalls.intValue++
                            open = false
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("drawer"),
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("drawer").assertDoesNotExist()
        compose.runOnIdle { open = true }
        compose.waitForIdle()
        compose.onNodeWithTag("drawer").assertExists()
        val widthDp = compose.onNodeWithTag("drawer").fetchSemanticsNode().size.width / compose.density.density
        assertTrue("drawer width $widthDp should be capped at 360dp", widthDp <= 360f && widthDp >= 300f)

        compose.onNodeWithTag("under").performTouchInput { click() }
        compose.waitForIdle()
        assertFalse(underneathClicked)
        assertEquals(1, closeCalls.intValue)
    }
}
