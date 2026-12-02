import CryptoKit
import UIKit
import XCTest
@testable import BRUMCLASSICSMobile

final class PocketTests: XCTestCase {
    func testAchievementProgressProvidesOnlyOfficialNumericBadgeURLs() throws {
        let json = """
        {"ID":12,"Title":"Demo","Achievements":{
          "1":{"Title":"A","BadgeName":"00042","DateEarned":"2026-10-08"},
          "2":{"Title":"B","BadgeName":"https://other.example/badge"},
          "3":{"Title":"C"}
        }}
        """
        let progress = try PocketProgress.decode(Data(json.utf8), username: "fixture", expectedID: 12)
        XCTAssertEqual(progress.unlocked, 1)
        XCTAssertEqual(progress.achievements.count, 3)
        XCTAssertEqual(progress.achievements[0].badgeUrl, "https://media.retroachievements.org/Badge/00042.png")
        XCTAssertNil(progress.achievements[1].badgeUrl)
        XCTAssertNil(progress.achievements[2].badgeUrl)
        XCTAssertEqual(GamingAchievements.fraction(earned: 1, total: 3), 1.0 / 3.0)
        XCTAssertEqual(GamingAchievements.fraction(earned: 8, total: 4), 1)
        XCTAssertEqual(GamingAchievements.fraction(earned: 0, total: 0), 0)
    }

    func testMurbPairingPayloadAndFrameDecoder() throws {
        let validDS = try XCTUnwrap(URL(string: "murb://ds?ip=192.168.1.50&port=8089&token=abcd12&session=s1"))
        let ds = try XCTUnwrap(MurbPairingPayload.parse(validDS))
        XCTAssertEqual(ds.host, "192.168.1.50")
        XCTAssertEqual(ds.port, 8089)
        XCTAssertEqual(ds.token, "ABCD12")
        XCTAssertEqual(ds.system, "ds")
        XCTAssertEqual(ds.streamURL?.absoluteString, "ws://192.168.1.50:8089/stream?token=ABCD12")
        XCTAssertTrue(MurbProtocol.supportsDualScreen(ds.system))
        XCTAssertFalse(MurbProtocol.hasAnalogStick(ds.system))

        let valid3DS = try XCTUnwrap(URL(string: "murb://3ds?ip=10.0.0.4&token=XYZ999&sys=n3ds"))
        let parsed3DS = try XCTUnwrap(MurbPairingPayload.parse(valid3DS))
        XCTAssertEqual(parsed3DS.system, "3ds")
        XCTAssertEqual(parsed3DS.port, 8089)
        XCTAssertTrue(MurbProtocol.supportsDualScreen(parsed3DS.system))
        XCTAssertTrue(MurbProtocol.hasAnalogStick(parsed3DS.system))

        XCTAssertNil(MurbPairingPayload.parse(URL(string: "murb://ds?ip=192.168.1.1")!))
        XCTAssertNil(MurbPairingPayload.parse(URL(string: "murb://ds?ip=192.168.1.1&port=99999&token=AA")!))
        XCTAssertNil(MurbPairingPayload.parse(URL(string: "https://example.com/?ip=1.2.3.4&token=AA")!))

        let loopbackInfo = BridgeClient.MurbRemoteSessionInfo(
            available: true, host: "127.0.0.1", port: 8089, token: "z9y8x7",
            session: "s2", qrUri: "murb://wiiu?ip=127.0.0.1&port=8089&token=z9y8x7",
            p2QrUri: "murb://wiiu?ip=0.0.0.0&port=8089&token=p2code", system: "wiiu"
        )
        let target = try XCTUnwrap(MurbRemoteLaunchTarget.from(
            loopbackInfo,
            fallbackHost: "192.168.0.77",
            gameTitle: "Mario Kart 8",
            playerNumber: 2
        ))
        XCTAssertEqual(target.payload.host, "192.168.0.77")
        XCTAssertEqual(target.payload.token, "Z9Y8X7")
        XCTAssertEqual(target.payload.system, "wiiu")
        XCTAssertEqual(target.playerNumber, 2)
        XCTAssertEqual(target.gameTitle, "Mario Kart 8")
        XCTAssertEqual(target.p2Payload?.host, "192.168.0.77")
        XCTAssertEqual(target.p2Payload?.token, "P2CODE")

        var frameData = Data(count: 16 + 4 * 2 * 2)
        frameData[0] = 0x42; frameData[1] = 0x52; frameData[2] = 0x55; frameData[3] = 0x4D // 'MURB' LE
        frameData[4] = 7
        frameData[8] = 4 // width = 4
        frameData[10] = 2 // height = 2
        // First pixel: pure red in RGB565 (0xF800) LE -> 0x00, 0xF8
        frameData[16] = 0x00; frameData[17] = 0xF8
        let decoded = try XCTUnwrap(MurbProtocol.decodeVideoFrame(frameData))
        XCTAssertEqual(decoded.sequence, 7)
        XCTAssertEqual(decoded.width, 4)
        XCTAssertEqual(decoded.height, 2)
        XCTAssertEqual(decoded.image.width, 4)
        XCTAssertEqual(decoded.image.height, 2)

        var badMagic = frameData
        badMagic[0] = 0x00
        XCTAssertNil(MurbProtocol.decodeVideoFrame(badMagic))
        XCTAssertNil(MurbProtocol.decodeVideoFrame(frameData.prefix(20)))
    }

    func testNativeSaveProfileBindingRejectsAnotherProfileOrComputer() throws {
        let digest = (UUID().uuidString.replacingOccurrences(of: "-", with: "") +
                      UUID().uuidString.replacingOccurrences(of: "-", with: "")).lowercased()
        let identity = CanonicalGameIdentity(systemID: .gameBoyAdvance,
                                             contentSHA256: digest, detectionSource: .header)
        let root = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let file = root.appendingPathComponent("NativeSaveTransfers/Bindings/gba-\(digest).json")
        defer { try? FileManager.default.removeItem(at: file) }
        let fingerprint = String(repeating: "a", count: 64)
        try NativeSaveTransfer.bindProfile(for: identity, profileID: "primary", launcherFingerprint: fingerprint)
        XCTAssertNoThrow(try NativeSaveTransfer.checkProfileBinding(for: identity,
            profileID: "primary", launcherFingerprint: fingerprint.uppercased()))
        XCTAssertThrowsError(try NativeSaveTransfer.checkProfileBinding(for: identity,
            profileID: "secondary", launcherFingerprint: fingerprint))
        XCTAssertThrowsError(try NativeSaveTransfer.checkProfileBinding(for: identity,
            profileID: "primary", launcherFingerprint: String(repeating: "b", count: 64)))
    }

