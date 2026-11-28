/*
 * Copyright (C) 2025 Kevin Buzeau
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

#include <opencv2/imgproc/imgproc.hpp>
#include "screen_image.hpp"

using namespace zidonghua;


void ScreenImage::processNewData(std::unique_ptr<cv::Mat> newData) {
    if (!newData || newData->empty()) return;

    this->colorMat = std::move(*newData);
    grayValid = false;
    hsvValid = false;
}

cv::Mat ScreenImage::cropColor(const cv::Rect &roi) const {
    if (this->colorMat.empty()) return {};
    return cropMat(this->colorMat, roi);
}

cv::Mat ScreenImage::cropGray(const cv::Rect &roi) const {
    if (!grayValid && static_cast<int64_t>(roi.area()) * 4 < static_cast<int64_t>(colorMat.total())) {
        cv::Mat crop = cropColor(roi), gray;
        if (crop.empty()) return {};
        cv::cvtColor(crop, gray, cv::COLOR_RGBA2GRAY);
        return gray;
    }
    const cv::Mat& gray = getGrayMat();
    if (gray.empty()) return {};
    return cropMat(gray, roi);
}

cv::Mat ScreenImage::cropHsv(const cv::Rect &roi) const {
    if (hsvValid) return cropMat(hsvMat, roi);
    cv::Mat crop = cropColor(roi), rgb, hsv;
    if (crop.empty()) return {};
    cv::cvtColor(crop, rgb, cv::COLOR_RGBA2RGB);
    cv::cvtColor(rgb, hsv, cv::COLOR_RGB2HSV);
    return hsv;
}

cv::Mat ScreenImage::cropMat(const cv::Mat& mat, const cv::Rect& roi) {
    cv::Rect imageBounds(0, 0, mat.cols, mat.rows);
    cv::Rect validRoi = roi & imageBounds;

    if (validRoi.width <= 0 || validRoi.height <= 0) return {};

    return (mat)(validRoi);
}
