package ru.mars.mobile

import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Отпечаток блоков главной: пересобирать дерево View только когда на экране реально что-то
 * изменилось.
 *
 * Дефект, который ловит тест: `renderBlocks()` на хабе снимает `blocksBox.removeAllViews()` и
 * строит четыре карточки заново. Пока он вызывался на КАЖДЫЙ `onResume` (то есть и на
 * возврате из раздела, одновременно с анимацией перехода), бюджет кадра уходил на
 * пересборку неизменного экрана — человек видел «подтормаживание».
 */
class HomeBlocksFingerprintTest {

    private fun session(
        id: String = "s1",
        title: String? = "Диалог",
        preview: String? = "привет",
        updatedAt: String? = "1700000000",
    ) = SessionItem(id = id, title = title, preview = preview, updatedAt = updatedAt)

    private fun track(id: String = "t1", title: String = "Трек") =
        MusicTrack(id = id, title = title, artist = "Марс")

    private fun fingerprint(
        sessions: List<SessionItem> = listOf(session()),
        projects: List<DashboardProject> = emptyList(),
        vitals: HomeBlocksPolicy.HostVitals? = null,
        track: MusicTrack? = null,
        isPlaying: Boolean = false,
        remote: RemoteSessionView = RemoteSessionView(),
    ) = HomeBlocksFingerprint.of(sessions, projects, vitals, track, isPlaying, remote)

    @Test
    fun `первая отрисовка обязательна даже при пустых данных`() {
        // `null` — экран ещё ничего не рисовал; если бы это считалось «совпало», хаб
        // остался бы пустым навсегда.
        assertTrue(HomeBlocksFingerprint.shouldRebuild(null, fingerprint()))
    }

    @Test
    fun `повторный onResume с теми же данными не пересобирает блоки`() {
        val a = fingerprint()
        val b = fingerprint()
        assertFalse(
            "одинаковые данные обязаны давать одинаковый отпечаток — иначе хаб пересобирается на каждый возврат",
            HomeBlocksFingerprint.shouldRebuild(a, b),
        )
    }

    @Test
    fun `смена заголовка диалога видна`() {
        val before = fingerprint(sessions = listOf(session(title = "Старый")))
        val after = fingerprint(sessions = listOf(session(title = "Новый")))
        assertNotEquals(before, after)
    }

    @Test
    fun `новый диалог и живой ход меняют отпечаток`() {
        val one = fingerprint(sessions = listOf(session(id = "a")))
        val two = fingerprint(sessions = listOf(session(id = "a"), session(id = "b")))
        assertNotEquals("появление строки обязано перерисовать блок чата", one, two)

        val idle = SessionItem(id = "s1", title = "Диалог", activeTurn = ru.mars.network.model.ActiveTurnInfo())
        val live = SessionItem(
            id = "s1",
            title = "Диалог",
            activeTurn = ru.mars.network.model.ActiveTurnInfo(isStreaming = true),
        )
        assertNotEquals(
            "живой ход рисуется меткой — без него в отпечатке хаб не показал бы её",
            fingerprint(sessions = listOf(idle)),
            fingerprint(sessions = listOf(live)),
        )
    }

    @Test
    fun `состояние музыки и remote-сессии входит в отпечаток`() {
        val silent = fingerprint()
        val playing = fingerprint(track = track(), isPlaying = true)
        assertNotEquals("старт воспроизведения обязан обновить музыкальный блок", silent, playing)

        val remoteSame = fingerprint(track = track(), isPlaying = true)
        assertFalse("то же состояние дважды — не повод пересобирать", HomeBlocksFingerprint.shouldRebuild(playing, remoteSame))

        val remoteOther = fingerprint(
            track = track(),
            isPlaying = true,
            remote = RemoteSessionView(activeDeviceId = "laptop", activeDeviceName = "Ноутбук", hasRemotePlayback = true),
        )
        assertNotEquals(
            "«играет на ноутбуке» рисуется строкой — remote-снимок обязан входить в отпечаток",
            playing,
            remoteOther,
        )
    }

    @Test
    fun `проценты хоста входят в отпечаток`() {
        val before = fingerprint(vitals = HomeBlocksPolicy.HostVitals(10, 20, "10%", "20%", "0.1"))
        val after = fingerprint(vitals = HomeBlocksPolicy.HostVitals(55, 20, "55%", "20%", "0.1"))
        assertNotEquals("полоска памяти меняется — блок «Хост» обязан перерисоваться", before, after)
    }

    @Test
    fun `подпись стабильна между вызовами`() {
        // Отпечаток сравнивается СТРОКОЙ, поэтому он не должен зависеть от времени,
        // identity-хешей объектов или порядка обхода неизменяемых коллекций.
        val one = fingerprint(track = track(), isPlaying = true)
        val two = fingerprint(track = track(), isPlaying = true)
        assertTrue(
            "подпись обязана быть детерминированной",
            one.isNotEmpty() && one == two,
        )
    }
}
