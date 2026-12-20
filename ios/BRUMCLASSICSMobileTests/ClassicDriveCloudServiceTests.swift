import CryptoKit
import XCTest
@testable import BRUMCLASSICSMobile

private final class MockDriveTransport: ClassicDriveHTTPTransport, @unchecked Sendable {
    var failSecondFolder = false
    var downloadPayload = Data("GBA_ROM_BYTES".utf8)
    var driveV3FolderJSON: Data?

    func fetchFolderPage(folderID: String, bearerToken: String?) async throws -> (statusCode: Int, body: Data) {
        if folderID == "v3Folder_123456", let json = driveV3FolderJSON {
            return (200, json)
        }
        if folderID == "rootFolder_123456" {
            // Mix real nested Google Drive embeddedfolderview flip-entry HTML with HTML entities,
            // resourcekey params, PC executables, and >100 subfolders to cover real-world responses.
            var html = "<title>Minha Biblioteca - Google Drive</title>"
            html += """
            <div class="flip-entry" id="entry-gameFile_1234567890">
              <div class="flip-entry-info">
                <a href="https://drive.google.com/file/d/gameFile_1234567890/view?usp=drive_web" target="_blank">
                  <div class="flip-entry-thumb"><img src="https://ssl.gstatic.com/docs/doclist/images/icon.png" alt=""></div>
                  <div class="flip-entry-title">Minish Cap &amp; Link (U).gba</div>
                </a>
              </div>
            </div>
            """
            html += "<a href=\"https://drive.google.com/file/d/setupExe_1234567890/view\">Installer.exe</a>"
            for i in 0..<105 {
                let rk = i == 0 ? "?resourcekey=0-RkTest123" : ""
                html += "<a href=\"https://drive.google.com/drive/folders/subFolder_\(i)\(rk)\"><div class=\"flip-entry-thumb\"></div><div class=\"flip-entry-title\">Sub &#x23;\(i)</div></a>"
            }
            return (200, Data(html.utf8))
        }
        if folderID == "subFolder_1" && failSecondFolder {
            throw ClassicDriveError.networkFailure("Conexão perdida")
        }
        let subHtml = "<a href=\"https://drive.google.com/drive/folders/rootFolder_123456\"><div class=\"flip-entry-title\">BackLoop</div></a>"
            + "<a href=\"https://drive.google.com/file/d/subGame_\(folderID)/view\"><div>Game_\(folderID).nes</div></a>"
        return (200, Data(subHtml.utf8))
    }

    func downloadFile(url: URL, to destination: URL, bearerToken: String?, progress: @Sendable (Int64, Int64?) -> Void) async throws -> Int64 {
        try FileManager.default.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
        try downloadPayload.write(to: destination)
        progress(Int64(downloadPayload.count), Int64(downloadPayload.count))
        return Int64(downloadPayload.count)
    }
}

