import XCTest
@testable import BRUMCLASSICSMobile

final class PspSaveTransferTests: XCTestCase {
    private let game = "classic:psp:sha256:" + String(repeating: "a", count: 64)

    func testTrustedSystemAliasAndFreshSupportDoNotBlockPSPStartup() throws {
        let sandbox = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: sandbox) }
        let physical = sandbox.appendingPathComponent("physical")
        let alias = sandbox.appendingPathComponent("system-alias")
        try FileManager.default.createDirectory(at: physical, withIntermediateDirectories: true)
        try FileManager.default.createSymbolicLink(at: alias, withDestinationURL: physical)
        // Application Support does not exist until the first launch. The alias
        // represents the trusted OS path, not a link inside a user's save tree.
        let support = alias.appendingPathComponent("Library/Application Support")
        let savedata = try PspSaveTransfer.savedataRoot(supportDirectory: support)
        XCTAssertFalse(savedata.path.contains("/system-alias/"))
        XCTAssertTrue(FileManager.default.fileExists(atPath: physical.appendingPathComponent("Library/Application Support").path))
        let history = savedata.deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("BrumSaveHistory")
        XCTAssertNoThrow(try PspSaveTransfer.recover(root: savedata, historyRoot: history))

        // Canonicalizing the trusted base must never resolve a save-tree link.
        let outside = sandbox.appendingPathComponent("outside")
        try FileManager.default.createDirectory(at: outside, withIntermediateDirectories: true)
        try Data("KEEP".utf8).write(to: outside.appendingPathComponent("MARKER"))
        try FileManager.default.createDirectory(at: savedata.deletingLastPathComponent(), withIntermediateDirectories: true)
        try FileManager.default.createSymbolicLink(at: savedata, withDestinationURL: outside)
        XCTAssertEqual(try PspSaveTransfer.savedataRoot(supportDirectory: support).path, savedata.path)
        XCTAssertThrowsError(try PspSaveTransfer.recover(root: savedata, historyRoot: history))
        XCTAssertEqual(try Data(contentsOf: outside.appendingPathComponent("MARKER")), Data("KEEP".utf8))
    }

    func testGoldenRevisionMatchesPC() throws {
        let bundle = PspSaveBundle(canonicalGameId: game, profileId: "primary", folder: "ULUS12345DATA",
            revisionId: "psp:v1:9c15574e99f7b30216b3bbfc60d2fe272022f545add8fccb3707af59930e25ca", files: [
                PspSaveFile(path: "PARAM.SFO", size: 17, sha256: "13687e2782b28075b3a8a5b3af87fe4ab40bb8e57907414bb0ecd2adfcc4863f", dataBase64: "QlJVTSBQU1AgZml4dHVyZQo="),
                PspSaveFile(path: "SLOT0/DATA.BIN", size: 5, sha256: "103597c5abb6113da596c18e9d1da69364eafe00a2bfaa8b12e53c44bd6b0429", dataBase64: "AAEC/v8=")
            ])
        XCTAssertEqual(bundle.computedRevision(), bundle.revisionId)
        XCTAssertNoThrow(try bundle.validate(canonicalGameId: game, profileId: "primary"))
    }

    func testBundleRoundTripTamperingAndUnsafePaths() throws {
        let root = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let source = root.appendingPathComponent("source/ULUS10000DATA")
        try FileManager.default.createDirectory(at: source, withIntermediateDirectories: true)
        try Data("SAVE-A".utf8).write(to: source.appendingPathComponent("DATA.BIN"))
        try Data("SFO".utf8).write(to: source.appendingPathComponent("PARAM.SFO"))
        let bundle = try PspSaveTransfer.export(root: root.appendingPathComponent("source"), folder: "ULUS10000DATA", canonicalGameId: game, profileId: "primary")
        XCTAssertNoThrow(try bundle.validate(canonicalGameId: game, profileId: "primary"))
        var corrupt = bundle
        corrupt.files[0].dataBase64 = Data("tampered".utf8).base64EncodedString()
        XCTAssertThrowsError(try corrupt.validate(canonicalGameId: game, profileId: "primary"))
        XCTAssertThrowsError(try bundle.validate(canonicalGameId: game, profileId: "another"))
        for path in ["../DATA.BIN", "/DATA.BIN", "A\\B", "CON.txt", "a/../b", "DATA.BIN."] {
            XCTAssertFalse(PspSaveBundle.validPath(path))
        }
        XCTAssertTrue(PspSaveBundle.validPath(".DATA"))
        XCTAssertTrue(PspSaveBundle.validPath(".CON"))
        let destination = root.appendingPathComponent("destination")
        let history = root.appendingPathComponent("history")
        try PspSaveTransfer.install(bundle, root: destination, historyRoot: history, canonicalGameId: game, profileId: "primary", baseRevision: nil, forceApply: false)
        XCTAssertEqual(try Data(contentsOf: destination.appendingPathComponent("ULUS10000DATA/DATA.BIN")), Data("SAVE-A".utf8))
        let revision = try PspSaveTransfer.revision(root: destination, folder: bundle.folder)
        XCTAssertEqual(revision, bundle.revisionId)
        XCTAssertNoThrow(try PspSaveTransfer.install(bundle, root: destination, historyRoot: history, canonicalGameId: game, profileId: "primary", baseRevision: nil, forceApply: false))
    }

    func testConflictPreservesOtherFoldersAndPreviousSave() throws {
        let root = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let source = root.appendingPathComponent("source/ULUS10000DATA")
        let destination = root.appendingPathComponent("destination/ULUS10000DATA")
        let other = root.appendingPathComponent("destination/ULES20000DATA")
        for folder in [source, destination, other] { try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }
        try Data("NEW".utf8).write(to: source.appendingPathComponent("DATA.BIN"))
        try Data("OLD".utf8).write(to: destination.appendingPathComponent("DATA.BIN"))
        try Data("OTHER".utf8).write(to: other.appendingPathComponent("DATA.BIN"))
        let bundle = try PspSaveTransfer.export(root: root.appendingPathComponent("source"), folder: "ULUS10000DATA", canonicalGameId: game, profileId: "primary")
        let savedata = root.appendingPathComponent("destination")
        let history = root.appendingPathComponent("history")
        XCTAssertThrowsError(try PspSaveTransfer.install(bundle, root: savedata, historyRoot: history, canonicalGameId: game, profileId: "primary", baseRevision: nil, forceApply: false))
        XCTAssertEqual(try Data(contentsOf: destination.appendingPathComponent("DATA.BIN")), Data("OLD".utf8))
        try PspSaveTransfer.install(bundle, root: savedata, historyRoot: history, canonicalGameId: game, profileId: "primary", baseRevision: nil, forceApply: true)
        XCTAssertEqual(try Data(contentsOf: other.appendingPathComponent("DATA.BIN")), Data("OTHER".utf8))
        let backups = try FileManager.default.contentsOfDirectory(at: history, includingPropertiesForKeys: nil)
        XCTAssertTrue(backups.contains { (try? Data(contentsOf: $0.appendingPathComponent("previous/DATA.BIN"))) == Data("OLD".utf8) })
    }

    func testRecoveryRejectsSymlinkHistoryBeforeMovingInstalledSave() throws {
        let root = FileManager.default.temporaryDirectory.resolvingSymlinksInPath().appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let savedata = root.appendingPathComponent("SAVEDATA")
        let folder = "ULUS10000DATA"
        try FileManager.default.createDirectory(at: savedata.appendingPathComponent(folder), withIntermediateDirectories: true)
        try Data("SAVE".utf8).write(to: savedata.appendingPathComponent(folder + "/DATA.BIN"))
        let revision = try XCTUnwrap(PspSaveTransfer.revision(root: savedata, folder: folder))
        let history = root.appendingPathComponent("history"), outside = root.appendingPathComponent("outside")
        try FileManager.default.createDirectory(at: history, withIntermediateDirectories: true)
        try FileManager.default.createDirectory(at: outside, withIntermediateDirectories: true)
        let id = UUID().uuidString
        try FileManager.default.createSymbolicLink(at: history.appendingPathComponent(id), withDestinationURL: outside)
        let journal: [String: Any] = ["folder": folder, "historyID": id, "incomingRevision": revision, "game": game, "profile": "primary"]
        try JSONSerialization.data(withJSONObject: journal).write(to: history.appendingPathComponent("pending.json"))
        XCTAssertThrowsError(try PspSaveTransfer.recover(root: savedata, historyRoot: history))
        XCTAssertEqual(try Data(contentsOf: savedata.appendingPathComponent(folder + "/DATA.BIN")), Data("SAVE".utf8))
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: outside.path), [])
    }
}
