package ru.mars.mobile

/**
 * Строка проекта на экране «Проекты».
 *
 * @param name человеческое имя.
 * @param url адрес для гостя; "" — сервер не отдал (кнопка «Открыть» не рисуется).
 * @param description назначение проекта.
 * @param status готовая подпись бейджа («Работает» / «Остановлен» / «Нет данных»).
 * @param adminUrl адрес админки; "" — админки нет (кнопка «Админка» не рисуется).
 * @param details дополнительные строки из дашборда (аптайм, рестарты, счётчики).
 */
data class ProjectStatus(
    val name: String,
    val url: String,
    val description: String,
    val status: String = "Работает",
    val adminUrl: String = "",
    val details: List<String> = emptyList(),
)

/**
 * Окончательный фолбэк экрана, когда нет ни сети, ни пригодного снимка: список
 * проектов, известных приложению. Это НЕ живые данные — бейдж секции честно
 * помечает источник предупреждением ([ProjectsListPolicy.BADGE_STATIC]).
 *
 * Состав сверен с реальным дашбордом (02.12.2026): пять прод-сервисов и хосты.
 * Адреса намеренно оставлены только те, что стабильно доступны с телефона.
 */
object MarsProjects {
    val all: List<ProjectStatus> = listOf(
        ProjectStatus("Квартал", "https://kvartalpro.ru/", "Браузерная гео-игра на Leaflet/Node.js"),
        ProjectStatus("Альпен", "https://alpenhall.ru/", "Караоке-баттл"),
        ProjectStatus("Изи-Стафф", "https://izi-staff.ru/", "Доска вакансий HoReCa"),
        ProjectStatus("Квиз-Дуэль", "", "Командная викторина с админкой и дуэлями"),
        ProjectStatus("Оранжевое облако", "", "Магазин фейерверков"),
    )
}
