package ru.mars.mobile

/**
 * Живой космический фон Марса живёт в общем модуле `core-ui` ([ru.mars.ui.MarsSpaceBackgroundView]),
 * потому что тот же слой теперь рисует и ТВ-клиент.
 *
 * Здесь осталось только имя: 16 мест в mobile (`SectionScaffold`, чат, музыка, сплэш, голос)
 * вызывают `MarsSpaceBackgroundView.wrap(...)`, и переписывать их ради переезда файла незачем.
 */
typealias MarsSpaceBackgroundView = ru.mars.ui.MarsSpaceBackgroundView
