package com.musicpip.app.util

import android.app.Notification
import android.os.Build
import com.musicpip.app.data.NotificationActionInfo
import java.util.Locale

object ActionMatcher {

    private val exactLikeActions = setOf(
        "com.zvooq.openplay.custom_action_like",
        "ru.mts.music.widget.action.like",
        "action_like"
    )
    private val exactDislikeActions = setOf(
        "com.zvooq.openplay.custom_action_dislike",
        "ru.mts.music.widget.action.dislike"
    )
    // Murglar использует ACTION_DISLIKE как «убрать из своих», а не как дизлайк.
    private val exactUndoLikeActions = setOf(
        "action_dislike"
    )
    private val likeKeywords = listOf(
        "like", "favorite", "favourite", "heart", "нрав", "лайк", "любим", "избран",
        "thumbs up", "thumb up", "thumbsup", "палец вверх",
        "добавить себе", "удалить из своих"
    )
    private val dislikeKeywords = listOf(
        "dislike", "thumbs down", "thumb down", "thumbsdown",
        "не нрав", "не понрав", "палец вниз"
    )
    private val playKeywords = listOf("play", "воспроиз", "плей", "играть")
    private val pauseKeywords = listOf("pause", "пауза", "приостан")
    private val nextKeywords = listOf("next", "след", "вперёд", "вперед", "пропустить")
    private val previousKeywords = listOf("previous", "prev", "пред", "назад", "предыдущ")

    fun normalize(value: CharSequence?): String {
        if (value == null) return ""
        return value.toString()
            .lowercase(Locale.ROOT)
            .replace('_', ' ')
            .replace('.', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isLike(value: CharSequence?): Boolean {
        val raw = value?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (raw in exactDislikeActions) return false
        if (raw in exactLikeActions) return true
        val text = normalize(value)
        if (text.isEmpty()) return false
        if (dislikeKeywords.any { text.contains(it) }) return false
        return likeKeywords.any { text.contains(it) }
    }

    fun isLikeAction(value: CharSequence?): Boolean = isLike(value) || isUndoLike(value)

    fun isLike(action: NotificationActionInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (action.semanticAction == Notification.Action.SEMANTIC_ACTION_THUMBS_UP) return true
            if (action.semanticAction == Notification.Action.SEMANTIC_ACTION_THUMBS_DOWN) return false
        }
        return isLike(action.title)
    }

    fun impliesLiked(action: NotificationActionInfo): Boolean {
        val text = normalize(action.title)
        return text.contains("unlike") ||
            text.contains("убрать лайк") ||
            text.contains("убрать отметку") ||
            text.contains("убрать из избранного") ||
            text.contains("удалить из своих") ||
            text.contains("removelike") ||
            text.contains("remove like") ||
            text.contains("remove from favorite") ||
            text.contains("remove from favourite")
    }

    fun isUndoLike(value: CharSequence?): Boolean {
        val raw = value?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (raw in exactUndoLikeActions) return true
        if (!isLike(value)) return false
        val text = normalize(value)
        return text.contains("undo") ||
            text.contains("unlike") ||
            text.contains("remove") ||
            text.contains("убрать") ||
            text.contains("удалить из своих") ||
            text.contains("отменить")
    }

    fun isPlay(value: CharSequence?): Boolean {
        val text = normalize(value)
        return text.isNotEmpty() && playKeywords.any { text.contains(it) }
    }

    fun isPause(value: CharSequence?): Boolean {
        val text = normalize(value)
        return text.isNotEmpty() && pauseKeywords.any { text.contains(it) }
    }

    fun isPlayPause(action: NotificationActionInfo): Boolean =
        isPlay(action.title) || isPause(action.title)

    fun isNext(value: CharSequence?): Boolean {
        val text = normalize(value)
        return text.isNotEmpty() && nextKeywords.any { text.contains(it) }
    }

    fun isPrevious(value: CharSequence?): Boolean {
        val text = normalize(value)
        return text.isNotEmpty() && previousKeywords.any { text.contains(it) }
    }
}
