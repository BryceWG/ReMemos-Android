package com.brycewg.rememos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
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
import androidx.compose.foundation.text.input.TextFieldState
import com.brycewg.rememos.ui.editor.EditorInputCard
import com.brycewg.rememos.ui.editor.EditorToolbarRow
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
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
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

    @Test
    fun editorInputStartsWithShortTextAtTop() {
        val state = TextFieldState("短正文")
        var layout: TextLayoutResult? = null
        compose.setContent {
            ReMemosTheme(
                preferences = ThemePreferences(),
                typographyPreferences = TypographyPreferences(editorFontSize = 16),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    EditorInputCard(
                        state = state,
                        placeholder = "占位文字",
                        enabled = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                            .testTag("editor-input-card"),
                        onTextLayout = { layout = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        val result = layout ?: error("missing text layout result")
        val lineTop = result.getLineTop(0)
        val lineBottom = result.getLineBottom(0)
        val cardHeight = compose.onNodeWithTag("editor-input-card").fetchSemanticsNode().size.height
        assertEquals(1, result.lineCount)
        assertTrue("first line top $lineTop should be near 0", lineTop >= 0f && lineTop < 2f)
        assertTrue(
            "short text should sit at the top, not vertically centered: card=$cardHeight lineBottom=$lineBottom",
            lineBottom < cardHeight / 3f,
        )
    }

    @Test
    fun editorToolbarFitsEightButtonsAtLargeFont() {
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, 1.3f)) {
                ReMemosTheme(
                    preferences = ThemePreferences(),
                    typographyPreferences = TypographyPreferences(uiFontSize = 18),
                ) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .height(120.dp)
                            .testTag("editor-toolbar-root"),
                    ) {
                        EditorToolbarRow(
                            enabled = true,
                            aiMenuEntry = DropdownEntry(
                                items = listOf(DropdownItem(text = "标签建议", onClick = {})),
                            ),
                            aiMenuEnabled = true,
                            visibility = "PRIVATE",
                            onImage = {},
                            onFile = {},
                            onTask = {},
                            onTag = {},
                            onBold = {},
                            onCode = {},
                            onVisibility = {},
                            modifier = Modifier.testTag("editor-toolbar"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onNodeWithTag("editor-toolbar").fetchSemanticsNode()
        val clickables = mutableListOf<SemanticsNode>()
        fun collect(node: SemanticsNode) {
            if (node.config.contains(SemanticsActions.OnClick)) clickables.add(node)
            node.children.forEach(::collect)
        }
        collect(root)
        assertEquals(8, clickables.size)
        val minSize = with(compose.density) { 40.dp.toPx() } - 0.5f
        val sorted = clickables.sortedBy { it.boundsInRoot.left }
        var previousRight = root.boundsInRoot.left - 1f
        for (node in sorted) {
            val bounds = node.boundsInRoot
            assertTrue("button left ${bounds.left} < root left", bounds.left >= root.boundsInRoot.left - 0.5f)
            assertTrue("button right ${bounds.right} > root right", bounds.right <= root.boundsInRoot.right + 0.5f)
            assertTrue("button width ${bounds.width} < 40dp", bounds.width >= minSize)
            assertTrue("button height ${bounds.height} < 40dp", bounds.height >= minSize)
            assertTrue("buttons overlap: $previousRight > ${bounds.left}", bounds.left >= previousRight - 0.5f)
            previousRight = bounds.right
        }
    }

}
