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
#include <cctype>
#include <algorithm>
#include <limits>
#include <cmath>

#include "text_matcher.hpp"
#include "../../../logs/log.h"
#include "../../../utils/roi.h"

using namespace zidonghua;

bool TextMatcher::init(const std::string& detectionModelPath, const std::map<std::string, std::string>& recognitionModels) {
    // Number conditions request LATIN in the engine. Never let another loaded
    // alphabet (or std::map ordering) silently select a different recognizer.
    numberRecognitionModelId = recognitionModels.count("LATIN") ? "LATIN" : "";
    return textLocator->init(detectionModelPath) && textRecognizer->init(recognitionModels);
}

bool TextMatcher::isInitialized() const {
    return textLocator->isInitialized && textRecognizer->isInitialized;
}

void TextMatcher::clearResults() {
    currentMatchingResult.reset();
}

TextMatchingResult* TextMatcher::matchText(
        const ScreenImage& screenImage,
        const std::string& conditionText,
        const std::string& recognitionModelId,
        const cv::Rect& detectionArea,
        int threshold)
{
    clearResults();

    if (!isInitialized() || !isRoiValidForMatching(screenImage.getRoi(), detectionArea)) {
        LOGE("TextMatcher", "Can't match text, invalid state or detection area");
        return &currentMatchingResult;
    }

    // Recognize the text in the regions detected
    std::vector<TextDetectorResult> uprightResults;
    auto recognizerResults = recognizeText(screenImage, detectionArea, recognitionModelId, false, false, false, &uprightResults);

    auto matchResults = [&](std::vector<TextRecognizerResult> recognizerResults) {
    // Parse results and find matching candidate, if any
    for (const auto& recognizerResult: recognizerResults) {
        float score = bestSubstringSimilarity(recognizerResult.text, conditionText, threshold / 100.f) * 100;
        LOGD("TextMatcher", "Score=%f", score);

        if (score < currentMatchingResult.getResultConfidence()) continue;

        currentMatchingResult.updateResults(detectionArea, recognizerResult.boundingBox, score);
        if ((int) score >= threshold) {
            currentMatchingResult.markResultAsDetected();
            break;
        }
    }

    // A visible phrase can be split into several OCR boxes. Only join adjacent
    // boxes on the same line, in reading order, after single-box matching fails.
    // Keeping the gap bounded prevents unrelated columns from forming a phrase.
    if (!currentMatchingResult.isDetected() && recognizerResults.size() > 1) {
        std::sort(recognizerResults.begin(), recognizerResults.end(), [](const auto& a, const auto& b) {
            return a.boundingBox.x < b.boundingBox.x;
        });
        const bool addSpaces = conditionText.find(' ') != std::string::npos;
        for (size_t start = 0; start < recognizerResults.size(); ++start) {
            const auto& first = recognizerResults[start];
            if (first.text.empty()) continue;
            auto bounds = first.boundingBox;
            auto previous = bounds;
            std::string phrase = first.text;
            for (size_t next = start + 1; next < recognizerResults.size(); ++next) {
                const auto& word = recognizerResults[next];
                const auto& box = word.boundingBox;
                const int overlap = std::min(first.boundingBox.br().y, box.br().y)
                    - std::max(first.boundingBox.y, box.y);
                if (word.text.empty() || overlap * 2 < std::min(first.boundingBox.height, box.height)) continue;
                const int gap = box.x - previous.br().x;
                if (gap < 0) continue;
                if (gap > 2 * std::max(previous.height, box.height)) break;
                if (addSpaces) phrase += ' ';
                phrase += word.text;
                bounds |= box;
                previous = box;
                const float score = bestSubstringSimilarity(phrase, conditionText, threshold / 100.f) * 100;
                if (score >= currentMatchingResult.getResultConfidence()) {
                    currentMatchingResult.updateResults(detectionArea, bounds, score);
                    if (static_cast<int>(score) >= threshold) {
                        currentMatchingResult.markResultAsDetected();
                        return &currentMatchingResult;
                    }
                }
                if (phrase.size() > conditionText.size() + 4) break;
            }
        }
    }

    return &currentMatchingResult;
    };
    matchResults(std::move(recognizerResults));
    if (!currentMatchingResult.isDetected() && (detectionArea.width > 960 || detectionArea.height > 960))
        matchResults(recognizeText(screenImage, detectionArea, recognitionModelId, true, false, false, &uprightResults));
    if (!currentMatchingResult.isDetected() && (std::max(detectionArea.width, detectionArea.height) <= 960 ||
            std::min(detectionArea.width, detectionArea.height) < 96))
        matchResults(recognizeText(screenImage, detectionArea, recognitionModelId, false, true));
    // Preserve sideways text support, after upright matching, without rotating single digits in number detection.
    if (!currentMatchingResult.isDetected())
        matchResults(recognizeText(screenImage, detectionArea, recognitionModelId, false, false, true, &uprightResults));
    return &currentMatchingResult;
}

