#pragma once

#include <algorithm>
#include <cctype>
#include <string>
#include <vector>

namespace brum::core {

struct OptionChoice {
    std::string value;
    std::string label;
};

struct ReconcileResult {
    std::string applied;
    bool matchedCatalog = false;
    bool changed = false;
};

/** Parses Libretro SET_VARIABLES definitions ("Description; val1|val2|val3"). */
inline std::vector<OptionChoice> parseLegacyChoices(const std::string &definition) {
    std::vector<OptionChoice> result;
    if (definition.empty()) return result;

    const std::size_t separator = definition.find("; ");
    const std::string choices =
        separator == std::string::npos ? definition : definition.substr(separator + 2);
    if (choices.empty()) return result;

    std::size_t start = 0;
    while (start <= choices.size()) {
        const std::size_t pipe = choices.find('|', start);
        const std::string token = pipe == std::string::npos
            ? choices.substr(start)
            : choices.substr(start, pipe - start);
        if (!token.empty()) {
            result.push_back(OptionChoice{token, token});
        }
        if (pipe == std::string::npos) break;
        start = pipe + 1;
    }
    return result;
}

/** Extracts a leading 1..8 scale multiplier ("2", "2x Native", "x2 (1280 x 528)"), or 0. */
inline int parseLeadingScaleMultiplier(const std::string &text) {
    std::size_t i = 0;
    const std::size_t n = text.size();
    while (i < n && std::isspace(static_cast<unsigned char>(text[i])) != 0) {
        ++i;
    }
    if (i < n && (text[i] == 'x' || text[i] == 'X')) {
        ++i;
    }
    if (i >= n || std::isdigit(static_cast<unsigned char>(text[i])) == 0) {
        return 0;
    }

    int value = 0;
    while (i < n && std::isdigit(static_cast<unsigned char>(text[i])) != 0) {
        if (value > 8) return 0;
        value = value * 10 + (text[i] - '0');
        ++i;
    }
    if (value < 1 || value > 8) return 0;

    if (i < n) {
        const unsigned char next = static_cast<unsigned char>(text[i]);
        if (std::isspace(next) == 0 && next != 'x' && next != 'X') {
            return 0;
        }
    }
    return value;
}

inline bool isScaleOptionKey(const std::string &key) {
    return key == "dolphin_efb_scale" ||
           key == "citra_resolution_factor" ||
           key == "citra2018_resolution_factor";
}

/** Reconciles a requested core option value against the core's declared choice catalog. */
inline ReconcileResult reconcileCoreOptionValue(const std::string &key,
                                                const std::string &requested,
                                                const std::vector<OptionChoice> &choices) {
    if (choices.empty() || requested.empty()) {
        return ReconcileResult{requested, false, false};
    }

    for (const auto &choice : choices) {
        if (choice.value == requested) {
            return ReconcileResult{requested, true, false};
        }
    }

    for (const auto &choice : choices) {
        if (!choice.value.empty() && !choice.label.empty() && choice.label == requested) {
            return ReconcileResult{choice.value, true, choice.value != requested};
        }
    }

    if (isScaleOptionKey(key)) {
        const int reqScale = parseLeadingScaleMultiplier(requested);
        if (reqScale > 0) {
            for (const auto &choice : choices) {
                if (choice.value.empty()) continue;
                if (parseLeadingScaleMultiplier(choice.value) == reqScale ||
                    (!choice.label.empty() && parseLeadingScaleMultiplier(choice.label) == reqScale)) {
                    return ReconcileResult{choice.value, true, choice.value != requested};
                }
            }
        }
    }

    return ReconcileResult{requested, false, false};
}

} // namespace brum::core
