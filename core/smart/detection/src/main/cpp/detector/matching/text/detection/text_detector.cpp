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
#include <opencv2/imgproc/imgproc.hpp>
#include <opencv2/imgproc/imgproc_c.h>
#include <algorithm>
#include <cmath>

#include "text_detector.hpp"
#include "../../../../logs/log.h"

using namespace zidonghua;

bool TextDetector::init(const std::string& modelPath) {

    std::string paramPath = modelPath + "/det.ncnn.param";
    std::string binPath = modelPath + "/det.ncnn.bin";

    int paramResult = ncnnDetector->load_param(paramPath.c_str());
    int binResult = ncnnDetector->load_model(binPath.c_str());

    if (paramResult != 0 || binResult != 0) {
        LOGE("TextDetector", "Detection model loading failed");
        isInitialized = false;
        return false;
    }

    isInitialized = true;
    return true;
}

std::vector<TextDetectorResult> TextDetector::detectText(const cv::Mat& rgbScreenCrop, int maximumSize) {
    // Resize screen image for optimal detection
    cv::Size resizedSize = getDetectionSize(rgbScreenCrop, maximumSize);
    cv::Mat resized;
    cv::resize(rgbScreenCrop, resized,cv::Size(resizedSize.width, resizedSize.height));

    // Pad the resized image, multiple of 32 required by PaddleOCR detector
    cv::Size paddedSize = getDetectionPaddedSize(resizedSize);
    cv::Mat padded = cv::Mat::zeros(paddedSize.height,paddedSize.width,CV_8UC3);
    resized.copyTo(padded(cv::Rect(0,0,resizedSize.width, resizedSize.height)));

    // Run text detection
    ncnn::Mat detectionOutput;
    detectText(padded, detectionOutput);
    if (detectionOutput.empty()) return {};

    // Process results and get the textboxes
    cv::Mat scoreMap(detectionOutput.h, detectionOutput.w, CV_32FC1, (void*)detectionOutput.data);
    cv::Mat binaryResults = processDetectionOutput(scoreMap);
    auto contours = findContours(binaryResults);
    LOGD("TextDetector", "Contours found: %zu", contours.size());

    // Scaling factor for detection -> original.
    float scaleX = static_cast<float>(rgbScreenCrop.cols) / static_cast<float>(resizedSize.width);
    float scaleY = static_cast<float>(rgbScreenCrop.rows) / static_cast<float>(resizedSize.height);

    // Remove irrelevant results
    auto filteredContours = filterContours(contours, scoreMap, resizedSize);
    // Get bounding boxes in original coordinates
    auto boundingBoxes = getBoundingBoxes(filteredContours, rgbScreenCrop, resizedSize, scaleX, scaleY);
    // Format output results
    auto results = formatResults(rgbScreenCrop, boundingBoxes);

    return results;
}

std::vector<TextDetectorResult> TextDetector::detectTextWithContext(const cv::Mat& source, int maximumSize) {
    constexpr int margin = 16;
    cv::Mat input;
    cv::copyMakeBorder(source, input, margin, margin, margin, margin, cv::BORDER_REPLICATE);
    auto results = detectText(input, maximumSize);
    for (auto& result : results) {
        result.boundingBox.x -= margin;
        result.boundingBox.y -= margin;
        result.boundingBox &= cv::Rect(0, 0, source.cols, source.rows);
    }
    results.erase(std::remove_if(results.begin(), results.end(), [](const auto& result) {
        return result.boundingBox.empty();
    }), results.end());
    return results;
}

cv::Size TextDetector::getDetectionSize(const cv::Mat& rgbCondition, int maximumSize) {
    int width = rgbCondition.cols;
    int height = rgbCondition.rows;
    int maxSide = std::max(width, height);

    // Scale down if needed
    if (maxSide > maximumSize) {
        float scale = static_cast<float>(maximumSize) / static_cast<float>(maxSide);
        width = static_cast<int>(static_cast<float>(width) * scale);
        height = static_cast<int>(static_cast<float>(height) * scale);
    }

    return { width, height };
}

