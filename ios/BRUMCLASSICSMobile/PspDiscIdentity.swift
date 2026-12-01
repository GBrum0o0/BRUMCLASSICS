import Foundation
import Compression

public struct PspDiscIdentity: Equatable, Sendable {
    public let format: String
    public let discID: String
    public let discVersion: String
    public let title: String
    public let category: String

    public init(format: String, discID: String, discVersion: String, title: String, category: String = "") {
        self.format = format
        self.discID = discID
        self.discVersion = discVersion
        self.title = title
        self.category = category
    }
}

public enum PspDiscIdentityReader {
    private static let sectorSize = 2048

    public static func normalizeDiscID(_ raw: String) -> String {
        let cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .uppercased()
            .filter { $0.isASCII && ($0.isLetter || $0.isNumber) }
        guard cleaned.count == 9 else { return "" }
        let prefix = cleaned.prefix(4)
        let digits = cleaned.suffix(5)
        guard prefix.allSatisfy({ $0.isLetter }), digits.allSatisfy({ $0.isNumber }) else { return "" }
        return cleaned
    }

    public static func inspect(romURL: URL) -> PspDiscIdentity? {
        let ext = romURL.pathExtension.lowercased()
        guard ext == "iso" || ext == "cso" else { return nil }
        guard let values = try? romURL.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey]),
              values.isRegularFile == true,
              values.isSymbolicLink != true,
              let fileSize = values.fileSize,
              fileSize >= 24 else { return nil }

        guard let handle = try? FileHandle(forReadingFrom: romURL) else { return nil }
        defer { try? handle.close() }

        guard let magicData = readBytes(handle: handle, offset: 0, length: 4), magicData.count == 4 else { return nil }
        let magic = String(data: magicData, encoding: .ascii) ?? ""
        let isCso = magic == "CISO"

        let rangeReader: ((UInt64, Int) -> Data?)
        if isCso {
            guard let csoReader = makeCsoReader(handle: handle, fileSize: UInt64(fileSize)) else { return nil }
            rangeReader = csoReader
        } else {
            let totalSize = UInt64(fileSize)
            rangeReader = { offset, length in
                guard offset < totalSize, length > 0 else { return nil }
                let toRead = min(length, Int(totalSize - offset))
                return readBytes(handle: handle, offset: offset, length: toRead)
            }
        }

        guard let pvd = rangeReader(UInt64(16 * sectorSize), sectorSize),
              pvd.count >= 190,
              String(data: pvd.subdata(in: 1..<6), encoding: .ascii) == "CD001" else { return nil }

        let rootLBA = Int(readUInt32LE(pvd, offset: 156 + 2))
        let rootSize = min(256 * 1024, Int(readUInt32LE(pvd, offset: 156 + 10)))
        guard rootLBA > 0, rootSize > 0,
              let rootBuf = rangeReader(UInt64(rootLBA * sectorSize), rootSize) else { return nil }

        let rootEntries = parseIsoDirectoryEntries(rootBuf)
        guard let pspGame = rootEntries["PSP_GAME"], pspGame.isDir, pspGame.size > 0,
              let pspDirBuf = rangeReader(UInt64(pspGame.lba * sectorSize), min(256 * 1024, pspGame.size)) else { return nil }

        let pspEntries = parseIsoDirectoryEntries(pspDirBuf)
        guard let sfoEntry = pspEntries["PARAM.SFO"], !sfoEntry.isDir, sfoEntry.size > 0, sfoEntry.size <= 1024 * 1024,
              let sfoBuf = rangeReader(UInt64(sfoEntry.lba * sectorSize), sfoEntry.size),
              let fields = parseParamSfo(sfoBuf) else { return nil }

        let discID = normalizeDiscID(fields["DISC_ID"] ?? "")
        guard !discID.isEmpty else { return nil }

        return PspDiscIdentity(
            format: isCso ? "cso" : "iso",
            discID: discID,
            discVersion: (fields["DISC_VERSION"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
            title: (fields["TITLE"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
            category: (fields["CATEGORY"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        )
    }

    public static func parseParamSfo(_ data: Data) -> [String: String]? {
        guard data.count >= 20, data[0] == 0x00,
              String(data: data.subdata(in: 1..<4), encoding: .ascii) == "PSF" else { return nil }

        let keyTableOffset = Int(readUInt32LE(data, offset: 8))
        let dataTableOffset = Int(readUInt32LE(data, offset: 12))
        let entryCount = Int(readUInt32LE(data, offset: 16))
        guard entryCount >= 0, entryCount <= 512, 20 + entryCount * 16 <= data.count else { return nil }

        var fields: [String: String] = [:]
        for i in 0..<entryCount {
            let base = 20 + i * 16
            let keyRel = Int(readUInt16LE(data, offset: base))
            let fmt = readUInt16LE(data, offset: base + 2)
            let dataLen = Int(readUInt32LE(data, offset: base + 4))
            let dataRel = Int(readUInt32LE(data, offset: base + 12))

            let keyStart = keyTableOffset + keyRel
            guard keyStart >= 0, keyStart < data.count else { continue }
            var keyEnd = keyStart
            while keyEnd < data.count && data[keyEnd] != 0 { keyEnd += 1 }
            guard let key = String(data: data.subdata(in: keyStart..<keyEnd), encoding: .utf8), !key.isEmpty else { continue }

            let valStart = dataTableOffset + dataRel
            guard valStart >= 0, dataLen >= 0, valStart + dataLen <= data.count else { continue }
            let rawVal = data.subdata(in: valStart..<(valStart + dataLen))
            if fmt == 0x0204 || fmt == 0x0004 {
                if let str = String(data: rawVal, encoding: .utf8) {
                    fields[key] = str.trimmingCharacters(in: CharacterSet(charactersIn: "\0").union(.whitespacesAndNewlines))
                }
            } else if fmt == 0x0404 && dataLen >= 4 {
                fields[key] = String(readUInt32LE(rawVal, offset: 0))
            }
        }
        return fields
    }

    private struct IsoDirEntry {
        let lba: Int
        let size: Int
        let isDir: Bool
    }

    private static func parseIsoDirectoryEntries(_ dirBuf: Data) -> [String: IsoDirEntry] {
        var out: [String: IsoDirEntry] = [:]
        var pos = 0
        while pos < dirBuf.count {
            let recLen = Int(dirBuf[pos])
            if recLen == 0 {
                let nextSector = ((pos / sectorSize) + 1) * sectorSize
                if nextSector <= pos { break }
                pos = nextSector
                continue
            }
            if pos + recLen > dirBuf.count || recLen < 33 { break }
            let lba = Int(readUInt32LE(dirBuf, offset: pos + 2))
            let size = Int(readUInt32LE(dirBuf, offset: pos + 10))
            let flags = dirBuf[pos + 25]
            let nameLen = Int(dirBuf[pos + 32])
            if 33 + nameLen <= recLen {
                if let rawName = String(data: dirBuf.subdata(in: (pos + 33)..<(pos + 33 + nameLen)), encoding: .ascii) {
                    let clean = rawName.components(separatedBy: ";").first?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() ?? ""
                    if !clean.isEmpty && clean != "\u{0000}" && clean != "\u{0001}" {
                        out[clean] = IsoDirEntry(lba: lba, size: size, isDir: (flags & 0x02) != 0)
                    }
                }
            }
            pos += recLen
        }
        return out
    }

    private static func makeCsoReader(handle: FileHandle, fileSize: UInt64) -> ((UInt64, Int) -> Data?)? {
        guard let header = readBytes(handle: handle, offset: 0, length: 24), header.count == 24 else { return nil }
        let totalBytes = readUInt64LE(header, offset: 8)
        let blockSize = Int(readUInt32LE(header, offset: 16))
        let align = Int(header[21])
        guard blockSize > 0, blockSize % sectorSize == 0, totalBytes > 0, totalBytes <= 8 * 1024 * 1024 * 1024 else { return nil }
        let totalBlocks = Int((totalBytes + UInt64(blockSize) - 1) / UInt64(blockSize))
        let indexBytes = (totalBlocks + 1) * 4
        guard UInt64(24 + indexBytes) <= fileSize,
              let indexBuf = readBytes(handle: handle, offset: 24, length: indexBytes),
              indexBuf.count == indexBytes else { return nil }

        var cache: [Int: Data] = [:]
        func readBlock(_ index: Int) -> Data? {
            guard index >= 0 && index < totalBlocks else { return nil }
            if let hit = cache[index] { return hit }
            let rawPos = readUInt32LE(indexBuf, offset: index * 4)
            let rawNext = readUInt32LE(indexBuf, offset: (index + 1) * 4)
            let uncompressed = (rawPos & 0x80000000) != 0
            let startOffset = UInt64(rawPos & 0x7FFFFFFF) << UInt64(align)
            let endOffset = UInt64(rawNext & 0x7FFFFFFF) << UInt64(align)
            guard endOffset > startOffset else { return Data(count: blockSize) }
            let readLen = min(Int(endOffset - startOffset), blockSize * 2)
            guard startOffset + UInt64(readLen) <= fileSize,
                  let raw = readBytes(handle: handle, offset: startOffset, length: readLen) else { return nil }
            let block: Data
            if uncompressed {
                block = raw.prefix(blockSize)
            } else {
                var dst = Data(count: blockSize)
                let decodedCount = dst.withUnsafeMutableBytes { dstPtr -> Int in
                    raw.withUnsafeBytes { srcPtr -> Int in
                        guard let dBase = dstPtr.baseAddress?.assumingMemoryBound(to: UInt8.self),
                              let sBase = srcPtr.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return 0 }
                        return compression_decode_buffer(dBase, blockSize, sBase, raw.count, nil, COMPRESSION_ZLIB)
                    }
                }
                guard decodedCount > 0 else { return nil }
                block = dst.prefix(decodedCount)
            }
            if cache.count >= 32 { cache.removeAll() }
            cache[index] = block
            return block
        }

        return { offset, length in
            guard offset < totalBytes, length > 0 else { return nil }
            let maxLen = min(length, Int(totalBytes - offset))
            var out = Data()
            out.reserveCapacity(maxLen)
            while out.count < maxLen {
                let cur = offset + UInt64(out.count)
                let blkIdx = Int(cur / UInt64(blockSize))
                let inBlk = Int(cur % UInt64(blockSize))
                guard let blk = readBlock(blkIdx), !blk.isEmpty, inBlk < blk.count else { break }
                let take = min(maxLen - out.count, blk.count - inBlk)
                out.append(blk.subdata(in: inBlk..<(inBlk + take)))
            }
            return out
        }
    }

    private static func readBytes(handle: FileHandle, offset: UInt64, length: Int) -> Data? {
        do {
            try handle.seek(toOffset: offset)
            return try handle.read(upToCount: length)
        } catch {
            return nil
        }
    }

    private static func readUInt16LE(_ data: Data, offset: Int) -> UInt16 {
        UInt16(data[offset]) | (UInt16(data[offset + 1]) << 8)
    }

    private static func readUInt32LE(_ data: Data, offset: Int) -> UInt32 {
        UInt32(data[offset])
            | (UInt32(data[offset + 1]) << 8)
            | (UInt32(data[offset + 2]) << 16)
            | (UInt32(data[offset + 3]) << 24)
    }

    private static func readUInt64LE(_ data: Data, offset: Int) -> UInt64 {
        UInt64(readUInt32LE(data, offset: offset)) | (UInt64(readUInt32LE(data, offset: offset + 4)) << 32)
    }
}
