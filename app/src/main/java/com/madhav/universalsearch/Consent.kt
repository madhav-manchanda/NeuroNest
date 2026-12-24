package com.madhav.universalsearch

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CONSENT_PREFS = "consent"
private const val KEY_CONSENT_ACCEPTED = "accepted"
private const val KEY_CONSENT_TIME = "acceptedAt"
private const val KEY_CONSENT_VERSION = "version"
const val CURRENT_CONSENT_VERSION = 1

data class ConsentState(
    val accepted: Boolean = false,
    val acceptedAt: Long = 0L,
    val version: Int = 0
)

fun Context.loadConsent(): ConsentState {
    val sp = getSharedPreferences(CONSENT_PREFS, Context.MODE_PRIVATE)
    val version = sp.getInt(KEY_CONSENT_VERSION, 0)
    val accepted = sp.getBoolean(KEY_CONSENT_ACCEPTED, false) && version >= CURRENT_CONSENT_VERSION
    val acceptedAt = if (accepted) sp.getLong(KEY_CONSENT_TIME, 0L) else 0L
    return ConsentState(accepted = accepted, acceptedAt = acceptedAt, version = version)
}

fun Context.saveConsentAccepted(nowMillis: Long = System.currentTimeMillis()) {
    getSharedPreferences(CONSENT_PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(KEY_CONSENT_ACCEPTED, true)
        .putLong(KEY_CONSENT_TIME, nowMillis)
        .putInt(KEY_CONSENT_VERSION, CURRENT_CONSENT_VERSION)
        .apply()
}

@Composable
private fun ConsentPointCard(
    icon: ImageVector,
    title: String,
    body: String,
    tint: Color
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(card)
            .border(1.dp, outlineVar.copy(0.24f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(tint.copy(0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(body, color = muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
fun OnboardingConsentScreen(
    readOnly: Boolean = false,
    acceptedAt: Long = 0L,
    onAccept: () -> Unit = {},
    onClose: () -> Unit = {}
) {
    val ctx = LocalContext.current
    var checked by remember(readOnly) { mutableStateOf(readOnly) }
    val bg = if (lightMode.current) Color(0xfffff8f4) else Color.Black

    Column(
        Modifier
            .fillMaxSize()
            .background(bg)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.mark),
                    contentDescription = "NeuroNest",
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "NeuroNest",
                        color = ink,
                        fontFamily = dotFont,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (readOnly) "Privacy & Terms · Agreed" else "Before you begin",
                        color = green,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (readOnly) {
                    IconButton(onClose) {
                        Icon(Icons.Outlined.Close, "Close", tint = muted)
                    }
                }
            }

            Text(
                if (readOnly) "You reviewed and agreed to the following terms for using NeuroNest on this device."
                else "Please review and accept how NeuroNest handles your data and permissions.",
                color = muted,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )

            ConsentPointCard(
                icon = Icons.Outlined.PhoneAndroid,
                title = "Stored locally on your phone",
                body = "Your search index, Mind Space items, tickets, reminders, and profile photo stay in private storage on this device. Nothing is uploaded to developer servers.",
                tint = green
            )

            ConsentPointCard(
                icon = Icons.Outlined.VerifiedUser,
                title = "Permissions are given by you",
                body = "Access to files, folders, photos, contacts, calendar, notifications, or optional auto-send accessibility is granted solely by you and can be revoked anytime in Android settings.",
                tint = Color(0xff38bdf8)
            )

            ConsentPointCard(
                icon = Icons.Outlined.Gavel,
                title = "No owner responsibility",
                body = "This app is provided as-is. Because you control all granted data and permissions (and optional web searches, link previews, or updates contact external sites directly), the app owner is not responsible for your data, third-party services, missed reminders, or any actions performed on your device.",
                tint = if (lightMode.current) Color(0xffb45309) else Color(0xfffbbf24)
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (checked) green.copy(0.11f) else tile)
                    .border(
                        1.dp,
                        if (checked) green.copy(0.55f) else outlineVar.copy(0.32f),
                        RoundedCornerShape(18.dp)
                    )
                    .clickable(enabled = !readOnly) { checked = !checked }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = if (readOnly) null else { value -> checked = value },
                    colors = CheckboxDefaults.colors(
                        checkedColor = green,
                        checkmarkColor = Color.Black,
                        uncheckedColor = muted
                    )
                )
                Text(
                    text = "I confirm that all data is stored locally on my phone, any permissions this app has are given by me, and the owner is not responsible for anything.",
                    color = ink,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
            }

            if (readOnly && acceptedAt > 0L) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.CheckCircle, null, tint = green, modifier = Modifier.size(16.dp))
                    Text(
                        "Agreed on ${ctx.displayTime(acceptedAt)}",
                        color = green,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (readOnly) {
            Button(
                onClick = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = tileHigh, contentColor = ink)
            ) {
                Text("Close", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        } else {
            Button(
                onClick = onAccept,
                enabled = checked,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = green,
                    contentColor = Color.Black
                )
            ) {
                Icon(Icons.Outlined.Check, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Agree & Continue", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}
