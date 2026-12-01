import XCTest
@testable import BRUMCLASSICSMobile

final class PspTexturePackTests: XCTestCase {
    private func makeParamSfo(discID: String, version: String, title: String) -> Data {
        func aligned4(_ data: Data) -> Data {
            var copy = data
            while copy.count % 4 != 0 { copy.append(0) }
            return copy
        }
        let pairs: [(String, String)] = [("DISC_ID", discID), ("DISC_VERSION", version), ("TITLE", title)]
        var keyBlock = Data()
        var valBlock = Data()
        var entriesData = Data()
        for (k, v) in pairs {
            let kOff = UInt16(keyBlock.count)
            keyBlock.append(contentsOf: (k + "\0").utf8)
            let vRaw = Data((v + "\0").utf8)
            let vPad = aligned4(vRaw)
            let vOff = UInt32(valBlock.count)
            valBlock.append(vPad)

            var entry = Data(count: 16)
            entry[0] = UInt8(kOff & 0xFF); entry[1] = UInt8(kOff >> 8)
            entry[2] = 0x04; entry[3] = 0x02
            let len = UInt32(vRaw.count)
            entry[4] = UInt8(len & 0xFF); entry[5] = UInt8((len >> 8) & 0xFF)
            let maxLen = UInt32(vPad.count)
            entry[8] = UInt8(maxLen & 0xFF); entry[9] = UInt8((maxLen >> 8) & 0xFF)
            entry[12] = UInt8(vOff & 0xFF); entry[13] = UInt8((vOff >> 8) & 0xFF)
            entriesData.append(entry)
        }
        let keyPadded = aligned4(keyBlock)
        let keyTableOff = UInt32(20 + pairs.count * 16)
        let valTableOff = keyTableOff + UInt32(keyPadded.count)

        var header = Data(count: 20)
        header[0] = 0x00; header[1] = 0x50; header[2] = 0x53; header[3] = 0x46
        header[4] = 0x01; header[5] = 0x01
        header[8] = UInt8(keyTableOff & 0xFF); header[9] = UInt8((keyTableOff >> 8) & 0xFF)
        header[12] = UInt8(valTableOff & 0xFF); header[13] = UInt8((valTableOff >> 8) & 0xFF)
        header[16] = UInt8(pairs.count)
        return header + entriesData + keyPadded + valBlock
    }

    private func makeIso(discID: String, version: String, title: String) -> Data {
        let sector = 2048
        var iso = Data(count: 22 * sector)
        let sfo = makeParamSfo(discID: discID, version: version, title: title)

        let pvd = 16 * sector
        iso[pvd] = 1
        iso.replaceSubrange((pvd + 1)..<(pvd + 6), with: Data("CD001".utf8))
        iso[pvd + 158] = 18; iso[pvd + 166] = 0; iso[pvd + 167] = 8 // 2048

        func dirRecord(name: String, lba: UInt8, size: UInt32, isDir: Bool) -> Data {
            let nb = Data(name.utf8)
            let len = 33 + nb.count + ((33 + nb.count) % 2)
            var r = Data(count: len)
            r[0] = UInt8(len)
            r[2] = lba
            r[10] = UInt8(size & 0xFF); r[11] = UInt8((size >> 8) & 0xFF)
            r[25] = isDir ? 0x02 : 0x00
            r[32] = UInt8(nb.count)
            r.replaceSubrange(33..<(33 + nb.count), with: nb)
            return r
        }

        let pspRec = dirRecord(name: "PSP_GAME", lba: 19, size: UInt32(sector), isDir: true)
        iso.replaceSubrange((18 * sector)..<(18 * sector + pspRec.count), with: pspRec)
        let sfoRec = dirRecord(name: "PARAM.SFO;1", lba: 20, size: UInt32(sfo.count), isDir: false)
        iso.replaceSubrange((19 * sector)..<(19 * sector + sfoRec.count), with: sfoRec)
        iso.replaceSubrange((20 * sector)..<(20 * sector + sfo.count), with: sfo)
        return iso
    }

    func testInspectRejectsKtx2AndImportsValidPngPackWithToggleAndRuntimeProof() throws {
        let fm = FileManager.default
        let tmp = fm.temporaryDirectory.appendingPathComponent("brum-ios-psp-tex-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: tmp, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: tmp) }

        let romURL = tmp.appendingPathComponent("dante.iso")
        try makeIso(discID: "ULUS10469", version: "1.01", title: "Dante's Inferno").write(to: romURL)
        let id = PspDiscIdentityReader.inspect(romURL: romURL)
        XCTAssertEqual(id?.discID, "ULUS10469")

        let ktxPack = tmp.appendingPathComponent("UCUS98653", isDirectory: true)
        try fm.createDirectory(at: ktxPack, withIntermediateDirectories: true)
        try Data("hello".utf8).write(to: ktxPack.appendingPathComponent("test.ktx2"))

        let manager = PspTexturePackManager(
            texturesRoot: tmp.appendingPathComponent("TEXTURES", isDirectory: true),
            metadataRoot: tmp.appendingPathComponent("META", isDirectory: true),
            observeRuntimeNotifications: false
        )
        let ktxCheck = try manager.inspectSourceFolder(ktxPack, expectedDiscID: "ULUS10469")
        XCTAssertFalse(ktxCheck.compatible)

        let pngPack = tmp.appendingPathComponent("ULUS10469", isDirectory: true)
        try fm.createDirectory(at: pngPack, withIntermediateDirectories: true)
        try Data("[options]\nversion = 1\nhash = quick\n".utf8).write(to: pngPack.appendingPathComponent("textures.ini"))
        try Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]).write(to: pngPack.appendingPathComponent("sample.png"))

        let imported = try manager.importPack(from: pngPack, for: romURL)
        XCTAssertEqual(imported.kind, .active)
        XCTAssertTrue(manager.hasActivePack(discID: "ULUS10469"))

        let disabled = try manager.setEnabled(false, discID: "ULUS10469")
        XCTAssertEqual(disabled.kind, .installedInactive)
        XCTAssertFalse(manager.hasActivePack(discID: "ULUS10469"))

        let reEnabled = try manager.setEnabled(true, discID: "ULUS10469")
        XCTAssertEqual(reEnabled.kind, .active)

        manager.recordRuntimeProof(discID: "ULUS10469", status: "activated", detail: "Texture pack activated")
        let proven = manager.status(for: romURL)
        XCTAssertEqual(proven.kind, .activeConfirmed)

        let removed = try manager.removePack(discID: "ULUS10469")
        XCTAssertEqual(removed.kind, .unavailable)

        let importedById = try manager.importPack(from: pngPack, discID: "ULUS10469", discVersion: "1.01")
        XCTAssertEqual(importedById.kind, .active)
        XCTAssertEqual(importedById.discID, "ULUS10469")
        XCTAssertEqual(importedById.discVersion, "1.01")
        _ = try manager.removePack(discID: "ULUS10469")
    }
}
