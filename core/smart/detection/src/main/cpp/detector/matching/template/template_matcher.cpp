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
#include <opencv2/imgproc/imgproc_c.h>
#include <cmath>
#include <algorithm>
#include <vector>

#include "template_matcher.hpp"
#include "../../../logs/log.h"
#include "../../../utils/roi.h"


using namespace zidonghua;


void TemplateMatcher::reset() {
    currentMatchingResult.reset();
}

TemplateMatchingResult *TemplateMatcher::getMatchingResults() {
    return &currentMatchingResult;
}

bool TemplateMatcher::isRoiValidForMatching(const cv::Rect& screenRoi, const cv::Rect& conditionRoi, const cv::Rect& roi) {
    if (!isRoiBiggerOrEquals(screenRoi, conditionRoi)) {
        LOGD("Detector", "Can't detectCondition, condition (w=%d, h=%d) is bigger than screen (w=%d, h=%d)",
             conditionRoi.width, conditionRoi.height, screenRoi.width, screenRoi.height);
        return false;
    }

    if (roi.width <= 0 || roi.height <= 0 || !isRoiContainsOrEquals(screenRoi, roi)) {
        LOGD("Detector", "Can't detectCondition, detection area (x=%d, y=%d, w=%d, h=%d) is not contained in screen (w=%d, h=%d)",
             roi.x, roi.y, roi.width, roi.height,
             screenRoi.width, screenRoi.height);
        return false;
    }

    if (!isRoiBiggerOrEquals(roi, conditionRoi)) {
        LOGD("Detector", "Can't detectCondition, condition (w=%d, h=%d) is bigger than detection area (x=%d, y=%d, w=%d, h=%d)",
             conditionRoi.width, conditionRoi.height, roi.x, roi.y, roi.width, roi.height);
        return false;
    }

    return true;
}

void TemplateMatcher::matchTemplate(
        const ScreenImage& screenImage,
        const ConditionImage& condition,
        const cv::Rect& detectionArea,
        int threshold
) {

    // Crop the gray screen image to get only the detection area
    cv::Mat screenCroppedGrayMat = screenImage.cropGray(detectionArea);
    if (screenCroppedGrayMat.empty()) {
        LOGE("TemplateMatcher", "screenCroppedGrayMat is empty after cropping.");
        return;
    }

    // Initialize result mat
    cv::Mat newResultsMat = cv::Mat(
            std::max(screenCroppedGrayMat.rows - condition.getGrayMat().rows + 1, 0),
            std::max(screenCroppedGrayMat.cols - condition.getGrayMat().cols + 1, 0),
            CV_32F);

    try {
        cv::Scalar mean, deviation;
        cv::meanStdDev(condition.getGrayMat(), mean, deviation);
        if (deviation[0] <= 1e-6) {
            // CCOEFF is undefined for a constant template (OpenCV returns 1 everywhere).
            // Use pixel distance here so the true uniform patch wins before color validation.
            cv::matchTemplate(screenImage.cropColor(detectionArea), condition.getColorMat(), newResultsMat, cv::TM_SQDIFF);
            const double maximum = 255.0 * 255.0 * condition.getColorMat().total() * condition.getColorMat().channels();
            newResultsMat = 1.0 - newResultsMat / maximum;
            cv::min(newResultsMat, 1.0, newResultsMat);
            cv::max(newResultsMat, 0.0, newResultsMat);
        } else {
            cv::matchTemplate(screenCroppedGrayMat, condition.getGrayMat(), newResultsMat, cv::TM_CCOEFF_NORMED);
        }
    } catch (const cv::Exception&) {
        LOGE("TemplateMatcher", "OpenCV matching exception");
        throw;
    } catch (const std::exception&) {
        LOGE("TemplateMatcher", "Standard matching exception");
        throw; // Rethrow
    } catch (...) {
        LOGE("TemplateMatcher", "Unknown exception caught!");
        throw std::runtime_error("Unknown exception in TemplateMatcher");
    } // Rethrow the Exceptions to be caught by the JNI wrapper

    // Parse result Mat to check for matching
    parseMatchingResult(screenImage, condition, detectionArea, threshold, newResultsMat);
}

void TemplateMatcher::parseMatchingResult(
        const ScreenImage& screenImage,
        const ConditionImage& condition,
        const cv::Rect& detectionArea,
        int threshold,
        cv::Mat& matchingResult
) {

    currentMatchingResult.updateResults(detectionArea, condition.getGrayMat(), matchingResult);
    if (!isConfidenceValid(currentMatchingResult.getResultConfidence(), threshold)) return;
    auto colorMatches = [&] {
        if (threshold == 0) return cv::norm(screenImage.cropColor(currentMatchingResult.getResultArea()),
            condition.getColorMat(), cv::NORM_INF) == 0;
        return getColorDiff(screenImage.cropHsv(currentMatchingResult.getResultArea()), condition.getHsvMean()) <= threshold + 1e-6;
    };
    if (colorMatches()) { currentMatchingResult.markResultAsDetected(); return; }

    // A rejected peak must not erase nearby valid positions. Sort candidates once instead
    // of repeatedly scanning and blanking template-sized blocks of the score map.
    struct Candidate { float confidence; cv::Point point; };
    std::vector<Candidate> candidates;
    const auto first = currentMatchingResult.getResultArea().tl() - detectionArea.tl();
    for (int y = 0; y < matchingResult.rows; ++y) {
        const float* row = matchingResult.ptr<float>(y);
        for (int x = 0; x < matchingResult.cols; ++x) {
            if (cv::Point(x, y) != first && isConfidenceValid(row[x], threshold)) candidates.push_back({row[x], {x, y}});
        }
    }
    std::sort(candidates.begin(), candidates.end(), [](const auto& a, const auto& b) { return a.confidence > b.confidence; });
    const double bestConfidence = currentMatchingResult.getResultConfidence();
    for (const auto& candidate : candidates) {
        currentMatchingResult.updateCandidate(detectionArea, condition.getGrayMat(), candidate.point, candidate.confidence);
        if (colorMatches()) { currentMatchingResult.markResultAsDetected(); return; }
    }
    currentMatchingResult.updateCandidate(detectionArea, condition.getGrayMat(), first, bestConfidence);
}

bool TemplateMatcher::isConfidenceValid(double confidence, int threshold) {
    // A zero allowed difference must accept an identical image (score == 1).
    // Normalized correlation can be a few ULPs below one for identical pixels.
    return std::isfinite(confidence) && confidence + 1e-5 >= ((100.0 - threshold) / 100.0);
}

double TemplateMatcher::getColorDiff(const cv::Mat& hsvImage, const cv::Scalar& conditionHsvMean) {
    cv::Scalar imageHsvMean = cv::mean(hsvImage);

    // Compute shortest arc distance (H channel is circular [0, 180] in OpenCV)
    double hDiff = std::abs(imageHsvMean.val[0] - conditionHsvMean.val[0]);
    if (hDiff > 90.0) hDiff = 180.0 - hDiff;

    // S and V channels are linear [0, 255]
    double sDiff = std::abs(imageHsvMean.val[1] - conditionHsvMean.val[1]);
    double vDiff = std::abs(imageHsvMean.val[2] - conditionHsvMean.val[2]);

    // Normalize each channel to [0, 100] then average
    return ((hDiff / 90.0) + (sDiff / 255.0) + (vDiff / 255.0)) * (100.0 / 3.0);
}
