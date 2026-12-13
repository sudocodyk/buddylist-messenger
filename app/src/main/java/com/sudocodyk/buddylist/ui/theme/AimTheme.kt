package com.sudocodyk.buddylist.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.domain.FontFace
import com.sudocodyk.buddylist.domain.ThemeId

/** Liberation fonts (SIL OFL): metric-compatible stand-ins for Arial, Times New Roman and Courier New. */
object AimFonts {
    val Sans = FontFamily(
        Font(R.font.liberationsans_regular, FontWeight.Normal),
        Font(R.font.liberationsans_bold, FontWeight.Bold),
        Font(R.font.liberationsans_italic, FontWeight.Normal, FontStyle.Italic),
        Font(R.font.liberationsans_bolditalic, FontWeight.Bold, FontStyle.Italic),
    )
    val Serif = FontFamily(
        Font(R.font.liberationserif_regular, FontWeight.Normal),
        Font(R.font.liberationserif_bold, FontWeight.Bold),
        Font(R.font.liberationserif_italic, FontWeight.Normal, FontStyle.Italic),
        Font(R.font.liberationserif_bolditalic, FontWeight.Bold, FontStyle.Italic),
    )
    val Mono = FontFamily(
        Font(R.font.liberationmono_regular, FontWeight.Normal),
        Font(R.font.liberationmono_bold, FontWeight.Bold),
    )

    fun of(face: FontFace): FontFamily = when (face) {
        FontFace.ARIAL -> Sans
        FontFace.TIMES -> Serif
        FontFace.COURIER -> Mono
    }
}

enum class ChromeStyle { CLASSIC, LUNA, SIDEKICK }

@Immutable
data class WinPalette(
    val id: ThemeId,
    val style: ChromeStyle,
    val desktop: Color,
    val face: Color,
    val highlight: Color,
    val light: Color,
    val shadow: Color,
    val darkShadow: Color,
    val titleStart: Color,
    val titleEnd: Color,
    val titleText: Color,
    val window: Color,
    val windowText: Color,
    val selection: Color,
    val selectionText: Color,
    val disabledText: Color,
    val frame: Color,
    val accent: Color,
    val bannerTop: Color,
    val bannerBottom: Color,
    val myName: Color = Color(0xFFFF0000),
    val buddyName: Color = Color(0xFF0000FF),
    val link: Color = Color(0xFF0000EE),
)

object Palettes {
    val Classic = WinPalette(
        id = ThemeId.CLASSIC, style = ChromeStyle.CLASSIC,
        desktop = Color(0xFF3A6EA5),
        face = Color(0xFFD4D0C8), highlight = Color.White, light = Color(0xFFE6E3DD),
        shadow = Color(0xFF808080), darkShadow = Color(0xFF404040),
        titleStart = Color(0xFF0A246A), titleEnd = Color(0xFFA6CAF0), titleText = Color.White,
        window = Color.White, windowText = Color.Black,
        selection = Color(0xFF0A246A), selectionText = Color.White, disabledText = Color(0xFF808080),
        frame = Color(0xFFD4D0C8), accent = Color(0xFF0A246A),
        bannerTop = Color(0xFF2F6FD6), bannerBottom = Color(0xFF9CC8FF),
    )
    val Luna = WinPalette(
        id = ThemeId.LUNA, style = ChromeStyle.LUNA,
        desktop = Color(0xFF3B7A3A),
        face = Color(0xFFECE9D8), highlight = Color.White, light = Color(0xFFF5F4EC),
        shadow = Color(0xFFACA899), darkShadow = Color(0xFF716F64),
        titleStart = Color(0xFF0058EE), titleEnd = Color(0xFF3D95FF), titleText = Color.White,
        window = Color.White, windowText = Color.Black,
        selection = Color(0xFF316AC5), selectionText = Color.White, disabledText = Color(0xFFACA899),
        frame = Color(0xFF0831D9), accent = Color(0xFF003C74),
        bannerTop = Color(0xFF3A93FF), bannerBottom = Color(0xFFBFE0FF),
    )
    val Sidekick = WinPalette(
        id = ThemeId.SIDEKICK, style = ChromeStyle.SIDEKICK,
        desktop = Color(0xFF8CC3DE),
        face = Color(0xFFE7EFF7), highlight = Color.White, light = Color(0xFFF3F7FB),
        shadow = Color(0xFF9CAAF7), darkShadow = Color(0xFF5A69B5),
        titleStart = Color(0xFF5A69B5), titleEnd = Color(0xFF5A69B5), titleText = Color.White,
        window = Color.White, windowText = Color.Black,
        selection = Color(0xFF001C4A), selectionText = Color.White, disabledText = Color(0xFF8A93B8),
        frame = Color(0xFF5A69B5), accent = Color(0xFF001C4A),
        bannerTop = Color(0xFF0075AD), bannerBottom = Color(0xFFE7EFF7),
    )

    fun of(id: ThemeId): WinPalette = when (id) {
        ThemeId.CLASSIC -> Classic
        ThemeId.LUNA -> Luna
        ThemeId.SIDEKICK -> Sidekick
    }
}

val LocalWin = staticCompositionLocalOf { Palettes.Classic }

object WinText {
    val ui = TextStyle(fontFamily = AimFonts.Sans, fontSize = 13.sp, color = Color.Black)
    val uiBold = ui.copy(fontWeight = FontWeight.Bold)
    val small = ui.copy(fontSize = 11.sp)
    val title = TextStyle(fontFamily = AimFonts.Sans, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun AimTheme(theme: ThemeId, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWin provides Palettes.of(theme), content = content)
}
