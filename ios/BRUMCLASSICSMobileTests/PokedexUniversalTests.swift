import XCTest
@testable import BRUMCLASSICSMobile

final class PokedexUniversalTests: XCTestCase {
    func testRegionalCountersOnlyIncludeVisibleCaptures() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let store = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root))
        for shiny in [false, true] {
            _ = try store.recordCapture(nationalDexNumber: 1, isShiny: shiny, gameTitle: "Fixture")
        }
        for scope in ["all", "gen1", "gen2"] {
            let view = try store.projectedView(scope: scope)
            let expected = scope == "gen2" ? 0 : 1
            XCTAssertEqual(view.summary.normalDiscovered, expected, scope)
            XCTAssertEqual(view.summary.shinyDiscovered, expected, scope)
        }
    }

    func testCatalogFamilySyncAndDefaultRegions() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let store = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root))
        for version in ["1.0.0", "1.1.0", "1.20.31"] {
            XCTAssertTrue(PokedexUniversalStore.isSupportedCatalogVersion(version))
            let empty = try store.loadSyncState()
            var json = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(empty)) as? [String: Any])
            json["catalogVersion"] = version
            let payload = try JSONDecoder().decode(PokedexSyncStateDocument.self, from: JSONSerialization.data(withJSONObject: json))
            XCTAssertEqual(try store.mergeSyncPayload(payload).totalRecords, 0)
        }
        for version in ["1.", "1.1", "1.01.0", "1.1.0\n", "1.1.0-extra", "1.x.0", "01.0.0", "2.0.0", "1.1.0.0"] {
            XCTAssertFalse(PokedexUniversalStore.isSupportedCatalogVersion(version), version)
        }
        XCTAssertEqual(try store.projectedView().tabs.pokemon.count, 809)
        XCTAssertEqual(try store.projectedView(scope: "pilot").tabs.pokemon.count, 151)
        for (generation, count) in [151, 100, 135, 107, 156, 72, 88].enumerated() {
            let entries = try store.projectedView(scope: "gen\(generation + 1)").tabs.pokemon
            XCTAssertEqual(entries.count, count)
            XCTAssertTrue(entries.allSatisfy { !$0.discovered && $0.name == "???" && $0.types.isEmpty && $0.abilities.isEmpty && $0.heightMeters == nil && $0.weightKg == nil && $0.capture == nil })
        }
        XCTAssertEqual(try store.loadSyncState().catalogVersion, "1.1.0")
        let sender = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root.appendingPathComponent("sender")))
        for dex in [25, 152, 252, 387, 494, 650, 809] {
            for shiny in [false, true] {
                _ = try sender.recordCapture(nationalDexNumber: dex, isShiny: shiny,
                    gameTitle: "Synthetic source \(dex)", gameId: "fixture-\(dex)", systemId: "fixture",
                    capturedAt: "2026-12-03T07:00:00.123456789-03:00", captureLocation: "Fixture location")
            }
        }
        let payload = try sender.loadSyncState()
        XCTAssertEqual(try store.mergeSyncPayload(payload).addedCount, 14)
        XCTAssertEqual(try store.mergeSyncPayload(payload).addedCount, 0)
        XCTAssertEqual(try store.loadSyncState().contentSha256, payload.contentSha256)
    }

    @MainActor
    func testCaptureRetryOnlySchedulesRecoverableStorageFailures() {
        XCTAssertFalse(PokedexUniversalCoordinator.shouldRetryCapturePersistence(PokedexUniversalError.invalidSpecies(0)))
        XCTAssertFalse(PokedexUniversalCoordinator.shouldRetryCapturePersistence(PokedexUniversalError.invalidBackup("campo inválido")))
        XCTAssertFalse(PokedexUniversalCoordinator.shouldRetryCapturePersistence(PokedexUniversalError.checksumMismatch))
        XCTAssertFalse(PokedexUniversalCoordinator.shouldRetryCapturePersistence(NSError(domain: NSCocoaErrorDomain, code: CocoaError.Code.fileReadCorruptFile.rawValue)))
        XCTAssertTrue(PokedexUniversalCoordinator.shouldRetryCapturePersistence(NSError(domain: NSCocoaErrorDomain, code: CocoaError.Code.fileWriteOutOfSpace.rawValue)))
        XCTAssertTrue(PokedexUniversalCoordinator.shouldRetryCapturePersistence(NSError(domain: NSCocoaErrorDomain, code: CocoaError.Code.fileReadNoPermission.rawValue)))
    }

    func testSyncRejectsTamperingAndUnsupportedHeadersWithoutChangingCollection() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let store = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root))
        _ = try store.recordCapture(nationalDexNumber: 7, isShiny: false, gameTitle: "FireRed")
        let original = try store.loadSyncState()
        var payload = original
        payload.records = [] // Keep the original hash: this must never erase or certify corrupted data.
        XCTAssertThrowsError(try store.mergeSyncPayload(payload))
        for (field, value) in [("schemaVersion", 99 as Any), ("extensionId", "other.extension" as Any),
                               ("catalogVersion", "99.0.0" as Any)] {
            var json = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(original)) as? [String: Any])
            json[field] = value
            let unsupported = try JSONDecoder().decode(PokedexSyncStateDocument.self, from: JSONSerialization.data(withJSONObject: json))
            XCTAssertThrowsError(try store.mergeSyncPayload(unsupported))
        }
        XCTAssertEqual(try store.loadSyncState(), original)
        XCTAssertNoThrow(try store.mergeSyncPayload(original))
    }

    @MainActor
    func testDiscoveryRetriesFailedPersistenceWithoutRecaptureOrDuplicatePopup() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let registry = BrumExtensionRegistry(storageRoot: root)
        let store = PokedexUniversalStore(registry: registry)
        let profileID = "retry-\(UUID().uuidString)"
        let coordinator = PokedexUniversalCoordinator(store: store, profileID: profileID)
        var discoveries: [PokedexDiscoveryEvent] = []
        store.onDiscovery = { discoveries.append($0) }
        let profile = try registry.isolatedStorageURL(for: BrumExtensionManifest.pokedexUniversal.id, profileID: profileID)
        let collection = profile.appendingPathComponent("collection-v1.json")
        // Block only this test's collection file. Existing user files are never involved.
        try FileManager.default.createDirectory(at: collection, withIntermediateDirectories: true)
        coordinator.handleDetectedCapture(nationalDexNumber: 7, isShiny: false, gameTitle: "FireRed",
                                          gameID: "fr", systemID: "gba", captureLocation: "Pallet Town")
        XCTAssertEqual(discoveries.count, 0)
        try FileManager.default.removeItem(at: collection)
        coordinator.retryPendingCaptures()
        XCTAssertEqual(discoveries.count, 1)
        XCTAssertEqual(try store.loadSyncState(profileID: profileID).records.first?.nationalDexNumber, 7)
        let firstTimestamp = discoveries.first?.capturedAt
        coordinator.retryPendingCaptures()
        coordinator.handleDetectedCapture(nationalDexNumber: 7, isShiny: false, gameTitle: "FireRed",
                                          gameID: "fr", systemID: "gba", captureLocation: "Route 1")
        XCTAssertEqual(discoveries.count, 1)
        XCTAssertEqual(try store.loadSyncState(profileID: profileID).records.first?.capturedAt, firstTimestamp)
    }

    func testBackupRejectsForeignProfileAndAtomicInvalidBatch() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let store = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root))
        let capture = try store.recordCapture(ownerProfileId: "other", nationalDexNumber: 25, isShiny: false,
            gameTitle: "FireRed", gameId: "fr", systemId: "gba", capturedAt: "2026-11-22T10:00:00Z")
        let backup = try store.exportBackup(profileID: "other")
        XCTAssertThrowsError(try store.restoreBackup(profileID: "primary", bundle: backup))
        XCTAssertEqual(try store.loadSyncState(profileID: "primary").records.count, 0)
        var validJSON = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(capture.record)) as? [String: Any])
        validJSON["ownerProfileId"] = "primary"
        let valid = try JSONDecoder().decode(PokedexCaptureRecord.self, from: JSONSerialization.data(withJSONObject: validJSON))
        XCTAssertThrowsError(try store.mergeCollection(profileID: "primary", incomingRecords: [valid, capture.record]))
        XCTAssertEqual(try store.loadSyncState(profileID: "primary").records.count, 0)
    }

    func testRawTimestampBackupRoundTripsAndDelimiterRejected() throws {
        let whole = try XCTUnwrap(PokedexUniversalStore.parseIsoEpochMillis("2026-11-22T10:00:00Z"))
        XCTAssertEqual(PokedexUniversalStore.parseIsoEpochMillis("2026-11-22T10:00:00.123456789Z"), whole + 123)
        XCTAssertEqual(PokedexUniversalStore.parseIsoEpochMillis("2026-11-22T10:00:00.999999999Z"), whole + 999)
        XCTAssertEqual(PokedexUniversalStore.parseIsoEpochMillis("2026-11-22T07:00:00-03:00"), whole)
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let store = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: root))
        for (index, timestamp) in ["2026-11-22T10:00:00Z", "2026-11-22T10:00:00.000Z",
                                   "2026-11-22T07:00:00-03:00", "2026-11-22T10:00:00.123456789Z"].enumerated() {
            let profile = "timestamp_\(index)"
            let result = try store.recordCapture(ownerProfileId: profile, nationalDexNumber: 25, isShiny: false,
                gameTitle: "FireRed", capturedAt: timestamp)
            XCTAssertEqual(result.record.capturedAt, timestamp)
            let backup = try store.exportBackup(profileID: profile)
            XCTAssertNoThrow(try store.restoreBackup(profileID: profile, bundle: backup))
            XCTAssertEqual(try store.loadSyncState(profileID: profile).contentSha256, backup.contentSha256)
        }
        XCTAssertThrowsError(try store.recordCapture(nationalDexNumber: 25, isShiny: false, gameTitle: "a|b"))
        let existing = try store.recordCapture(nationalDexNumber: 25, isShiny: false, gameTitle: "FireRed", capturedAt: "2026-11-22T10:00:00.000Z")
        var incomingJSON = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(existing.record)) as? [String: Any])
        incomingJSON["captureId"] = "000-earlier-id"
        incomingJSON["capturedAt"] = "2026-11-22T10:00:00Z"
        let incoming = try JSONDecoder().decode(PokedexCaptureRecord.self, from: JSONSerialization.data(withJSONObject: incomingJSON))
        let merged = try store.mergeCollection(incomingRecords: [incoming])
        XCTAssertEqual(merged.replacedWithEarlierCount, 1)
        XCTAssertEqual(try store.loadSyncState().records.first?.captureId, "000-earlier-id")
    }

    func testExtensionManifestRejectsArbitraryDynamicCodeOnIOS() {
        XCTAssertNoThrow(try BrumExtensionManifest.pokedexUniversal.validate())

        let badManifest = BrumExtensionManifest(
            id: "brum.ext.pokedex",
            number: "001",
            schemaVersion: 1,
            version: "1.0.0",
            title: "Pokédex",
            shortTitle: "Pokédex",
            description: "Teste",
            category: "gamepad-extension",
            codeExecutionPolicy: "remote-downloaded-js",
            defaultEnabled: true,
            permissions: ["brum-core:events.read"],
            capabilities: [],
            platforms: ["ios"],
            uiContract: BrumExtensionManifest.pokedexUniversal.uiContract
        )
        XCTAssertThrowsError(try badManifest.validate()) { error in
            XCTAssertEqual(error as? BrumExtensionError, .dynamicCodeExecutionForbidden)
        }
    }

    func testPokedexFirstCapturePermanenceNormalAndShinyIndependenceAndRedaction() throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("PokedexUniversalTests-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let registry = BrumExtensionRegistry(storageRoot: tempRoot)
        var notifications: [PokedexDiscoveryEvent] = []
        let store = PokedexUniversalStore(registry: registry, deviceID: "iphone-test")
        store.onDiscovery = { notifications.append($0) }

        // 1. Capture normal Pikachu (#25) in FireRed
        let first = try store.recordCapture(
            ownerProfileId: "gusta",
            nationalDexNumber: 25,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameId: "firered-1",
            systemId: "gba",
            capturedAt: "2026-11-22T10:00:00Z",
            captureLocation: "Viridian Forest"
        )
        XCTAssertTrue(first.recorded)
        XCTAssertFalse(first.duplicate)
        XCTAssertEqual(first.record.speciesName, "Pikachu")
        XCTAssertEqual(first.record.category, "normal")
        XCTAssertEqual(notifications.count, 1)
        XCTAssertEqual(notifications[0].headline, "025 — Pikachu")

        // 2. Capture another normal Pikachu in Platinum -> must NOT overwrite or emit second notification
        let duplicate = try store.recordCapture(
            ownerProfileId: "gusta",
            nationalDexNumber: 25,
            isShiny: false,
            gameTitle: "Pokémon Platinum Version",
            gameId: "plat-1",
            systemId: "nds",
            capturedAt: "2026-11-22T11:00:00Z",
            captureLocation: "Trophy Garden"
        )
        XCTAssertFalse(duplicate.recorded)
        XCTAssertTrue(duplicate.duplicate)
        XCTAssertEqual(duplicate.record.firstCapturedGame, "Pokémon FireRed Version")
        XCTAssertEqual(duplicate.record.captureLocation, "Viridian Forest")
        XCTAssertEqual(notifications.count, 1)

        // 3. Capture SHINY Pikachu -> independent record in Shinies tab, must NOT overwrite normal Pikachu
        let shiny = try store.recordCapture(
            ownerProfileId: "gusta",
            nationalDexNumber: 25,
            isShiny: true,
            gameTitle: "Pokémon FireRed Version",
            gameId: "firered-1",
            systemId: "gba",
            capturedAt: "2026-11-22T12:00:00Z",
            captureLocation: ""
        )
        XCTAssertTrue(shiny.recorded)
        XCTAssertEqual(shiny.record.category, "shiny")
        XCTAssertEqual(shiny.record.captureLocation, PokedexUniversalStore.unknownLocation)
        XCTAssertEqual(notifications.count, 2)
        XCTAssertTrue(notifications[1].isShiny)

        // 4. Check view projection & redaction of undiscovered species (#1 Bulbasaur)
        let view = try store.projectedView(profileID: "gusta", platform: "ios")
        XCTAssertEqual(view.summary.normalDiscovered, 1)
        XCTAssertEqual(view.summary.normalAvailableTotal, 809)
        XCTAssertEqual(view.summary.shinyDiscovered, 1)

        let bulbasaur = try XCTUnwrap(view.tabs.pokemon.first(where: { $0.nationalDexNumber == 1 }))
        XCTAssertEqual(bulbasaur.formattedNumber, "001")
        XCTAssertFalse(bulbasaur.discovered)
        XCTAssertTrue(bulbasaur.silhouetteOnly)
        XCTAssertEqual(bulbasaur.name, "???")
        XCTAssertEqual(bulbasaur.genus, "???")
        XCTAssertEqual(bulbasaur.description, "???")
        XCTAssertTrue(bulbasaur.types.isEmpty)
        XCTAssertNil(bulbasaur.heightMeters)
        XCTAssertNil(bulbasaur.weightKg)
        XCTAssertTrue(bulbasaur.abilities.isEmpty)
        XCTAssertNil(bulbasaur.capture)
        XCTAssertNil(bulbasaur.spriteAsset.normalKey)
        XCTAssertEqual(bulbasaur.spriteAsset.activeKey, "pokedex/silhouette/001")

        let pikachuNormal = try XCTUnwrap(view.tabs.pokemon.first(where: { $0.nationalDexNumber == 25 }))
        XCTAssertTrue(pikachuNormal.discovered)
        XCTAssertEqual(pikachuNormal.name, "Pikachu")
        XCTAssertEqual(pikachuNormal.capture?.firstCapturedGame, "Pokémon FireRed Version")

        // Verify independent Shiny tab: captured #025 Shiny is discovered, uncaptured #001 Shiny stays black silhouette + "???"
        XCTAssertEqual(view.tabs.shinies.count, 809)
        let pikachuShiny = try XCTUnwrap(view.tabs.shinies.first(where: { $0.nationalDexNumber == 25 }))
        XCTAssertTrue(pikachuShiny.discovered)
        XCTAssertTrue(pikachuShiny.isShiny)
        XCTAssertFalse(pikachuShiny.silhouetteOnly)

        let bulbasaurShiny = try XCTUnwrap(view.tabs.shinies.first(where: { $0.nationalDexNumber == 1 }))
        XCTAssertFalse(bulbasaurShiny.discovered)
        XCTAssertTrue(bulbasaurShiny.silhouetteOnly)
        XCTAssertTrue(bulbasaurShiny.isShiny)
        XCTAssertEqual(bulbasaurShiny.name, "???")
        XCTAssertEqual(bulbasaurShiny.description, "???")
        XCTAssertTrue(bulbasaurShiny.types.isEmpty)
        XCTAssertNil(bulbasaurShiny.capture)

        // Independent Normal vs Shiny unlock rule: capturing Normal Charmander (#4) MUST NOT unlock Shiny Charmander
        _ = try store.recordCapture(
            ownerProfileId: "gusta",
            nationalDexNumber: 4,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameId: "firered-1",
            systemId: "gba",
            capturedAt: "2026-11-22T13:00:00Z",
            captureLocation: "Pallet Town"
        )
        let afterNormalCharmander = try store.projectedView(profileID: "gusta", platform: "ios")
        let charmanderNormal = try XCTUnwrap(afterNormalCharmander.tabs.pokemon.first(where: { $0.nationalDexNumber == 4 }))
        let charmanderShiny = try XCTUnwrap(afterNormalCharmander.tabs.shinies.first(where: { $0.nationalDexNumber == 4 }))
        XCTAssertTrue(charmanderNormal.discovered)
        XCTAssertFalse(charmanderShiny.discovered)
        XCTAssertTrue(charmanderShiny.silhouetteOnly)
        XCTAssertEqual(charmanderShiny.name, "???")

        // 5. Verify CoreGraphics silhouette pixel mask turns colored pixels pure black (0,0,0) while preserving transparency
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: 4, height: 4))
        let coloredTestSprite = renderer.image { ctx in
            UIColor.yellow.setFill()
            ctx.fill(CGRect(x: 1, y: 1, width: 2, height: 2))
        }
        let maskImage = PokedexPixelSprite.silhouette(coloredTestSprite)
        let maskCG = try XCTUnwrap(maskImage.cgImage)
        var rgba = [UInt8](repeating: 255, count: maskCG.width * maskCG.height * 4)
        let checkCtx = CGContext(
            data: &rgba,
            width: maskCG.width,
            height: maskCG.height,
            bitsPerComponent: 8,
            bytesPerRow: maskCG.width * 4,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )
        checkCtx?.clear(CGRect(x: 0, y: 0, width: maskCG.width, height: maskCG.height))
        checkCtx?.draw(maskCG, in: CGRect(x: 0, y: 0, width: maskCG.width, height: maskCG.height))
        // Corner pixel (0,0) must stay transparent; center pixel must be pure black (0,0,0,255)
        XCTAssertEqual(rgba[3], 0)
        let midIndex = ((maskCG.height / 2) * maskCG.width + (maskCG.width / 2)) * 4
        XCTAssertEqual(rgba[midIndex], 0)
        XCTAssertEqual(rgba[midIndex + 1], 0)
        XCTAssertEqual(rgba[midIndex + 2], 0)
        XCTAssertEqual(rgba[midIndex + 3], 255)

        // 6. Backup & restore verification with SHA-256
        let backup = try store.exportBackup(profileID: "gusta")
        XCTAssertEqual(backup.recordCount, 3)

        let cleanRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("PokedexRestore-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: cleanRoot) }

        let cleanStore = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: cleanRoot))
        let restored = try cleanStore.restoreBackup(profileID: "gusta", bundle: backup)
        XCTAssertEqual(restored.totalRecords, 3)
        XCTAssertEqual(restored.contentSha256, backup.contentSha256)

        // 7. Verify full 809-species offline catalog (Gen 1..7 #001..#809) and fractional timestamp ordering
        let allView = try cleanStore.projectedView(profileID: "gusta", platform: "ios", scope: "all")
        XCTAssertEqual(allView.tabs.pokemon.count, 809)
        XCTAssertEqual(allView.tabs.pokemon.last?.formattedNumber, "809")
        XCTAssertEqual(allView.summary.totalCatalogSpecies, 809)
        let pidgey = try cleanStore.recordCapture(
            ownerProfileId: "gusta",
            nationalDexNumber: 16,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameId: "firered-1",
            systemId: "gba",
            capturedAt: "2026-11-22T10:00:00Z",
            captureLocation: "Route 1"
        )
        XCTAssertTrue(pidgey.recorded)
        XCTAssertEqual(pidgey.record.speciesName, "Pidgey")

        // A later timestamp with fractional seconds (.999Z) must NOT overwrite an earlier timestamp without fractional seconds (Z)
        var laterPidgey = pidgey.record
        laterPidgey = PokedexCaptureRecord(
            captureId: "later-pidgey-id",
            ownerProfileId: "gusta",
            nationalDexNumber: 16,
            formattedNumber: "016",
            generation: 1,
            speciesName: "Pidgey",
            speciesDescription: pidgey.record.speciesDescription,
            genus: pidgey.record.genus,
            spriteAsset: pidgey.record.spriteAsset,
            category: "normal",
            isShiny: false,
            firstCapturedGame: "Pokémon Platinum Version",
            firstCapturedGameId: "plat-1",
            systemId: "nds",
            capturedAt: "2026-11-22T10:00:00.999Z",
            captureLocation: "Route 229",
            sourceDeviceId: "pc-windows"
        )
        let mergeOutcome = try cleanStore.mergeCollection(profileID: "gusta", incomingRecords: [laterPidgey], incomingOwnerProfileId: "gusta")
        XCTAssertEqual(mergeOutcome.replacedWithEarlierCount, 0)
        XCTAssertEqual(mergeOutcome.preservedCount, 1)
    }

    @MainActor
    func testPokedexFrontendCoordinatorSpriteAndDiscoveryPopupContract() throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("PokedexFrontendTests-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let registry = BrumExtensionRegistry(storageRoot: tempRoot)
        _ = try registry.register(.pokedexUniversal)
        let store = PokedexUniversalStore(registry: registry, deviceID: "iphone-ui-test")
        let coordinator = PokedexUniversalCoordinator(store: store, profileID: "gusta")

        // 1. Initial state must be closed Pokédex device
        XCTAssertFalse(coordinator.isDeviceOpen)
        XCTAssertEqual(coordinator.selectedTab, .pokemon)
        XCTAssertEqual(coordinator.displayedEntries.count, 809)
        coordinator.selectScope("gen1")
        XCTAssertEqual(coordinator.displayedEntries.count, 151)
        coordinator.selectScope("gen7")
        XCTAssertEqual(coordinator.displayedEntries.count, 88)
        coordinator.searchQuery = "rowlet"
        XCTAssertTrue(coordinator.displayedEntries.isEmpty, "Region filters must not reveal undiscovered species names")
        coordinator.searchQuery = ""
        coordinator.selectScope("all")
        XCTAssertEqual(coordinator.displayedEntries.count, 809)

        // 2. Undiscovered species (#001 Bulbasaur) must NOT match search by hidden name "bulbasaur"
        coordinator.searchQuery = "bulbasaur"
        XCTAssertEqual(coordinator.displayedEntries.count, 0)

        // Searching by visible National Dex number (#001) MUST match
        coordinator.searchQuery = "001"
        XCTAssertEqual(coordinator.displayedEntries.count, 1)
        XCTAssertEqual(coordinator.displayedEntries.first?.name, "???")
        coordinator.searchQuery = ""

        // 3. Record capture of Pikachu (#25) and verify discovery popup payload
        coordinator.handleDetectedCapture(
            nationalDexNumber: 25,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Viridian Forest"
        )
        XCTAssertEqual(coordinator.projectedView.summary.normalDiscovered, 1)
        XCTAssertEqual(coordinator.selectedDexNumber, 25)

        // Discovered species (#025 Pikachu) CAN now be found by name
        coordinator.searchQuery = "pikachu"
        XCTAssertEqual(coordinator.displayedEntries.count, 1)
        XCTAssertEqual(coordinator.displayedEntries.first?.name, "Pikachu")
        coordinator.searchQuery = ""

        // 4. Normal and hidden species use exactly the same sprite alpha source.
        XCTAssertEqual(PokedexPixelSprite.url(for: 25, mode: .normal), PokedexPixelSprite.url(for: 25, mode: .silhouette))
        XCTAssertEqual(PokedexPixelSprite.url(for: 25, mode: .normal).lastPathComponent, "25.png")
        XCTAssertTrue(PokedexPixelSprite.url(for: 25, mode: .shiny).path.contains("/shiny/25.png"))

        // 5. Verify Bridge Event -> Discovery Overlay Payload
        let bridgeEvent: [String: Any] = [
            "type": "pokedex_discovery",
            "eventId": "pokedex-discovery:gusta:25:shiny",
            "discovery": [
                "nationalDexNumber": 25,
                "formattedNumber": "025",
                "speciesName": "Pikachu",
                "category": "shiny",
                "isShiny": true,
                "headline": "025 — Pikachu",
                "gameTitle": "Pokémon FireRed Version",
                "subtitle": "Registrado na Pokédex Universal"
            ]
        ]
        let overlayPayload = try XCTUnwrap(BrumAchievementOverlayPayload.fromPokedexBridgeEvent(bridgeEvent))
        XCTAssertEqual(overlayPayload.eyebrow, "✦ NOVO POKÉMON SHINY DESCOBERTO!")
        XCTAssertEqual(overlayPayload.title, "025 — Pikachu")
        XCTAssertEqual(overlayPayload.pillText, "✦ SHINY")
        XCTAssertEqual(overlayPayload.pokedexNationalDexNumber, 25)
        XCTAssertTrue(overlayPayload.isShinyDiscovery)
    }

    @MainActor
    func testStarterEvolutionNormalShinyIndependenceNoDuplicatesAndPersistence() throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("PokedexStarterEvolutionTests-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let registry = BrumExtensionRegistry(storageRoot: tempRoot)
        _ = try registry.register(.pokedexUniversal)
        let store = PokedexUniversalStore(registry: registry, deviceID: "iphone-starter-test")
        var events: [PokedexDiscoveryEvent] = []
        store.onDiscovery = { events.append($0) }
        let coordinator = PokedexUniversalCoordinator(store: store, profileID: "gusta")

        // 1. Starter Squirtle (#007 normal) chosen -> must register, reveal, and emit discovery popup once
        coordinator.handleDetectedCapture(
            nationalDexNumber: 7,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Pallet Town"
        )
        XCTAssertEqual(events.count, 1)
        XCTAssertEqual(events[0].nationalDexNumber, 7)
        XCTAssertEqual(events[0].isShiny, false)
        XCTAssertEqual(coordinator.projectedView.summary.normalDiscovered, 1)
        XCTAssertEqual(coordinator.selectedDexNumber, 7)

        // Duplicate Squirtle event (e.g. after receiving Oak's Pokédex) must not emit or overwrite
        coordinator.handleDetectedCapture(
            nationalDexNumber: 7,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Route 1"
        )
        XCTAssertEqual(events.count, 1)

        // 2. Capture normal Pidgey (#016), then evolve to normal Pidgeotto (#017)
        coordinator.handleDetectedCapture(
            nationalDexNumber: 16,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Route 1"
        )
        coordinator.handleDetectedCapture(
            nationalDexNumber: 17,
            isShiny: false,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Route 1"
        )
        XCTAssertEqual(events.count, 3)
        XCTAssertEqual(events[2].nationalDexNumber, 17)
        XCTAssertFalse(events[2].isShiny)
        let afterNormalEvo = try store.projectedView(profileID: "gusta", platform: "ios")
        XCTAssertTrue(try XCTUnwrap(afterNormalEvo.tabs.pokemon.first(where: { $0.nationalDexNumber == 16 })).discovered)
        XCTAssertTrue(try XCTUnwrap(afterNormalEvo.tabs.pokemon.first(where: { $0.nationalDexNumber == 17 })).discovered)
        XCTAssertFalse(try XCTUnwrap(afterNormalEvo.tabs.shinies.first(where: { $0.nationalDexNumber == 17 })).discovered)

        // 3. Shiny Rattata (#019) evolving into Shiny Raticate (#020) must unlock shiny ONLY (normal remains silhouette)
        coordinator.handleDetectedCapture(
            nationalDexNumber: 19,
            isShiny: true,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Route 2"
        )
        coordinator.handleDetectedCapture(
            nationalDexNumber: 20,
            isShiny: true,
            gameTitle: "Pokémon FireRed Version",
            gameID: "firered-1",
            systemID: "gba",
            captureLocation: "Route 2"
        )
        XCTAssertEqual(events.count, 5)
        XCTAssertEqual(events[4].nationalDexNumber, 20)
        XCTAssertTrue(events[4].isShiny)

        // 4. Reload from isolated disk storage (simulating app restart) and verify permanence & strict isolation
        let reloadedStore = PokedexUniversalStore(registry: BrumExtensionRegistry(storageRoot: tempRoot), deviceID: "iphone-starter-test")
        let persistedView = try reloadedStore.projectedView(profileID: "gusta", platform: "ios")
        XCTAssertEqual(persistedView.summary.normalDiscovered, 3) // #7, #16, #17
        XCTAssertEqual(persistedView.summary.shinyDiscovered, 2)  // #19, #20
        XCTAssertFalse(try XCTUnwrap(persistedView.tabs.pokemon.first(where: { $0.nationalDexNumber == 19 })).discovered)
        XCTAssertFalse(try XCTUnwrap(persistedView.tabs.pokemon.first(where: { $0.nationalDexNumber == 20 })).discovered)
        XCTAssertTrue(try XCTUnwrap(persistedView.tabs.shinies.first(where: { $0.nationalDexNumber == 20 })).discovered)
    }
}
