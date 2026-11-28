/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.feature.help

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.feature.help.databinding.ItemHelpSlideshowPageBinding

internal class SlideshowPagerAdapter(
    private val items: List<HelpSlideshow.SlideshowItem>,
) : RecyclerView.Adapter<SlideshowPagerAdapter.PageViewHolder>() {

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder =
        PageViewHolder(ItemHelpSlideshowPageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        holder.bind(items[position])
    }

    class PageViewHolder(
        private val binding: ItemHelpSlideshowPageBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: HelpSlideshow.SlideshowItem) {
            binding.textDescription.setText(item.textRes)
            binding.imageHelp.setImageResource(item.imageRes)

            val metrics = binding.imageHelp.context.resources.displayMetrics
            val widthPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, item.imageFormat.widthDp.toFloat(), metrics).toInt()
            val heightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, item.imageFormat.heightDp.toFloat(), metrics).toInt()
            val marginPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, item.imageFormat.marginDp.toFloat(), metrics).toInt()
            (binding.imageHelp.layoutParams as? ViewGroup.MarginLayoutParams)?.apply {
                width = widthPx
                height = heightPx
                setMargins(marginPx, marginPx, marginPx, marginPx)
            }?.let { binding.imageHelp.layoutParams = it }

            binding.root.post { binding.root.scrollTo(0, 0) }
        }
    }
}