cv::Size TextDetector::getDetectionPaddedSize(const cv::Size& detectionSize) {
    // Multiple of 32 required by PaddleOCR detector
    return {
            (detectionSize.width + 31) / 32 * 32,
            (detectionSize.height + 31) / 32 * 32
    };
}

void TextDetector::detectText(const cv::Mat &paddedRgb, ncnn::Mat& output) const {
    // Create ncnn input mat
    ncnn::Mat input = ncnn::Mat::from_pixels(
            paddedRgb.data,
            ncnn::Mat::PIXEL_RGB,
            paddedRgb.cols,
            paddedRgb.rows);

    // Normalize
    input.substract_mean_normalize(meanVals, normVals);

    // Inference
    ncnn::Extractor extractor = ncnnDetector->create_extractor();
    extractor.input("in0", input);

    int result = extractor.extract("out0", output);
    if (result != 0) {
        LOGE("TextDetector", "Inference failed");
        return;
    }
}

cv::Mat TextDetector::processDetectionOutput(const cv::Mat& scoreMap) {
    // Convert to OpenCv format
    cv::Mat binary;

    // Thresholding - lowered slightly to help join character fragments
    cv::threshold(scoreMap, binary, 0.3f, 1.0f, cv::THRESH_BINARY);
    binary.convertTo(binary, CV_8UC1, 255);

    // Morphology Close - joins disconnected parts of the same word/character
    cv::morphologyEx(binary, binary, cv::MORPH_CLOSE, kernelClose);

    // Dilation - Smear horizontally to merge words into full sentences/lines
    // We use a wider kernel horizontally (30) than vertically (3) to avoid merging separate lines.
    cv::dilate(binary, binary, kernelVertical);
    cv::dilate(binary, binary, kernelDilate);

    return binary;
}

std::vector<std::vector<cv::Point>> TextDetector::findContours(const cv::Mat& binaryResults) {
    std::vector<std::vector<cv::Point>> contours;
    cv::findContours(binaryResults, contours,cv::RETR_EXTERNAL,cv::CHAIN_APPROX_SIMPLE);

    return contours;
}

std::vector<std::vector<cv::Point>> TextDetector::filterContours(
        const std::vector<std::vector<cv::Point>>& contours,
        const cv::Mat& scoreMap,
        const cv::Size& resizedSize)
{

    std::vector<std::vector<cv::Point>> filtered;
    filtered.reserve(contours.size());

    for (const auto& contour : contours) {
        cv::Rect box = cv::boundingRect(contour);

        // Geometry Check
        auto w = static_cast<float>(box.width);
        auto h = static_cast<float>(box.height);
        float aspect = std::max(w, h) / std::max(1.f, std::min(w, h));
        if (aspect > 50.f || std::min(w, h) < 6.f) continue;

        // Boundary Check (reject boxes entirely in padding)
        if (box.x >= resizedSize.width || box.y >= resizedSize.height) continue;

        // Expand slightly (important for game UI text edges)
        const int marginX = 2;
        const int marginY = 5;
        box.x = std::max(0, box.x - marginX);
        box.y = std::max(0, box.y - marginY);
        box.width  = std::min(scoreMap.cols - box.x, box.width  + 2 * marginX);
        box.height = std::min(scoreMap.rows - box.y, box.height + 2 * marginY);

        // ROI views
        cv::Mat scoreROI = scoreMap(box);
        cv::Mat maskROI = cv::Mat::zeros(scoreROI.size(), CV_8UC1);

        // Shift contour into ROI space
        std::vector<cv::Point> shifted;
        shifted.reserve(contour.size());
        for (const auto& p : contour) shifted.emplace_back(p.x - box.x, p.y - box.y);

        std::vector<std::vector<cv::Point>> poly = { shifted };
        cv::fillPoly(maskROI, poly, cv::Scalar(255));

        double maxScore;
        cv::minMaxLoc(scoreROI, nullptr, &maxScore);
        if (maxScore  < 0.5) continue;

        filtered.push_back(contour);
    }

    return filtered;
}

