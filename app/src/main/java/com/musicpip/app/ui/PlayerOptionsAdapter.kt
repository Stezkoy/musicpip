package com.musicpip.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import com.musicpip.app.R
import com.musicpip.app.data.PlayerOptionData
import com.musicpip.app.databinding.ItemPlayerOptionBinding

class PlayerOptionsAdapter(
    private val context: Context,
    private val items: List<PlayerOptionData>
) : BaseAdapter() {

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): PlayerOptionData = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun isEnabled(position: Int): Boolean = items[position].enabled

    override fun areAllItemsEnabled(): Boolean = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val binding = if (convertView == null) {
            ItemPlayerOptionBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
        } else {
            ItemPlayerOptionBinding.bind(convertView)
        }
        val item = getItem(position)
        binding.optionIcon.setImageDrawable(
            item.icon ?: ContextCompat.getDrawable(context, R.drawable.ic_universal)
        )
        binding.optionIcon.imageTintList = if (item.monochromeIcon) {
            ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.screen_primary)
            )
        } else {
            null
        }
        binding.optionTitle.text = item.title
        if (item.subtitle.isNullOrBlank()) {
            binding.optionSubtitle.isVisible = false
        } else {
            binding.optionSubtitle.isVisible = true
            binding.optionSubtitle.text = item.subtitle
        }
        binding.optionCheck.isInvisible = !item.selected
        binding.optionRoot.alpha = if (item.enabled) 1f else 0.4f
        return binding.root
    }
}
