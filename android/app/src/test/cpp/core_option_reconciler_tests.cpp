#include "CoreOptionReconciler.hpp"

#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

namespace {

unsigned g_checks = 0;

void require(bool condition, const char *message) {
    ++g_checks;
    if (!condition) {
        std::cerr << "FAIL [" << g_checks << "]: " << message << '\n';
        std::exit(1);
    }
}

} // namespace

int main() {
    using brum::core::OptionChoice;
    using brum::core::ReconcileResult;
    using brum::core::parseLeadingScaleMultiplier;
    using brum::core::parseLegacyChoices;
    using brum::core::reconcileCoreOptionValue;

    // 1. parseLegacyChoices parsing
    {
        const auto parsed = parseLegacyChoices("Internal EFB Scale; 1|2|3|4");
        require(parsed.size() == 4, "parseLegacyChoices should split 4 pipe values");
        require(parsed[0].value == "1" && parsed[0].label == "1", "choice 0 should preserve value and label");
        require(parsed[3].value == "4" && parsed[3].label == "4", "choice 3 should match '4'");

        const auto bare = parseLegacyChoices("1x (640x528)|2x (1280x1056)");
        require(bare.size() == 2 && bare[1].value == "2x (1280x1056)",
                "parseLegacyChoices without '; ' should parse entire string");

        const auto single = parseLegacyChoices("Only One; single_val");
        require(single.size() == 1 && single[0].value == "single_val",
                "parseLegacyChoices should handle single choice");

        require(parseLegacyChoices("").empty(), "empty legacy definition should produce empty vector");
        require(parseLegacyChoices("Empty Choices; ").empty(), "definition with empty choices should produce empty vector");
    }

    // 2. parseLeadingScaleMultiplier positive & negative cases
    {
        require(parseLeadingScaleMultiplier("1") == 1, "numeric '1' should parse as 1");
        require(parseLeadingScaleMultiplier("2") == 2, "numeric '2' should parse as 2");
        require(parseLeadingScaleMultiplier("  3  ") == 3, "trimmed '3' should parse as 3");
        require(parseLeadingScaleMultiplier("2x Native") == 2, "'2x Native' should parse as 2");
        require(parseLeadingScaleMultiplier("x2 (1280 x 528)") == 2, "'x2 (1280 x 528)' should parse as 2");
        require(parseLeadingScaleMultiplier("X3 (1920x1584)") == 3, "'X3 (1920x1584)' should parse as 3");
        require(parseLeadingScaleMultiplier("3x (1920x1584)") == 3, "'3x (1920x1584)' should parse as 3");
        require(parseLeadingScaleMultiplier("8x") == 8, "'8x' upper bound should parse as 8");

        require(parseLeadingScaleMultiplier("") == 0, "empty string is not a scale");
        require(parseLeadingScaleMultiplier("   ") == 0, "whitespace is not a scale");
        require(parseLeadingScaleMultiplier("x") == 0, "bare 'x' is not a scale");
        require(parseLeadingScaleMultiplier("0") == 0, "'0' is out of 1..8 range");
        require(parseLeadingScaleMultiplier("9") == 0, "'9' is out of 1..8 range");
        require(parseLeadingScaleMultiplier("-2") == 0, "negative '-2' must not parse as scale");
        require(parseLeadingScaleMultiplier("-2x") == 0, "negative '-2x' must not parse as scale");
        require(parseLeadingScaleMultiplier("480x272") == 0, "resolution '480x272' must not parse as 1..8 scale");
        require(parseLeadingScaleMultiplier("2.5x") == 0, "decimal '2.5x' must not parse as scale");
        require(parseLeadingScaleMultiplier("2nd") == 0, "ordinal '2nd' must not parse as scale");
        require(parseLeadingScaleMultiplier("auto") == 0, "'auto' must not parse as scale");
    }

    // 3. Exact value preservation & label mapping
    {
        const std::vector<OptionChoice> dolphinNumeric{
            {"1", "1x (640x528)"},
            {"2", "2x (1280x1056)"},
            {"3", "3x (1920x1584)"}
        };
        const ReconcileResult exact = reconcileCoreOptionValue("dolphin_efb_scale", "2", dolphinNumeric);
        require(exact.applied == "2" && exact.matchedCatalog && !exact.changed,
                "exact value '2' must stay '2' without change");

        const ReconcileResult labelMatch = reconcileCoreOptionValue("dolphin_efb_scale", "2x (1280x1056)", dolphinNumeric);
        require(labelMatch.applied == "2" && labelMatch.matchedCatalog && labelMatch.changed,
                "exact label '2x (1280x1056)' should reconcile to value '2'");

        const ReconcileResult xPrefix = reconcileCoreOptionValue("dolphin_efb_scale", "x2 (1280 x 528)", dolphinNumeric);
        require(xPrefix.applied == "2" && xPrefix.matchedCatalog && xPrefix.changed,
                "'x2 (1280 x 528)' should reconcile to numeric Dolphin '2'");
    }

    // 4. Dolphin numeric <-> legacy catalog format
    {
        const std::vector<OptionChoice> dolphinLegacy = parseLegacyChoices(
            "Internal Resolution; 1x (640x528)|2x (1280x1056)|3x (1920x1584)");
        const ReconcileResult numToLegacy = reconcileCoreOptionValue("dolphin_efb_scale", "2", dolphinLegacy);
        require(numToLegacy.applied == "2x (1280x1056)" && numToLegacy.matchedCatalog && numToLegacy.changed,
                "numeric '2' should reconcile to legacy '2x (1280x1056)' when core expects legacy format");

        const ReconcileResult xToLegacy = reconcileCoreOptionValue("dolphin_efb_scale", "x3 (1920 x 1584)", dolphinLegacy);
        require(xToLegacy.applied == "3x (1920x1584)" && xToLegacy.matchedCatalog && xToLegacy.changed,
                "'x3 (1920 x 1584)' should reconcile to '3x (1920x1584)'");
    }

    // 5. Citra / Azahar 3DS reconciliation
    {
        const std::vector<OptionChoice> azaharCatalog{
            {"1", "1x Native"},
            {"2", "2x Native"},
            {"3", "3x Native"}
        };
        const ReconcileResult azExact = reconcileCoreOptionValue("citra_resolution_factor", "2", azaharCatalog);
        require(azExact.applied == "2" && azExact.matchedCatalog && !azExact.changed,
                "Azahar numeric '2' should preserve exact match");

        const ReconcileResult azLabel = reconcileCoreOptionValue("citra_resolution_factor", "2x Native", azaharCatalog);
        require(azLabel.applied == "2" && azLabel.matchedCatalog && azLabel.changed,
                "Azahar '2x Native' label should map to '2'");

        const std::vector<OptionChoice> citraLegacy{
            {"1x Native", ""},
            {"2x Native", ""},
            {"3x Native", ""}
        };
        const ReconcileResult citraNum = reconcileCoreOptionValue("citra2018_resolution_factor", "3", citraLegacy);
        require(citraNum.applied == "3x Native" && citraNum.matchedCatalog && citraNum.changed,
                "Citra2018 numeric '3' should reconcile to '3x Native'");
    }

    // 6. Non-scale / unknown / invalid preservation
    {
        const std::vector<OptionChoice> ppssppCatalog{
            {"480x272", "1x PSP"},
            {"960x544", "2x PSP"}
        };
        const ReconcileResult pspExact = reconcileCoreOptionValue("ppsspp_internal_resolution", "960x544", ppssppCatalog);
        require(pspExact.applied == "960x544" && pspExact.matchedCatalog && !pspExact.changed,
                "PPSSPP resolution exact value should match catalog");

        const ReconcileResult nonScale = reconcileCoreOptionValue("ppsspp_internal_resolution", "2", ppssppCatalog);
        require(nonScale.applied == "2" && !nonScale.matchedCatalog && !nonScale.changed,
                "non-scale option key must not apply leading-scale fuzzy matching");

        const std::vector<OptionChoice> dolphinNumeric{{"1", ""}, {"2", ""}};
        const ReconcileResult customVal = reconcileCoreOptionValue("dolphin_cpu_core", "CustomCore", {{"JIT64", ""}, {"Interpreter", ""}});
        require(customVal.applied == "CustomCore" && !customVal.matchedCatalog && !customVal.changed,
                "non-matching custom option value must be preserved untouched");

        const ReconcileResult invalidNeg = reconcileCoreOptionValue("dolphin_efb_scale", "-2", dolphinNumeric);
        require(invalidNeg.applied == "-2" && !invalidNeg.matchedCatalog && !invalidNeg.changed,
                "negative string '-2' must not be misparsed as scale 2");

        const ReconcileResult emptyCatalog = reconcileCoreOptionValue("dolphin_efb_scale", "2", {});
        require(emptyCatalog.applied == "2" && !emptyCatalog.matchedCatalog && !emptyCatalog.changed,
                "empty catalog must preserve requested value untouched");
    }

    std::cout << "core_option_reconciler_tests PASS checks=" << g_checks << '\n';
    return 0;
}