TextMatchingResult* TextMatcher::matchNumber(
        const ScreenImage& screenImage,
        const cv::Rect& detectionArea,
        int threshold,
        NumberFormat numberFormat
) {
    clearResults();

    if (!isInitialized() || !isRoiValidForMatching(screenImage.getRoi(), detectionArea)) {
        LOGE("TextMatcher", "Can't match number, invalid state or detection area");
        return &currentMatchingResult;
    }

    if (numberRecognitionModelId.empty()) {
        LOGE("TextMatcher", "Can't match number, no recognition model available");
        return &currentMatchingResult;
    }

    // Recognize the text in the detectionArea
    auto recognizerResults = recognizeText(screenImage, detectionArea, numberRecognitionModelId);

    auto matchResults = [&](std::vector<TextRecognizerResult> recognizerResults) {
    // OCR can split a decimal into "12345" and ".67". Choosing the most
    // confident box alone silently changes its value to 12345. Reassemble only
    // touching numeric fragments linked by punctuation/signs on the same line;
    // two independent integer boxes must remain separate candidates.
    std::sort(recognizerResults.begin(), recognizerResults.end(), [](const auto& a, const auto& b) {
        return a.boundingBox.x < b.boundingBox.x;
    });
    std::vector<TextRecognizerResult> numbers;
    for (const auto& fragment : recognizerResults) {
        if (fragment.text.empty()) continue;
        bool joined = false;
        for (auto candidate = numbers.rbegin(); candidate != numbers.rend(); ++candidate) {
            if (candidate->text.empty()) continue;
            const auto& a = candidate->boundingBox;
            const auto& b = fragment.boundingBox;
            const int overlap = std::min(a.br().y, b.br().y) - std::max(a.y, b.y);
            const int gap = b.x - a.br().x;
            if (overlap * 2 < std::min(a.height, b.height) || gap < 0 ||
                gap * 4 > 3 * std::min(a.height, b.height)) continue;
            const char left = candidate->text.back(), right = fragment.text.front();
            const bool connector = right == '.' || right == ',' || left == '.' || left == ',' ||
                candidate->text == "-" || candidate->text == "+";
            if (!connector) continue;
            const std::string combined = candidate->text + fragment.text;
            if (!isNumber(combined)) continue;
            candidate->text = combined;
            candidate->boundingBox |= b;
            candidate->confidence = std::min(candidate->confidence, fragment.confidence);
            joined = true;
            break;
        }
        if (!joined) numbers.push_back(fragment);
    }

    // Parse results and find matching candidate, if any
    for (const auto& recognizerResult: numbers) {
        if (!isNumber(recognizerResult.text)) continue;

        float score = recognizerResult.confidence * 100;
        auto recognizedNumber = stringToDouble(recognizerResult.text, numberFormat);
        // A failed parse is not a detected number, even at a zero confidence threshold.
        if (recognizedNumber == std::numeric_limits<double>::lowest()) continue;
        LOGD("TextMatcher", "Score=%f", score);

        // Score is below the best confidence, skip
        if (score < currentMatchingResult.getResultConfidence()) continue;

        currentMatchingResult.updateResults(
                detectionArea,
                recognizerResult.boundingBox,
                score,
                recognizedNumber);

        if ((int) score >= threshold) {
            currentMatchingResult.markResultAsDetected();
        }
    }

    return &currentMatchingResult;
    };
    matchResults(std::move(recognizerResults));
    if (!currentMatchingResult.isDetected() && (detectionArea.width > 960 || detectionArea.height > 960))
        matchResults(recognizeText(screenImage, detectionArea, numberRecognitionModelId, true));
    if (!currentMatchingResult.isDetected() && (std::max(detectionArea.width, detectionArea.height) <= 960 ||
            std::min(detectionArea.width, detectionArea.height) < 96))
        matchResults(recognizeText(screenImage, detectionArea, numberRecognitionModelId, false, true));
    return &currentMatchingResult;
}

