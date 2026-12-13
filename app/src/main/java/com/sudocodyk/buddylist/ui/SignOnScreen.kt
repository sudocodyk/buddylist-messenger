package com.sudocodyk.buddylist.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.app.SignOnStage
import com.sudocodyk.buddylist.data.Credentials
import com.sudocodyk.buddylist.ui.art.AppMark
import com.sudocodyk.buddylist.ui.art.DoorIcon
import com.sudocodyk.buddylist.ui.art.SignOnArt
import com.sudocodyk.buddylist.ui.chrome.BevelKind
import com.sudocodyk.buddylist.ui.chrome.WinButton
import com.sudocodyk.buddylist.ui.chrome.WinCheckbox
import com.sudocodyk.buddylist.ui.chrome.WinLabel
import com.sudocodyk.buddylist.ui.chrome.WinTextField
import com.sudocodyk.buddylist.ui.chrome.WinWindow
import com.sudocodyk.buddylist.ui.chrome.bevel
import com.sudocodyk.buddylist.ui.theme.AimFonts
import com.sudocodyk.buddylist.ui.theme.LocalWin
import com.sudocodyk.buddylist.ui.theme.WinText

@Composable
fun SignOnScreen(
    creds: Credentials,
    onCreds: ((Credentials) -> Credentials) -> Unit,
    stage: SignOnStage?,
    canSavePassword: Boolean,
    onSignOn: () -> Unit,
    onCancel: () -> Unit,
    onHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalWin.current
    BoxWithConstraints(modifier.fillMaxSize().background(p.desktop).padding(6.dp), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 560.dp
        val bannerH = if (compact) 92.dp else (maxHeight * 0.26f).coerceIn(130.dp, 200.dp)
        WinWindow(
            title = "Sign On",
            icon = { AppMark() },
            fitContent = !compact,
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().then(if (compact) Modifier.fillMaxSize() else Modifier),
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Banner(height = bannerH, compact = compact)
                if (stage == null) {
                    SignOnForm(creds, onCreds, canSavePassword, onSignOn, onHelp, compact)
                } else {
                    SignOnProgress(stage, onCancel, compact)
                }
            }
        }
    }
}

@Composable
private fun Banner(height: androidx.compose.ui.unit.Dp, compact: Boolean) {
    val p = LocalWin.current
    Box(Modifier.fillMaxWidth().padding(4.dp).bevel(BevelKind.THIN_SUNKEN, p).padding(1.dp).height(height)) {
        SignOnArt(Modifier.fillMaxSize(), p.bannerTop, p.bannerBottom)
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 14.dp), horizontalAlignment = Alignment.End) {
            val outline = Shadow(Color(0xFF0B2A66), Offset(3f, 3f), 2f)
            BasicText(
                "Buddy List",
                style = WinText.title.copy(fontFamily = AimFonts.Sans, fontSize = if (compact) 28.sp else 36.sp, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, color = Color.White, shadow = outline),
            )
            BasicText(
                "M E S S E N G E R",
                style = WinText.uiBold.copy(fontSize = if (compact) 10.sp else 12.sp, color = Color(0xFFFFE45C), shadow = Shadow(Color(0xFF0B2A66), Offset(1.5f, 1.5f), 1f)),
            )
        }
    }
}

@Composable
private fun SignOnForm(
    creds: Credentials,
    onCreds: ((Credentials) -> Credentials) -> Unit,
    canSavePassword: Boolean,
    onSignOn: () -> Unit,
    onHelp: () -> Unit,
    compact: Boolean,
) {
    val p = LocalWin.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WinLabel("Server URL", Modifier.weight(1f), style = WinText.uiBold)
            BasicText(
                "Get a server",
                Modifier.clickable(onClick = onHelp).padding(4.dp),
                style = WinText.ui.copy(color = p.link, textDecoration = TextDecoration.Underline),
            )
        }
        WinTextField(
            value = creds.serverUrl,
            onValueChange = { v -> onCreds { it.copy(serverUrl = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "https://your-server.ngrok.app",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        WinLabel("Password", style = WinText.uiBold)
        WinTextField(
            value = creds.password,
            onValueChange = { v -> onCreds { it.copy(password = v) } },
            modifier = Modifier.fillMaxWidth(),
            password = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { onSignOn() }),
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            WinCheckbox(creds.savePassword && canSavePassword, { v -> onCreds { it.copy(savePassword = v, autoLogin = it.autoLogin && v) } }, "Save password", Modifier.weight(1f), enabled = canSavePassword)
            WinCheckbox(creds.autoLogin && creds.savePassword, { v -> onCreds { it.copy(autoLogin = v, savePassword = it.savePassword || v) } }, "Auto-login", Modifier.weight(1f), enabled = canSavePassword)
        }
        WinCheckbox(creds.trustSelfSigned, { v -> onCreds { it.copy(trustSelfSigned = v) } }, "Trust self-signed certificate")
        Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WinButton("Help", onHelp, minWidth = 70.dp)
            Spacer(Modifier.weight(1f))
            WinButton("Sign On", onSignOn, isDefault = true, minWidth = 120.dp, leading = { DoorIcon(open = true, size = 20.dp) })
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            "Version 1.0 · Unofficial fan-made messenger for BlueBubbles",
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            style = WinText.small.copy(color = p.disabledText, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        )
    }
}

@Composable
private fun SignOnProgress(stage: SignOnStage, onCancel: () -> Unit, compact: Boolean) {
    val anim = rememberInfiniteTransition(label = "door")
    val t by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "door")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DoorIcon(open = t > 0.5f, size = if (compact) 44.dp else 64.dp)
        Spacer(Modifier.height(10.dp))
        val order = SignOnStage.entries
        order.forEachIndexed { i, s ->
            val done = s.ordinal < stage.ordinal
            val current = s == stage
            Row(Modifier.widthIn(min = 230.dp).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    when { done -> "✓"; current -> "►"; else -> " " },
                    Modifier.width(20.dp),
                    style = WinText.uiBold.copy(color = if (done) Color(0xFF128A12) else Color.Black),
                )
                BasicText(
                    "${i + 1}. ${s.label}",
                    style = WinText.ui.copy(
                        fontSize = 15.sp,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        color = if (done || current) Color.Black else Color(0xFF808080),
                    ),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.Center) { WinButton("Cancel", onCancel) }
    }
}