std::vector<cv::Rect> TextDetector::getBoundingBoxes(
        const std::vector<std::vector<cv::Point>>& contours,
        const cv::Mat& originalRoi,
        const cv::Size& resizedSize,
        const float scaleX,
        const float scaleY)
{

    std::vector<cv::Rect> boundingBoxes;
    boundingBoxes.reserve(contours.size());

    const cv::Rect content(0, 0, resizedSize.width, resizedSize.height);
    std::vector<cv::Rect> cores;
    cores.reserve(contours.size());
    for (const auto& contour : contours) cores.push_back(cv::boundingRect(contour) & content);

    for (size_t index = 0; index < contours.size(); ++index) {
        const auto& core = cores[index];
        if (core.empty()) continue;

        // DB predicts shrunken text regions. A fixed pixel margin clips larger
        // glyphs (e.g. kana ascenders); expand in proportion to the contour.
        const double perimeter = cv::arcLength(contours[index], true);
        const int margin = std::max(4, static_cast<int>(std::ceil(
                perimeter > 0 ? cv::contourArea(contours[index]) * 1.5 / perimeter : 0)));
        int left = std::max(0, core.x - margin);
        int top = std::max(0, core.y - margin);
        int right = std::min(content.width, core.br().x + margin);
        int bottom = std::min(content.height, core.br().y + margin);

        // Do not include an adjacent row/column when recovering glyph edges.
        // Tiny disconnected strokes inside a line are not separate neighbours.
        for (size_t otherIndex = 0; otherIndex < cores.size(); ++otherIndex) {
            if (otherIndex == index) continue;
            const auto& other = cores[otherIndex];
            if (other.empty() || (other.width * 2 < core.width && other.height * 2 < core.height)) continue;
            const int overlapX = std::min(core.br().x, other.br().x) - std::max(core.x, other.x);
            const int overlapY = std::min(core.br().y, other.br().y) - std::max(core.y, other.y);
            if (overlapX * 2 >= std::min(core.width, other.width)) {
                if (other.br().y <= core.y) top = std::max(top, (other.br().y + core.y) / 2);
                if (other.y >= core.br().y) bottom = std::min(bottom, (core.br().y + other.y) / 2);
            }
            if (overlapY * 2 >= std::min(core.height, other.height)) {
                if (other.br().x <= core.x) left = std::max(left, (other.br().x + core.x) / 2);
                if (other.x >= core.br().x) right = std::min(right, (core.br().x + other.x) / 2);
            }
        }
        const cv::Rect boundingBox(left, top, right - left, bottom - top);

        // Convert to original ROI coordinates
        cv::Rect originalBox;
        originalBox.x = static_cast<int>(static_cast<float>(boundingBox.x) * scaleX);
        originalBox.y = static_cast<int>(static_cast<float>(boundingBox.y) * scaleY);
        originalBox.width = static_cast<int>(std::ceil(static_cast<float>(boundingBox.br().x) * scaleX)) - originalBox.x;
        originalBox.height = static_cast<int>(std::ceil(static_cast<float>(boundingBox.br().y) * scaleY)) - originalBox.y;

        // Clamp inside ROI
        originalBox &= cv::Rect(0, 0, originalRoi.cols, originalRoi.rows);

        // Final validation
        if (originalBox.width <= 0 || originalBox.height <= 0) continue;

        boundingBoxes.push_back(originalBox);
    }

    return boundingBoxes;
}

std::vector<TextDetectorResult> TextDetector::formatResults(
        const cv::Mat &originalRoi,
        const std::vector<cv::Rect> &boundingBoxes)
{
    std::vector<TextDetectorResult> results;
    results.reserve(boundingBoxes.size());

    for (const cv::Rect& boundingBox : boundingBoxes) {
        // We don't need to clone, as we keep the crop for the whole matching process
        cv::Mat crop = originalRoi(boundingBox);

        // A single upright digit or CJK glyph is often taller than it is wide.
        // Box aspect alone is not evidence that the text was drawn vertically.

        results.emplace_back(boundingBox, crop);
    }

    return results;
}
