package net.prototux.aare.ui.car

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.car.CarChrome
import net.prototux.aare.ui.theme.LocalCarColors

/** Semantic visual tone for the Material 3 Expressive battery pill. */
internal enum class BatteryTone {
    NORMAL,
    CHARGING,
    POWER_SAVE,
    LOW,
}

/**
 * Resolves the battery indicator's visual tone, matching Android Auto's Material 3 Expressive
 * status bar: charging takes precedence (green), then Battery Saver (amber), then low (red).
 */
internal fun batteryToneOf(percent: Int, charging: Boolean, powerSave: Boolean): BatteryTone = when {
    charging -> BatteryTone.CHARGING
    powerSave -> BatteryTone.POWER_SAVE
    percent <= 15 -> BatteryTone.LOW
    else -> BatteryTone.NORMAL
}

/** Formatted percentage label for the status bar (always shown, including while charging). */
internal fun formatBatteryPercent(percent: Int): String = "${percent.coerceIn(0, 100)}%"

/** Clamps a raw Android signal level (0..4) or returns null when no SIM / no service. */
internal fun normalizeSignalLevel(level: Int?): Int? = level?.coerceIn(0, 4)

/** The phone's network and battery, as its status bar would show them. */
data class PhoneStatusInfo(
    /** Primary mobile signal, 0 to 4 bars; null without a SIM or service. */
    val signal: Int?,
    /** Secondary mobile signal (0 to 4 bars) on dual-SIM phones; null for single-SIM or inactive slot. */
    val secondarySignal: Int? = null,
    /** True when two active SIM subscriptions are present (renders stacked dual-SIM signal bars). */
    val dualSim: Boolean = false,
    /** The phone's internet goes through Wi-Fi (not the car's own network, which has none). */
    val wifi: Boolean,
    val battery: Int,
    val charging: Boolean,
    val powerSave: Boolean = false,
) {
    companion object {
        fun read(context: Context): PhoneStatusInfo {
            val bat = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
            val plugged = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val status = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING
            val pm = context.getSystemService(PowerManager::class.java)
            val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)

            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
            val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

            val (primarySignal, secondarySignal, dualSim) = readCellularSignal(context)
            return PhoneStatusInfo(
                signal = primarySignal,
                secondarySignal = secondarySignal,
                dualSim = dualSim,
                wifi = wifi,
                battery = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else 0,
                charging = charging,
                powerSave = powerSave,
            )
        }

        @SuppressLint("MissingPermission")
        private fun readCellularSignal(context: Context): Triple<Int?, Int?, Boolean> {
            val tm = context.getSystemService(TelephonyManager::class.java)
                ?: return Triple(null, null, false)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                return Triple(null, null, false)
            }

            // Dual-SIM: Android Auto 18.3+ ("Cielo") renders stacked dual-SIM bars when two SIMs
            // are active. SubscriptionManager.activeSubscriptionInfoList requires READ_PHONE_STATE
            // (declared in the manifest); if not granted, we fall back to the default TelephonyManager.
            val subs = runCatching {
                context.getSystemService(SubscriptionManager::class.java)
                    ?.activeSubscriptionInfoList
                    ?.sortedBy { it.simSlotIndex }
            }.getOrNull()

            if (subs != null && subs.size >= 2) {
                val levels = subs.take(2).map { sub ->
                    runCatching {
                        val subTm = tm.createForSubscriptionId(sub.subscriptionId)
                        normalizeSignalLevel(subTm.signalStrength?.level)
                    }.getOrNull()
                }
                return Triple(levels[0], levels[1], true)
            }

            val simReady = hasReadySim(tm)
            val level = if (simReady) {
                runCatching { normalizeSignalLevel(tm.signalStrength?.level) }.getOrNull()
            } else {
                null
            }
            return Triple(level, null, false)
        }

        /**
         * Checks all SIM slots rather than only the deprecated default slot 0, so eSIM-only phones
         * with an empty physical tray still report signal bars.
         */
        private fun hasReadySim(tm: TelephonyManager): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val slots = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { tm.activeModemCount }.getOrDefault(1)
                } else {
                    @Suppress("DEPRECATION")
                    runCatching { tm.phoneCount }.getOrDefault(1)
                }.coerceAtLeast(1)
                for (slot in 0 until slots) {
                    if (runCatching { tm.getSimState(slot) }.getOrNull() == TelephonyManager.SIM_STATE_READY) {
                        return true
                    }
                }
            }
            return runCatching { tm.simState }.getOrNull() == TelephonyManager.SIM_STATE_READY
        }
    }
}

