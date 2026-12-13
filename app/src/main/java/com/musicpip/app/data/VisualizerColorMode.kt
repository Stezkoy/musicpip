package com.musicpip.app.data

enum class VisualizerColorMode(val prefValue: String) {
    COVER("cover"),
    SPECTRUM("spectrum"),
    ACCENT("accent"),
    MONO("mono");

    companion object {
        fun fromPref(value: String?): VisualizerColorMode =
            entries.firstOrNull { it.prefValue == value } ?: COVER
    }
}
