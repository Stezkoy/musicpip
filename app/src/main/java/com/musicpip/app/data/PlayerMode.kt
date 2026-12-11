package com.musicpip.app.data

enum class PlayerMode(val prefValue: String) {
    UNIVERSAL("universal"),
    YANDEX("yandex");

    companion object {
        fun fromPref(value: String?): PlayerMode =
            entries.firstOrNull { it.prefValue == value } ?: UNIVERSAL
    }
}
