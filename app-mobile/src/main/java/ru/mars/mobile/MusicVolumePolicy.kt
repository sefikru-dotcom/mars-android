package ru.mars.mobile

/**
 * Чистая политика слайдера громкости экрана «Музыка» (wave31, JVM-тестируемая).
 *
 * Одно правило на оба плеера (мини-полоса и раскрытый): локально — крутим свой
 * плеер, при чужой remote-сессии — шлём `CONTROL_CMD setVolume` на активное
 * устройство. Решение «локально или пультом» и значение 0..100 для слайдера считает
 * эта политика, UI только применяет результат через [MusicSession.setVolume].
 */
object MusicVolumePolicy {

    /**
     * Значение слайдера 0..100 для текущего состояния: при чужой сессии — громкость
     * активного устройства из [RemoteSessionView.volume], иначе локальная
     * [MusicSession.localVolume].
     */
    fun sliderValue(view: RemoteSessionView, localVolume: Float): Int {
        val raw = if (view.isOwnDeviceActive || !view.hasRemotePlayback) localVolume else view.volume.toFloat()
        return (raw.coerceIn(0f, 1f) * 100).toInt()
    }

    /** Локально ли сейчас применяется громкость (своё устройство активно или remote нет). */
    fun isLocalTarget(view: RemoteSessionView): Boolean =
        view.isOwnDeviceActive || !view.hasRemotePlayback

    /** Конвертирует позицию слайдера 0..100 в долю 0..1 для [MusicSession.setVolume]. */
    fun toFraction(slider: Int): Float = (slider.coerceIn(0, 100)) / 100f
}
