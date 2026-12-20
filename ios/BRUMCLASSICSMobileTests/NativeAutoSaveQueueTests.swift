import XCTest
@testable import BRUMCLASSICSMobile

final class NativeAutoSaveQueueTests: XCTestCase {
    private let fireRedKey = "classic:gba:sha256:" + String(repeating: "a", count: 64)
    private let platinumKey = "classic:nds:sha256:" + String(repeating: "b", count: 64)

    func testOfflineFireRedSrmQueuedBackoffAndFlushedOnReconnect() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("brum-native-queue-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let queueURL = tempDir.appendingPathComponent("pending-native-saves-v1.json")
        let queue = NativeAutoSaveQueue(queueFileURL: queueURL)
        XCTAssertEqual(queue.pendingCount, 0)

        let entry = NativeAutoSaveQueue.Entry(
            gameKey: fireRedKey,
            linkedGameId: "pc-firered-1",
            title: "Pokemon FireRed",
            systemId: "gba",
            savePath: "/var/mobile/Saves/gba/firered.srm",
            manifestPath: "/var/mobile/Saves/gba/firered.save.json",
            sha256: String(repeating: "f", count: 64),
            updatedAt: Date(timeIntervalSince1970: 1_000)
        )
        try queue.enqueue(entry)
        XCTAssertEqual(queue.pendingCount, 1)
        XCTAssertTrue(FileManager.default.fileExists(atPath: queueURL.path))

        // Reload from pending-native-saves-v1.json
        let reloaded = NativeAutoSaveQueue(queueFileURL: queueURL)
        let loaded = try XCTUnwrap(reloaded.entry(for: fireRedKey))
        XCTAssertEqual(loaded.savePath, "/var/mobile/Saves/gba/firered.srm")
        XCTAssertEqual(loaded.sha256, String(repeating: "f", count: 64))
        XCTAssertEqual(loaded.attempts, 0)

        // Exponential backoff progression: 30s -> 60s -> 120s -> 300s (capped)
        let t0 = Date(timeIntervalSince1970: 2_000)
        XCTAssertTrue(reloaded.markFailed(gameKey: fireRedKey, reason: "LAN offline", at: t0))
        XCTAssertEqual(reloaded.entry(for: fireRedKey)?.attempts, 1)
        XCTAssertTrue(reloaded.dueEntries(at: t0.addingTimeInterval(29)).isEmpty)
        XCTAssertEqual(reloaded.dueEntries(at: t0.addingTimeInterval(30)).count, 1)

        let t1 = t0.addingTimeInterval(30)
        XCTAssertTrue(reloaded.markFailed(gameKey: fireRedKey, reason: "Timeout 2", at: t1))
        XCTAssertTrue(reloaded.dueEntries(at: t1.addingTimeInterval(59)).isEmpty)
        XCTAssertEqual(reloaded.dueEntries(at: t1.addingTimeInterval(60)).count, 1)

        let t2 = t1.addingTimeInterval(60)
        XCTAssertTrue(reloaded.markFailed(gameKey: fireRedKey, reason: "Timeout 3", at: t2))
        XCTAssertTrue(reloaded.dueEntries(at: t2.addingTimeInterval(119)).isEmpty)
        XCTAssertEqual(reloaded.dueEntries(at: t2.addingTimeInterval(120)).count, 1)

        let t3 = t2.addingTimeInterval(120)
        XCTAssertTrue(reloaded.markFailed(gameKey: fireRedKey, reason: "Timeout 4", at: t3))
        XCTAssertTrue(reloaded.dueEntries(at: t3.addingTimeInterval(299)).isEmpty)
        XCTAssertEqual(reloaded.dueEntries(at: t3.addingTimeInterval(300)).count, 1)

        // Flushed upon reconnect
        XCTAssertTrue(reloaded.remove(gameKey: fireRedKey))
        let afterFlush = NativeAutoSaveQueue(queueFileURL: queueURL)
        XCTAssertEqual(afterFlush.pendingCount, 0)
    }

