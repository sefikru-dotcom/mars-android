package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Remote-session chip for the mini player bar (wave31): показан, когда процессная
 * [MusicSession] видит чужую активную сессию — подпись «Играет на <устройство>» /
 * «Пауза на <устройство>» из [RemoteSessionPolicy.remoteChipLabel] плюс кнопка
 * «Слушать здесь», которая зовёт [MusicSession.requestTransferHere] (ответ приходит
 * как RECEIVE_TRANSFER уже внутри сессии и запускает воспроизведение здесь).
 *
 * Пока чип виден, транспортные кнопки полосы действуют пультом на активное
 * устройство через [MusicSession.sendRemoteCommand] (см. MusicPlayerBarSection).
 */

/** True when a remote device owns the session and we are not the active one. */
internal fun MusicActivity.isRemoteSessionActive(): Boolean = MusicSession.currentView().canTransferHere

/** Display name of the remote active device (from the session's DEVICES_UPDATE map). */
internal fun MusicActivity.remoteActiveDeviceName(): String {
    val name = MusicSession.currentView().activeDeviceName
    return name.ifBlank { "другом устройстве" }
}

/** Builds the chip view; [onListenHere] fires REQUEST_TRANSFER via [MusicSession]. */
internal fun MusicActivity.buildRemoteChip(onListenHere: () -> Unit): View {
    val view = MusicSession.currentView()
    val label = RemoteSessionPolicy.remoteChipLabel(view)
    val deviceName = view.activeDeviceName.ifBlank { "другом устройстве" }
    val chip = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = MarsTheme.card(this@buildRemoteChip, MarsTheme.ACCENT_BG, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.ACCENT)
    }
    chip.addView(TextView(this).apply {
        text = label
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, -2, 1f))
    chip.addView(TextView(this).apply {
        text = "Слушать здесь"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = MarsTheme.button(this@buildRemoteChip, MarsTheme.ACCENT, 8, MarsTheme.ACCENT)
        isClickable = true
        isFocusable = true
        contentDescription = "Слушать здесь: перенести воспроизведение с $deviceName на это устройство"
        setOnClickListener { onListenHere() }
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    return chip
}

/**
 * Shows/hides the remote chip inside the player bar. Called on every session snapshot
 * and every local state change; the chip lives as the first child of the bar's content.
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

/** «Слушать здесь»: просит активное устройство отдать воспроизведение (процессная сессия). */
internal fun MusicActivity.requestTransferHere() {
    MusicSession.requestTransferHere { error -> showStatus(error) }
}
