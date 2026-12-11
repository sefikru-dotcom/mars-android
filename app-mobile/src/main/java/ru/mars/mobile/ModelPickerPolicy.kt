package ru.mars.mobile

/**
 * Чистая политика пикера моделей: без Android, только данные.
 * Функции параметризованы generic + селекторами, чтобы не тянуть
 * Android-типы и легко покрываться JVM-тестами.
 */

/** Одна строка пикера (модель). */
data class ModelRow(
    val id: String,
    val label: String,
    val provider: String,
    val selected: Boolean,
    val description: String?,
)

/** Группа провайдера: человекочитаемая подпись + её строки. */
data class ModelProviderGroup(
    val providerLabel: String,
    val rows: List<ModelRow>,
)

object ModelPickerPolicy {

    /**
     * Человекочитаемое имя провайдера из свободного id:
     * openai->OpenAI, anthropic->Anthropic, google/gemini->Google,
     * mistral->Mistral, deepseek->DeepSeek, xai->xAI, custom*->Свой сервер,
     * иначе — capitalize исходного.
     */
    fun providerLabel(providerId: String): String {
        val raw = providerId.trim()
        return when (raw.lowercase()) {
            "openai" -> "OpenAI"
            "anthropic" -> "Anthropic"
            "google", "gemini" -> "Google"
            "mistral" -> "Mistral"
            "deepseek" -> "DeepSeek"
            "xai" -> "xAI"
            else -> if (raw.lowercase().startsWith("custom")) {
                "Свой сервер"
            } else {
                raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }
    }

    /**
     * Группирует entries по провайдеру. Внутри группы выбранная модель первая,
     * остальные — по алфавиту (без учёта регистра). Группы — по алфавиту
     * providerLabel, но группа с выбранной моделью — первая.
     */
    fun <T> groupByProvider(
        entries: List<T>,
        selectedId: String?,
        idOf: (T) -> String,
        labelOf: (T) -> String,
        providerOf: (T) -> String,
        descriptionOf: (T) -> String? = { null },
    ): List<ModelProviderGroup> {
        val rows = entries.map {
            ModelRow(
                id = idOf(it),
                label = labelOf(it),
                provider = providerOf(it),
                selected = selectedId != null && idOf(it) == selectedId,
                description = descriptionOf(it),
            )
        }
        val byProvider = rows.groupBy { it.provider }
        val groups = byProvider.map { (provider, groupRows) ->
            ModelProviderGroup(
                providerLabel = providerLabel(provider),
                rows = groupRows.sortedWith(
                    compareByDescending<ModelRow> { it.selected }
                        .thenBy { it.label.lowercase() }
                ),
            )
        }
        return groups.sortedWith(
            compareByDescending<ModelProviderGroup> { g -> g.rows.any { it.selected } }
                .thenBy { it.providerLabel.lowercase() }
        )
    }

    /**
     * Регистронезависимый поиск по label и провайдеру (и по сырому id провайдера,
     * и по человекочитаемому имени). Пустой запрос — все entries.
     */
    fun <T> search(
        entries: List<T>,
        query: String,
        labelOf: (T) -> String,
        providerOf: (T) -> String,
    ): List<T> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries
        return entries.filter {
            labelOf(it).lowercase().contains(q) ||
                providerOf(it).lowercase().contains(q) ||
                providerLabel(providerOf(it)).lowercase().contains(q)
        }
    }

    /** Подпись строки без суффикса «· выбрано» — текущую модель помечает UI. */
    fun titleFor(row: ModelRow): String =
        row.label.replace(Regex("""\s*·\s*выбрано\s*$""", RegexOption.IGNORE_CASE), "").trimEnd()
}
