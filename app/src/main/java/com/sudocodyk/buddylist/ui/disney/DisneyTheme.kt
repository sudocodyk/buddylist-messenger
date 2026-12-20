package com.sudocodyk.buddylist.ui.disney

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.domain.Channel

/**
 * Buddy List v2 palette & typography:
 * - iMessage does the talking: crisp white surfaces, blue/gray bubbles, green online dots.
 * - AIM is the quiet accent: classic blue My AIM / People / Help bar, collapsible groups.
 * - Disney signs the banner only: midnight navy + gold for the Sorcerer Mickey banner.
 */
object Dz {
    // Clean v2 iMessage surfaces (no beige window chrome)
    val Cream = Color(0xFFFFFFFF)
    val Paper = Color(0xFFF7F8FA)
    val PaperEdge = Color(0xFFE2E6ED)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceAlt = Color(0xFFF4F6F9)
    val Hairline = Color(0xFFE5E8EE)

    // Classic AIM blue menu bar & accents
    val AimBlue = Color(0xFF1A58B8)
    val AimBlueDeep = Color(0xFF13428F)
    val AimBlueLight = Color(0xFFEBF2FD)

    // Disney banner accents (used on the Sorcerer Mickey banner only)
    val Navy = Color(0xFF152852)
    val NavyDeep = Color(0xFF0B1633)
    val Gold = Color(0xFFD4AF37)
    val GoldSoft = Color(0xFFF5E9C4)

    // Text & selection
    val Ink = Color(0xFF111827)
    val Muted = Color(0xFF6B7280)
    val Selected = Color(0xFFEAF2FF)
    val Burgundy = Color(0xFFC62828)
    val Scrim = Color(0x880B1633)

    // iMessage / SMS / presence colors
    val IMessageBlue = Color(0xFF007AFF)
    val SmsGreen = Color(0xFF2E9B4E)
    val IncomingBubble = Color(0xFFE9E9EB)
    val OnlineGreen = Color(0xFF34C759)
    val OfflineDot = Color(0xFF9CA3AF)

    // Off-LAN encryption warning card
    val WarningBg = Color(0xFFFFF8E1)
    val WarningBorder = Color(0xFFE5A000)
    val WarningInk = Color(0xFF6B4700)
    val SafeBg = Color(0xFFEBF9F0)
    val SafeInk = Color(0xFF1B6B38)

    /** Fraunces (SIL OFL): Main Street / Disney banner title only. */
    val Sign = FontFamily(Font(R.font.fraunces_title, FontWeight.Bold))
    val SignHead = FontFamily(Font(R.font.fraunces_head, FontWeight.SemiBold))
    /** Jost (SIL OFL): Clean modern sans for all v2 UI & message bubbles. */
    val Body = FontFamily(Font(R.font.jost_medium, FontWeight.Medium), Font(R.font.jost_semibold, FontWeight.SemiBold))

    val title = TextStyle(fontFamily = Sign, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
    val heading = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink)
    val body = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Ink)
    val bodyBold = body.copy(fontWeight = FontWeight.SemiBold)
    val small = body.copy(fontSize = 12.5.sp, color = Muted)
    val tiny = body.copy(fontSize = 11.sp, color = Muted)

    fun channelColor(c: Channel) = when (c) {
        Channel.IMESSAGE -> IMessageBlue
        Channel.SMS -> SmsGreen
    }
}
