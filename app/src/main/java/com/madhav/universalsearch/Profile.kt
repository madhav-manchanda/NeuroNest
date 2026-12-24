package com.madhav.universalsearch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private const val PROFILE_PREFS = "profile"
private const val KEY_PROFILE_NAME = "name"
private const val KEY_AVATAR_STAMP = "avatarStamp"
private const val MAX_PROFILE_NAME_LEN = 50
private const val AVATAR_MAX_PX = 512

data class UserProfile(
    val name: String = "",
    val avatarStamp: Long = 0L
)

internal fun profileInitials(name: String): String {
    val words = name.trim().split(Regex("""\s+""")).filter { w -> w.any { it.isLetterOrDigit() } }
    if (words.isEmpty()) return "NN"
    return if (words.size == 1) {
        val clean = words[0].filter { it.isLetterOrDigit() }
        clean.take(2).uppercase().ifBlank { "NN" }
    } else {
        val first = words.first().firstOrNull { it.isLetterOrDigit() }
        val last = words.last().firstOrNull { it.isLetterOrDigit() }
        listOfNotNull(first, last).joinToString("").uppercase().ifBlank { "NN" }
    }
}

private fun Context.profilePrefs() = getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)

private fun Context.profileAvatarFile(): File =
    File(File(filesDir, "profile").apply { mkdirs() }, "avatar.jpg")

fun Context.loadProfile(): UserProfile {
    val sp = profilePrefs()
    val name = sp.getString(KEY_PROFILE_NAME, "").orEmpty().trim().take(MAX_PROFILE_NAME_LEN)
    val stamp = sp.getLong(KEY_AVATAR_STAMP, 0L)
    val hasFile = profileAvatarFile().let { it.exists() && it.length() > 0L }
    return UserProfile(name = name, avatarStamp = if (hasFile) stamp.coerceAtLeast(1L) else 0L)
}

fun Context.saveProfileName(rawName: String): String {
    val clean = rawName.replace(Regex("""\s+"""), " ").trim().take(MAX_PROFILE_NAME_LEN)
    profilePrefs().edit().putString(KEY_PROFILE_NAME, clean).apply()
    return clean
}

