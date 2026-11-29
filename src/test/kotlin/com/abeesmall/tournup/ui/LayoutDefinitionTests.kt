package com.abeesmall.tournup.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import tools.jackson.databind.json.JsonMapper

class LayoutDefinitionTests {
    private val mapper = JsonMapper.builder().build()

    @Test
    fun `saved layout field types and widgets keep their wire values`() {
        assertEquals("\"reference\"", mapper.writeValueAsString(UiDataType.REFERENCE))
        assertEquals("\"record-select\"", mapper.writeValueAsString(UiWidget.RECORD_SELECT))
        assertEquals(
            "\"form\"",
            mapper.writeValueAsString(UiLayoutType.FORM),
        )
    }

    @Test
    fun `table contract preserves wire values and column order`() {
        val layout = UiLayout(
            type = UiLayoutType.TABLE,
            columns = listOf("participantType", "name"),
        )
        val json = mapper.readTree(mapper.writeValueAsString(layout))

        assertEquals("table", json.path("type").stringValue())
        assertEquals(
            listOf("participantType", "name"),
            json.path("columns")
                .valueStream()
                .map { it.stringValue() }
                .toList(),
        )
        assertEquals("\"display\"", mapper.writeValueAsString(UiWidget.DISPLAY))
    }

    @Test
    fun `numeric fields keep their wire values`() {
        assertEquals(
            "\"integer\"",
            mapper.writeValueAsString(UiDataType.INTEGER),
        )
        assertEquals(
            "\"number\"",
            mapper.writeValueAsString(UiWidget.NUMBER),
        )
    }
}
