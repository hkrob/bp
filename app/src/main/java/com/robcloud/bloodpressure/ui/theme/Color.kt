package com.robcloud.bloodpressure.ui.theme

import androidx.compose.ui.graphics.Color

// Core brand — calm teal, evokes a clinical-but-friendly health app.
val TealPrimaryLight = Color(0xFF00695C)
val TealPrimaryContainerLight = Color(0xFFB2DFDB)
val TealPrimaryDark = Color(0xFF80CBC4)
val TealPrimaryContainerDark = Color(0xFF00473F)

val BlueSecondaryLight = Color(0xFF3B6E8F)
val BlueSecondaryContainerLight = Color(0xFFCDE7FF)
val BlueSecondaryDark = Color(0xFFA3CDEE)
val BlueSecondaryContainerDark = Color(0xFF1E4B65)

val BackgroundLight = Color(0xFFF7FAF9)
val SurfaceLight = Color(0xFFFFFFFF)
val BackgroundDark = Color(0xFF0F1513)
val SurfaceDark = Color(0xFF17201D)

/**
 * Reading status colors — used sparingly, only to flag out-of-range values. They colour text, so
 * each set is chosen for at least 4.5:1 contrast on the backgrounds it is used on (see
 * StatusColorsTest); one mid-tone set for both was unreadable (amber on white is 2:1).
 */
data class StatusColors(val low: Color, val normal: Color, val elevated: Color, val high: Color)

// Low is blue rather than green or red: a low reading is worth noticing but isn't "high".
/** For light backgrounds, including the PDF report's white paper. */
val StatusColorsOnLight = StatusColors(
    low = Color(0xFF1A56B0),
    normal = Color(0xFF1B5E20),
    elevated = Color(0xFF7A4A00),
    high = Color(0xFFB3261E)
)

/** For dark backgrounds, including the home-screen widget's teal. */
val StatusColorsOnDark = StatusColors(
    low = Color(0xFF90CAF9),
    normal = Color(0xFF81C784),
    elevated = Color(0xFFFFB74D),
    high = Color(0xFFFFABA5)
)

// Chart series colors.
val ChartSystolic = Color(0xFF00695C)
val ChartDiastolic = Color(0xFF3B6E8F)
val ChartHeartRate = Color(0xFFC75450)
val ChartHeartRateDark = Color(0xFFEF9A9A)
val ChartSystolicDark = Color(0xFF80CBC4)
val ChartDiastolicDark = Color(0xFFA3CDEE)

// Console theme — green-on-black terminal aesthetic.
val ConsoleGreen = Color(0xFF00FF66)
val ConsoleGreenDim = Color(0xFF00B34A)
val ConsoleGreenDark = Color(0xFF003D1C)
val ConsoleBackground = Color(0xFF000000)
val ConsoleSurface = Color(0xFF0A120C)
val ConsoleSurfaceVariant = Color(0xFF10241A)
val ConsoleCyan = Color(0xFF00E5FF)
val ConsoleRed = Color(0xFFFF5252)
val ConsoleAmber = Color(0xFFFFD740)