/**
 * Observes the phone's battery, Battery Saver, Wi-Fi and cellular signal status reactively
 * (broadcasts for battery/power-save, TelephonyCallback on Android 12+ for signal, plus a 15 s
 * refresh for dual-SIM and Wi-Fi transitions). The rail calls it once and hands the result to both
 * its battery widget and [NetworkStatusIcons].
 */
@Composable
internal fun rememberPhoneStatus(): PhoneStatusInfo? {
    val context = LocalContext.current
    var status by remember { mutableStateOf<PhoneStatusInfo?>(null) }

    // Immediate updates for battery level, charging plug/unplug, Battery Saver, and signal changes.
    DisposableEffect(context) {
        val refresh = {
            runCatching { PhoneStatusInfo.read(context) }.getOrNull()?.let { status = it }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refresh()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        val unregisterSignal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerSignalCallback(context) { refresh() }
        } else {
            null
        }

        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            unregisterSignal?.invoke()
        }
    }

    LaunchedEffect(context) {
        while (true) {
            status = withContext(Dispatchers.Default) { runCatching { PhoneStatusInfo.read(context) }.getOrNull() }
            delay(15_000)
        }
    }
    return status
}

@RequiresApi(Build.VERSION_CODES.S)
private fun registerSignalCallback(context: Context, onChanged: () -> Unit): (() -> Unit)? {
    val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
    val callback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            onChanged()
        }
    }
    val registered = runCatching {
        tm.registerTelephonyCallback(context.mainExecutor, callback)
        true
    }.getOrDefault(false)
    if (!registered) return null
    return { runCatching { tm.unregisterTelephonyCallback(callback) } }
}

/** Signal bars, Wi-Fi and battery percentage, for the rail/dock/top bar: those [shown] asks for. */
@Composable
fun PhoneStatusIcons(shown: CarChrome = CarChrome.ALL) {
    if (!shown.phoneSignal && !shown.battery) return
    val s = rememberPhoneStatus() ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown.phoneSignal) {
            NetworkStatusIcons(s)
        }
        if (shown.battery) {
            BatteryStatusIndicator(s)
        }
    }
}

/** Signal bars (single or stacked dual-SIM) and Wi-Fi only: the rail's network status. */
@Composable
internal fun NetworkStatusIcons(status: PhoneStatusInfo?) {
    val s = status ?: return
    val fg = MaterialTheme.colorScheme.onSurface
    val dim = fg.copy(alpha = 0.25f)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.wifi) {
            Icon(
                Icons.Rounded.Wifi,
                stringResource(R.string.phone_status_wifi),
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
        }
        if (s.dualSim) {
            StackedDualSimSignalBars(s.signal, s.secondarySignal, fg, dim)
        } else {
            SignalBars(s.signal, fg, dim)
        }
    }
}

/**
 * Material 3 Expressive battery indicator: horizontal rounded battery pill (with an inline
 * charging bolt when plugged in) paired with the exact battery percentage, always visible even
 * while charging.
 */
@Composable
internal fun BatteryStatusIndicator(status: PhoneStatusInfo?) {
    val s = status ?: return
    val fg = MaterialTheme.colorScheme.onSurface
    val dim = fg.copy(alpha = 0.28f)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        BatteryGauge(s.battery, s.charging, fg, dim, powerSave = s.powerSave)
        Text(
            text = formatBatteryPercent(s.battery),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = fg,
            maxLines = 1,
        )
    }
}

