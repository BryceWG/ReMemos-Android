package com.brycewg.rememos.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTextScaleTest {
    private fun assertRole(scale: UiTextScale, role: UiTextRole, fontSize: Float, lineHeight: Float) {
        val value = scale.forRole(role)
        assertEquals(fontSize, value.fontSizeSp, 0.0001f)
        assertEquals(lineHeight, value.lineHeightSp, 0.0001f)
    }

    @Test
    fun baseScaleAt13MatchesRoleTable() {
        val scale = computeUiTextScale(13)
        assertRole(scale, UiTextRole.Title1, 26f, 34f)
        assertRole(scale, UiTextRole.Title2, 20f, 28f)
        assertRole(scale, UiTextRole.Title3, 18f, 26f)
        assertRole(scale, UiTextRole.Title4, 17f, 24f)
        assertRole(scale, UiTextRole.Headline1, 16f, 23f)
        assertRole(scale, UiTextRole.Headline2, 15f, 22f)
        assertRole(scale, UiTextRole.Main, 15f, 22f)
        assertRole(scale, UiTextRole.Paragraph, 15f, 22f)
        assertRole(scale, UiTextRole.Body1, 15f, 22f)
        assertRole(scale, UiTextRole.Body2, 14f, 20f)
        assertRole(scale, UiTextRole.Button, 15f, 22f)
        assertRole(scale, UiTextRole.Subtitle, 13f, 19f)
        assertRole(scale, UiTextRole.Footnote1, 12f, 17f)
        assertRole(scale, UiTextRole.Footnote2, 11f, 16f)
    }

    @Test
    fun largerUiSizeScalesProportionally() {
        val factor = 18f / 13f
        val scale = computeUiTextScale(18)
        assertRole(scale, UiTextRole.Title1, 26f * factor, 34f * factor)
        assertRole(scale, UiTextRole.Body1, 15f * factor, 22f * factor)
        assertRole(scale, UiTextRole.Footnote1, 12f * factor, 17f * factor)
        assertRole(scale, UiTextRole.Footnote2, 11f * factor, 16f * factor)
    }

    @Test
    fun smallestUiSizeClampsAt10Sp() {
        val scale = computeUiTextScale(11)
        val factor = 11f / 13f
        assertRole(scale, UiTextRole.Title1, 26f * factor, 34f * factor)
        assertRole(scale, UiTextRole.Footnote2, 10f, 16f * factor)
        assertRole(scale, UiTextRole.Main, 15f * factor, 22f * factor)
    }

    @Test
    fun outOfRangeUiSizesUseSupportedBounds() {
        assertEquals(computeUiTextScale(11), computeUiTextScale(8))
        assertEquals(computeUiTextScale(18), computeUiTextScale(24))
    }

    @Test
    fun everyRoleSizeStaysAtLeast10Sp() {
        for (ui in 11..18) {
            val scale = computeUiTextScale(ui)
            for (role in UiTextRole.entries) {
                val value = scale.forRole(role)
                assertTrue("$role at $ui", value.fontSizeSp >= 10f)
                assertTrue("$role line at $ui", value.lineHeightSp >= 10f)
            }
        }
    }
}