    func testStagedNativeSaveInstallsAndKeepsPreviousBatteryBackup() throws {
        let digest = (UUID().uuidString.replacingOccurrences(of: "-", with: "") +
                      UUID().uuidString.replacingOccurrences(of: "-", with: "")).lowercased()
        let identity = CanonicalGameIdentity(systemID: .gameBoyAdvance,
                                             contentSHA256: digest, detectionSource: .header)
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let saves = support.appendingPathComponent("IntegratedEmulator/Saves/gba", isDirectory: true)
        let payload = saves.appendingPathComponent("\(digest).srm")
        let metadata = saves.appendingPathComponent("\(digest).save.json")
        let journal = saves.appendingPathComponent("\(digest).brum-native-sync.json")
        let staged = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let history = support.appendingPathComponent("NativeSaveTransfers/History", isDirectory: true)
        let before = Set((try? FileManager.default.contentsOfDirectory(atPath: history.path)) ?? [])
        defer {
            for file in [payload, metadata, journal, staged] { try? FileManager.default.removeItem(at: file) }
            let after = Set((try? FileManager.default.contentsOfDirectory(atPath: history.path)) ?? [])
            for name in after.subtracting(before) where UUID(uuidString: name) != nil {
                try? FileManager.default.removeItem(at: history.appendingPathComponent(name))
            }
        }
        try FileManager.default.createDirectory(at: saves, withIntermediateDirectories: true)
        try Data("SAVE-A".utf8).write(to: payload)
        let firstHash = try NativeSaveTransfer.sha256(of: payload)
        let oldManifest: [String: Any] = ["schemaVersion": 1, "formatVersion": 1,
            "canonicalGameID": identity.canonicalGameID, "systemID": "gba", "slot": "battery",
            "generation": 1, "payloadSHA256": firstHash, "sizeBytes": 6]
        try JSONSerialization.data(withJSONObject: oldManifest).write(to: metadata)
        try Data("SAVE-B".utf8).write(to: staged)
        let newHash = try NativeSaveTransfer.sha256(of: staged)
        let file = NativeSaveFile(fileIndex: 0, name: "remote.srm", size: 6, sha256: newHash)
        let candidate = NativeSaveCandidate(versionId: "safe-version", revisionId: try NativeSaveTransfer.revision(for: [file]),
            gameId: "game-1", canonicalGameId: identity.canonicalGameID, profileId: "primary",
            createdAt: "2026-10-08T00:00:00Z", files: [file])
        XCTAssertTrue(try NativeSaveTransfer.installStagedBatterySave(staged, identity: identity,
            candidate: candidate, allowReplace: true))
        XCTAssertEqual(try Data(contentsOf: payload), Data("SAVE-B".utf8))
        XCTAssertEqual(try NativeSaveTransfer.inspectLocalBatterySave(for: identity)?.revisionId, candidate.revisionId)
        XCTAssertFalse(try NativeSaveTransfer.installStagedBatterySave(staged, identity: identity,
            candidate: candidate, allowReplace: true))
        let after = Set((try? FileManager.default.contentsOfDirectory(atPath: history.path)) ?? [])
        let newHistory = try XCTUnwrap(after.subtracting(before).first)
        XCTAssertEqual(try Data(contentsOf: history.appendingPathComponent(newHistory).appendingPathComponent("previous.srm")),
                       Data("SAVE-A".utf8))
    }
    func testNativeSaveCatalogRejectsWrongROMAndUnsafeFiles() throws {
        let digest = String(repeating: "a", count: 64)
        let identity = "classic:gba:sha256:\(digest)"
        let payload = """
        {"protocolVersion":1,"transferEnabled":false,"downloadEnabled":true,"activeProfileId":"primary","candidates":[
          {"versionId":"2026-10-07T10-00-00-000Z-a1b2c3","revisionId":"native:v2:e16343ab79a51c63e2854fd7a239f6742186395baf4fe17a891473df751778c0","gameId":"game-1","canonicalGameId":"\(identity)",
           "profileId":"primary","createdAt":"2026-10-07T10:00:00Z",
           "files":[{"fileIndex":0,"name":"game.srm","size":6,"sha256":"\(digest)"}]}
        ]}
        """
        let response = try JSONDecoder().decode(NativeSaveCandidatesResponse.self, from: Data(payload.utf8))
        XCTAssertEqual(try response.validated(for: identity).count, 1)
        XCTAssertEqual(try NativeSaveTransfer.revision(for: [NativeSaveFile(fileIndex: 0,
            name: "\(digest).srm", size: 6, sha256: digest)]), response.candidates[0].revisionId)
        let altered = payload.replacingOccurrences(of: "e16343ab79a51c63e2854fd7a239f6742186395baf4fe17a891473df751778c0",
                                                    with: String(repeating: "0", count: 64))
        let forged = try JSONDecoder().decode(NativeSaveCandidatesResponse.self, from: Data(altered.utf8))
        XCTAssertThrowsError(try forged.validated(for: identity))
        XCTAssertThrowsError(try response.validated(for: "classic:gb:sha256:\(digest)"))
        let wrongProfile = NativeSaveCandidatesResponse(protocolVersion: 1, transferEnabled: false,
                                                        downloadEnabled: true, activeProfileId: "secondary",
                                                        candidates: response.candidates)
        XCTAssertThrowsError(try wrongProfile.validated(for: identity))
        let unsafe = NativeSaveFile(fileIndex: 0, name: "../game.srm", size: 6, sha256: digest)
        XCTAssertFalse(unsafe.isValid)
        XCTAssertFalse(NativeSaveFile(fileIndex: 0, name: "..", size: 6, sha256: digest).isValid)
        let source = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try Data("SAVE-A".utf8).write(to: source)
        defer { try? FileManager.default.removeItem(at: source) }
        XCTAssertEqual(try NativeSaveTransfer.sha256(of: source),
                       "ecb10d6167fd4cca49af084b27578db864c7c995068f558f785225f289d6f1ec")
    }

