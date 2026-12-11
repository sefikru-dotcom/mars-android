package ru.mars.mobile

import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem

/**
 * Отпечаток входных данных главной: решает, нужно ли ПЕРЕСОБИРАТЬ блоки хаба.
 *
 * Зачем это про «подтормаживание при переходах». Хаб перерисовывал свои блоки на
 * КАЖДЫЙ `onResume` и на каждый колбэк музыки: `renderBlocks()` снимает
 * `blocksBox.removeAllViews()` и заново строит четыре карточки (чат, проекты,
 * музыка, хост) — это десятки View, обход политик и замеров текста в главном
 * потоке. Пока человек ходит по разделам и возвращается, данные почти всегда те
 * же, а пересборка всё равно идёт — и попадает ровно в тот кадр, где должна
 * появиться анимация перехода. Внешне это и есть «переход подтормаживает».
 *
 * Контракт: в подпись входит ВСЁ, что видно на блоках. Если поле влияет на
 * картинку, но не попало в отпечаток, экран застынет на старом снимке — поэтому
 * подпись собирается из тех же значений, что принимает рендер, и любое новое
 * поле обязано попасть сюда (это проверяет [HomeBlocksFingerprintTest]).
 */
object HomeBlocksFingerprint {

    /**
     * Подпись состояния блоков главной.
     *
     * Порядок входа — ровно тот, что у [HomeActivity.renderBlocks]: диалоги →
     * проекты → музыка → хост. Пустые списки дают разные подписи для «нет данных»
     * и «данные пришли», поэтому первая успешная загрузка всегда перерисовывает
     * экран, а повторный `onResume` без изменений — нет.
     */
    fun of(
        sessions: List<SessionItem>,
        projects: List<DashboardProject>,
        vitals: HomeBlocksPolicy.HostVitals?,
        track: MusicTrack?,
        isPlaying: Boolean,
        remote: RemoteSessionView,
    ): String = buildString {
        append("s").append(sessions.size)
        // Список диалогов виден строками: id/заголовок/живой ход/время. Хеши не берём —
        // строки короткие, а сравнение должно быть точным, без коллизий.
        for (s in sessions) {
            append('\u001f').append(s.id)
            append('\u001e').append(s.title.orEmpty())
            append('\u001e').append(s.preview.orEmpty())
            append('\u001e').append(s.updatedAt.orEmpty())
            append('\u001e').append(if (LiveSessionPick.isLive(s)) "1" else "0")
            append('\u001e').append(if (s.isSubagent) "1" else "0")
            append('\u001e').append(s.parentSessionId.orEmpty())
        }
        append("|p").append(projects.size)
        for (p in projects) {
            append('\u001f').append(p.key)
            append('\u001e').append(p.title)
            append('\u001e').append(p.state)
            append('\u001e').append(if (p.healthy) "1" else "0")
        }
        append("|v")
        if (vitals == null) {
            append('-')
        } else {
            append(vitals.memPct).append(',').append(vitals.diskPct).append(',')
            append(vitals.memText).append(',').append(vitals.diskText).append(',')
            append(vitals.loadText)
        }
        append("|m")
        if (track == null) {
            append('-')
        } else {
            append(track.id).append('\u001e').append(track.title).append('\u001e')
            append(track.artist).append('\u001e').append(track.duration)
        }
        append(if (isPlaying) "+" else "-")
        append("|r").append(remote.activeDeviceId.orEmpty())
        append('\u001e').append(remote.activeDeviceName)
        append('\u001e').append(remote.track?.id.orEmpty())
        append('\u001e').append(if (remote.isPlaying) "1" else "0")
        append('\u001e').append(if (remote.hasRemotePlayback) "1" else "0")
        append('\u001e').append(if (remote.canTransferHere) "1" else "0")
        append('\u001e').append(remote.volume.toString())
    }

    /**
     * Нужна ли пересборка блоков.
     *
     * `null` — экран ещё ничего не рисовал: первая отрисовка обязательна, даже если
     * данные пустые (иначе хаб остался бы пустым навсегда).
     */
    fun shouldRebuild(previous: String?, next: String): Boolean = previous != next
}
