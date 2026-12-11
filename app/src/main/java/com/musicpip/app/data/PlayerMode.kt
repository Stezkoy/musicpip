package com.musicpip.app.data

enum class PlayerMode(val prefValue: String) {
    UNIVERSAL("universal"),
    YANDEX("yandex"),
    KION("kion"),
    ZVUK("zvuk");

    companion object {
        fun fromPref(value: String?): PlayerMode =
            entries.firstOrNull { it.prefValue == value } ?: UNIVERSAL
    }
}