fun Context.saveProfileAvatar(uri: Uri): Boolean = runCatching {
    val mime = contentResolver.getType(uri).orEmpty()
    require(mime.isBlank() || mime.startsWith("image/")) { "Not an image" }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    checkNotNull(contentResolver.openInputStream(uri)).use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image" }

    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > AVATAR_MAX_PX * 2) sample *= 2

    val decoded = checkNotNull(
        checkNotNull(contentResolver.openInputStream(uri)).use { stream ->
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    )

    val orientation = runCatching {
        checkNotNull(contentResolver.openInputStream(uri)).use { stream ->
            ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
    }
    val oriented = if (!matrix.isIdentity) {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else decoded

    // Center-crop to a clean square and cap resolution at AVATAR_MAX_PX.
    val side = minOf(oriented.width, oriented.height)
    val left = (oriented.width - side) / 2
    val top = (oriented.height - side) / 2
    val square = if (oriented.width != oriented.height) {
        Bitmap.createBitmap(oriented, left, top, side, side).also {
            if (it !== oriented) oriented.recycle()
        }
    } else oriented
    val finalBmp = if (square.width > AVATAR_MAX_PX) {
        Bitmap.createScaledBitmap(square, AVATAR_MAX_PX, AVATAR_MAX_PX, true).also {
            if (it !== square) square.recycle()
        }
    } else square

    val target = profileAvatarFile()
    val tmp = File(target.parentFile, "avatar.tmp")
    try {
        tmp.outputStream().use { fos ->
            check(finalBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos))
        }
        if (target.exists()) target.delete()
        check(tmp.renameTo(target))
    } finally {
        finalBmp.recycle()
        if (tmp.exists()) tmp.delete()
    }
    profilePrefs().edit().putLong(KEY_AVATAR_STAMP, System.currentTimeMillis()).apply()
    true
}.getOrDefault(false)

fun Context.removeProfileAvatar() {
    runCatching { profileAvatarFile().delete() }
    profilePrefs().edit().remove(KEY_AVATAR_STAMP).apply()
}

fun Context.decodeProfileAvatar(): ImageBitmap? {
    val f = profileAvatarFile()
    if (!f.exists() || f.length() <= 0L) return null
    return runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
}

@Composable
fun ProfileAvatar(
    name: String,
    avatar: ImageBitmap?,
    size: Dp,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val clickMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Box(
        clickMod
            .size(size)
            .clip(CircleShape)
            .background(if (avatar != null) tileHigh else crimson),
        contentAlignment = Alignment.Center
    ) {
        if (avatar != null) {
            Image(
                bitmap = avatar,
                contentDescription = if (name.isNotBlank()) name else "Profile photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = profileInitials(name),
                fontFamily = bodyFont,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = fontSize
            )
        }
    }
}

@Composable
fun ProfilePage(
    profile: UserProfile,
    avatar: ImageBitmap?,
    onSaveName: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit
) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var nameInput by remember(profile.name) { mutableStateOf(profile.name) }
    val normalizedInput = nameInput.replace(Regex("""\s+"""), " ").trim().take(MAX_PROFILE_NAME_LEN)
    val dirty = normalizedInput != profile.name

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(card)
                .border(1.dp, outlineVar.copy(0.28f), RoundedCornerShape(26.dp))
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                ProfileAvatar(
                    name = nameInput.ifBlank { profile.name },
                    avatar = avatar,
                    size = 104.dp,
                    fontSize = 34.sp,
                    modifier = Modifier.border(2.dp, green.copy(0.45f), CircleShape),
                    onClick = onPickPhoto
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(green)
                        .border(2.dp, card, CircleShape)
                        .clickable(onClick = onPickPhoto),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = "Change profile photo",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = profile.name.ifBlank { "Your profile" },
                    color = ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Local profile · stays on this device",
                    color = muted,
                    fontSize = 13.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = onPickPhoto,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = tileHigh, contentColor = ink)
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (avatar != null) "Change photo" else "Add photo", fontSize = 13.sp)
                }
                if (avatar != null) {
                    OutlinedButton(
                        onClick = onRemovePhoto,
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(16.dp), tint = crimson)
                        Spacer(Modifier.width(6.dp))
                        Text("Remove", color = crimson, fontSize = 13.sp)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(1.dp, outlineVar.copy(0.24f), RoundedCornerShape(22.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Badge, null, tint = green, modifier = Modifier.size(19.dp))
                Text("Display name", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it.take(MAX_PROFILE_NAME_LEN) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Enter your name") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    onSaveName(normalizedInput)
                    focus.clearFocus()
                    Toast.makeText(ctx, if (normalizedInput.isNotBlank()) "Name saved" else "Name cleared", Toast.LENGTH_SHORT).show()
                }),
                supportingText = {
                    Text(
                        if (avatar == null) "Avatar badge shows ${profileInitials(nameInput)}"
                        else "${nameInput.length}/$MAX_PROFILE_NAME_LEN",
                        color = muted,
                        fontSize = 12.sp
                    )
                },
                trailingIcon = {
                    if (nameInput.isNotEmpty()) {
                        IconButton({ nameInput = "" }) {
                            Icon(Icons.Outlined.Close, "Clear name", tint = muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        onSaveName(normalizedInput)
                        focus.clearFocus()
                        Toast.makeText(ctx, if (normalizedInput.isNotBlank()) "Profile saved" else "Name cleared", Toast.LENGTH_SHORT).show()
                    },
                    enabled = dirty,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = green,
                        contentColor = Color.Black
                    )
                ) {
                    Icon(Icons.Outlined.Check, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save name", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