bool TextMatcher::isRoiValidForMatching(const cv::Rect& screenRoi, const cv::Rect& roi) {
    if (roi.width <= 0 || roi.height <= 0 || !isRoiContainsOrEquals(screenRoi, roi)) {
        LOGD("TextMatcher", "Can't detect text, detection area (x=%d, y=%d, w=%d, h=%d) is not contained in screen (w=%d, h=%d)",
             roi.x, roi.y, roi.width, roi.height,
             screenRoi.width, screenRoi.height);
        return false;
    }

    return true;
}

std::vector<TextRecognizerResult> TextMatcher::recognizeText(
        const ScreenImage& screenImage,
        const cv::Rect& detectionArea,
        const std::string& recognitionModelId,
    bool detailed, bool withContext, bool rotateTall, std::vector<TextDetectorResult>* uprightResults
) {
    if (rotateTall && uprightResults)
        return textRecognizer->recognizeText(recognitionModelId, *uprightResults, true);

    // Get the region of interest within the screen image and convert to RGB
    cv::Mat screenCrop = screenImage.cropColor(detectionArea);
    cv::Mat rgbScreenCrop;
    cv::cvtColor(screenCrop, rgbScreenCrop, cv::COLOR_RGBA2RGB);
    if (rgbScreenCrop.empty()) {
        LOGE("TextMatcher", "Can't get rgb screen crop");
        return {};
    }

    // Find all regions containing text within the screen crop
    auto detectorResults = withContext
            ? textLocator->detectTextWithContext(rgbScreenCrop, detailed ? 2560 : 960)
            : textLocator->detectText(rgbScreenCrop, detailed ? 2560 : 960);

    if (uprightResults) *uprightResults = detectorResults;

    // Recognize the text in the regions detected
    return textRecognizer->recognizeText(recognitionModelId, detectorResults, rotateTall);
}

namespace {
std::u32string normalizedText(const std::string& value) {
    std::u32string result;
    for (size_t offset = 0; offset < value.size();) {
        const auto first = static_cast<unsigned char>(value[offset++]);
        char32_t cp = first;
        int remaining = 0;
        if ((first & 0xE0) == 0xC0) { cp = first & 0x1F; remaining = 1; }
        else if ((first & 0xF0) == 0xE0) { cp = first & 0x0F; remaining = 2; }
        else if ((first & 0xF8) == 0xF0) { cp = first & 0x07; remaining = 3; }
        else if (first >= 0x80) { result += U'\uFFFD'; continue; }
        bool valid = offset + remaining <= value.size();
        while (remaining-- > 0 && valid) {
            const auto next = static_cast<unsigned char>(value[offset]);
            if ((next & 0xC0) != 0x80) { valid = false; break; }
            ++offset; cp = (cp << 6) | (next & 0x3F);
        }
        if (!valid || cp > 0x10FFFF || (cp >= 0xD800 && cp <= 0xDFFF)) { result += U'\uFFFD'; continue; }
        if (cp == U' ' || cp == U'\t' || cp == U'\n' || cp == U'\r' || cp == 0xA0 || cp == 0x3000 ||
            (cp >= 0x2000 && cp <= 0x200A) || cp == 0x202F) continue;
        if (cp >= U'A' && cp <= U'Z') cp += U'a' - U'A';
        result += cp;
    }
    return result;
}
float textSimilarity(const std::u32string& recognized, const std::u32string& target, float minimum,
    std::vector<int>& before, std::vector<int>& previous, std::vector<int>& current) {
    if (recognized.empty() || target.empty()) return 0.f;
    const int n = recognized.size(), m = target.size(), length = std::max(n, m);
    const int allowed = static_cast<int>(std::floor((1.f - minimum) * length + 1e-5f));
    if (std::abs(n - m) > allowed) return 0.f;
    before.resize(m + 1); previous.resize(m + 1); current.resize(m + 1);
    for (int j = 0; j <= m; ++j) previous[j] = j;
    for (int i = 1; i <= n; ++i) {
        current[0] = i;
        int rowMinimum = i;
        for (int j = 1; j <= m; ++j) {
            int edit = std::min({previous[j] + 1, current[j - 1] + 1,
                previous[j - 1] + (recognized[i - 1] == target[j - 1] ? 0 : 1)});
            if (i > 1 && j > 1 && recognized[i - 1] == target[j - 2] && recognized[i - 2] == target[j - 1])
                edit = std::min(edit, before[j - 2] + 1);
            current[j] = edit; rowMinimum = std::min(rowMinimum, edit);
        }
        if (rowMinimum > allowed) return 0.f;
        std::swap(before, previous); std::swap(previous, current);
    }
    return std::max(0.f, 1.f - static_cast<float>(previous[m]) / length);
}
}

