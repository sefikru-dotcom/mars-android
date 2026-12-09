package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Remote-session chip for the mini player bar (W3): shown when the Mars Connect session
 * is owned by ANOTHER device (`activeDeviceId !=` ours and a remote track exists) while
 * we are not playing locally — «Играет на <имя устройства>» plus a «Слушать здесь»
 * button that fires REQUEST_TRANSFER (the answer arrives as RECEIVE_TRANSFER and starts
 * playback here, see MusicActivity.onReceiveTransfer).
 *
 * While the chip is visible the transport buttons (play/pause/next/prev) act as a remote
 * on the active device: they send CONTROL_CMD instead of driving local playback.
 */

/** True when a remote device owns the session and we are not the active one. */
internal fun MusicActivity.isRemoteSessionActive(): Boolean {
    val state = lastRemoteState ?: return false
    val active = state.activeDeviceId ?: return false
    return active != repository.deviceId && state.track != null && !MarsMusicPlayer.isPlaying
}

/** Display name of the remote active device (from the last DEVICES_UPDATE list). */
internal fun MusicActivity.remoteActiveDeviceName(): String {
    val active = lastRemoteState?.activeDeviceId ?: return "другом устройстве"
    return repository.remoteDevices[active] ?: active
}

/** Builds the chip view; [onListenHere] fires REQUEST_TRANSFER. */
internal fun MusicActivity.buildRemoteChip(onListenHere: () -> Unit): View {
    val chip = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = MarsTheme.card(this@buildRemoteChip, MarsTheme.ACCENT_BG, radiusDp = 10, strokeColor = MarsTheme.ACCENT)
    }
    chip.addView(TextView(this).apply {
        text = "Играет на ${remoteActiveDeviceName()}"
        textSize = 12f
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, -2, 1f))
    chip.addView(TextView(this).apply {
        text = "Слушать здесь"
        textSize = 12f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = MarsTheme.button(this@buildRemoteChip, MarsTheme.ACCENT, 8, MarsTheme.ACCENT)
        isClickable = true
        isFocusable = true
        contentDescription = "Слушать здесь: перенести воспроизведение с ${remoteActiveDeviceName()} на это устройство"
        setOnClickListener { onListenHere() }
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    return chip
}

/**
 * Shows/hides the remote chip inside the player bar. Called on every remote frame and
 * every local state change; the chip lives as the first child of the bar's content.
 */
internal fun MusicActivity.updateRemoteChip() {
    val host = remoteChipHost ?: return
    val show = isRemoteSessionActive()
    if (show && remoteChip == null) {
        remoteChip = buildRemoteChip { requestTransferHere() }
        host.addView(remoteChip, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    } else if (!show && remoteChip != null) {
        host.removeView(remoteChip)
        remoteChip = null
    }
}

/** «Слушать здесь»: asks the active device to hand playback over (REQUEST_TRANSFER). */
internal fun MusicActivity.requestTransferHere() {
    lifecycleScope.launch {
        runCatching { repository.requestTransfer() }
            .onFailure { showStatus("Не удалось попросить перенос — устройство офлайн?") }
    }
}

/**
 * Sends a CONTROL_CMD to the remote active device (mini player buttons while a remote
 * session is showing). Uses the one-shot socket helper; failures are silent by design —
 * the remote may be gone, the chip disappears on the next DEVICES_UPDATE anyway.
 */
internal fun MusicActivity.sendRemoteControl(action: String, payload: String = "{}") {
    val target = lastRemoteState?.activeDeviceId ?: return
    if (target == repository.deviceId) return
    lifecycleScope.launch {
        runCatching { repository.sendRemoteCommand(target, action, payload) }
    }
}
