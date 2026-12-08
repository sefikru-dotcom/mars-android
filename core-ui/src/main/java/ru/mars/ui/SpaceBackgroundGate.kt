package ru.mars.ui

/**
 * Стоит ли поднимать GL-слой в этом процессе — чистое решение по имени пакета.
 *
 * Зачем это вообще нужно: в эмуляторе-раннере интерфейс рисуется программно
 * (swiftshader), и один кадр шейдера занимает 6-25 секунд. Окно за это время не
 * получает фокус, и КАЖДЫЙ UI-тест падает на `RootViewWithoutFocusException`, не
 * проверяя то, ради чего написан. Фон — визуальный декор, поэтому тестовый вариант
 * приложения собирается с выключенным слоем.
 *
 * Почему проверка по `packageName`, а не по `BuildConfig` библиотеки:
 * - у `app-mobile` вариант для UI-тестов добавляет суффикс `.uitest` к applicationId
 *   ([applicationIdSuffix]) — это константа сборки, а не догадка;
 * - флаг в `BuildConfig` библиотеки не годится: вариант библиотеки резолвится через
 *   `matchingFallbacks`, и промах в сопоставлении вариантов молча включает GL —
 *   ровно тот дефект, который этот флаг должен предотвращать. Он уже случился один раз
 *   (рефлексия смотрела в `ru.mars.mobile.BuildConfig` после переезда слоя в библиотеку);
 * - `packageName` приходит из `Context` за один вызов, не требует ни рефлексии, ни
 *   синхронизации вариантов сборки.
 *
 * Правило проверяемо на JVM: строка входа, булево на выходе.
 */
object SpaceBackgroundGate {

    /**
     * Суффикс applicationId варианта инструментальных UI-тестов
     * (`apply plugin: applicationIdSuffix = ".uitest"`).
     */
    const val UI_TEST_SUFFIX = ".uitest"

    /**
     * Рисовать ли живой фон в процессе [packageName].
     *
     * @param packageName `context.packageName` (для `ru.mars.mobile.uitest` —
     *   именно он, суффикс уже внутри)
     * @return `false` для варианта UI-тестов, `true` для всего остального, включая
     *   неожиданные и пустые имена: боевая сборка обязана получать фон по умолчанию,
     *   иначе фон пропадёт на устройстве из-за ошибки в имени пакета
     */
    fun shouldRender(packageName: String?): Boolean {
        val name = packageName?.trim().orEmpty()
        if (name.isEmpty()) return true
        return !name.endsWith(UI_TEST_SUFFIX)
    }
}
