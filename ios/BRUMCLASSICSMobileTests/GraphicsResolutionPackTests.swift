import XCTest
@testable import BRUMCLASSICSMobile

final class GraphicsResolutionPackTests: XCTestCase {
    func testCatalogCovers2DAnd3DConsolesAndResolvesMultipliersSafely() throws {
        let suiteName = "brum.graphics.test.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suiteName)!
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let pack = GraphicsResolutionPack(defaults: defaults)
        XCTAssertGreaterThanOrEqual(GraphicsResolutionPack.catalog.count, 32)

        let pspHigh = pack.resolve(systemID: "psp", hardwareTier: .high)
        XCTAssertEqual(pspHigh.internalMultiplier, 2)
        XCTAssertEqual(pspHigh.coreVariables["ppsspp_internal_resolution"], "960x544")
        XCTAssertTrue(pspHigh.preserveAspectRatio)

        let pspLow = pack.resolve(systemID: "psp", hardwareTier: .low)
        XCTAssertEqual(pspLow.internalMultiplier, 1)
        XCTAssertEqual(pspLow.coreVariables["ppsspp_internal_resolution"], "480x272")

        let gbaAuto = pack.resolve(systemID: "gba", hardwareTier: .high)
        XCTAssertFalse(gbaAuto.is3D)
        XCTAssertEqual(gbaAuto.internalMultiplier, 1)
        XCTAssertTrue(gbaAuto.integerScalingEnabled)

        var custom = GraphicsResolutionSettings(profile: .custom)
        custom.systems["snes"] = GraphicsSystemOverride(profile: .custom, multiplier: 4, scaleMode: .integer, videoFilter: .crtScanlines)
        pack.saveSettings(custom)

        let reloaded = GraphicsResolutionPack(defaults: defaults).resolve(systemID: "sfc", hardwareTier: .medium)
        XCTAssertEqual(reloaded.systemID, "snes")
        XCTAssertEqual(reloaded.internalMultiplier, 1)
        XCTAssertEqual(reloaded.videoFilterMode, "crt_scanlines")
        XCTAssertTrue(reloaded.integerScalingEnabled)

        _ = pack.resetSettings()
        let resetOrig = pack.resolve(systemID: "psp", settings: GraphicsResolutionSettings(profile: .original), hardwareTier: .high)
        XCTAssertEqual(resetOrig.internalMultiplier, 1)
        XCTAssertEqual(resetOrig.coreVariables["ppsspp_internal_resolution"], "480x272")

        for shader in [GraphicsVideoFilter.casSharpen, .sharpBilinear, .edgeUpscale2x] {
            var shaderSettings = GraphicsResolutionSettings(profile: .custom)
            shaderSettings.globalVideoFilter = shader
            let resolved2D = pack.resolve(systemID: "gba", settings: shaderSettings, hardwareTier: .high)
            XCTAssertEqual(resolved2D.videoFilterMode, shader.rawValue)
            let resolved3D = pack.resolve(systemID: "psp", settings: shaderSettings, hardwareTier: .high)
            XCTAssertEqual(resolved3D.videoFilterMode, shader.rawValue)
        }

        // Pin 7b4ddb42 contract on iOS: uses "off"/"1"/"auto" and omits unsupported Vulkan/desktop options.
        let pspEnhanced = pack.resolve(systemID: "psp", settings: GraphicsResolutionSettings(profile: .enhanced), hardwareTier: .high)
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_texture_anisotropic_filtering"], "8x")
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_texture_scaling_level"], "2")
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_texture_scaling_type"], "hybrid_bicubic")
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_texture_deposterize"], "enabled")
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_texture_replacement"], "disabled")
        XCTAssertEqual(pspEnhanced.coreVariables["ppsspp_lower_resolution_for_effects"], "Balanced")
        XCTAssertNil(pspEnhanced.coreVariables["ppsspp_cropto16x9"])
        XCTAssertNil(pspEnhanced.coreVariables["ppsspp_spline_quality"])

        let pspWithPack = pack.resolve(systemID: "psp", settings: GraphicsResolutionSettings(profile: .enhanced), hardwareTier: .high, pspTexturePackActive: true)
        XCTAssertTrue(pspWithPack.pspTexturePackActive)
        XCTAssertEqual(pspWithPack.coreVariables["ppsspp_texture_replacement"], "enabled")
        XCTAssertEqual(pspWithPack.coreVariables["ppsspp_texture_scaling_level"], "1")
        XCTAssertEqual(pspWithPack.coreVariables["ppsspp_texture_deposterize"], "disabled")

        let origPack = pack.resolve(systemID: "psp", settings: GraphicsResolutionSettings(profile: .original), hardwareTier: .high, pspTexturePackActive: true)
        XCTAssertFalse(origPack.pspTexturePackActive)
        XCTAssertEqual(origPack.coreVariables["ppsspp_texture_replacement"], "disabled")
        XCTAssertEqual(origPack.coreVariables["ppsspp_texture_anisotropic_filtering"], "off")
        XCTAssertEqual(origPack.coreVariables["ppsspp_texture_scaling_level"], "1")

        XCTAssertEqual(pspLow.coreVariables["ppsspp_lower_resolution_for_effects"], "disabled")
        XCTAssertEqual(origPack.coreVariables["ppsspp_lower_resolution_for_effects"], "disabled")

        var aggSettings = GraphicsResolutionSettings(profile: .enhanced)
        aggSettings.pspEnhancements.lowerResolutionForEffects = "Aggressive"
        let pspAgg = pack.resolve(systemID: "psp", settings: aggSettings, hardwareTier: .high)
        XCTAssertEqual(pspAgg.coreVariables["ppsspp_lower_resolution_for_effects"], "Aggressive")

        let legacyEnhJSON = #"{"anisotropicFiltering":"4x","textureScalingLevel":"1","textureScalingType":"xbrz","textureDeposterize":"auto","textureFiltering":"auto"}"#.data(using: .utf8)!
        let decodedLegacy = try JSONDecoder().decode(PspGraphicsEnhancements.self, from: legacyEnhJSON)
        XCTAssertEqual(decodedLegacy.lowerResolutionForEffects, "auto")
    }
}
