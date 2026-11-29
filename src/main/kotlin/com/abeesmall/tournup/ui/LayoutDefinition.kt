package com.abeesmall.tournup.ui

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonValue

data class LayoutDefinition(
    val title: String,
    val layout: UiLayout,
    val fields: Map<String, FieldPresentation>,
)

data class FieldPresentation(
    val label: String,
    val widget: UiWidget,
)

data class UiLayout(
    val type: UiLayoutType,
    @get:JsonInclude(JsonInclude.Include.NON_EMPTY)
    val sections: List<UiSection> = emptyList(),
    @get:JsonInclude(JsonInclude.Include.NON_EMPTY)
    val columns: List<String> = emptyList(),
)

data class UiSection(
    val id: String,
    val title: String,
    val fields: List<String>,
)

enum class UiLayoutType(@get:JsonValue val wireValue: String) {
    FORM("form"),
    TABLE("table"),
    DETAIL("detail"),
}

enum class UiDataType(@get:JsonValue val wireValue: String) {
    STRING("string"),
    ENUM("enum"),
    INTEGER("integer"),
    REFERENCE("reference"),
}

enum class UiWidget(@get:JsonValue val wireValue: String) {
    TEXT("text"),
    TEXTAREA("textarea"),
    SELECT("select"),
    DISPLAY("display"),
    NUMBER("number"),
    RECORD_SELECT("record-select"),
}
