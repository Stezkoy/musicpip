package com.musicpip.app.data

enum class PlayerMode(val prefValue: String) {
    UNIVERSAL("universal"),
    YANDEX("yandex"),
    YANDEX_RADIO("yandex_radio"),
    KION("kion"),
    ZVUK("zvuk"),
    MURGLAR("murglar"),
    VK_MUSIC("vk_music");

    companion object {
        fun fromPref(value: String?): PlayerMode =
            entries.firstOrNull { it.prefValue == value } ?: UNIVERSAL
    }
}