    func testLocalBatterySaveRequiresMatchingManifestAndPayload() throws {
        let identity = CanonicalGameIdentity(systemID: .gameBoyAdvance,
                                             contentSHA256: String(repeating: "a", count: 64),
                                             detectionSource: .header)
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        XCTAssertNil(try NativeSaveTransfer.inspectLocalBatterySave(for: identity, savesRoot: root))
        let directory = root.appendingPathComponent("gba", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let save = directory.appendingPathComponent("\(identity.contentSHA256).srm")
        let manifest = directory.appendingPathComponent("\(identity.contentSHA256).save.json")
        try Data("SAVE-A".utf8).write(to: save)
        XCTAssertThrowsError(try NativeSaveTransfer.inspectLocalBatterySave(for: identity, savesRoot: root))
        let hash = try NativeSaveTransfer.sha256(of: save)
        let metadata: [String: Any] = ["schemaVersion": 1, "formatVersion": 1,
                                       "canonicalGameID": identity.canonicalGameID, "systemID": "gba",
                                       "slot": "battery", "generation": 3, "payloadSHA256": hash, "sizeBytes": 6]
        try JSONSerialization.data(withJSONObject: metadata).write(to: manifest)
        let verified = try XCTUnwrap(NativeSaveTransfer.inspectLocalBatterySave(for: identity, savesRoot: root))
        XCTAssertEqual(verified.sha256, hash)
        XCTAssertEqual(verified.generation, 3)
        XCTAssertEqual(verified.revisionId, "native:v2:f6a38b604731f64c1f5648b461fb78aafe65139426cab5e9d682d920e371d149")
        try Data("SAVE-B".utf8).write(to: save)
        XCTAssertThrowsError(try NativeSaveTransfer.inspectLocalBatterySave(for: identity, savesRoot: root))
    }

    func testEmulationIdentityUsesHeaderAndContentInsteadOfFilename() throws {
        var bytes = [UInt8](repeating: 0, count: 512)
        let logo: [UInt8] = [
            0xCE, 0xED, 0x66, 0x66, 0xCC, 0x0D, 0x00, 0x0B, 0x03, 0x73, 0x00, 0x83, 0x00, 0x0C, 0x00, 0x0D,
            0x00, 0x08, 0x11, 0x1F, 0x88, 0x89, 0x00, 0x0E, 0xDC, 0xCC, 0x6E, 0xE6, 0xDD, 0xDD, 0xD9, 0x99,
            0xBB, 0xBB, 0x67, 0x63, 0x6E, 0x0E, 0xEC, 0xCC, 0xDD, 0xDC, 0x99, 0x9F, 0xBB, 0xB9, 0x33, 0x3E
        ]
        bytes.replaceSubrange(0x104...0x133, with: logo)
        bytes[0x143] = 0x80
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let first = root.appendingPathComponent("renamed-one.gb")
        let second = root.appendingPathComponent("another-name.gba")
        try Data(bytes).write(to: first); try Data(bytes).write(to: second)

        let a = try ROMContentInspector.inspect(url: first, filename: first.lastPathComponent)
        let b = try ROMContentInspector.inspect(url: second, filename: second.lastPathComponent)
        XCTAssertEqual(a.systemID, .gameBoyColor)
        XCTAssertEqual(a.detectionSource, .header)
        XCTAssertEqual(a.canonicalGameID, b.canonicalGameID)
        let hinted = try ROMContentInspector.inspect(url: first, filename: "wrong.gba", expectedSystem: .playStation)
        XCTAssertEqual(hinted.systemID, .gameBoyColor)
        XCTAssertEqual(hinted.detectionSource, .header)
    }

    func testEmulationIdentityFallsBackToExtensionForSyntheticGBA() throws {
        let detected = ROMContentInspector.detectSystem(header: Data([1, 2, 3]), filename: "sample.gba")
        XCTAssertEqual(detected?.system, .gameBoyAdvance)
        XCTAssertEqual(detected?.source, .extensionFallback)
        XCTAssertEqual(CoreRegistry.core(for: .gameBoyAdvance)?.id, "mgba")
        XCTAssertEqual(CoreRegistry.core(for: .gameBoyAdvance)?.libraryName, "mgba_libretro_ios.dylib")
        XCTAssertEqual(CoreRegistry.core(for: .gameBoyAdvance)?.license, "MPL-2.0")
        XCTAssertEqual(CoreRegistry.core(for: .nintendoDS)?.id, "skyemu")
        XCTAssertEqual(CoreRegistry.core(for: .nintendoDS)?.libraryName, "skyemu_libretro_ios.dylib")
        XCTAssertEqual(CoreRegistry.core(for: .neoGeo)?.id, "geolith")
        XCTAssertEqual(CoreRegistry.core(for: .neoGeo)?.libraryName, "geolith_libretro_ios.dylib")
        XCTAssertEqual(CoreRegistry.core(for: .neoGeo)?.license, "BSD-3-Clause")
        XCTAssertEqual(ROMContentInspector.detectSystem(header: Data([1]), filename: "Metal Slug.neo")?.system, .neoGeo)
        XCTAssertEqual(CoreRegistry.core(for: .masterSystem)?.id, "gearsystem")
        XCTAssertEqual(CoreRegistry.core(for: .gameGear)?.libraryName, "gearsystem_libretro_ios.dylib")
        XCTAssertEqual(CoreRegistry.core(for: .gameGear)?.license, "GPL-3.0-or-later")
        XCTAssertEqual(ROMContentInspector.detectSystem(header: Data([1]), filename: "Sonic.gg")?.system, .gameGear)
        XCTAssertEqual(CoreRegistry.core(for: .nintendoEntertainmentSystem)?.id, "nestopia")
        XCTAssertEqual(CoreRegistry.core(for: .nintendoEntertainmentSystem)?.license, "GPL-2.0-or-later")
        XCTAssertEqual(CoreRegistry.core(for: .pcEngine)?.id, "beetle-pce-fast")
        XCTAssertEqual(CoreRegistry.core(for: .pcEngine)?.libraryName, "mednafen_pce_fast_libretro_ios.dylib")
        XCTAssertEqual(CoreRegistry.core(for: .superNintendo)?.id, "bsnes-mercury-performance")
        XCTAssertEqual(CoreRegistry.core(for: .superNintendo)?.license, "GPL-3.0")
        XCTAssertEqual(EmulatedSystemID.gameBoyAdvance.retroAchievementsConsoleID, 5)
        XCTAssertEqual(EmulatedSystemID.neoGeo.retroAchievementsConsoleID, 27)
        XCTAssertEqual(CoreRegistry.core(for: .wonderSwanColor)?.id, "beetle-wswan")
        XCTAssertEqual(ROMContentInspector.detectSystem(header: Data([1]), filename: "Judgment Silversword.wsc")?.system, .wonderSwanColor)
        XCTAssertEqual(EmulatedSystemID.wonderSwan.retroAchievementsConsoleID, 53)
        XCTAssertEqual(CoreRegistry.core(for: .playStationPortable, includeExperimental: false)?.id, "ppsspp")
        XCTAssertTrue(CoreRegistry.experimental.isEmpty)
        XCTAssertEqual(CoreRegistry.all.count, 18)
        XCTAssertEqual(CoreRegistry.candidates, [CoreRegistry.play])
        XCTAssertEqual(CoreRegistry.candidate(for: .playStation2)?.id, "play")
        for candidate in CoreRegistry.candidates {
            for system in candidate.supportedSystems { XCTAssertNil(CoreRegistry.core(for: system, includeExperimental: false)) }
        }
        XCTAssertEqual(CoreRegistry.core(for: .playStation, includeExperimental: false)?.id, "beetle-psx")
        XCTAssertEqual(CoreRegistry.core(for: .atari2600, includeExperimental: false)?.id, "stella2014")
        XCTAssertEqual(CoreRegistry.core(for: .nintendo64, includeExperimental: false)?.id, "mupen64plus-next")
        XCTAssertEqual(CoreRegistry.core(for: .saturn, includeExperimental: false)?.id, "beetle-saturn")
        XCTAssertEqual(CoreRegistry.core(for: .playStationPortable, includeExperimental: false)?.id, "ppsspp")
        XCTAssertEqual(CoreRegistry.core(for: .dreamcast, includeExperimental: false)?.id, "flycast")
        XCTAssertEqual(CoreRegistry.core(for: .arcade, includeExperimental: false)?.id, "mame2016")
        XCTAssertEqual(CoreRegistry.core(for: .megaDrive, includeExperimental: false)?.id, "blastem")
        XCTAssertEqual(CoreRegistry.core(for: .segaCD, includeExperimental: false)?.id, "blastem")
        XCTAssertEqual(CoreRegistry.core(for: .sega32X, includeExperimental: false)?.id, "blastem")
        XCTAssertEqual(CoreRegistry.core(for: .nintendo3DS, includeExperimental: false)?.id, "azahar")
        XCTAssertEqual(CoreRegistry.core(for: .gameCube, includeExperimental: false)?.id, "dolphin")
        XCTAssertEqual(EmulatedSystemID.nintendo64.retroAchievementsConsoleID, 2)
        XCTAssertEqual(EmulatedSystemID.playStation.retroAchievementsConsoleID, 12)
        XCTAssertEqual(EmulatedSystemID.playStationPortable.retroAchievementsConsoleID, 41)
        XCTAssertEqual(EmulatedSystemID.dreamcast.retroAchievementsConsoleID, 40)
        XCTAssertEqual(EmulatedSystemID.nintendo3DS.retroAchievementsConsoleID, 62)
        XCTAssertEqual(EmulatedSystemID.gameCube.retroAchievementsConsoleID, 16)
    }

    func testSaveManifestOnlyAdvancesGenerationWhenPayloadChanges() {
        let identity = CanonicalGameIdentity(systemID: .gameBoyAdvance, contentSHA256: String(repeating: "a", count: 64), detectionSource: .header)
        let first = SaveManifest.next(previous: nil, identity: identity, coreID: "mgba", payloadSHA256: "one", sizeBytes: 32, deviceID: "phone")
        let unchanged = SaveManifest.next(previous: first, identity: identity, coreID: "mgba", payloadSHA256: "one", sizeBytes: 32, deviceID: "phone")
        let changed = SaveManifest.next(previous: unchanged, identity: identity, coreID: "mgba", payloadSHA256: "two", sizeBytes: 32, deviceID: "phone")
        XCTAssertEqual(first.generation, 1)
        XCTAssertEqual(unchanged.generation, 1)
        XCTAssertEqual(changed.generation, 2)
        XCTAssertEqual(first.canonicalGameID, identity.canonicalGameID)
    }

    func testOlderPocketCatalogWithoutLastPlayedDateStillDecodes() throws {
        let json = #"{"id":"00000000-0000-0000-0000-000000000001","title":"Game","filename":"game.gba","retroAchievementID":"","launcherGameID":"","importedIntoRetroArch":true}"#
        let game = try JSONDecoder().decode(PocketClassic.self, from: Data(json.utf8))
        XCTAssertNil(game.lastPlayedAt)
        XCTAssertTrue(game.importedIntoRetroArch)
    }
    func testROMIdentityAndURLNeverInterpretFilenameAsPathOrQuery() {
        XCTAssertNil(PocketRules.launchURL("../escape.gba"))
        XCTAssertNil(PocketRules.launchURL("folder\\escape.gba"))
        let url = PocketRules.launchURL("Pokémon #1 & test.gba")!
        XCTAssertEqual(url.scheme, "retroarch")
        XCTAssertEqual(url.host, "game")
        XCTAssertNil(url.query); XCTAssertNil(url.fragment)
        XCTAssertEqual(url.path, "/Pokémon #1 & test.gba")
    }
    func testCloudProgressUsesActualEarnedDatesAndChecksIdentity() throws {
        let json = #"{"ID":123,"Title":"Game","Achievements":{"1":{"Title":"Locked","Points":5},"2":{"Title":"Earned","DateEarned":"2026-09-04"},"3":{"Title":"Hardcore","DateEarnedHardcore":"2026-09-04"}}}"#
        let result = try PocketProgress.decode(Data(json.utf8), username: "test", expectedID: 123)
        XCTAssertEqual(result.unlocked, 2)
        XCTAssertEqual(result.achievements.count, 3)
        XCTAssertThrowsError(try PocketProgress.decode(Data(json.utf8), username: "test", expectedID: 124))
        XCTAssertThrowsError(try PocketProgress.decode(Data("{}".utf8), username: "test", expectedID: 123))
    }
    func testLocalImportPreservesOriginalAndPersistsCatalog() async throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let source = root.appendingPathComponent("sample.gba")
        let bytes = Data("synthetic test ROM; not a game".utf8)
        try bytes.write(to: source)
        let files = PocketFiles(root: root.appendingPathComponent("catalog"))
        let game = try await files.importROM(source)
        try await files.save([game])
        let loaded = try await files.load()
        XCTAssertEqual(loaded, [game])
        let copied = try await files.file(game)
        XCTAssertEqual(try Data(contentsOf: copied), bytes)
        XCTAssertEqual(try Data(contentsOf: source), bytes)
    }
    func testRetroArchLibraryCallbackUsesExactSafeIdentity() throws {
        let rows: [[String: Any]] = [
            ["titleId": "Pokemon.gba", "titleName": "Pokémon FireRed", "filename": "Pokemon.gba", "gameId": "gba:1", "system": "Nintendo - Game Boy Advance"],
            ["titleId": "../escape.gba", "titleName": "Unsafe", "filename": "../escape.gba", "gameId": "gba:2"],
            ["titleId": "wrong.nes", "titleName": "Mismatch", "filename": "other.nes", "gameId": "nes:3"]
        ]
        let data = try JSONSerialization.data(withJSONObject: rows)
        var encoded = data.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        var components = URLComponents(); components.scheme = "brumclassics"; components.host = "retroarch"; components.queryItems = [.init(name: "games", value: encoded)]
        let decoded = try RetroArchLibraryRules.decode(components.url!)
        XCTAssertEqual(decoded.map(\.titleId), ["Pokemon.gba"])
        XCTAssertEqual(RetroArchLibraryRules.launchURL(titleId: decoded[0].titleId)?.absoluteString, "retroarch://game/Pokemon.gba")
        encoded = "invalid***"; components.queryItems = [.init(name: "games", value: encoded)]
        XCTAssertThrowsError(try RetroArchLibraryRules.decode(components.url!))
    }
    func testRetroArchDuplicateFilenamesAreNotOfferedAsWrongGame() throws {
        let rows = [
            ["titleId": "game.zip", "titleName": "One", "filename": "game.zip", "gameId": "a"],
            ["titleId": "game.zip", "titleName": "Two", "filename": "game.zip", "gameId": "b"]
        ]
        let data = try JSONSerialization.data(withJSONObject: rows)
        let encoded = data.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        let url = URL(string: "brumclassics://retroarch?games=\(encoded)")!
        XCTAssertTrue(try RetroArchLibraryRules.decode(url).isEmpty)
    }
    func testOldRetroArchLinkCacheIsNotReusedAfterPermissionMigration() async throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let stale = [RetroArchLibraryGame(titleId: "Pokemon.gba", titleName: "Pokemon", filename: "Pokemon.gba", gameId: "gba:1", developer: nil, version: nil, system: nil, coreName: nil)]
        try JSONEncoder().encode(stale).write(to: root.appendingPathComponent("retroarch-library.json"))
        let files = RetroArchLibraryFiles(root: root)
        let loaded = try await files.load()
        XCTAssertTrue(loaded.isEmpty)
    }
    func testROMFolderShowsOnlyRealSupportedFilesAndOmitsAmbiguousDuplicates() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root.appendingPathComponent("nested"), withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        try Data([1]).write(to: root.appendingPathComponent("Pokemon.gba"))
        try Data([2]).write(to: root.appendingPathComponent("notes.txt"))
        try Data([3]).write(to: root.appendingPathComponent("duplicate.nes"))
        try Data([4]).write(to: root.appendingPathComponent("nested/duplicate.nes"))
        try Data([5]).write(to: root.appendingPathComponent("neogeo.zip"))
        let result = try ROMFolderScanner.scan(root)
        XCTAssertEqual(result.games.map(\.filename), ["Pokemon.gba"])
        XCTAssertEqual(result.duplicateFilenames, 2)
    }
    func testScannerFindsEveryExistingArcade3DSAndGameCubeRouteFormat() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let cases: [(String, EmulatedSystemID)] = [
            ("Arcade/arcade.7z", .arcade),
            ("3DS/homebrew.z3dsx", .nintendo3DS), ("3DS/cart.zcci", .nintendo3DS),
            ("3DS/title.zcxi", .nintendo3DS), ("3DS/homebrew.elf", .nintendo3DS),
            ("3DS/homebrew.axf", .nintendo3DS), ("3DS/title.app", .nintendo3DS),
            ("GameCube/cart.gcm", .gameCube), ("GameCube/disc.ciso", .gameCube)
        ]
        for (path, _) in cases {
            let file = root.appendingPathComponent(path)
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try Data([1]).write(to: file)
        }
        let scanned = try ROMFolderScanner.scan(root)
        XCTAssertEqual(scanned.games.count, cases.count)
        for (path, expected) in cases {
            let rom = try XCTUnwrap(scanned.games.first { $0.relativePath == path })
            XCTAssertEqual(IntegratedEmulatorSupport.system(for: rom), expected, path)
        }
        let outsideFolder = ROMFolderGame(relativePath: "homebrew.elf", filename: "homebrew.elf", title: "test", fileSize: 1)
        XCTAssertNil(IntegratedEmulatorSupport.system(for: outsideFolder))
    }
    func testRetroArchShareStagesReadablePrivateCopyAndPreservesOriginal() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let sourceRoot = root.appendingPathComponent("source", isDirectory: true)
        let exportRoot = root.appendingPathComponent("exports", isDirectory: true)
        try FileManager.default.createDirectory(at: sourceRoot, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let source = sourceRoot.appendingPathComponent("Pokemon Fire Red.gba")
        let bytes = Data("synthetic test ROM; not a game".utf8)
        try bytes.write(to: source)
        let staged = try ROMExportStager.stage(source: source, filename: source.lastPathComponent, root: exportRoot, id: UUID())
        XCTAssertTrue(staged.path.hasPrefix(exportRoot.path + "/"))
        XCTAssertNotEqual(staged.standardizedFileURL, source.standardizedFileURL)
        XCTAssertEqual(try Data(contentsOf: staged), bytes)
        XCTAssertEqual(try Data(contentsOf: source), bytes)
    }
    func testAppStoreDirectLaunchUsesRetroArchInternalCopyAndKnownCore() throws {
        let url = try XCTUnwrap(RetroArchAppStoreLaunchRules.launchURL(filename: "Pokemon Fire Red.gba"))
        let query = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        XCTAssertEqual(url.scheme, "retroarch")
        XCTAssertEqual(url.host, "topshelf")
        XCTAssertEqual(query.first(where: { $0.name == "path" })?.value, "~/Documents/RetroArch/downloads/Pokemon Fire Red.gba")
        XCTAssertEqual(query.first(where: { $0.name == "core_path" })?.value, ":/Frameworks/mgba.libretro.framework/mgba.libretro")
        XCTAssertNil(RetroArchAppStoreLaunchRules.launchURL(filename: "../escape.gba"))
        XCTAssertNil(RetroArchAppStoreLaunchRules.launchURL(filename: "ambiguous.iso"))
    }
    func testSceneROMNameBecomesAReadableLibraryTitle() {
        XCTAssertEqual(ROMTitleRules.clean("1636 - Pokemon Fire Red (U)(Squirrels).gba"), "Pokemon Fire Red")
        XCTAssertEqual(ROMTitleRules.clean("Pokemon_FireRed_Version.gba"), "Pokemon Fire Red")
    }
    func testIntegratedCoreRoutesOnlyInstalledNonExperimentalLibraries() throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        // These bytes test installation/routing, not native library validity.
        for core in CoreRegistry.all { try Data([1]).write(to: directory.appendingPathComponent(core.libraryName)) }
        for path in [
            "Pokemon.gba", "Tetris.gb", "Zelda.gbc", "Metal Slug.neo", "Sonic.sms", "Sonic.gg",
            "Mario.nes", "Bonk.pce", "Mario.sfc", "PSP/Game.cso", "PSP/Game.iso", "PSP/EBOOT.PBP",
            "N64/Mario.z64", "MegaDrive/Sonic.md", "32X/Knuckles.32x", "Sega CD/Sonic.chd",
            "PS1/Ridge Racer.cue", "Saturn/Nights.chd", "Arcade/mslug.zip", "Atari/Pitfall.a26",
            "Dreamcast/Sonic.gdi", "3DS/Mario.3ds", "GameCube/Melee.rvz"
        ] {
            let rom = ROMFolderGame(relativePath: path, filename: (path as NSString).lastPathComponent, title: "test", fileSize: 1)
            XCTAssertTrue(IntegratedEmulatorSupport.supports(rom, includeExperimental: false, frameworksDirectory: directory), path)
            XCTAssertEqual(IntegratedEmulatorSupport.routeLabel(rom, includeExperimental: false, frameworksDirectory: directory), "JOGAR · BRUM CORE", path)
        }
        let ps2 = ROMFolderGame(relativePath: "PS2/Shadow.iso", filename: "Shadow.iso", title: "test", fileSize: 1)
        XCTAssertFalse(IntegratedEmulatorSupport.supports(ps2, includeExperimental: false, frameworksDirectory: directory))
        let gba = ROMFolderGame(relativePath: "Pokemon.gba", filename: "Pokemon.gba", title: "Pokemon", fileSize: 1)
        try FileManager.default.removeItem(at: directory.appendingPathComponent(CoreRegistry.mgba.libraryName))
        XCTAssertFalse(IntegratedEmulatorSupport.supports(gba, includeExperimental: false, frameworksDirectory: directory))
        XCTAssertEqual(CoreRegistry.installation(for: .gameBoyAdvance, frameworksDirectory: directory).state, .missingLibrary)
    }

    func testCoreInstallationRejectsEmptyFilesDirectoriesAndMissingLibraries() throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let library = directory.appendingPathComponent(CoreRegistry.azahar.libraryName)
        try Data().write(to: library)
        XCTAssertEqual(CoreRegistry.installation(for: .nintendo3DS, includeExperimental: false, frameworksDirectory: directory).state, .invalidLibrary)
        try FileManager.default.removeItem(at: library)
        try FileManager.default.createDirectory(at: library, withIntermediateDirectories: false)
        XCTAssertEqual(CoreRegistry.installation(for: .nintendo3DS, includeExperimental: false, frameworksDirectory: directory).state, .invalidLibrary)
        try FileManager.default.removeItem(at: library)
        XCTAssertEqual(CoreRegistry.installation(for: .nintendo3DS, includeExperimental: false, frameworksDirectory: directory).state, .missingLibrary)
        XCTAssertEqual(CoreRegistry.installation(for: .playStation2, includeExperimental: true, frameworksDirectory: directory).state, .unavailable)
    }
    func testAmbiguousDiscRoutingRequiresFolderAndMatchingFormat() {
        func system(_ path: String) -> EmulatedSystemID? {
            IntegratedEmulatorSupport.system(for: .init(relativePath: path, filename: (path as NSString).lastPathComponent, title: "test", fileSize: 1))
        }
        XCTAssertNil(system("game.iso"))
        XCTAssertNil(system("PS1/readme.txt"))
        XCTAssertNil(system("Arcade/game.iso"))
        XCTAssertEqual(system("Dreamcast/game.cdi"), .dreamcast)
        XCTAssertEqual(system("PSP/game.iso"), .playStationPortable)
        XCTAssertEqual(system("Sega CD/game.cue"), .segaCD)
        XCTAssertNil(system("Sega CD/game.m3u"))
        XCTAssertEqual(ROMFolderScanner.firmwareDestinationNames["bios_cd_u.bin"], "bios_CD_U.bin")
        XCTAssertEqual(ROMFolderScanner.firmwareDestinationNames["32x_m_bios.bin"], "32X_M_BIOS.bin")
        XCTAssertEqual(system("PS1/game.cue"), .playStation)
        XCTAssertEqual(system("PS2/game.iso"), .playStation2)
        XCTAssertEqual(system("Sega CD/game.chd"), .segaCD)
        XCTAssertEqual(system("3DS/homebrew.3dsx"), .nintendo3DS)
        XCTAssertEqual(system("3DS/jogo.3ds"), .nintendo3DS)
        XCTAssertEqual(system("3DS/title.app"), .nintendo3DS)
        XCTAssertEqual(system("GameCube/game.iso"), .gameCube)
        XCTAssertEqual(system("Arcade/pacman.zip"), .arcade)
        let threeDS = ROMFolderGame(relativePath: "3DS/jogo.3ds", filename: "jogo.3ds", title: "jogo", fileSize: 1)
        XCTAssertEqual(CoreRegistry.core(for: .nintendo3DS, includeExperimental: false)?.id, "azahar")
        let frameworks = Bundle.main.privateFrameworksPath
            ?? (Bundle.main.bundlePath as NSString).appendingPathComponent("Frameworks")
        let azaharPath = (frameworks as NSString).appendingPathComponent("azahar_libretro_ios.dylib")
        XCTAssertEqual(IntegratedEmulatorSupport.core(for: threeDS, includeExperimental: false)?.id == "azahar",
                       FileManager.default.fileExists(atPath: azaharPath))
        XCTAssertEqual(IntegratedEmulatorSupport.core(for: threeDS, includeExperimental: true)?.id == "azahar",
                       FileManager.default.fileExists(atPath: azaharPath))
        XCTAssertFalse(RetroArchAppStoreLaunchRules.supports(filename: "jogo.3ds"))
        XCTAssertFalse(GamingModeCatalog.canOfferRetroArch(for: threeDS, imported: false))
        XCTAssertFalse(GamingModeCatalog.canOfferRetroArch(for: threeDS, imported: true))
        let psp = ROMFolderGame(relativePath: "PSP/EBOOT.PBP", filename: "EBOOT.PBP", title: "PSP", fileSize: 1)
        XCTAssertFalse(GamingModeCatalog.canOfferRetroArch(for: psp, imported: true))
        XCTAssertFalse(GamingModeCatalog.canOfferRetroArch(for: psp, imported: false))
        XCTAssertEqual(system("nested/PSP/game.iso"), .playStationPortable)
        XCTAssertEqual(system("PS1/PS2/game.iso"), .playStation2)
    }
    func testGamingModeUsesOnlyRealLocalHistoryAndFavorites() {
        let first = ROMFolderGame(relativePath: "3DS/jogo.3ds", filename: "jogo.3ds", title: "Jogo", fileSize: 100)
        let second = ROMFolderGame(relativePath: "N64/outro.z64", filename: "outro.z64", title: "Outro", fileSize: 100)
        var played = PocketClassic(id: UUID(), title: "Outro", filename: "outro.z64")
        played.lastPlayedAt = Date(timeIntervalSince1970: 1_000)
        let library = GamingModeCatalog.library(local: [first, second], records: [played], computer: [])
        XCTAssertEqual(library.count, 2)
        XCTAssertEqual(GamingModeCatalog.recent(library, favorites: []).map(\.id), ["local:n64/outro.z64"])
        XCTAssertEqual(GamingModeCatalog.recent(library, favorites: ["local:3ds/jogo.3ds"]).map(\.id),
                       ["local:3ds/jogo.3ds", "local:n64/outro.z64"])
        XCTAssertNotNil(GamingModeCatalog.date("2026-10-07T10:30:00.123Z"))
    }
    func testGamingModeExcludesModernGamesFromCachedLibraryAndFavorites() throws {
        func game(_ id: String, category: String, installed: Bool) throws -> Game {
            let payload = """
            {"id":"\(id)","title":"\(id)","description":"","category":"\(category)","platform":"gba","store":"steam","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":20,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":true,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":\(installed),"integrityStatus":"verified","lastPlayedAt":"2026-11-20T12:00:00Z","artworkPath":""}
            """
            return try JSONDecoder().decode(Game.self, from: Data(payload.utf8))
        }
        let computer = try [game("classic", category: "classic", installed: true),
                            game("steam", category: "modern", installed: true),
                            game("unknown", category: "", installed: true),
                            game("missing", category: "classic", installed: false)]
        let recategorized = try game("classic", category: "modern", installed: true)
        XCTAssertNotEqual(GamingModeCatalog.computerFingerprint([computer[0]]),
                          GamingModeCatalog.computerFingerprint([recategorized]))
        XCTAssertEqual(GamingModeCatalog.computerFingerprint(computer),
                       GamingModeCatalog.computerFingerprint(computer))
        XCTAssertTrue(GamingModeCatalog.library(local: [], records: [], computer: [recategorized]).isEmpty)
        for _ in 0..<3 {
            let snapshot = GamingModeCatalog.buildSnapshot(local: [], records: [], computer: computer,
                                                           favorites: ["pc:steam", "pc:classic"])
            XCTAssertEqual(snapshot.library.map(\.id), ["pc:classic"])
            XCTAssertEqual(snapshot.recent.map(\.id), ["pc:classic"])
        }
        let rom = ROMFolderGame(relativePath: "gba/steam.gba", filename: "steam.gba", title: "steam", fileSize: 100)
        var stale = PocketClassic(id: UUID(), title: "steam", filename: "steam.gba")
        stale.launcherGameID = "steam"
        XCTAssertNil(GamingModeCatalog.matchedComputerGame(for: rom, records: [stale], computer: computer))
        XCTAssertNil(GamingModeCatalog.matchedComputerGame(for: rom, records: [], computer: computer))
        let linked = GamingModeCatalog.buildSnapshot(local: [rom], records: [stale], computer: computer)
        XCTAssertNil(linked.matchedByROMID[rom.id])
        XCTAssertEqual(computer.count, 4)
    }
    func testGamingModeCatalogDeduplicatesLocalROMMatchingPCGameByTitleAndPlatformAndPreferFallbackHost() throws {
        let dsROM = ROMFolderGame(relativePath: "DS/Mario Kart DS (USA).nds", filename: "Mario Kart DS (USA).nds", title: "Mario Kart DS", fileSize: 100)
        let pcGamesData = """
        [
          {"id":"pc-ds-dup","title":"Mario Kart DS","description":"","category":"classic","platform":"Nintendo DS","store":"local","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":45,"playtimeAvailable":true,"achievementsCollected":null,"achievementsTotal":null,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""},
          {"id":"pc-wiiu-1","title":"Mario Kart 8","description":"","category":"classic","platform":"Wii U","store":"local","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":90,"playtimeAvailable":true,"achievementsCollected":null,"achievementsTotal":null,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""},
          {"id":"pc-wiiu-2","title":"Mario Kart 8 (USA)","description":"","category":"classic","platform":"Nintendo Wii U","store":"local","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":10,"playtimeAvailable":true,"achievementsCollected":null,"achievementsTotal":null,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""}
        ]
        """.data(using: .utf8)!
        let pcGames = try JSONDecoder().decode([Game].self, from: pcGamesData)
        let library = GamingModeCatalog.library(local: [dsROM], records: [], computer: pcGames)
        XCTAssertEqual(library.count, 2)
        XCTAssertEqual(library.map(\.id), ["pc:pc-wiiu-1", "local:ds/mario kart ds (usa).nds"])

        let multiNicInfo = BridgeClient.MurbRemoteSessionInfo(
            available: true, host: "172.25.0.1", port: 8089, token: "abc123",
            session: "s9", qrUri: "murb://gamepad?ip=172.25.0.1&port=8089&token=abc123",
            p2QrUri: nil, system: "gamepad"
        )
        let preferred = try XCTUnwrap(MurbPairingPayload.resolve(from: multiNicInfo, fallbackHost: "192.168.1.44", preferFallbackHost: true))
        XCTAssertEqual(preferred.host, "192.168.1.44")
        XCTAssertEqual(preferred.system, "gamepad")
    }
    func testDiscStagingCopiesTracksAndRemovesOnlyFailedPrivateCopy() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let source = root.appendingPathComponent("source")
        let output = root.appendingPathComponent("output")
        try FileManager.default.createDirectory(at: source, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let cue = source.appendingPathComponent("disc.cue")
        let track = source.appendingPathComponent("track 01.bin")
        try Data("FILE \"track 01.bin\" BINARY\n TRACK 01 MODE2/2352\n".utf8).write(to: cue)
        try Data([1, 2, 3]).write(to: track)
        let playlist = source.appendingPathComponent("game.m3u")
        try Data("disc.cue\n".utf8).write(to: playlist)
        let staged = try ROMExportStager.stageDiscSet(source: playlist, filename: "game.m3u", root: output, id: UUID())
        XCTAssertEqual(try Data(contentsOf: staged.deletingLastPathComponent().appendingPathComponent("track 01.bin")), Data([1, 2, 3]))
        let firstIdentity = try ROMContentInspector.inspect(url: playlist, filename: "game.m3u", expectedSystem: .playStation)
        try Data([4, 5, 6]).write(to: track)
        let secondIdentity = try ROMContentInspector.inspect(url: playlist, filename: "game.m3u", expectedSystem: .playStation)
        XCTAssertNotEqual(firstIdentity.contentSHA256, secondIdentity.contentSHA256)
        try Data("game.m3u\n".utf8).write(to: playlist)
        XCTAssertThrowsError(try ROMExportStager.contentFiles(for: playlist))
        for reference in ["../outside.bin", "missing.bin"] {
            try Data("FILE \"\(reference)\" BINARY\n".utf8).write(to: cue)
            let id = UUID()
            XCTAssertThrowsError(try ROMExportStager.stageDiscSet(source: cue, filename: "disc.cue", root: output, id: id))
            XCTAssertFalse(FileManager.default.fileExists(atPath: output.appendingPathComponent(id.uuidString).path))
            XCTAssertTrue(FileManager.default.fileExists(atPath: cue.path))
            XCTAssertTrue(FileManager.default.fileExists(atPath: track.path))
        }
    }
    func testROMArtworkMatchesSceneNameWithinPlatformAndKeepsOtherGamesOut() {
        let paths = ["Named_Boxarts/Pokemon - FireRed Version (USA, Europe).png", "Named_Boxarts/Pokemon - LeafGreen Version (USA).png", "Named_Snaps/Pokemon - FireRed Version (USA, Europe).png"]
        XCTAssertEqual(ROMArtworkRules.match(filename: "1636 - Pokemon Fire Red (U)(Squirrels).gba", paths: paths), paths[0])
        XCTAssertNil(ROMArtworkRules.match(filename: "Pokemon Emerald.gba", paths: paths))
        XCTAssertNil(ROMArtworkRules.repository(filename: "game.iso"))
        XCTAssertEqual(ROMArtworkRules.repository(for: ROMFolderGame(relativePath: "PSP/game.iso", filename: "game.iso", title: "Game", fileSize: 1)), "Sony_-_PlayStation_Portable")
        XCTAssertEqual(ROMArtworkRules.repository(filename: "Metal Slug.neo"), "SNK_-_Neo_Geo")
        XCTAssertNotEqual(ROMArtworkRules.repository(filename: "game.gba"), ROMArtworkRules.repository(filename: "game.gb"))
    }
    func testLoosePSPISOAndPBPHeadersAndRootPSPFolderDetection() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let downloads = root.appendingPathComponent("Downloads", isDirectory: true)
        let pspRoot = root.appendingPathComponent("PSP", isDirectory: true)
        try FileManager.default.createDirectory(at: downloads, withIntermediateDirectories: true)
        try FileManager.default.createDirectory(at: pspRoot, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }

        var isoPvd = Data(count: 0x8020)
        isoPvd.replaceSubrange(0x8008..<(0x8008 + 8), with: Data("PSP GAME".utf8))
        let loosePvdIso = downloads.appendingPathComponent("loose_pvd.iso")
        try isoPvd.write(to: loosePvdIso)
        XCTAssertEqual(ROMContentInspector.detectDiscSystem(at: loosePvdIso, filename: "loose_pvd.iso"), .playStationPortable)

        var isoMarker = Data(count: 512)
        isoMarker.replaceSubrange(128..<(128 + 8), with: Data("PSP_GAME".utf8))
        let looseMarkerIso = downloads.appendingPathComponent("loose_marker.iso")
        try isoMarker.write(to: looseMarkerIso)
        XCTAssertEqual(ROMContentInspector.detectDiscSystem(at: looseMarkerIso, filename: "loose_marker.iso"), .playStationPortable)

        var pspPbp = Data(count: 64)
        pspPbp.replaceSubrange(0..<4, with: Data([0x00, 0x50, 0x42, 0x50]))
        pspPbp[0x20] = 40 // data.psp offset = 40
        pspPbp[0x24] = 56 // data.psar offset = 56
        pspPbp.replaceSubrange(40..<44, with: Data([0x7E, 0x50, 0x53, 0x50])) // ~PSP
        let loosePspPbp = downloads.appendingPathComponent("homebrew.pbp")
        try pspPbp.write(to: loosePspPbp)
        XCTAssertEqual(ROMContentInspector.detectDiscSystem(at: loosePspPbp, filename: "homebrew.pbp"), .playStationPortable)

        var ps1Pbp = Data(count: 80)
        ps1Pbp.replaceSubrange(0..<4, with: Data([0x00, 0x50, 0x42, 0x50]))
        ps1Pbp[0x20] = 40
        ps1Pbp[0x24] = 48
        ps1Pbp.replaceSubrange(48..<56, with: Data("PSISOIMG".utf8))
        let loosePs1Pbp = downloads.appendingPathComponent("ps1_classic.pbp")
        try ps1Pbp.write(to: loosePs1Pbp)
        XCTAssertEqual(ROMContentInspector.detectDiscSystem(at: loosePs1Pbp, filename: "ps1_classic.pbp"), .playStation)

        let scannedDownloads = try ROMFolderScanner.scan(downloads)
        for name in ["loose_pvd.iso", "loose_marker.iso", "homebrew.pbp"] {
            let rom = try XCTUnwrap(scannedDownloads.games.first { $0.filename == name })
            XCTAssertEqual(IntegratedEmulatorSupport.system(for: rom), .playStationPortable, name)
        }
        let ps1Rom = try XCTUnwrap(scannedDownloads.games.first { $0.filename == "ps1_classic.pbp" })
        XCTAssertEqual(IntegratedEmulatorSupport.system(for: ps1Rom), .playStation)

        // Direct PSP root folder (no inner PSP subfolder in relativePath)
        try Data([1, 2, 3, 4]).write(to: pspRoot.appendingPathComponent("direct.iso"))
        let scannedPspRoot = try ROMFolderScanner.scan(pspRoot)
        let directRom = try XCTUnwrap(scannedPspRoot.games.first { $0.filename == "direct.iso" })
        XCTAssertEqual(IntegratedEmulatorSupport.system(for: directRom), .playStationPortable)
    }

    func testGamingModePresentationLabelsAndDesktopPlatformFiltering() throws {
        XCTAssertEqual(GamingModePresentation.localAvailabilityLabel, "Disponível")
        XCTAssertEqual(GamingModePresentation.computerAvailabilityLabel, "No computador")
        for label in [GamingModePresentation.localAvailabilityLabel, GamingModePresentation.computerAvailabilityLabel] {
            for forbidden in ["Brum Core", "BRUM Core", "mGBA", "PPSSPP", "SkyEmu", "RetroArch", "M.U.R.B", "MURB Engine"] {
                XCTAssertFalse(label.contains(forbidden))
            }
        }

        let json = """
        [
          {"id":"pc-mislabeled","title":"Cyberpunk","description":"","category":"classic","platform":"PC","store":"steam","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":10,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""},
          {"id":"win-exe","title":"Installer.exe","description":"","category":"classic","platform":"gba","store":"local","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":0,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""},
          {"id":"steam-game","title":"Half-Life 2","description":"","category":"modern","platform":"Steam","store":"steam","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":0,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""},
          {"id":"pc-psp","title":"Crisis Core","description":"","category":"classic","platform":"PSP","store":"local","genre":"","collectionId":"","sizeBytes":0,"playtimeMinutes":0,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":0,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":true,"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""}
        ]
        """.data(using: .utf8)!
        let original = try JSONDecoder().decode([Game].self, from: json)
        let localGba = ROMFolderGame(relativePath: "gba/minish.gba", filename: "minish.gba", title: "Minish Cap", fileSize: 1024)
        let snapshot = GamingModeCatalog.buildSnapshot(local: [localGba], records: [], computer: original)
        XCTAssertEqual(snapshot.library.map(\.id), ["pc:pc-psp", "local:gba/minish.gba"])
        XCTAssertEqual(original.count, 4)
    }

    func testStreamingInspectorHandlesMultiChunkISOAndReleasesResources() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("brum-iso-stream-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }

        let totalBytes = 2_500_000
        var pspData = Data(count: totalBytes)
        pspData.replaceSubrange(0x8000..<(0x8000 + 6), with: Data([0x01, 0x43, 0x44, 0x30, 0x30, 0x31]))
        pspData.replaceSubrange(0x8008..<(0x8008 + 8), with: Data("PSP GAME".utf8))
        let isoURL = root.appendingPathComponent("TestPSP.iso")
        try pspData.write(to: isoURL)

        let expectedHash = SHA256.hash(data: pspData).map { String(format: "%02x", $0) }.joined()
        let identity = try ROMContentInspector.inspect(url: isoURL, filename: "TestPSP.iso")
        XCTAssertEqual(identity.systemID, .playStationPortable)
        XCTAssertEqual(identity.contentSHA256, expectedHash)
    }

    @MainActor func testAchievementOverlayPayloadSanitizationAndDeduplication() {
        let valid = BrumAchievementOverlayPayload.fromBridgeEvent([
            "type": "achievement_unlocked",
            "gameId": "777",
            "achievement": [
                "id": "102",
                "title": "Primeira vitória",
                "description": "Vença sua primeira batalha.",
                "points": 10,
                "badgeUrl": "https://media.retroachievements.org/Badge/00102.png"
            ]
        ])
        XCTAssertNotNil(valid)
        XCTAssertEqual(valid?.eventID, "ra:777:102")
        XCTAssertEqual(valid?.points, 10)
        XCTAssertNotNil(valid?.badgeURL)

        let unsafe = BrumAchievementOverlayPayload(
            eventID: "evt-unsafe",
            achievementID: "5",
            title: "  Teste  ",
            description: "Desc",
            points: -99,
            badgeURL: "http://evil.example/Badge/5.png"
        )
        XCTAssertEqual(unsafe.title, "Teste")
        XCTAssertEqual(unsafe.points, 0)
        XCTAssertNil(unsafe.badgeURL)
        XCTAssertNil(BrumAchievementOverlayPayload.validatedBadgeURL("https://evil.example/Badge/5.png"))
        XCTAssertNil(BrumAchievementOverlayPayload.validatedBadgeURL("https://media.retroachievements.org/Other/5.png"))

        let coord = BrumAchievementOverlayCoordinator.shared
        coord.resetForTesting()
        XCTAssertTrue(coord.markSeen("ra:777:102"))
        XCTAssertFalse(coord.markSeen("ra:777:102"))
        XCTAssertTrue(coord.markSeen("ra:777:103"))
        coord.resetForTesting()
    }

    func testRetroAchievementsConsoleIDsAndOfficialROMHash() throws {
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "atari2600"), 25)
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "a2600"), 25)
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "gamecube"), 16)
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "gba"), 5)
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "psp"), 41)
        XCTAssertEqual(BrumRetroAchievementsHashBridge.consoleID(forSystemID: "3ds"), 0)

        var romBytes = Data(repeating: 0xAA, count: 1024)
        romBytes.replaceSubrange(0xA0..<0xAC, with: Data("BRUMRAHASH01".utf8))
        let expectedMD5 = Insecure.MD5.hash(data: romBytes).map { String(format: "%02x", $0) }.joined()

        var dataErr: NSString?
        let dataHash = BrumRetroAchievementsHashBridge.computeHash(for: romBytes, filename: "Sample.gba", systemID: "gba", errorMessage: &dataErr)
        XCTAssertNil(dataErr)
        XCTAssertEqual(dataHash, expectedMD5)

        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("brum-ra-\(UUID().uuidString).gba")
        try romBytes.write(to: tmp)
        defer { try? FileManager.default.removeItem(at: tmp) }

        var fileErr: NSString?
        let fileHash = BrumRetroAchievementsHashBridge.computeHash(forFileAtPath: tmp.path, systemID: "gba", errorMessage: &fileErr)
        XCTAssertNil(fileErr)
        XCTAssertEqual(fileHash, expectedMD5)

        var err3DS: NSString?
        XCTAssertNil(BrumRetroAchievementsHashBridge.computeHash(forFileAtPath: tmp.path, systemID: "3ds", errorMessage: &err3DS))
        XCTAssertNotNil(err3DS)
    }

    func testRetroAchievementsResolveGameIDAndPatchUnlocksParsing() throws {
        XCTAssertEqual(try PocketRAClient.parseGameIDResponse(Data(#"{"Success":true,"GameID":14402}"#.utf8)), 14402)
        XCTAssertEqual(try PocketRAClient.parseGameIDResponse(Data(#"{"Success":true,"GameID":0}"#.utf8)), 0)
        XCTAssertThrowsError(try PocketRAClient.parseGameIDResponse(Data(#"{"Success":false,"Error":"Invalid hash"}"#.utf8)))

        let patchJSON = """
        {
          "Success": true,
          "PatchData": {
            "ID": 14402,
            "Title": "Pokemon - FireRed Version",
            "Achievements": [
              {"ID": 101, "Title": "Primeiro Passo", "Description": "Escolha seu inicial", "Points": 5, "BadgeName": "00101", "Flags": 3},
              {"ID": 102, "Title": "Campeao", "Description": "Venca a Liga", "Points": 25, "BadgeName": "00102", "Flags": 3},
              {"ID": 103, "Title": "Pendente", "Description": "Ainda bloqueada", "Points": 10, "BadgeName": "00103", "Flags": 3},
              {"ID": 104, "Title": "Nao Oficial", "Description": "Ignorada", "Points": 1, "BadgeName": "00104", "Flags": 5}
            ]
          }
        }
        """
        let softUnlocks = #"{"Success":true,"UserUnlocks":[101,102]}"#
        let hardUnlocks = #"{"Success":true,"UserUnlocks":[101]}"#
        let decoded = try PocketProgress.decodePatchAndUnlocks(
            patchData: Data(patchJSON.utf8),
            softcoreUnlocksData: Data(softUnlocks.utf8),
            hardcoreUnlocksData: Data(hardUnlocks.utf8),
            username: "tester",
            expectedID: 14402
        )
        XCTAssertEqual(decoded.gameID, 14402)
        XCTAssertEqual(decoded.title, "Pokemon - FireRed Version")
        XCTAssertEqual(decoded.achievements.count, 3)
        XCTAssertEqual(decoded.unlocked, 2)
        let first = try XCTUnwrap(decoded.achievements.first { $0.id == "101" })
        XCTAssertTrue(first.unlocked)
        XCTAssertEqual(first.hardcore, true)
        XCTAssertEqual(first.badgeUrl, "https://media.retroachievements.org/Badge/00101.png")
        let second = try XCTUnwrap(decoded.achievements.first { $0.id == "102" })
        XCTAssertTrue(second.unlocked)
        XCTAssertEqual(second.hardcore, false)
        let third = try XCTUnwrap(decoded.achievements.first { $0.id == "103" })
        XCTAssertFalse(third.unlocked)
    }

    @MainActor func testBrumAchievementCardViewCustomDesignLayoutAndPreview() {
        let card = BrumAchievementCardView()
        card.configure(with: BrumAchievementOverlayPayload(
            eventID: "ra:100:1",
            achievementID: "1",
            eyebrow: "CONQUISTA DESBLOQUEADA",
            title: "Primeiro Passo em Kanto",
            description: "Escolha seu primeiro parceiro no laboratório do Prof. Oak.",
            points: 25
        ))
        XCTAssertFalse(card.isUserInteractionEnabled)
        XCTAssertEqual(card.accessibilityIdentifier, "ra:100:1")

        let size = card.systemLayoutSizeFitting(
            CGSize(width: 390, height: UIView.layoutFittingCompressedSize.height),
            withHorizontalFittingPriority: .required,
            verticalFittingPriority: .fittingSizeLevel
        )
        XCTAssertEqual(size.width, 390, accuracy: 0.5)
        XCTAssertGreaterThanOrEqual(size.height, 86)
        card.frame = CGRect(origin: .zero, size: size)
        card.layoutIfNeeded()
        XCTAssertFalse(card.hasAmbiguousLayout)

        card.configure(with: BrumAchievementOverlayPayload(
            eventID: "pokedex:25:shiny",
            eyebrow: "✦ NOVO POKÉMON SHINY DESCOBERTO!",
            title: "025 — Pikachu",
            description: "Pokémon FireRed Version · Viridian Forest",
            pillText: "✦ SHINY",
            pokedexNationalDexNumber: 25,
            isShinyDiscovery: true
        ))
        let shinySize = card.systemLayoutSizeFitting(
            CGSize(width: 390, height: UIView.layoutFittingCompressedSize.height),
            withHorizontalFittingPriority: .required,
            verticalFittingPriority: .fittingSizeLevel
        )
        XCTAssertGreaterThanOrEqual(shinySize.height, 86)
        card.frame = CGRect(origin: .zero, size: shinySize)
        card.layoutIfNeeded()
        XCTAssertFalse(card.hasAmbiguousLayout)

        let coord = BrumAchievementOverlayCoordinator.shared
        coord.resetForTesting()
        coord.enqueuePreview(BrumAchievementOverlayPayload(title: "Prévia 1", points: 10))
        XCTAssertNotNil(coord.current)
        XCTAssertTrue(coord.current?.eventID.hasPrefix("preview:") == true)
        coord.resetForTesting()
    }
}
