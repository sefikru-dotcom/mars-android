package ru.mars.mobile

/**
 * Pure policy of the player controls that depend on a loaded track (36-C, W-C+D).
 * No Android imports — JVM-testable.
 *
 * When [hasTrack] is false every track-dependent control (play/pause, prev/next,
 * seek, shuffle, repeat, volume, radio, lyrics, heart) must LOOK disabled:
 * `isEnabled = false` + [DISABLED_ALPHA] + a contentDescription marked unavailable —
 * otherwise the empty player shows 13 active-looking controls with zero function.
 */
object MusicPlayerStatePolicy {
    /** Alpha of a track-dependent control while no track is loaded. */
    const val DISABLED_ALPHA = 0.4f

    /** Alpha of an enabled control. */
    const val ENABLED_ALPHA = 1f

    /** TalkBack suffix appended to a control's description while it is unavailable. */
    const val UNAVAILABLE_MARK = " — недоступно: ничего не играет"

    /** Player controls whose function requires a current track. */
    enum class TrackControl {
        PLAY_PAUSE, PREV, NEXT, SEEK, SHUFFLE, REPEAT, VOLUME, RADIO, LYRICS, HEART
    }

    /** A track-dependent control is enabled iff a track is loaded. */
    fun isControlEnabled(control: TrackControl, hasTrack: Boolean): Boolean = hasTrack

    /** Visible alpha of a control for the given track state. */
    fun alpha(hasTrack: Boolean): Float =
        if (hasTrack) ENABLED_ALPHA else DISABLED_ALPHA

    /**
     * contentDescription of a track-dependent control: the base action label stays,
     * plus [UNAVAILABLE_MARK] while no track is loaded, so TalkBack announces the
     * control as unavailable instead of silently reading an actionable label.
     */
    fun contentDescription(base: String, hasTrack: Boolean): String =
        if (hasTrack) base else base + UNAVAILABLE_MARK
}
