package com.sudocodyk.buddylist.ui.disney

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.domain.Channel

/** Disney Edition palette and type, matched to the Sidekick 2 launcher's Disney Edition. */
object Dz {
    val Cream = Color(0xFFFAF5E6)
    val Paper = Color(0xFFFFFCF3)
    val PaperEdge = Color(0xFFE3D5B0)
    val Navy = Color(0xFF152852)
    val NavyDeep = Color(0xFF0D1B3B)
    val Gold = Color(0xFFC9A44B)
    val GoldSoft = Color(0xFFF1E4BE)
    val Burgundy = Color(0xFF8A1F2B)
    val Ink = Color(0xFF1C2233)
    val Muted = Color(0xFF6A6352)
    val Selected = Color(0xFFF3E6C2)
    val IMessageBlue = Color(0xFF1D64D0)
    val SmsGreen = Color(0xFF2B7A47)
    val Scrim = Color(0x99101A33)

    /** Fraunces (SIL OFL): Windsor-style Main Street / ride-sign lettering, as in the launcher. */
    val Sign = FontFamily(Font(R.font.fraunces_title, FontWeight.Bold))
    val SignHead = FontFamily(Font(R.font.fraunces_head, FontWeight.SemiBold))
    /** Jost (SIL OFL): the launcher's Disney Edition body face. */
    val Body = FontFamily(Font(R.font.jost_medium, FontWeight.Medium), Font(R.font.jost_semibold, FontWeight.SemiBold))

    val title = TextStyle(fontFamily = Sign, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Cream)
    val heading = TextStyle(fontFamily = SignHead, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Navy)
    val body = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Ink)
    val bodyBold = body.copy(fontWeight = FontWeight.SemiBold)
    val small = body.copy(fontSize = 12.5.sp, color = Muted)
    val tiny = body.copy(fontSize = 11.sp, color = Muted)

    fun channelColor(c: Channel) = when (c) { Channel.IMESSAGE -> IMessageBlue; Channel.SMS -> SmsGreen }
}
