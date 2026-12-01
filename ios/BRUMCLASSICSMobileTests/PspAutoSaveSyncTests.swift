import XCTest
@testable import BRUMCLASSICSMobile

final class PspAutoSaveSyncTests: XCTestCase {
    private let game = "classic:psp:sha256:" + String(repeating: "a", count: 64)
    private let pin = String(repeating: "B", count: 64)
    private let revision = "psp:v1:" + String(repeating: "c", count: 64)

    func testNoSaveIsNotAcknowledgedAsDelivered() {
        XCTAssertFalse(PspAutoSaveSync.Outcome.noSave.completed)
        XCTAssertFalse(PspAutoSaveSync.Outcome.noSave.requiresUserAction)
        XCTAssertTrue(PspAutoSaveSync.Outcome.needsAssociation.requiresUserAction)
        XCTAssertTrue(PspAutoSaveSync.Outcome.conflict.requiresUserAction)
    }

    func testTaskCancellationNeverBecomesCertificateMismatch() {
        XCTAssertTrue(BridgeClient.cancellationError(taskCancelled: true) is CancellationError)
        XCTAssertEqual(BridgeClient.cancellationError(taskCancelled: false) as? BridgeError, .invalidCertificate)
    }

    func testQueuePreservesBlockedGamesAndRetriesOthersWithoutStarvation() {
        let now = Date(timeIntervalSince1970: 100)
        var retry = PspAutoSaveSync.RetryState()
        retry.record(.conflict, for: "one", at: now)
        retry.record(.noSave, for: "two", at: now)
        XCTAssertFalse(retry.shouldAttempt("one", at: now.addingTimeInterval(300)))
        XCTAssertFalse(retry.shouldAttempt("two", at: now.addingTimeInterval(30)))
        XCTAssertTrue(retry.shouldAttempt("two", at: now.addingTimeInterval(60)))
        XCTAssertTrue(retry.shouldAttempt("three", at: now))
        retry.schedule("one")
        XCTAssertTrue(retry.shouldAttempt("one", at: now))
    }