/** Single-SIM 4-bar rounded cellular signal indicator, with a diagonal slash when there is no service. */
@Composable
internal fun SignalBars(level: Int?, fg: Color, dim: Color) {
    Canvas(Modifier.size(16.dp)) {
        val bar = size.width / 5.5f
        for (i in 0 until 4) {
            val h = size.height * (i + 1) / 4f
            drawRoundRect(
                color = if (level != null && i < level) fg else dim,
                topLeft = Offset(i * bar * 1.45f, size.height - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2.2f),
            )
        }
        if (level == null) {
            val stroke = 1.6.dp.toPx()
            drawLine(
                color = fg.copy(alpha = 0.7f),
                start = Offset(size.width * 0.1f, size.height * 0.15f),
                end = Offset(size.width * 0.9f, size.height * 0.9f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Stacked dual-SIM signal bars, matching Android Auto 18.3+ ("Cielo"): top row for SIM 1 and
 * bottom row for SIM 2 inside the same compact 16×16 dp footprint.
 */
@Composable
internal fun StackedDualSimSignalBars(primary: Int?, secondary: Int?, fg: Color, dim: Color) {
    Canvas(Modifier.size(16.dp)) {
        val gap = 2.dp.toPx()
        val rowHeight = (size.height - gap) / 2f
        val barWidth = size.width / 5.5f

        fun drawRow(level: Int?, top: Float) {
            for (i in 0 until 4) {
                val frac = 0.45f + 0.55f * (i / 3f)
                val h = rowHeight * frac
                drawRoundRect(
                    color = if (level != null && i < level) fg else dim,
                    topLeft = Offset(i * barWidth * 1.45f, top + (rowHeight - h)),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2.5f),
                )
            }
        }

        drawRow(primary, 0f)
        drawRow(secondary, rowHeight + gap)
    }
}

/**
 * Material 3 Expressive horizontal rounded battery pill with a right-side terminal nub, semantic
 * fill color (green when charging, amber in Battery Saver, red when low), and an inline charging
 * bolt so the battery percentage can always remain visible beside it.
 */
@Composable
internal fun BatteryGauge(
    percent: Int,
    charging: Boolean,
    fg: Color,
    dim: Color,
    powerSave: Boolean = false,
) {
    val carColors = LocalCarColors.current
    val surface = MaterialTheme.colorScheme.surfaceContainerLowest
    val tone = batteryToneOf(percent, charging, powerSave)
    val fill = when (tone) {
        BatteryTone.CHARGING -> carColors.green
        BatteryTone.POWER_SAVE -> carColors.yellow
        BatteryTone.LOW -> MaterialTheme.colorScheme.error
        BatteryTone.NORMAL -> fg
    }
    val outline = when (tone) {
        BatteryTone.LOW -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
        else -> dim
    }
    Canvas(Modifier.size(width = 24.dp, height = 13.dp)) {
        val tipGap = 1.dp.toPx()
        val tipWidth = 2.dp.toPx()
        val bodyWidth = size.width - tipWidth - tipGap
        val body = Size(bodyWidth, size.height)
        val stroke = 1.5.dp.toPx()
        val radius = 3.5.dp.toPx()

        drawRoundRect(
            color = outline,
            size = body,
            cornerRadius = CornerRadius(radius),
            style = Stroke(stroke),
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(bodyWidth + tipGap, size.height * 0.28f),
            size = Size(tipWidth, size.height * 0.44f),
            cornerRadius = CornerRadius(tipWidth / 2f),
        )

        val inset = stroke * 1.35f
        val innerWidth = (bodyWidth - 2 * inset).coerceAtLeast(0f)
        val innerHeight = (body.height - 2 * inset).coerceAtLeast(0f)
        val fillWidth = innerWidth * percent.coerceIn(0, 100) / 100f
        if (fillWidth > 0f) {
            drawRoundRect(
                color = fill,
                topLeft = Offset(inset, inset),
                size = Size(fillWidth, innerHeight),
                cornerRadius = CornerRadius(1.8.dp.toPx()),
            )
        }

        if (charging) {
            // Crisp charging bolt centered inside the pill so percentage text never has to hide.
            val cx = bodyWidth * 0.5f
            val cy = size.height * 0.5f
            val bw = bodyWidth * 0.22f
            val bh = size.height * 0.36f
            val bolt = Path().apply {
                moveTo(cx + bw * 0.25f, cy - bh)
                lineTo(cx - bw, cy + bh * 0.1f)
                lineTo(cx - bw * 0.05f, cy + bh * 0.1f)
                lineTo(cx - bw * 0.25f, cy + bh)
                lineTo(cx + bw, cy - bh * 0.1f)
                lineTo(cx + bw * 0.05f, cy - bh * 0.1f)
                close()
            }
            drawPath(bolt, color = surface)
        }
    }
}
