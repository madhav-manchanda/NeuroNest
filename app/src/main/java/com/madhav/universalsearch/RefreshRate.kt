package com.madhav.universalsearch

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.Display
import kotlin.math.abs
import kotlin.math.roundToInt

const val REFRESH_MODE_AUTO = "auto"
const val BATTERY_SAVER_FPS = 30f

data class RefreshOption(
    val id: String,
    val label: String,
    val hz: Float
)

data class DisplayModeSpec(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float
)

internal fun buildRefreshOptions(supportedHz: List<Float>): List<RefreshOption> {
    val clean = supportedHz.filter { it >= 24f && it <= 240f }.distinctBy { it.roundToInt() }.sortedDescending()
    val maxHz = clean.firstOrNull() ?: 60f
    val maxRound = maxHz.roundToInt()
    val options = mutableListOf(RefreshOption(REFRESH_MODE_AUTO, "Native ($maxRound Hz)", maxHz))
    val candidates = linkedSetOf<Int>()
    clean.forEach { hz ->
        val r = hz.roundToInt()
        if (r < maxRound - 2 && r >= 30) candidates.add(r)
    }
    if (maxRound > 62) candidates.add(60)
    if (maxRound > 32) candidates.add(30)
    candidates.sortedDescending().forEach { r ->
        options.add(RefreshOption(r.toString(), "$r Hz", r.toFloat()))
    }
    return options
}

internal fun resolveTargetRefreshHz(
    modeId: String,
    maxNativeHz: Float,
    batterySaver: Boolean,
    autoDropInBatterySaver: Boolean = true
): Float {
    val safeMax = maxNativeHz.coerceIn(30f, 240f)
    if (batterySaver && autoDropInBatterySaver) return minOf(BATTERY_SAVER_FPS, safeMax)
    if (modeId == REFRESH_MODE_AUTO || modeId.isBlank()) return safeMax
    val requested = modeId.toFloatOrNull() ?: return safeMax
    return requested.coerceIn(BATTERY_SAVER_FPS, safeMax)
}

internal fun pickDisplayModeId(
    modes: List<DisplayModeSpec>,
    currentWidth: Int,
    currentHeight: Int,
    targetHz: Float
): Int? {
    val sameRes = modes.filter { it.width == currentWidth && it.height == currentHeight }
    val pool = sameRes.ifEmpty { modes }
    if (pool.isEmpty()) return null
    val exactOrHigher = pool.filter { it.refreshRate >= targetHz - 1f }
    return (if (exactOrHigher.isNotEmpty()) {
        exactOrHigher.minByOrNull { abs(it.refreshRate - targetHz) }
    } else {
        pool.minByOrNull { abs(it.refreshRate - targetHz) }
    })?.modeId
}

fun Context.isBatterySaverActive(): Boolean =
    runCatching { getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false)

private fun Activity.activeDisplay(): Display? =
    if (Build.VERSION.SDK_INT >= 30) {
        runCatching { display }.getOrNull()
    } else {
        @Suppress("DEPRECATION")
        runCatching { windowManager.defaultDisplay }.getOrNull()
    }

fun Activity.supportedRefreshRatesHz(): List<Float> {
    val d = activeDisplay() ?: return listOf(60f)
    val current = d.mode
    val sameRes = d.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .map { it.refreshRate }
    val list = sameRes.ifEmpty { d.supportedModes.map { it.refreshRate } }
    return list.ifEmpty { listOf(current.refreshRate) }
}

fun Activity.applyRefreshRate(
    modeId: String = prefs.getString("refreshMode", REFRESH_MODE_AUTO) ?: REFRESH_MODE_AUTO,
    autoDropInBatterySaver: Boolean = prefs.getBoolean("batterySaver30fps", true)
): Float {
    val d = activeDisplay() ?: return 60f
    val current = d.mode
    val modes = d.supportedModes.map {
        DisplayModeSpec(
            modeId = it.modeId,
            width = it.physicalWidth,
            height = it.physicalHeight,
            refreshRate = it.refreshRate
        )
    }
    val sameRes = modes.filter { it.width == current.physicalWidth && it.height == current.physicalHeight }
    val maxNativeHz = sameRes.ifEmpty { modes }.maxOfOrNull { it.refreshRate } ?: current.refreshRate
    val batterySaver = isBatterySaverActive()
    val targetHz = resolveTargetRefreshHz(modeId, maxNativeHz, batterySaver, autoDropInBatterySaver)
    val chosenModeId = pickDisplayModeId(modes, current.physicalWidth, current.physicalHeight, targetHz)

    val attrs = window.attributes
    val modeChanged = chosenModeId != null && attrs.preferredDisplayModeId != chosenModeId
    val hzChanged = abs(attrs.preferredRefreshRate - targetHz) > 0.5f
    if (modeChanged || hzChanged) {
        if (chosenModeId != null) attrs.preferredDisplayModeId = chosenModeId
        attrs.preferredRefreshRate = targetHz
        window.attributes = attrs
    }

    if (Build.VERSION.SDK_INT >= 35) {
        runCatching {
            val view = window.decorView
            // Explicitly hint HWUI / SurfaceFlinger on Android 15 so panels without a 30Hz hardware mode still pace cleanly.
            val method = view.javaClass.getMethod("setRequestedFrameRate", Float::class.javaPrimitiveType)
            method.invoke(view, targetHz)
        }
    }
    return targetHz
}