float TextMatcher::bestSubstringSimilarity(const std::string& recognizedValue, const std::string& targetValue, float minSimilarity) {
    const auto recognized = normalizedText(recognizedValue), target = normalizedText(targetValue);
    if (recognized.empty() || target.empty()) return 0.f;
    if (recognized.find(target) != std::u32string::npos) return 1.f;
    const int targetLength = target.size(), recognizedLength = recognized.size();
    if (recognizedLength <= targetLength + 2) return textSimilarity(recognized, target, minSimilarity, comparisonPrevPrevRow, comparisonPrevRow, comparisonCurrRow);
    float best = 0.f;
    for (int width = std::max(1, targetLength - 2); width <= std::min(recognizedLength, targetLength + 4); ++width)
        for (int start = 0; start <= recognizedLength - width; ++start) {
            best = std::max(best, textSimilarity(recognized.substr(start, width), target, minSimilarity, comparisonPrevPrevRow, comparisonPrevRow, comparisonCurrRow));
            if (best >= .95f) return best;
        }
    return best;
}

float TextMatcher::similarity(const std::string& recognized, const std::string& target, float minSimilarity) {
    return textSimilarity(normalizedText(recognized), normalizedText(target), minSimilarity, comparisonPrevPrevRow, comparisonPrevRow, comparisonCurrRow);
}

bool TextMatcher::isNumber(const std::string& text) {
    if (text.empty()) return false;

    bool hasDigit = false;
    for (char c : text) {
        if (std::isdigit(static_cast<unsigned char>(c))) {
            hasDigit = true;
            continue;
        }

        if (c == '.' || c == ',' || c == ' ' || c == '-' || c == '+') continue;

        return false;
    }

    return hasDigit;
}

double TextMatcher::stringToDouble(const std::string& text, NumberFormat format) {
    std::string s = text;
    // Remove spaces
    s.erase(std::remove(s.begin(), s.end(), ' '), s.end());

    char decimalSep;
    char thousandsSep;

    if (format == NumberFormat::DOT_DECIMAL) {
        decimalSep   = '.';
        thousandsSep = ',';
    } else if (format == NumberFormat::COMMA_DECIMAL) {
        decimalSep   = ',';
        thousandsSep = '.';
    } else {
        // AUTO: infer from structure.
        // If both separators are present, the last one is the decimal separator.
        size_t lastDot   = s.rfind('.');
        size_t lastComma = s.rfind(',');

        if (lastDot != std::string::npos && lastComma != std::string::npos) {
            decimalSep   = (lastDot > lastComma) ? '.' : ',';
            thousandsSep = (lastDot > lastComma) ? ',' : '.';
        } else if (lastComma != std::string::npos) {
            // Only a comma: thousands separator if exactly 3 digits follow it, else decimal.
            size_t digitsAfterComma = s.size() - lastComma - 1;
            if (digitsAfterComma == 3 && lastComma > 0) {
                decimalSep   = '.';
                thousandsSep = ',';
            } else {
                decimalSep   = ',';
                thousandsSep = '.';
            }
        } else {
            // Only a dot (or none): treat dot as decimal separator.
            decimalSep   = '.';
            thousandsSep = ',';
        }
    }

    // Strip thousands separators, then normalise decimal separator to '.'.
    std::string sanitized;
    sanitized.reserve(s.size());
    for (char c : s) {
        if (c == thousandsSep) continue;
        sanitized += (c == decimalSep) ? '.' : c;
    }

    try {
        size_t consumed = 0;
        const auto value = std::stod(sanitized, &consumed);
        if (consumed != sanitized.size() || !std::isfinite(value)) {
            return std::numeric_limits<double>::lowest();
        }
        return value;
    } catch (...) {
        return std::numeric_limits<double>::lowest();
    }
}
