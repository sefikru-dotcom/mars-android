package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPickerPolicyTest {

    private data class Entry(val id: String, val label: String, val provider: String)

    private val idOf: (Entry) -> String = { it.id }
    private val labelOf: (Entry) -> String = { it.label }
    private val providerOf: (Entry) -> String = { it.provider }

    private fun sample() = listOf(
        Entry("gpt-5", "GPT-5", "openai"),
        Entry("gpt-4o", "GPT-4o", "openai"),
        Entry("claude-sonnet", "Claude Sonnet", "anthropic"),
        Entry("gemini-3", "Gemini 3", "google"),
        Entry("my-model", "Моя модель", "custom:plusvibe-api"),
    )

    // --- groupByProvider -------------------------------------------------------

    @Test
    fun groupByProvider_groupsRowsByProvider() {
        val groups = ModelPickerPolicy.groupByProvider(sample(), null, idOf, labelOf, providerOf)
        assertEquals(4, groups.size)
        val openai = groups.first { it.providerLabel == "OpenAI" }
        assertEquals(listOf("GPT-4o", "GPT-5"), openai.rows.map { it.label })
    }

    @Test
    fun groupByProvider_mapsHumanReadableNames() {
        val groups = ModelPickerPolicy.groupByProvider(sample(), null, idOf, labelOf, providerOf)
        val labels = groups.map { it.providerLabel }
        assertTrue(labels.contains("OpenAI"))
        assertTrue(labels.contains("Anthropic"))
        assertTrue(labels.contains("Google"))
        assertTrue(labels.contains("Свой сервер"))
    }

    @Test
    fun groupByProvider_capitalizesUnknownProvider() {
        val groups = ModelPickerPolicy.groupByProvider(
            listOf(Entry("m1", "Model One", "acme")), null, idOf, labelOf, providerOf
        )
        assertEquals("Acme", groups.single().providerLabel)
    }

    @Test
    fun groupByProvider_selectedRowIsFirstInItsGroup() {
        val groups = ModelPickerPolicy.groupByProvider(sample(), "gpt-5", idOf, labelOf, providerOf)
        val openai = groups.first { it.providerLabel == "OpenAI" }
        assertEquals("gpt-5", openai.rows.first().id)
        assertTrue(openai.rows.first().selected)
        assertEquals(listOf("GPT-5", "GPT-4o"), openai.rows.map { it.label })
    }

    @Test
    fun groupByProvider_groupWithSelectedIsFirstAmongAll() {
        val groups = ModelPickerPolicy.groupByProvider(sample(), "gemini-3", idOf, labelOf, providerOf)
        assertEquals("Google", groups.first().providerLabel)
        // Остальные — по алфавиту: Anthropic, OpenAI, Свой сервер
        assertEquals(listOf("Google", "Anthropic", "OpenAI", "Свой сервер"), groups.map { it.providerLabel })
    }

    @Test
    fun groupByProvider_emptyListReturnsEmpty() {
        assertTrue(ModelPickerPolicy.groupByProvider(emptyList(), null, idOf, labelOf, providerOf).isEmpty())
    }

    @Test
    fun groupByProvider_singleEntrySingleGroup() {
        val groups = ModelPickerPolicy.groupByProvider(
            listOf(Entry("solo", "Solo", "mistral")), "solo", idOf, labelOf, providerOf
        )
        assertEquals(1, groups.size)
        assertEquals("Mistral", groups.single().providerLabel)
        assertEquals(1, groups.single().rows.size)
        assertTrue(groups.single().rows.single().selected)
    }

    @Test
    fun groupByProvider_allFromOneProvider() {
        val entries = listOf(
            Entry("a", "Alpha", "openai"),
            Entry("b", "Beta", "openai"),
            Entry("c", "Gamma", "openai"),
        )
        val groups = ModelPickerPolicy.groupByProvider(entries, "c", idOf, labelOf, providerOf)
        assertEquals(1, groups.size)
        assertEquals(listOf("c", "a", "b"), groups.single().rows.map { it.id })
    }

    // --- search ----------------------------------------------------------------

    @Test
    fun search_emptyQueryReturnsAll() {
        val all = sample()
        assertEquals(all, ModelPickerPolicy.search(all, "", labelOf, providerOf))
        assertEquals(all, ModelPickerPolicy.search(all, "   ", labelOf, providerOf))
    }

    @Test
    fun search_isCaseInsensitive() {
        val result = ModelPickerPolicy.search(sample(), "gPt-5", labelOf, providerOf)
        assertEquals(listOf("gpt-5"), result.map { it.id })
    }

    @Test
    fun search_matchesByLabel() {
        val result = ModelPickerPolicy.search(sample(), "claude", labelOf, providerOf)
        assertEquals(listOf("claude-sonnet"), result.map { it.id })
    }

    @Test
    fun search_matchesByProvider() {
        val result = ModelPickerPolicy.search(sample(), "openai", labelOf, providerOf)
        assertEquals(setOf("gpt-5", "gpt-4o"), result.map { it.id }.toSet())
    }

    @Test
    fun search_matchesByHumanProviderLabel() {
        // «google» находит группу Google и по сырому id провайдера
        val result = ModelPickerPolicy.search(sample(), "GOOGLE", labelOf, providerOf)
        assertEquals(listOf("gemini-3"), result.map { it.id })
    }

    @Test
    fun search_noMatchesReturnsEmpty() {
        assertTrue(ModelPickerPolicy.search(sample(), "nonexistent-xyz", labelOf, providerOf).isEmpty())
    }

    // --- titleFor --------------------------------------------------------------

    @Test
    fun titleFor_stripsSelectedSuffix() {
        val row = ModelRow("m1", "GPT-5 · выбрано", "openai", selected = true, description = null)
        assertEquals("GPT-5", ModelPickerPolicy.titleFor(row))
    }

    @Test
    fun titleFor_plainLabelUnchanged() {
        val row = ModelRow("m1", "GPT-5", "openai", selected = false, description = null)
        assertEquals("GPT-5", ModelPickerPolicy.titleFor(row))
        assertFalse(ModelPickerPolicy.titleFor(row).contains("выбрано"))
    }
}
