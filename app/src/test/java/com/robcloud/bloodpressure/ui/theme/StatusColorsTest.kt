package com.robcloud.bloodpressure.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusColorsTest {
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun check(colors: StatusColors, backgrounds: Map<String, Color>, atLeast: Float) {
        val named = mapOf("low" to colors.low, "normal" to colors.normal, "elevated" to colors.elevated, "high" to colors.high)
        for ((name, color) in named) for ((where, background) in backgrounds) {
            val ratio = contrast(color, background)
            assertTrue("$name on $where is only $ratio:1", ratio >= atLeast)
        }
    }

    @Test
    fun `status text is readable on light backgrounds and on paper`() = check(
        StatusColorsOnLight,
        mapOf("paper" to Color.White, "background" to BackgroundLight, "last reading card" to TealPrimaryContainerLight),
        atLeast = 4.5f
    )

    @Test
    fun `status text is readable on dark backgrounds`() = check(
        StatusColorsOnDark,
        mapOf(
            "background" to BackgroundDark,
            "last reading card" to TealPrimaryContainerDark,
            "console" to ConsoleBackground,
            "console card" to ConsoleGreenDark
        ),
        atLeast = 4.5f
    )

    /** The widget's figures are large and bold, for which 3:1 is the accessible minimum. */
    @Test
    fun `status figures are readable on the widget`() =
        check(StatusColorsOnDark, mapOf("widget" to Color(0xFF00695C)), atLeast = 3f)
}
