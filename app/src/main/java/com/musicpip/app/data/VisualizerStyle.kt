package com.musicpip.app.data

enum class VisualizerStyle(val prefValue: String) {
    SOLID("solid"),
    LINES("lines"),
    SEGMENTS("segments"),
    DOTS("dots");

    companion object {
        fun fromPref(value: String?): VisualizerStyle =
            entries.firstOrNull { it.prefValue == value } ?: SOLID
    }
}
