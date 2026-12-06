package com.brumclassics.mobile.emulation;

import java.util.List;
import java.util.Map;

public final class GraphicsResolutionPackTest {
    public static void main(String[] args) {
        List<GraphicsResolutionRules.CatalogEntry> catalog = GraphicsResolutionRules.catalog();
        if (catalog.size() < 32) {
            throw new AssertionError("Catálogo gráfico deve cobrir todos os consoles (atual=" + catalog.size() + ")");
        }

        GraphicsResolutionRules.Settings autoSettings = new GraphicsResolutionRules.Settings();
        GraphicsResolutionRules.ResolvedConfig pspHigh = GraphicsResolutionRules.resolve(autoSettings, "psp", GraphicsResolutionRules.TIER_HIGH);
        if (!"1440x816".equals(pspHigh.coreVariables.get("ppsspp_internal_resolution")) || pspHigh.internalMultiplier != 3) {
            throw new AssertionError("PSP em tier alto deveria renderizar em 3x (1440x816)");
        }
        if (!pspHigh.preserveAspectRatio) {
            throw new AssertionError("Proporção original do PSP deve ser preservada");
        }
        if (!"Balanced".equals(pspHigh.coreVariables.get("ppsspp_lower_resolution_for_effects"))) {
            throw new AssertionError("Anti-ghosting PSP em >1x deveria ser Balanced");
        }
        if (!"8x".equals(pspHigh.coreVariables.get("ppsspp_texture_anisotropic_filtering"))) {
            throw new AssertionError("AF PSP em tier alto deveria ser 8x");
        }
        if (!"disabled".equals(pspHigh.coreVariables.get("ppsspp_texture_replacement"))) {
            throw new AssertionError("Sem pacote ativo, texture_replacement deve ficar disabled");
        }

        GraphicsResolutionRules.ResolvedConfig pspLow = GraphicsResolutionRules.resolve(autoSettings, "psp", GraphicsResolutionRules.TIER_LOW);
        if (!"480x272".equals(pspLow.coreVariables.get("ppsspp_internal_resolution")) || pspLow.internalMultiplier != 1) {
            throw new AssertionError("PSP em tier baixo deveria recuar com segurança para 1x (480x272)");
        }
        if (!"disabled".equals(pspLow.coreVariables.get("ppsspp_lower_resolution_for_effects"))) {
            throw new AssertionError("Anti-ghosting PSP em 1x deveria ser disabled");
        }
        if (!"4x".equals(pspLow.coreVariables.get("ppsspp_texture_anisotropic_filtering"))) {
            throw new AssertionError("AF PSP em tier baixo deveria ser 4x");
        }

        // Android keeps maxMultiplier=4 for PSP
        GraphicsResolutionRules.Settings psp4xSettings = new GraphicsResolutionRules.Settings();
        psp4xSettings.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
        psp4xSettings.globalMultiplier = 4;
        GraphicsResolutionRules.ResolvedConfig psp4x = GraphicsResolutionRules.resolve(psp4xSettings, "psp", GraphicsResolutionRules.TIER_HIGH, true);
        if (psp4x.internalMultiplier != 4 || !"1920x1088".equals(psp4x.coreVariables.get("ppsspp_internal_resolution"))) {
            throw new AssertionError("Android PSP deveria preservar maxMultiplier = 4 (1920x1088)");
        }
        if (!psp4x.pspTexturePackActive || !"enabled".equals(psp4x.coreVariables.get("ppsspp_texture_replacement"))
                || !"1".equals(psp4x.coreVariables.get("ppsspp_texture_scaling_level"))
                || !"disabled".equals(psp4x.coreVariables.get("ppsspp_texture_deposterize"))) {
            throw new AssertionError("Pacote de texturas PSP ativo deveria habilitar texture_replacement e desativar upscaler/deposterize");
        }

        GraphicsResolutionRules.ResolvedConfig gbaAuto = GraphicsResolutionRules.resolve(autoSettings, "gba", GraphicsResolutionRules.TIER_HIGH);
        if (gbaAuto.is3D || gbaAuto.internalMultiplier != 1 || !gbaAuto.integerScalingEnabled || !gbaAuto.preserveAspectRatio) {
            throw new AssertionError("2D portátil (GBA) deve manter 1x interno + integer scale + aspect ratio");
        }

        GraphicsResolutionRules.Settings enhanced = new GraphicsResolutionRules.Settings();
        enhanced.profile = GraphicsResolutionRules.PROFILE_ENHANCED;
        GraphicsResolutionRules.ResolvedConfig snesEnhanced = GraphicsResolutionRules.resolve(enhanced, "sfc", GraphicsResolutionRules.TIER_MEDIUM);
        if (!"snes".equals(snesEnhanced.systemId) || !GraphicsResolutionRules.FILTER_CRT_SCANLINES.equals(snesEnhanced.videoFilterMode) || !snesEnhanced.integerScalingEnabled) {
            throw new AssertionError("SNES enhanced deve habilitar CRT Scanlines + integer scale");
        }
        GraphicsResolutionRules.ResolvedConfig gbcEnhanced = GraphicsResolutionRules.resolve(enhanced, "gbc", GraphicsResolutionRules.TIER_MEDIUM);
        if (!GraphicsResolutionRules.FILTER_LCD_GRID.equals(gbcEnhanced.videoFilterMode)) {
            throw new AssertionError("Portátil 2D enhanced deve usar grade LCD sutil");
        }
        GraphicsResolutionRules.ResolvedConfig pspEnhanced = GraphicsResolutionRules.resolve(enhanced, "psp", GraphicsResolutionRules.TIER_HIGH);
        if (!"2".equals(pspEnhanced.coreVariables.get("ppsspp_texture_scaling_level"))
                || !"enabled".equals(pspEnhanced.coreVariables.get("ppsspp_texture_deposterize"))) {
            throw new AssertionError("PSP enhanced sem pacote HD deveria usar upscaler 2x + deposterize enabled");
        }

        // 3DS Azahar citra_resolution_factor bug fix ("1", "2") while preserving citra2018_resolution_factor ("1x Native", "2x Native")
        GraphicsResolutionRules.Settings original = new GraphicsResolutionRules.Settings();
        original.profile = GraphicsResolutionRules.PROFILE_ORIGINAL;
        for (String sys3ds : new String[] { "3ds", "n3ds" }) {
            GraphicsResolutionRules.ResolvedConfig n3dsOrig = GraphicsResolutionRules.resolve(original, sys3ds, GraphicsResolutionRules.TIER_HIGH);
            if (!"3ds".equals(n3dsOrig.systemId)
                    || n3dsOrig.internalMultiplier != 1
                    || !"1".equals(n3dsOrig.coreVariables.get("citra_resolution_factor"))
                    || !"1x Native".equals(n3dsOrig.coreVariables.get("citra2018_resolution_factor"))
                    || !GraphicsResolutionRules.FILTER_NONE.equals(n3dsOrig.videoFilterMode)) {
                throw new AssertionError("Original 3DS (" + sys3ds + ") deve usar citra_resolution_factor=1 e citra2018_resolution_factor=1x Native sem filtros");
            }
            GraphicsResolutionRules.ResolvedConfig n3dsAutoHigh = GraphicsResolutionRules.resolve(autoSettings, sys3ds, GraphicsResolutionRules.TIER_HIGH);
            if (!"3ds".equals(n3dsAutoHigh.systemId)
                    || n3dsAutoHigh.internalMultiplier != 2
                    || !"2".equals(n3dsAutoHigh.coreVariables.get("citra_resolution_factor"))
                    || !"2x Native".equals(n3dsAutoHigh.coreVariables.get("citra2018_resolution_factor"))) {
                throw new AssertionError("Automatic 3DS (" + sys3ds + ") em tier alto deve emitir citra_resolution_factor=2 e citra2018_resolution_factor=2x Native");
            }
            GraphicsResolutionRules.ResolvedConfig n3dsEnhanced = GraphicsResolutionRules.resolve(enhanced, sys3ds, GraphicsResolutionRules.TIER_HIGH);
            if (!"3ds".equals(n3dsEnhanced.systemId)
                    || n3dsEnhanced.internalMultiplier != 2
                    || !"2".equals(n3dsEnhanced.coreVariables.get("citra_resolution_factor"))
                    || !"2x Native".equals(n3dsEnhanced.coreVariables.get("citra2018_resolution_factor"))) {
                throw new AssertionError("3DS (" + sys3ds + ") 2x deve emitir citra_resolution_factor=2 e citra2018_resolution_factor=2x Native");
            }
            GraphicsResolutionRules.Settings custom3ds = new GraphicsResolutionRules.Settings();
            custom3ds.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
            custom3ds.globalMultiplier = 3;
            GraphicsResolutionRules.ResolvedConfig n3dsCustom = GraphicsResolutionRules.resolve(custom3ds, sys3ds, GraphicsResolutionRules.TIER_HIGH);
            if (!"3ds".equals(n3dsCustom.systemId)
                    || n3dsCustom.internalMultiplier != 3
                    || !"3".equals(n3dsCustom.coreVariables.get("citra_resolution_factor"))
                    || !"3x Native".equals(n3dsCustom.coreVariables.get("citra2018_resolution_factor"))) {
                throw new AssertionError("3DS (" + sys3ds + ") custom 3x deve emitir citra_resolution_factor=3 e citra2018_resolution_factor=3x Native");
            }
        }

        // Dolphin (GameCube / gc / Wii) numeric efb scale + scaled copy + copy filter parity
        for (String dolphinSys : new String[] { "gamecube", "gc", "wii" }) {
            String expectedCanonical = "wii".equals(dolphinSys) ? "wii" : "gamecube";
            GraphicsResolutionRules.ResolvedConfig dolphinOrig = GraphicsResolutionRules.resolve(original, dolphinSys, GraphicsResolutionRules.TIER_HIGH);
            if (!expectedCanonical.equals(dolphinOrig.systemId)
                    || dolphinOrig.internalMultiplier != 1
                    || !"1".equals(dolphinOrig.coreVariables.get("dolphin_efb_scale"))
                    || !"disabled".equals(dolphinOrig.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"disabled".equals(dolphinOrig.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") original deve emitir escala 1 e copy flags disabled");
            }
            GraphicsResolutionRules.ResolvedConfig dolphinAutoLow = GraphicsResolutionRules.resolve(autoSettings, dolphinSys, GraphicsResolutionRules.TIER_LOW);
            if (dolphinAutoLow.internalMultiplier != 1
                    || !"1".equals(dolphinAutoLow.coreVariables.get("dolphin_efb_scale"))
                    || !"disabled".equals(dolphinAutoLow.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"disabled".equals(dolphinAutoLow.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") automatic tier baixo deve manter 1x e disabled");
            }
            GraphicsResolutionRules.ResolvedConfig dolphinAutoMed = GraphicsResolutionRules.resolve(autoSettings, dolphinSys, GraphicsResolutionRules.TIER_MEDIUM);
            if (dolphinAutoMed.internalMultiplier != 1
                    || !"1".equals(dolphinAutoMed.coreVariables.get("dolphin_efb_scale"))
                    || !"disabled".equals(dolphinAutoMed.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"disabled".equals(dolphinAutoMed.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") automatic tier medio (heavy=true) deve manter 1x e disabled");
            }
            GraphicsResolutionRules.ResolvedConfig dolphinAutoHigh = GraphicsResolutionRules.resolve(autoSettings, dolphinSys, GraphicsResolutionRules.TIER_HIGH);
            if (dolphinAutoHigh.internalMultiplier != 2
                    || !"2".equals(dolphinAutoHigh.coreVariables.get("dolphin_efb_scale"))
                    || !"enabled".equals(dolphinAutoHigh.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"enabled".equals(dolphinAutoHigh.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") automatic tier alto deve emitir escala 2 e copy flags enabled");
            }
            GraphicsResolutionRules.ResolvedConfig dolphinEnh = GraphicsResolutionRules.resolve(enhanced, dolphinSys, GraphicsResolutionRules.TIER_HIGH);
            if (dolphinEnh.internalMultiplier != 2
                    || !"2".equals(dolphinEnh.coreVariables.get("dolphin_efb_scale"))
                    || !"enabled".equals(dolphinEnh.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"enabled".equals(dolphinEnh.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") enhanced deve emitir escala 2 e copy flags enabled");
            }
            GraphicsResolutionRules.Settings customDolphin = new GraphicsResolutionRules.Settings();
            customDolphin.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
            customDolphin.globalMultiplier = 3;
            GraphicsResolutionRules.ResolvedConfig dolphinCustom3 = GraphicsResolutionRules.resolve(customDolphin, dolphinSys, GraphicsResolutionRules.TIER_HIGH);
            if (dolphinCustom3.internalMultiplier != 3
                    || !"3".equals(dolphinCustom3.coreVariables.get("dolphin_efb_scale"))
                    || !"enabled".equals(dolphinCustom3.coreVariables.get("dolphin_efb_scaled_copy"))
                    || !"enabled".equals(dolphinCustom3.coreVariables.get("dolphin_disable_copy_filter"))) {
                throw new AssertionError("Dolphin (" + dolphinSys + ") custom 3x deve emitir escala 3 e copy flags enabled");
            }
        }

        // Original profile disables PSP texture replacement & anti-ghosting even if a pack exists
        GraphicsResolutionRules.ResolvedConfig pspOrigPack = GraphicsResolutionRules.resolve(original, "psp", GraphicsResolutionRules.TIER_HIGH, true);
        if (pspOrigPack.pspTexturePackActive
                || !"disabled".equals(pspOrigPack.coreVariables.get("ppsspp_texture_replacement"))
                || !"disabled".equals(pspOrigPack.coreVariables.get("ppsspp_lower_resolution_for_effects"))
                || !"off".equals(pspOrigPack.coreVariables.get("ppsspp_texture_anisotropic_filtering"))) {
            throw new AssertionError("Perfil original deve desabilitar enhancements e texture pack PSP");
        }

        // PS1 beetle_psx_internal_resolution
        Map<String, String> ps1Vars1 = GraphicsResolutionRules.buildCoreVariables("ps1", 1);
        Map<String, String> ps1Vars2 = GraphicsResolutionRules.buildCoreVariables("ps1", 2);
        Map<String, String> ps1Vars4 = GraphicsResolutionRules.buildCoreVariables("ps1", 4);
        if (!"1x(native)".equals(ps1Vars1.get("beetle_psx_internal_resolution"))
                || !"2x".equals(ps1Vars2.get("beetle_psx_internal_resolution"))
                || !"4x".equals(ps1Vars4.get("beetle_psx_internal_resolution"))) {
            throw new AssertionError("Variável beetle_psx_internal_resolution incorreta");
        }

        // Custom PSP enhancements + sanitization
        GraphicsResolutionRules.PspGraphicsEnhancements customPsp = new GraphicsResolutionRules.PspGraphicsEnhancements(
            "16x", "3", "xbrz", "enabled", "linear(FMV)", "Aggressive"
        );
        GraphicsResolutionRules.Settings pspCustomSettings = new GraphicsResolutionRules.Settings();
        pspCustomSettings.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
        pspCustomSettings.pspEnhancements = customPsp;
        GraphicsResolutionRules.ResolvedConfig pspCustomRes = GraphicsResolutionRules.resolve(pspCustomSettings, "psp", GraphicsResolutionRules.TIER_MEDIUM);
        if (!"16x".equals(pspCustomRes.coreVariables.get("ppsspp_texture_anisotropic_filtering"))
                || !"3".equals(pspCustomRes.coreVariables.get("ppsspp_texture_scaling_level"))
                || !"xbrz".equals(pspCustomRes.coreVariables.get("ppsspp_texture_scaling_type"))
                || !"enabled".equals(pspCustomRes.coreVariables.get("ppsspp_texture_deposterize"))
                || !"linear(FMV)".equals(pspCustomRes.coreVariables.get("ppsspp_texture_filtering"))
                || !"Aggressive".equals(pspCustomRes.coreVariables.get("ppsspp_lower_resolution_for_effects"))) {
            throw new AssertionError("PspGraphicsEnhancements custom não propagado corretamente");
        }
        GraphicsResolutionRules.PspGraphicsEnhancements invalidPsp = new GraphicsResolutionRules.PspGraphicsEnhancements(
            "99x", "invalid", "bad", "maybe", "bogus", "Extreme"
        );
        if (!"auto".equals(invalidPsp.anisotropicFiltering) || !"hybrid_bicubic".equals(invalidPsp.textureScalingType)
                || !"auto".equals(invalidPsp.lowerResolutionForEffects)) {
            throw new AssertionError("PspGraphicsEnhancements deveria sanitizar valores inválidos");
        }

        GraphicsResolutionRules.Settings custom = new GraphicsResolutionRules.Settings();
        custom.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
        GraphicsResolutionRules.SystemOverride gbaOv = new GraphicsResolutionRules.SystemOverride();
        gbaOv.multiplier = 4; // Deve ser limitado a 1x em 2D
        gbaOv.scaleMode = GraphicsResolutionRules.SCALE_INTEGER;
        gbaOv.videoFilter = GraphicsResolutionRules.FILTER_LCD_GRID;
        custom.systems.put("gba", gbaOv);
        GraphicsResolutionRules.ResolvedConfig gbaCustom = GraphicsResolutionRules.resolve(custom, "gba", GraphicsResolutionRules.TIER_HIGH);
        if (gbaCustom.internalMultiplier != 1 || !GraphicsResolutionRules.FILTER_LCD_GRID.equals(gbaCustom.videoFilterMode)) {
            throw new AssertionError("GBA custom não pode fingir resolução 3D interna");
        }

        for (String shader : new String[] {
            GraphicsResolutionRules.FILTER_CAS_SHARPEN,
            GraphicsResolutionRules.FILTER_SHARP_BILINEAR,
            GraphicsResolutionRules.FILTER_EDGE_UPSCALE_2X
        }) {
            GraphicsResolutionRules.Settings shaderSettings = new GraphicsResolutionRules.Settings();
            shaderSettings.profile = GraphicsResolutionRules.PROFILE_CUSTOM;
            shaderSettings.globalVideoFilter = shader;
            GraphicsResolutionRules.ResolvedConfig snesShader = GraphicsResolutionRules.resolve(shaderSettings, "snes", GraphicsResolutionRules.TIER_HIGH);
            if (!shader.equals(snesShader.videoFilterMode)) {
                throw new AssertionError("Shader eficiente 2D não preservado: " + shader);
            }
            GraphicsResolutionRules.ResolvedConfig pspShader = GraphicsResolutionRules.resolve(shaderSettings, "psp", GraphicsResolutionRules.TIER_HIGH);
            if (!shader.equals(pspShader.videoFilterMode)) {
                throw new AssertionError("Shader eficiente 3D não preservado: " + shader);
            }
        }

        if (!GraphicsResolutionRules.TIER_HIGH.equals(GraphicsResolutionRules.detectHardwareTier(8L * 1024 * 1024 * 1024, 8))) {
            throw new AssertionError("Tier alto não reconhecido");
        }

        System.out.println("GraphicsResolutionPackTest: OK (3DS citra_resolution_factor, beetle_psx, PSP enhancements/anti-ghosting/pack, multiplicadores 3D)");
    }
}
