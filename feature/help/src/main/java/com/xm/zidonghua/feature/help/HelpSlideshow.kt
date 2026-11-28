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

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes


data class HelpSlideshow(
    val type: Type,
    @field:StringRes val nameRes: Int,
    val slideshowItems: List<SlideshowItem>,
) {

    data class SlideshowItem(
        @field:StringRes val textRes: Int,
        @field:DrawableRes val imageRes: Int,
        val imageFormat: ImageFormat,
    )

    enum class ImageFormat(val widthDp: Int, val heightDp: Int, val marginDp: Int = 0) {
        ICON(48, 48, 16),
        IMAGE_SQUARE(128, 128),
        IMAGE_LARGE(256, 128),
    }

    enum class Type {
        IMAGE_CONDITION_CAPTURE, IMAGE_CONDITION_DETECTION_AREA,
        NUMBER_CONDITION_DETECTION_AREA, TEXT_CONDITION_DETECTION_AREA,
    }
}

internal fun HelpSlideshow.Type.toHelpSlideshow(): HelpSlideshow = when (this) {
    HelpSlideshow.Type.IMAGE_CONDITION_CAPTURE -> getImageConditionsCaptureSlideshow()
    HelpSlideshow.Type.IMAGE_CONDITION_DETECTION_AREA -> getImageConditionsDetectionAreaSlideshow()
    HelpSlideshow.Type.NUMBER_CONDITION_DETECTION_AREA -> getNumberConditionsDetectionAreaSlideshow()
    HelpSlideshow.Type.TEXT_CONDITION_DETECTION_AREA -> getTextConditionsDetectionAreaSlideshow()
}
internal fun getImageConditionsCaptureSlideshow() =
    HelpSlideshow(
        type = HelpSlideshow.Type.IMAGE_CONDITION_CAPTURE,
        nameRes = R.string.help_slideshow_image_condition_capture_title,
        slideshowItems = listOf(
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_capture_step_1_text,
                imageRes = R.drawable.help_instructions_capture_sizing,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_SQUARE,
            ),
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_capture_step_2_text,
                imageRes = R.drawable.help_instructions_capture_transparency,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_SQUARE,
            ),
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_capture_step_3_text,
                imageRes = R.drawable.help_instructions_capture_sizing_small,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_LARGE,
            ),
        ),
    )

internal fun getImageConditionsDetectionAreaSlideshow() =
    HelpSlideshow(
        type = HelpSlideshow.Type.IMAGE_CONDITION_DETECTION_AREA,
        nameRes = R.string.help_slideshow_image_condition_area_title,
        slideshowItems = listOf(
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_area_step_1_text,
                imageRes = R.drawable.ic_detect_exact,
                imageFormat = HelpSlideshow.ImageFormat.ICON,
            ),
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_area_step_2_text,
                imageRes = R.drawable.ic_detect_in_area,
                imageFormat = HelpSlideshow.ImageFormat.ICON,
            ),
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_image_condition_area_step_3_text,
                imageRes = R.drawable.ic_detect_whole_screen,
                imageFormat = HelpSlideshow.ImageFormat.ICON,
            ),
        ),
    )

internal fun getTextConditionsDetectionAreaSlideshow() =
    HelpSlideshow(
        type = HelpSlideshow.Type.TEXT_CONDITION_DETECTION_AREA,
        nameRes = R.string.help_slideshow_text_condition_area_title,
        slideshowItems = listOf(
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_text_condition_area_step_1_text,
                imageRes = R.drawable.help_instructions_text_capture_sizing,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_SQUARE,
            ),
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_text_condition_area_step_2_text,
                imageRes = R.drawable.help_instructions_text_capture_sizing_four,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_LARGE,
            ),
        ),
    )

internal fun getNumberConditionsDetectionAreaSlideshow() =
    HelpSlideshow(
        type = HelpSlideshow.Type.NUMBER_CONDITION_DETECTION_AREA,
        nameRes = R.string.help_slideshow_number_condition_area_title,
        slideshowItems = listOf(
            HelpSlideshow.SlideshowItem(
                textRes = R.string.help_slideshow_number_condition_area_step_1_text,
                imageRes = R.drawable.help_instructions_number_capture_sizing,
                imageFormat = HelpSlideshow.ImageFormat.IMAGE_SQUARE,
            ),
        ),
    )