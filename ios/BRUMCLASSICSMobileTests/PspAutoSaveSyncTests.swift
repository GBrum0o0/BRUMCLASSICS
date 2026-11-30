import XCTest
@testable import BRUMCLASSICSMobile

final class PspAutoSaveSyncTests: XCTestCase {
    private let game = "classic:psp:sha256:" + String(repeating: "a", count: 64)
    private let pin = String(repeating: "B", count: 64)
    private let revision = "psp:v1:" + String(repeating: "c", count: 64)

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
