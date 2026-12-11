package com.musicpip.app.data

enum class ControlStyle(val prefValue: String) {
    SOLID("solid"),
    TONAL("tonal"),
    PILL("pill"),
    FLAT("flat"),
    SQUIRCLE("squircle");

    companion object {
        fun fromPref(value: String?): ControlStyle =
            entries.firstOrNull { it.prefValue == value } ?: SOLID
    }
}