    func testConflictPreservesBothRevisionsWithoutOverwrite() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("brum-native-conflict-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let queueURL = tempDir.appendingPathComponent("pending-native-saves-v1.json")
        let conflictURL = tempDir.appendingPathComponent("save-conflicts-v1.json")
        let queue = NativeAutoSaveQueue(queueFileURL: queueURL)
        let conflicts = SaveConflictStore(storeURL: conflictURL)

        let entry = NativeAutoSaveQueue.Entry(
            gameKey: fireRedKey,
            linkedGameId: "pc-firered-1",
            title: "Pokemon FireRed",
            systemId: "gba",
            savePath: "/var/mobile/Saves/gba/firered.srm",
            sha256: String(repeating: "1", count: 64)
        )
        try queue.enqueue(entry)
        XCTAssertTrue(queue.markConflict(gameKey: fireRedKey, reason: "HTTP 409"))

        conflicts.record(SaveConflictStore.ConflictRecord(
            gameKey: fireRedKey,
            gameId: "pc-firered-1",
            title: "Pokemon FireRed",
            pcRevisionId: "native:v2:" + String(repeating: "c", count: 64),
            mobileRevisionId: "native:v2:" + String(repeating: "d", count: 64),
            savePath: "/var/mobile/Saves/gba/firered.srm",
            message: "Ambas revisões preservadas."
        ))

        let reloadedQueue = NativeAutoSaveQueue(queueFileURL: queueURL)
        XCTAssertEqual(reloadedQueue.conflictCount, 1)
        XCTAssertTrue(reloadedQueue.dueEntries(at: .distantFuture).isEmpty)

        let reloadedConflicts = SaveConflictStore(storeURL: conflictURL)
        let preserved = try XCTUnwrap(reloadedConflicts.conflict(for: fireRedKey))
        XCTAssertEqual(preserved.pcRevisionId, "native:v2:" + String(repeating: "c", count: 64))
        XCTAssertEqual(preserved.mobileRevisionId, "native:v2:" + String(repeating: "d", count: 64))
    }

    func testSavestatesStateAndOnbrumAreRejected() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("brum-native-reject-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let queue = NativeAutoSaveQueue(queueFileURL: tempDir.appendingPathComponent("pending-native-saves-v1.json"))

        XCTAssertFalse(NativeAutoSaveQueue.isEligibleBatterySavePath("/Saves/firered.state"))
        XCTAssertFalse(NativeAutoSaveQueue.isEligibleBatterySavePath("/Saves/firered.onbrum"))
        XCTAssertTrue(NativeAutoSaveQueue.isEligibleBatterySavePath("/Saves/firered.srm"))

        XCTAssertThrowsError(try queue.enqueue(NativeAutoSaveQueue.Entry(
            gameKey: fireRedKey,
            savePath: "/Saves/firered.state"
        )))
        XCTAssertThrowsError(try queue.enqueue(NativeAutoSaveQueue.Entry(
            gameKey: fireRedKey,
            savePath: "/Saves/firered.onbrum"
        )))
        XCTAssertEqual(queue.pendingCount, 0)
    }

    func testLanSaveSyncedAutoPullGuard() {
        XCTAssertTrue(NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: fireRedKey,
            activeEmulatorGameID: nil,
            isEmulatorRunning: false,
            autoSaveSyncEnabled: true
        ))
        XCTAssertFalse(NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: fireRedKey,
            activeEmulatorGameID: fireRedKey.uppercased(),
            isEmulatorRunning: true,
            autoSaveSyncEnabled: true
        ))
        XCTAssertFalse(NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: nil,
            activeEmulatorGameID: fireRedKey,
            isEmulatorRunning: true,
            autoSaveSyncEnabled: true
        ))
        XCTAssertTrue(NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: platinumKey,
            activeEmulatorGameID: fireRedKey,
            isEmulatorRunning: true,
            autoSaveSyncEnabled: true
        ))
        XCTAssertFalse(NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: fireRedKey,
            activeEmulatorGameID: nil,
            isEmulatorRunning: false,
            autoSaveSyncEnabled: false
        ))
    }
}
