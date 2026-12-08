package ru.mars.mobile

/**
 * Верхняя навигация вкладки «Музыка» после редизайна: три основных экрана
 * (Главная / Поиск / Медиатека) вместо семи пилюль в ряд. Внутри медиатеки
 * остаются прежние секции: избранное, плейлисты, история, волна, очередь, чарт.
 */
internal enum class MusicScreen { HOME, SEARCH, LIBRARY }

/** Подраздел медиатеки — прежние вкладки, перенесённые внутрь одного экрана. */
internal enum class MusicLibrarySection {
    FAVORITES, PLAYLISTS, HISTORY, FLOW, QUEUE, CHART
}