    func testExistingBindingsCanRebuildQueueWithoutReadingROMs() throws {
        let history = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: history) }
        let otherGame = "classic:psp:sha256:" + String(repeating: "d", count: 64)
        try PspSaveTransfer.associate(folder: "ULUS10000DATA", game: game, profile: "primary", fingerprint: pin, metadataRoot: history)
        try PspSaveTransfer.associate(folder: "ULUS10001DATA", game: otherGame, profile: "primary", fingerprint: pin, metadataRoot: history)
        let scan = try PspSaveTransfer.associatedGames(fingerprint: pin, metadataRoot: history)
        XCTAssertTrue(scan.issues.isEmpty)
        XCTAssertEqual(Set(scan.games.map { $0.identity.canonicalGameID }), Set([game, otherGame]))
        XCTAssertEqual(try PspSaveTransfer.associatedGames(fingerprint: String(repeating: "E", count: 64), metadataRoot: history).games.count, 0)
        let bindings = history.appendingPathComponent("Bindings")
        try Data("broken".utf8).write(to: bindings.appendingPathComponent("broken.json"))
        let partial = try PspSaveTransfer.associatedGames(fingerprint: pin, metadataRoot: history)
        XCTAssertEqual(partial.games.count, 2)
        XCTAssertEqual(partial.issues.count, 1)
    }

    func testBatteryBindingsRestoreAllSystemsAndKeepComputerOwnership() throws {
        let directory = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let gba = CanonicalGameIdentity(systemID: .gameBoyAdvance, contentSHA256: String(repeating: "a", count: 64), detectionSource: .header)
        let ds = CanonicalGameIdentity(systemID: .nintendoDS, contentSHA256: String(repeating: "b", count: 64), detectionSource: .header)
        for identity in [gba, ds] {
            try NativeSaveTransfer.recordSyncedRevision("native:v2:" + String(repeating: "c", count: 64), for: identity,
                profileID: "primary", launcherFingerprint: pin, bindingsRoot: directory)
        }
        let records = try NativeSaveTransfer.associatedGames(fingerprint: pin, bindingsRoot: directory)
        XCTAssertEqual(Set(records.games.map { $0.identity.systemID.rawValue }), Set(["gba", "nds"]))
        XCTAssertTrue(records.issues.isEmpty)
        XCTAssertTrue(try NativeSaveTransfer.associatedGames(fingerprint: String(repeating: "F", count: 64), bindingsRoot: directory).games.isEmpty)
        try Data("invalid".utf8).write(to: directory.appendingPathComponent("broken.json"))
        let partial = try NativeSaveTransfer.associatedGames(fingerprint: pin, bindingsRoot: directory)
        XCTAssertEqual(partial.games.count, 2)
        XCTAssertEqual(partial.issues.count, 1)
    }

    func testFirstSyncDoesNotGuessBetweenDifferentSaves() {
        XCTAssertEqual(PspAutoSaveSync.action(local: nil, remote: nil, base: nil), .inSync)
        XCTAssertEqual(PspAutoSaveSync.action(local: "L", remote: nil, base: nil), .upload)
        XCTAssertEqual(PspAutoSaveSync.action(local: nil, remote: "R", base: nil), .download)
        XCTAssertEqual(PspAutoSaveSync.action(local: "L", remote: "R", base: nil), .conflict)
    }

    func testOnlyTheChangedSideWinsAfterAnAcknowledgedCommonSave() {
        XCTAssertEqual(PspAutoSaveSync.action(local: "NEW", remote: "BASE", base: "BASE"), .upload)
        XCTAssertEqual(PspAutoSaveSync.action(local: "BASE", remote: "NEW", base: "BASE"), .download)
        XCTAssertEqual(PspAutoSaveSync.action(local: "SAME", remote: "SAME", base: "BASE"), .inSync)
        XCTAssertEqual(PspAutoSaveSync.action(local: "LEFT", remote: "RIGHT", base: "BASE"), .conflict)
    }

    func testDisappearanceAfterAnAcknowledgedSaveNeverPropagatesDeletion() {
        XCTAssertEqual(PspAutoSaveSync.action(local: nil, remote: "BASE", base: "BASE"), .conflict)
        XCTAssertEqual(PspAutoSaveSync.action(local: "BASE", remote: nil, base: "BASE"), .conflict)
        XCTAssertEqual(PspAutoSaveSync.action(local: nil, remote: nil, base: "BASE"), .conflict)
    }

    func testEmptyFolderIsOnlyACASTokenAndNeverACommonSave() {
        let empty = PspSaveBundle(canonicalGameId: game, profileId: "primary", folder: "ULUS10000DATA", revisionId: "", files: []).computedRevision()
        XCTAssertNil(PspAutoSaveSync.availableRevision(empty, folder: "ULUS10000DATA"))
        XCTAssertNil(PspAutoSaveSync.availableRevision(nil, folder: "ULUS10000DATA"))
        XCTAssertEqual(PspAutoSaveSync.availableRevision(revision, folder: "ULUS10000DATA"), revision)
        XCTAssertEqual(PspAutoSaveSync.action(local: revision, remote: PspAutoSaveSync.availableRevision(empty, folder: "ULUS10000DATA"), base: nil), .upload)
        XCTAssertEqual(PspAutoSaveSync.action(local: revision, remote: PspAutoSaveSync.availableRevision(empty, folder: "ULUS10000DATA"), base: revision), .conflict)
    }

    func testCommonRevisionIsScopedAndPreservedOnlyForTheSameFolder() throws {
        let history = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: history) }
        try PspSaveTransfer.associate(folder: "ULUS10000DATA", game: game, profile: "primary", fingerprint: pin, metadataRoot: history)
        XCTAssertNil(try PspSaveTransfer.commonRevision(game: game, profile: "primary", fingerprint: pin, folder: "ULUS10000DATA", metadataRoot: history))
        try PspSaveTransfer.recordCommonRevision(revision, game: game, profile: "primary", fingerprint: pin, folder: "ULUS10000DATA", metadataRoot: history)
        try PspSaveTransfer.associate(folder: "ULUS10000DATA", game: game, profile: "primary", fingerprint: pin, metadataRoot: history)
        XCTAssertEqual(try PspSaveTransfer.commonRevision(game: game, profile: "primary", fingerprint: pin, folder: "ULUS10000DATA", metadataRoot: history), revision)
        XCTAssertThrowsError(try PspSaveTransfer.commonRevision(game: game, profile: "another", fingerprint: pin, folder: "ULUS10000DATA", metadataRoot: history))
        XCTAssertThrowsError(try PspSaveTransfer.commonRevision(game: game, profile: "primary", fingerprint: String(repeating: "D", count: 64), folder: "ULUS10000DATA", metadataRoot: history))
        XCTAssertThrowsError(try PspSaveTransfer.recordCommonRevision(revision, game: game, profile: "primary", fingerprint: pin, folder: "WRONG", metadataRoot: history))
        try PspSaveTransfer.associate(folder: "ULUS10000OTHER", game: game, profile: "primary", fingerprint: pin, metadataRoot: history)
        XCTAssertNil(try PspSaveTransfer.commonRevision(game: game, profile: "primary", fingerprint: pin, folder: "ULUS10000OTHER", metadataRoot: history))
    }
}