final class ClassicDriveCloudServiceTests: XCTestCase {
    func testLinkValidationBatchedScanAndOfflineDownload() async throws {
        XCTAssertEqual(ClassicDriveLinkParser.parseFolderID(from: "https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv"), "1AbCdEfGhIjKlMnOpQrStUv")
        XCTAssertEqual(ClassicDriveLinkParser.parseFolderID(from: "https://drive.google.com/folderview?id=1AbCdEfGhIjKlMnOpQrStUv&resourcekey=0-Abc"), "1AbCdEfGhIjKlMnOpQrStUv")
        XCTAssertNil(ClassicDriveLinkParser.parseFolderID(from: "http://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv"))
        XCTAssertNil(ClassicDriveLinkParser.parseFolderID(from: "https://evil.example.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv"))
        XCTAssertTrue(ClassicDriveLinkParser.isExcludedPCFile("Installer.exe"))
        XCTAssertTrue(ClassicDriveLinkParser.isAcceptedClassicROM("Minish Cap (U).gba"))

        let parsedNested = ClassicDriveHtmlParser.parseFolderHTML("""
        <title>PSP - Google Drive</title>
        <div class="flip-entry">
          <a href="https://drive.google.com/file/d/pspFile_1234567890/view?usp=drive_web&amp;resourcekey=0-Key1">
            <div class="flip-entry-thumb"></div>
            <div class="flip-entry-title">Crisis Core &amp; Final Fantasy &#x28;USA&#x29;.cso</div>
          </a>
        </div>
        <a href="https://drive.google.com/drive/folders/subPsp_1234567890?usp=drive_web">
          <div class="flip-entry-title">PSP</div>
        </a>
        """)
        XCTAssertEqual(parsedNested.files.first?.id, "pspFile_1234567890")
        XCTAssertEqual(parsedNested.files.first?.name, "Crisis Core & Final Fantasy (USA).cso")
        XCTAssertEqual(parsedNested.subfolders.first?.id, "subPsp_1234567890")
        XCTAssertEqual(parsedNested.subfolders.first?.name, "PSP")

        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("brum-drive-ios-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let transport = MockDriveTransport()
        transport.failSecondFolder = true
        let service = ClassicDriveCloudService(
            stateDirectory: tempDir.appendingPathComponent("state", isDirectory: true),
            defaultDownloadRoot: tempDir.appendingPathComponent("downloads", isDirectory: true),
            transport: transport
        )

        do {
            _ = try await service.startOrRefreshScan(folderURL: "https://drive.google.com/drive/folders/rootFolder_123456")
            XCTFail("Expected simulated network interruption")
        } catch {
            // Expected
        }

        transport.failSecondFolder = false
        let batch1 = try await service.continueScan()
        XCTAssertFalse(batch1.completed)

        let batch2 = try await service.continueScan()
        XCTAssertTrue(batch2.completed)
        XCTAssertEqual(batch2.items.count, 106)
        XCTAssertFalse(batch2.items.contains { $0.name == "Installer.exe" })

        let cloudItem = try XCTUnwrap(batch2.items.first { $0.id == "gameFile_1234567890" })
        let beforeDownload = await service.availabilityState(for: cloudItem)
        XCTAssertEqual(beforeDownload, .inCloud)

        let downloadedURL = try await service.downloadGame(fileID: "gameFile_1234567890")
        XCTAssertTrue(FileManager.default.fileExists(atPath: downloadedURL.path))
        let afterCp = await service.currentCheckpoint()
        let updatedItem = try XCTUnwrap(afterCp.items.first { $0.id == "gameFile_1234567890" })
        let afterState = await service.availabilityState(for: updatedItem)
        XCTAssertEqual(afterState, .available)
        XCTAssertEqual(ClassicAvailabilityState.resolve(isClassic: true, installedLocally: false, availableInCloud: false, isDownloading: false), .onComputer)
    }

    func testRemoveLocalCopyPreservesSavesAndCatalogAndMd5VerificationAndUnsupportedConsole() async throws {
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("brum-drive-d3-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let romBytes = Data("VALID_GBA_FIRERED_ROM".utf8)
        let validMd5 = Insecure.MD5.hash(data: romBytes).map { String(format: "%02x", $0) }.joined()
        let wrongMd5 = String(repeating: "0", count: 32)

        let transport = MockDriveTransport()
        transport.downloadPayload = romBytes
        transport.driveV3FolderJSON = Data("""
        {
          "files": [
            {
              "id": "validFile_1234567890",
              "name": "FireRed (U).gba",
              "mimeType": "application/octet-stream",
              "size": "\(romBytes.count)",
              "md5Checksum": "\(validMd5)"
            },
            {
              "id": "corruptFile_1234567890",
              "name": "Corrupt (U).gba",
              "mimeType": "application/octet-stream",
              "size": "\(romBytes.count)",
              "md5Checksum": "\(wrongMd5)"
            },
            {
              "id": "wiiuFolder_1234567890",
              "name": "Wii U",
              "mimeType": "application/vnd.google-apps.folder"
            }
          ]
        }
        """.utf8)

        let savesDir = tempDir.appendingPathComponent("Saves/gba", isDirectory: true)
        try FileManager.default.createDirectory(at: savesDir, withIntermediateDirectories: true)
        let saveFile = savesDir.appendingPathComponent("firered.srm")
        try Data("BATTERY_SAVE".utf8).write(to: saveFile)

        let downloadsDir = tempDir.appendingPathComponent("downloads", isDirectory: true)
        let service = ClassicDriveCloudService(
            stateDirectory: tempDir.appendingPathComponent("state", isDirectory: true),
            defaultDownloadRoot: downloadsDir,
            transport: transport
        )

        let scan = try await service.startOrRefreshScan(folderURL: "https://drive.google.com/drive/folders/v3Folder_123456")
        XCTAssertEqual(scan.items.first(where: { $0.id == "validFile_1234567890" })?.md5Checksum, validMd5)

        // Mismatched MD5 must fail cleanly, discard temp file, and never mark as installed
        do {
            _ = try await service.downloadGame(fileID: "corruptFile_1234567890")
            XCTFail("Expected MD5 checksum mismatch to fail")
        } catch let err as ClassicDriveError {
            if case .checksumMismatch = err {
                // expected
            } else {
                XCTFail("Expected checksumMismatch error, got \(err)")
            }
        }
        let cpAfterFail = await service.currentCheckpoint()
        let corruptItem = try XCTUnwrap(cpAfterFail.items.first { $0.id == "corruptFile_1234567890" })
        XCTAssertNil(corruptItem.downloadedLocalPath)
        XCTAssertEqual(corruptItem.downloadStatus, "cloud")
        XCTAssertFalse(FileManager.default.fileExists(atPath: downloadsDir.appendingPathComponent("corruptFile_1234567890/Corrupt (U).gba").path))

        // Valid MD5 download succeeds and passes pre-launch integrity check
        let localURL = try await service.downloadGame(fileID: "validFile_1234567890")
        XCTAssertTrue(FileManager.default.fileExists(atPath: localURL.path))
        let verifiedURL = try await service.verifyLocalCopyIntegrity(fileID: "validFile_1234567890")
        XCTAssertEqual(verifiedURL, localURL)

        // removeLocalCopy removes ONLY the downloaded ROM, keeping saves and catalog metadata intact
        let beforeRemoveCp = await service.currentCheckpoint()
        let validItem = try XCTUnwrap(beforeRemoveCp.items.first { $0.id == "validFile_1234567890" })
        let updated = try await service.removeLocalCopy(item: validItem)
        XCTAssertNil(updated.downloadedLocalPath)
        XCTAssertEqual(updated.downloadStatus, "cloud")
        XCTAssertEqual(updated.md5Checksum, validMd5)
        XCTAssertFalse(FileManager.default.fileExists(atPath: localURL.path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: saveFile.path), "Saves must never be removed by removeLocalCopy")

        let cpAfterRemove = await service.currentCheckpoint()
        XCTAssertTrue(cpAfterRemove.items.contains { $0.id == "validFile_1234567890" && $0.title == "Fire Red" })

        // Unsupported consoles (Wii U, Wii, PS2) route to PC Companion instead of claiming native support
        XCTAssertFalse(ClassicDriveSupport.isSupportedOnDevice(systemHint: "wiiu", filename: "MarioKart8.wud", requireInstalledLibrary: false))
        XCTAssertFalse(ClassicDriveSupport.isSupportedOnDevice(systemHint: "ps2", filename: "FFX.iso", requireInstalledLibrary: false))
        XCTAssertFalse(ClassicDriveSupport.isSupportedOnDevice(systemHint: "wii", filename: "Galaxy.iso", requireInstalledLibrary: false))
        XCTAssertTrue(ClassicDriveSupport.isSupportedOnDevice(systemHint: "gba", filename: "FireRed (U).gba", requireInstalledLibrary: false))
        XCTAssertEqual(
            ClassicAvailabilityState.resolve(isClassic: true, installedLocally: false, availableInCloud: true, isDownloading: false, supportedOnDevice: false),
            .incompatible
        )
    }
}
