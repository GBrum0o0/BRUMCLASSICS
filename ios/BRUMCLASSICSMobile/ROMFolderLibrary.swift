import Foundation
import CryptoKit

struct ROMFolderGame: Codable, Equatable, Identifiable, Sendable {
    let relativePath: String
    let filename: String
    let title: String
    let fileSize: Int64
    var detectedSystem: EmulatedSystemID? = nil

    var id: String { relativePath.lowercased() }
}

struct ROMFolderScan: Equatable {
    let games: [ROMFolderGame]
    let duplicateFilenames: Int
}

struct ROMShareTicket: Identifiable, Equatable {
    let id: UUID
    let url: URL
    let title: String
    let filename: String
}

enum CoordinatedFileAccess {
    static func read<T>(_ url: URL, accessor: (URL) throws -> T) throws -> T {
        let coordinator = NSFileCoordinator(filePresenter: nil)
        var coordinationError: NSError?
        var result: Result<T, Error>?
        coordinator.coordinate(readingItemAt: url, options: .withoutChanges, error: &coordinationError) { coordinatedURL in
            result = Result { try accessor(coordinatedURL) }
        }
        if let coordinationError { throw coordinationError }
        guard let result else {
            throw PocketError.message("O provedor de arquivos não entregou acesso ao item selecionado.")
        }
        return try result.get()
    }
}

enum ROMTitleRules {
    static func clean(_ value: String) -> String {
        value
            .replacingOccurrences(of: #"\.[a-z0-9]{2,5}$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .replacingOccurrences(of: #"^\s*\d{1,6}\s*(?:[-_.:]\s*)+"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: #"\[[^\]]*\]|\([^)]*\)"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"([a-zà-öø-ÿ])([A-Z])"#, with: "$1 $2", options: .regularExpression)
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: #"\s+-\s+(?:rev(?:ision)?|beta|proto(?:type)?|demo|sample)\b.*$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .replacingOccurrences(of: #"\s+version\s*$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet(charactersIn: "-_. "))
    }
}

enum RetroArchAppStoreLaunchRules {
    private static let cores: [String: String] = [
        "gba": "mgba.libretro", "gb": "gambatte.libretro", "gbc": "gambatte.libretro",
        "nes": "mesen.libretro", "sfc": "snes9x.libretro", "smc": "snes9x.libretro",
        "n64": "mupen64plus.next.libretro", "z64": "mupen64plus.next.libretro", "v64": "mupen64plus.next.libretro",
        "nds": "melondsds.libretro", "sms": "genesis.plus.gx.libretro", "gg": "genesis.plus.gx.libretro",
        "md": "genesis.plus.gx.libretro", "gen": "genesis.plus.gx.libretro", "pce": "mednafen.pce.fast.libretro",
        "ws": "mednafen.wswan.libretro", "wsc": "mednafen.wswan.libretro"
    ]

    static func supports(filename: String) -> Bool {
        PocketRules.safeFilename(filename) && cores[(filename as NSString).pathExtension.lowercased()] != nil
    }

    static func launchURL(filename: String) -> URL? {
        guard PocketRules.safeFilename(filename), let core = cores[(filename as NSString).pathExtension.lowercased()] else { return nil }
        var components = URLComponents()
        components.scheme = "retroarch"
        components.host = "topshelf"
        components.queryItems = [
            URLQueryItem(name: "path", value: "~/Documents/RetroArch/downloads/\(filename)"),
            URLQueryItem(name: "core_path", value: ":/Frameworks/\(core).framework/\(core)")
        ]
        return components.url
    }
}

enum ROMFolderScanner {
    static let maximumFiles = 10_000
    static let firmwareFilenames: Set<String> = [
        "aes.zip", "neogeo.zip", "neocd.zip", "neocdz.zip",
        "bios_cd_e.bin", "bios_cd_u.bin", "bios_cd_j.bin",
        "32x_g_bios.bin", "32x_m_bios.bin", "32x_s_bios.bin",
        "scph5500.bin", "scph5501.bin", "scph5502.bin",
        "mpr-17933.bin", "sega_101.bin", "dc_boot.bin", "dc_flash.bin",
        "aes_keys.txt", "seeddb.bin"
    ]
    static let firmwareDestinationNames: [String: String] = [
        "bios_cd_e.bin": "bios_CD_E.bin",
        "bios_cd_u.bin": "bios_CD_U.bin",
        "bios_cd_j.bin": "bios_CD_J.bin",
        "32x_g_bios.bin": "32X_G_BIOS.bin",
        "32x_m_bios.bin": "32X_M_BIOS.bin",
        "32x_s_bios.bin": "32X_S_BIOS.bin"
    ]

    static func scan(_ root: URL, allowedExtensions: Set<String> = PocketRules.extensions) throws -> ROMFolderScan {
        try CoordinatedFileAccess.read(root) { coordinatedRoot in
            try scanContents(coordinatedRoot, allowedExtensions: allowedExtensions)
        }
    }

    static func folderSystemHint(folderName: String, extension ext: String) -> EmulatedSystemID? {
        let lower = folderName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let format = ext.lowercased()
        switch lower {
        case "ps1", "psx":
            return ["cue", "chd", "pbp", "m3u", "bin", "iso"].contains(format) ? .playStation : nil
        case "ps2":
            return ["iso", "bin", "chd", "m3u"].contains(format) ? .playStation2 : nil
        case "saturn":
            return ["cue", "chd", "m3u"].contains(format) ? .saturn : nil
        case "sega cd", "segacd", "mega cd", "megacd":
            return ["cue", "chd", "iso"].contains(format) ? .segaCD : nil
        case "arcade", "fbneo", "mame":
            return ["zip", "7z"].contains(format) ? .arcade : nil
        case "psp", "playstation portable", "sony psp":
            return ["iso", "cso", "pbp", "prx"].contains(format) ? .playStationPortable : nil
        case "dreamcast":
            return ["chd", "cdi", "m3u"].contains(format) ? .dreamcast : nil
        case "3ds":
            return ["app", "elf", "axf"].contains(format) ? .nintendo3DS : nil
        case "gamecube":
            return ["iso", "ciso", "gcm"].contains(format) ? .gameCube : nil
        default: return nil
        }
    }

    private static func scanContents(_ root: URL, allowedExtensions: Set<String>) throws -> ROMFolderScan {
        let root = root.standardizedFileURL
        let rootFolderName = root.lastPathComponent
        let keys: [URLResourceKey] = [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey, .ubiquitousItemDownloadingStatusKey]
        guard let enumerator = FileManager.default.enumerator(
            at: root,
            includingPropertiesForKeys: keys,
            options: [.skipsHiddenFiles, .skipsPackageDescendants]
        ) else { throw PocketError.message("Não foi possível ler a pasta de ROMs autorizada.") }

        var candidates: [ROMFolderGame] = []
        for case let file as URL in enumerator {
            if candidates.count >= maximumFiles { break }
            let values = try file.resourceValues(forKeys: Set(keys))
            let ext = file.pathExtension.lowercased()
            guard values.isRegularFile == true, values.isSymbolicLink != true,
                  values.ubiquitousItemDownloadingStatus != .notDownloaded,
                  allowedExtensions.contains(ext),
                  !firmwareFilenames.contains(file.lastPathComponent.lowercased()),
                  let size = values.fileSize, size > 0 else { continue }
            let standardized = file.standardizedFileURL
            guard FileManager.default.isReadableFile(atPath: standardized.path) else { continue }
            let rootPrefix = root.path.hasSuffix("/") ? root.path : root.path + "/"
            guard standardized.path.hasPrefix(rootPrefix) else { continue }
            let relative = String(standardized.path.dropFirst(rootPrefix.count))
            guard !relative.isEmpty, relative.count <= 1_000, PocketRules.safeFilename(standardized.lastPathComponent) else { continue }
            var detected: EmulatedSystemID? = nil
            if ["iso", "pbp", "cso"].contains(ext) {
                detected = ROMContentInspector.detectDiscSystem(at: standardized, filename: standardized.lastPathComponent)
            }
            if detected == nil && !relative.contains("/") {
                detected = folderSystemHint(folderName: rootFolderName, extension: ext)
            }
            candidates.append(ROMFolderGame(
                relativePath: relative,
                filename: standardized.lastPathComponent,
                title: ROMTitleRules.clean(standardized.lastPathComponent),
                fileSize: Int64(size),
                detectedSystem: detected
            ))
        }

        let filenameCounts = Dictionary(grouping: candidates, by: { $0.filename.lowercased() }).mapValues(\.count)
        let duplicateCount = candidates.filter { filenameCounts[$0.filename.lowercased(), default: 0] > 1 }.count
        let games = candidates
            .filter { filenameCounts[$0.filename.lowercased()] == 1 }
            .sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        return ROMFolderScan(games: games, duplicateFilenames: duplicateCount)
    }

    static let drivePrefix = "__drive__/"

    static func systemIDFromHint(_ hint: String) -> EmulatedSystemID? {
        switch hint.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "gb": return .gameBoy
        case "gbc": return .gameBoyColor
        case "gba": return .gameBoyAdvance
        case "nds": return .nintendoDS
        case "neogeo": return .neoGeo
        case "sms": return .masterSystem
        case "gg": return .gameGear
        case "nes": return .nintendoEntertainmentSystem
        case "pce": return .pcEngine
        case "snes", "sfc": return .superNintendo
        case "ws": return .wonderSwan
        case "wsc": return .wonderSwanColor
        case "n64": return .nintendo64
        case "genesis", "megadrive", "md": return .megaDrive
        case "32x": return .sega32X
        case "segacd": return .segaCD
        case "ps1", "psx": return .playStation
        case "saturn": return .saturn
        case "arcade", "mame", "fbneo": return .arcade
        case "a2600", "atari2600": return .atari2600
        case "psp", "ppsspp": return .playStationPortable
        case "dreamcast": return .dreamcast
        case "3ds", "n3ds": return .nintendo3DS
        case "gamecube": return .gameCube
        case "ps2": return .playStation2
        default: return nil
        }
    }

    static func scanDriveDownloads(
        _ driveRoot: URL,
        checkpointURL: URL? = nil,
        allowedExtensions: Set<String> = PocketRules.extensions
    ) -> [ROMFolderGame] {
        let manager = FileManager.default
        let standardizedRoot = driveRoot.standardizedFileURL
        guard manager.fileExists(atPath: standardizedRoot.path) else { return [] }

        var hintByPath: [String: String] = [:]
        var hintByID: [String: String] = [:]
        if let cpURL = checkpointURL,
           let data = try? Data(contentsOf: cpURL),
           let cp = try? JSONDecoder().decode(ClassicDriveCheckpoint.self, from: data) {
            for item in cp.items where !item.systemHint.isEmpty {
                hintByID[item.id] = item.systemHint
                if let local = item.downloadedLocalPath {
                    hintByPath[URL(fileURLWithPath: local).standardizedFileURL.path] = item.systemHint
                }
            }
        }

        let keys: [URLResourceKey] = [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey]
        guard let enumerator = manager.enumerator(
            at: standardizedRoot,
            includingPropertiesForKeys: keys,
            options: [.skipsHiddenFiles, .skipsPackageDescendants]
        ) else { return [] }

        let rootPrefix = standardizedRoot.path.hasSuffix("/") ? standardizedRoot.path : standardizedRoot.path + "/"
        var out: [ROMFolderGame] = []
        for case let file as URL in enumerator {
            guard let values = try? file.resourceValues(forKeys: Set(keys)),
                  values.isRegularFile == true, values.isSymbolicLink != true,
                  let size = values.fileSize, size > 0 else { continue }
            let ext = file.pathExtension.lowercased()
            guard allowedExtensions.contains(ext),
                  !firmwareFilenames.contains(file.lastPathComponent.lowercased()) else { continue }
            let standardized = file.standardizedFileURL
            guard manager.isReadableFile(atPath: standardized.path),
                  standardized.path.hasPrefix(rootPrefix) else { continue }
            let rel = String(standardized.path.dropFirst(rootPrefix.count))
            guard !rel.isEmpty, rel.count <= 1_000, PocketRules.safeFilename(standardized.lastPathComponent) else { continue }

            var detected: EmulatedSystemID? = nil
            if ["iso", "pbp", "cso"].contains(ext) {
                detected = ROMContentInspector.detectDiscSystem(at: standardized, filename: standardized.lastPathComponent)
            }
            if detected == nil {
                let firstComponent = rel.split(separator: "/").first.map(String.init) ?? ""
                if let hint = hintByPath[standardized.path] ?? hintByID[firstComponent] {
                    detected = systemIDFromHint(hint)
                }
            }
            out.append(ROMFolderGame(
                relativePath: drivePrefix + rel,
                filename: standardized.lastPathComponent,
                title: ROMTitleRules.clean(standardized.lastPathComponent),
                fileSize: Int64(size),
                detectedSystem: detected
            ))
        }
        return out.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }
}

enum ROMExportStager {
    static func stage(source: URL, filename: String, root: URL, id: UUID) throws -> URL {
        let directory = root.appendingPathComponent(id.uuidString, isDirectory: true)
        var destination = directory.appendingPathComponent(filename, isDirectory: false)
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try CoordinatedFileAccess.read(source) { coordinatedSource in
                let values = try coordinatedSource.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey])
                guard values.isRegularFile == true, values.isSymbolicLink != true, (values.fileSize ?? 0) > 0 else {
                    throw PocketError.message("A ROM não está mais disponível na pasta escolhida.")
                }
                try FileManager.default.copyItem(at: coordinatedSource, to: destination)
            }
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? destination.setResourceValues(values)
            return destination
        } catch {
            try? FileManager.default.removeItem(at: directory)
            throw error
        }
    }

    static func stageDiscSet(source: URL, filename: String, root: URL, id: UUID) throws -> URL {
        let main = try stage(source: source, filename: filename, root: root, id: id)
        var visited: Set<String> = [filename.lowercased()]
        do {
            try copyReferences(from: source, to: main.deletingLastPathComponent(), visited: &visited)
            return main
        } catch {
            // Remove only this invocation's private staging directory, never the source.
            try? FileManager.default.removeItem(at: main.deletingLastPathComponent())
            throw error
        }
    }

    private static func references(in descriptor: URL) throws -> [String] {
        let ext = descriptor.pathExtension.lowercased()
        guard ["cue", "m3u", "gdi"].contains(ext) else { return [] }
        let text = try CoordinatedFileAccess.read(descriptor) { url in
            let values = try url.resourceValues(forKeys: [.fileSizeKey])
            guard let size = values.fileSize, size > 0, size <= 1_048_576 else {
                throw PocketError.message("O descritor de disco é inválido ou grande demais.")
            }
            return String(decoding: try Data(contentsOf: url), as: UTF8.self)
        }
        let references: [String]
        if ext == "m3u" {
            references = text.components(separatedBy: .newlines)
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && !$0.hasPrefix("#") }
        } else {
            let pattern = ext == "cue"
                ? #"(?im)^\s*FILE\s+(?:\"([^\"]+)\"|(\S+))"#
                : #"(?m)^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:\"([^\"]+)\"|(\S+))"#
            let regex = try NSRegularExpression(pattern: pattern)
            let range = NSRange(text.startIndex..<text.endIndex, in: text)
            references = regex.matches(in: text, range: range).compactMap { match in
                for index in 1..<match.numberOfRanges where match.range(at: index).location != NSNotFound {
                    if let range = Range(match.range(at: index), in: text) { return String(text[range]) }
                }
                return nil
            }
        }
        guard !references.isEmpty else { throw PocketError.message("O descritor não contém faixas ou discos.") }
        for reference in references {
            let name = (reference as NSString).lastPathComponent
            guard name == reference, PocketRules.safeFilename(name) else {
                throw PocketError.message("O descritor de disco contém um caminho externo não permitido: \(reference)")
            }
        }
        return references
    }

    // Ordered dependency traversal for disc identity. Include track bytes, not
    // just the often-identical CUE text, and reject cycles/deep playlists.
    static func contentFiles(for source: URL) throws -> [URL] {
        var visiting = Set<String>()
        var visited = Set<String>()
        var files = [URL]()
        func visit(_ url: URL, depth: Int) throws {
            let key = url.standardizedFileURL.path.lowercased()
            guard depth <= 8, !visiting.contains(key) else {
                throw PocketError.message("A lista de discos contém um ciclo ou níveis demais.")
            }
            if visited.contains(key) { return }
            guard visited.count < 512 else { throw PocketError.message("Há arquivos demais na lista de discos.") }
            let values = try url.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey])
            guard values.isRegularFile == true, values.isSymbolicLink != true, (values.fileSize ?? 0) > 0 else {
                throw PocketError.message("Faixa ou disco inválido: \(url.lastPathComponent)")
            }
            visiting.insert(key)
            visited.insert(key)
            files.append(url)
            for reference in try references(in: url) {
                try visit(url.deletingLastPathComponent().appendingPathComponent(reference), depth: depth + 1)
            }
            visiting.remove(key)
        }
        try visit(source, depth: 0)
        return files
    }

    private static func copyReferences(from descriptor: URL, to destination: URL, visited: inout Set<String>, depth: Int = 0) throws {
        guard depth <= 8, visited.count <= 512 else { throw PocketError.message("A lista de discos é grande demais.") }
        for name in try references(in: descriptor) {
            let key = name.lowercased()
            if !visited.insert(key).inserted { continue }
            let source = descriptor.deletingLastPathComponent().appendingPathComponent(name)
            let target = destination.appendingPathComponent(name)
            try CoordinatedFileAccess.read(source) { url in
                let sourceValues = try url.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey])
                guard sourceValues.isRegularFile == true, sourceValues.isSymbolicLink != true, (sourceValues.fileSize ?? 0) > 0 else {
                    throw PocketError.message("Faixa ou disco referenciado não encontrado: \(name)")
                }
                try FileManager.default.copyItem(at: url, to: target)
            }
            try copyReferences(from: source, to: destination, visited: &visited, depth: depth + 1)
        }
    }
}

actor ROMFolderAccess {
    private let bookmarkKey = "brumclassics-ios-rom-folder-bookmark-v1"
    private let nameKey = "brumclassics-ios-rom-folder-name-v1"
    private var activeShares: [UUID: (root: URL, accessing: Bool)] = [:]

    private var exportRoot: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("RetroArchExports", isDirectory: true)
    }

    private var integratedRoot: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("IntegratedPlay", isDirectory: true)
    }

    private var systemRoot: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("IntegratedEmulator/System", isDirectory: true)
    }

    private var driveDownloadsRoot: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("ClassicsEverywhere/DriveDownloads", isDirectory: true)
    }

    private var driveCheckpointURL: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("ClassicsDrive/checkpoint.json", isDirectory: false)
    }

    var configured: Bool { UserDefaults.standard.data(forKey: bookmarkKey) != nil }
    var displayName: String { UserDefaults.standard.string(forKey: nameKey) ?? "Downloads" }

    func configure(_ folder: URL) throws -> ROMFolderScan {
        let accessing = folder.startAccessingSecurityScopedResource()
        defer { if accessing { folder.stopAccessingSecurityScopedResource() } }
        try installFirmware(in: folder)
        let scan = try ROMFolderScanner.scan(folder)
        let bookmark = try folder.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
        UserDefaults.standard.set(bookmark, forKey: bookmarkKey)
        UserDefaults.standard.set(folder.lastPathComponent.isEmpty ? "Downloads" : folder.lastPathComponent, forKey: nameKey)
        return scan
    }

    func scan() throws -> ROMFolderScan {
        let driveGames = ROMFolderScanner.scanDriveDownloads(driveDownloadsRoot, checkpointURL: driveCheckpointURL)
        guard let bookmark = UserDefaults.standard.data(forKey: bookmarkKey) else {
            if !driveGames.isEmpty {
                return ROMFolderScan(games: driveGames, duplicateFilenames: 0)
            }
            throw PocketError.message("Selecione uma pasta de ROMs em Perfil → Configurações do app → CLASSICS.")
        }
        var stale = false
        let folder = try URL(resolvingBookmarkData: bookmark, options: [], relativeTo: nil, bookmarkDataIsStale: &stale)
        let accessing = folder.startAccessingSecurityScopedResource()
        defer { if accessing { folder.stopAccessingSecurityScopedResource() } }
        try installFirmware(in: folder)
        let folderScan = try ROMFolderScanner.scan(folder)
        if stale {
            let refreshed = try folder.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
            UserDefaults.standard.set(refreshed, forKey: bookmarkKey)
        }
        var combined = folderScan.games
        let seenFilenames = Set(combined.map { $0.filename.lowercased() })
        for d in driveGames where !seenFilenames.contains(d.filename.lowercased()) {
            combined.append(d)
        }
        combined.sort { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        return ROMFolderScan(games: combined, duplicateFilenames: folderScan.duplicateFilenames)
    }

    func beginShare(for game: ROMFolderGame) throws -> ROMShareTicket {
        guard let bookmark = UserDefaults.standard.data(forKey: bookmarkKey) else {
            throw PocketError.message("Selecione novamente a pasta de ROMs.")
        }
        var stale = false
        let root = try URL(resolvingBookmarkData: bookmark, options: [], relativeTo: nil, bookmarkDataIsStale: &stale).standardizedFileURL
        let accessing = root.startAccessingSecurityScopedResource()
        let file = root.appendingPathComponent(game.relativePath).standardizedFileURL
        let prefix = root.path.hasSuffix("/") ? root.path : root.path + "/"
        guard file.path.hasPrefix(prefix), file.lastPathComponent == game.filename else {
            if accessing { root.stopAccessingSecurityScopedResource() }
            throw PocketError.message("O caminho da ROM não pertence mais à pasta autorizada.")
        }
        // A security-scoped permission belongs only to BRUMCLASSICS. Passing the
        // provider URL directly makes another app receive a path it cannot read.
        // Stage a private copy first so UIActivityViewController can vend a normal
        // document URL to RetroArch, including the App Store build.
        let shareID = UUID()
        let exportDirectory = exportRoot.appendingPathComponent(shareID.uuidString, isDirectory: true)
        let exportedFile: URL
        do {
            if stale {
                let refreshed = try root.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
                UserDefaults.standard.set(refreshed, forKey: bookmarkKey)
            }
            try removeExpiredExports()
            exportedFile = try ROMExportStager.stage(source: file, filename: game.filename, root: exportRoot, id: shareID)
        } catch {
            try? FileManager.default.removeItem(at: exportDirectory)
            if accessing { root.stopAccessingSecurityScopedResource() }
            throw PocketError.message("Não foi possível preparar uma cópia autorizada da ROM. Se ela estiver no iCloud, baixe o arquivo no iPhone e tente novamente.")
        }
        let ticket = ROMShareTicket(id: shareID, url: exportedFile, title: game.title, filename: game.filename)
        activeShares[ticket.id] = (root, accessing)
        return ticket
    }

    func stageForIntegratedPlay(_ game: ROMFolderGame) throws -> URL {
        if game.relativePath.hasPrefix(ROMFolderScanner.drivePrefix) {
            let rel = String(game.relativePath.dropFirst(ROMFolderScanner.drivePrefix.count))
            let driveRoot = driveDownloadsRoot.standardizedFileURL
            let source = driveRoot.appendingPathComponent(rel).standardizedFileURL
            let prefix = driveRoot.path.hasSuffix("/") ? driveRoot.path : driveRoot.path + "/"
            guard source.path.hasPrefix(prefix), source.lastPathComponent == game.filename else {
                throw PocketError.message("O caminho da ROM baixada do Google Drive é inválido.")
            }
            guard FileManager.default.isReadableFile(atPath: source.path) else {
                throw PocketError.message("O arquivo baixado do Google Drive não foi encontrado neste aparelho.")
            }
            try validateRequiredFirmware(for: game)
            return source
        }
        guard let bookmark = UserDefaults.standard.data(forKey: bookmarkKey) else {
            throw PocketError.message("Selecione novamente a pasta de ROMs.")
        }
        var stale = false
        let root = try URL(resolvingBookmarkData: bookmark, options: [], relativeTo: nil, bookmarkDataIsStale: &stale).standardizedFileURL
        let accessing = root.startAccessingSecurityScopedResource()
        defer { if accessing { root.stopAccessingSecurityScopedResource() } }
        let source = root.appendingPathComponent(game.relativePath).standardizedFileURL
        let prefix = root.path.hasSuffix("/") ? root.path : root.path + "/"
        guard source.path.hasPrefix(prefix), source.lastPathComponent == game.filename else {
            throw PocketError.message("O caminho da ROM não pertence mais à pasta autorizada.")
        }
        try installFirmware(in: root)
        try validateRequiredFirmware(for: game)
        try removeExpiredFiles(in: integratedRoot)
        do {
            if stale {
                let refreshed = try root.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
                UserDefaults.standard.set(refreshed, forKey: bookmarkKey)
            }
            return try Self.reuseOrStageIntegratedFile(source: source, game: game, root: integratedRoot)
        } catch {
            throw PocketError.message("Não foi possível preparar a ROM: \(error.localizedDescription). Se estiver no iCloud, baixe todos os arquivos do jogo; se necessário, reautorize a pasta em Configurações → CLASSICS.")
        }
    }

    private func withReadableROM<T>(for game: ROMFolderGame, body: (URL) throws -> T) throws -> T {
        if game.relativePath.hasPrefix(ROMFolderScanner.drivePrefix) {
            let rel = String(game.relativePath.dropFirst(ROMFolderScanner.drivePrefix.count))
            let driveRoot = driveDownloadsRoot.standardizedFileURL
            let source = driveRoot.appendingPathComponent(rel).standardizedFileURL
            let prefix = driveRoot.path.hasSuffix("/") ? driveRoot.path : driveRoot.path + "/"
            guard source.path.hasPrefix(prefix), source.lastPathComponent == game.filename,
                  FileManager.default.isReadableFile(atPath: source.path) else {
                throw PocketError.message("O arquivo baixado do Google Drive não foi encontrado neste aparelho.")
            }
            return try body(source)
        }
        guard let bookmark = UserDefaults.standard.data(forKey: bookmarkKey) else {
            throw PocketError.message("Selecione novamente a pasta de ROMs.")
        }
        var stale = false
        let root = try URL(resolvingBookmarkData: bookmark, options: [], relativeTo: nil, bookmarkDataIsStale: &stale).standardizedFileURL
        let accessing = root.startAccessingSecurityScopedResource()
        defer { if accessing { root.stopAccessingSecurityScopedResource() } }
        let source = root.appendingPathComponent(game.relativePath).standardizedFileURL
        let prefix = root.path.hasSuffix("/") ? root.path : root.path + "/"
        guard source.path.hasPrefix(prefix), source.lastPathComponent == game.filename else {
            throw PocketError.message("O caminho da ROM não pertence mais à pasta autorizada.")
        }
        if stale, let refreshed = try? root.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil) {
            UserDefaults.standard.set(refreshed, forKey: bookmarkKey)
        }
        return try CoordinatedFileAccess.read(source, accessor: body)
    }

    func inspectPspDiscIdentity(for game: ROMFolderGame) throws -> PspDiscIdentity? {
        do {
            return try withReadableROM(for: game) { PspDiscIdentityReader.inspect(romURL: $0) }
        } catch PocketError.message(_) {
            return nil
        }
    }

    func computeRetroAchievementsHash(for game: ROMFolderGame, systemID: String) throws -> (hash: String?, error: String?) {
        guard BrumRetroAchievementsHashBridge.consoleID(forSystemID: systemID) != 0 else {
            return (nil, "Este sistema não possui suporte ao RetroAchievements.")
        }
        do {
            return try withReadableROM(for: game) { url in
                var err: NSString?
                let hash = BrumRetroAchievementsHashBridge.computeHash(forFileAtPath: url.path, systemID: systemID, errorMessage: &err)
                return (hash, err as String?)
            }
        } catch {
            return (nil, error.localizedDescription)
        }
    }

    private func validateRequiredFirmware(for game: ROMFolderGame) throws {
        let system = IntegratedEmulatorSupport.system(for: game)
        if system == .neoGeo && !hasFirmware(["aes.zip", "neogeo.zip"]) {
            throw PocketError.message("Para iniciar Neo Geo, coloque aes.zip ou neogeo.zip na pasta de jogos. O BRUM Core copia somente a BIOS fornecida por você e não distribui arquivos protegidos.")
        }
        if system == .segaCD && !hasFirmware(["bios_cd_e.bin", "bios_cd_u.bin", "bios_cd_j.bin"]) {
            throw PocketError.message("Para iniciar Sega CD, coloque a BIOS da sua região (bios_CD_E.bin, bios_CD_U.bin ou bios_CD_J.bin) na pasta de jogos.")
        }
        if system == .sega32X && !["32x_g_bios.bin", "32x_m_bios.bin", "32x_s_bios.bin"].allSatisfy({ hasFirmware([$0]) }) {
            throw PocketError.message("Para iniciar 32X, coloque 32X_G_BIOS.bin, 32X_M_BIOS.bin e 32X_S_BIOS.bin na pasta de jogos.")
        }
        if system == .playStation && !hasFirmware(["scph5500.bin", "scph5501.bin", "scph5502.bin"]) {
            throw PocketError.message("Para iniciar PS1, coloque uma BIOS válida (scph5500.bin, scph5501.bin ou scph5502.bin) na pasta de jogos.")
        }
        if system == .saturn && !hasFirmware(["mpr-17933.bin", "sega_101.bin"]) {
            throw PocketError.message("Para iniciar Saturn, coloque mpr-17933.bin ou sega_101.bin na pasta de jogos.")
        }
    }

    private struct IntegratedStageManifest: Codable {
        let sourcePath: String
        let fileSize: Int64
        let modifiedTime: TimeInterval
    }

    private static func reuseOrStageIntegratedFile(source: URL, game: ROMFolderGame, root: URL) throws -> URL {
        let ext = source.pathExtension.lowercased()
        let isDiscDescriptor = ["cue", "m3u", "gdi"].contains(ext)
        if !isDiscDescriptor {
            let sourceValues = try CoordinatedFileAccess.read(source) { coordinated -> (Int64, TimeInterval) in
                let v = try coordinated.resourceValues(forKeys: Set<URLResourceKey>([.fileSizeKey, .contentModificationDateKey]))
                return (Int64(v.fileSize ?? 0), v.contentModificationDate?.timeIntervalSince1970 ?? 0)
            }
            let keyData = SHA256.hash(data: Data("\(game.relativePath)|\(sourceValues.0)".utf8))
            let cacheFolderName = "cache-" + keyData.prefix(12).map { String(format: "%02x", $0) }.joined()
            let cacheDir = root.appendingPathComponent(cacheFolderName, isDirectory: true)
            let cachedFile = cacheDir.appendingPathComponent(game.filename, isDirectory: false)
            let manifestFile = cacheDir.appendingPathComponent(".brum-stage.json", isDirectory: false)
            if FileManager.default.fileExists(atPath: cachedFile.path),
               let cachedValues = try? cachedFile.resourceValues(forKeys: Set<URLResourceKey>([.fileSizeKey])),
               let cachedSize = cachedValues.fileSize,
               Int64(cachedSize) == sourceValues.0,
               let manifestData = try? Data(contentsOf: manifestFile),
               let manifest = try? JSONDecoder().decode(IntegratedStageManifest.self, from: manifestData),
               manifest.sourcePath == game.relativePath,
               manifest.fileSize == sourceValues.0,
               abs(manifest.modifiedTime - sourceValues.1) < 1.0 {
                try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: cacheDir.path)
                return cachedFile
            }
            try? FileManager.default.removeItem(at: cacheDir)
            let staged = try ROMExportStager.stage(source: source, filename: game.filename, root: root, id: UUID())
            let stagedDir = staged.deletingLastPathComponent()
            if (try? FileManager.default.moveItem(at: stagedDir, to: cacheDir)) != nil {
                let manifest = IntegratedStageManifest(sourcePath: game.relativePath, fileSize: sourceValues.0, modifiedTime: sourceValues.1)
                if let encoded = try? JSONEncoder().encode(manifest) {
                    try? encoded.write(to: manifestFile, options: [.atomic])
                }
                return cacheDir.appendingPathComponent(game.filename, isDirectory: false)
            }
            return staged
        }
        return try ROMExportStager.stageDiscSet(source: source, filename: game.filename, root: root, id: UUID())
    }

    func finishShare(_ id: UUID) {
        guard let share = activeShares.removeValue(forKey: id) else { return }
        if share.accessing { share.root.stopAccessingSecurityScopedResource() }
    }

    private func hasNeoGeoCartridgeFirmware() -> Bool {
        hasFirmware(["aes.zip", "neogeo.zip"])
    }

    private func hasFirmware(_ names: [String]) -> Bool {
        names.contains { name in
            let canonical = ROMFolderScanner.firmwareDestinationNames[name] ?? name
            return FileManager.default.fileExists(atPath: systemRoot.appendingPathComponent(canonical).path)
        }
    }

    private func installFirmware(in root: URL) throws {
        let manager = FileManager.default
        try manager.createDirectory(at: systemRoot, withIntermediateDirectories: true)
        let keys: [URLResourceKey] = [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey]
        guard let enumerator = manager.enumerator(
            at: root,
            includingPropertiesForKeys: keys,
            options: [.skipsHiddenFiles, .skipsPackageDescendants]
        ) else { return }

        var inspected = 0
        for case let source as URL in enumerator {
            inspected += 1
            if inspected > ROMFolderScanner.maximumFiles { break }
            let filename = source.lastPathComponent.lowercased()
            guard ROMFolderScanner.firmwareFilenames.contains(filename) else { continue }
            let values = try source.resourceValues(forKeys: Set(keys))
            guard values.isRegularFile == true, values.isSymbolicLink != true,
                  let size = values.fileSize, size > 0, size <= 64 * 1_024 * 1_024 else { continue }
            var destination = systemRoot.appendingPathComponent(ROMFolderScanner.firmwareDestinationNames[filename] ?? filename)
            let data = try CoordinatedFileAccess.read(source) { try Data(contentsOf: $0, options: .mappedIfSafe) }
            guard data.count == size else { continue }
            // BIOS images often share the same length. Compare contents so a
            // corrected user-supplied file replaces a stale invalid copy.
            if let installed = try? Data(contentsOf: destination, options: .mappedIfSafe), installed == data { continue }
            try data.write(to: destination, options: [.atomic, .completeFileProtectionUnlessOpen])
            var destinationValues = URLResourceValues()
            destinationValues.isExcludedFromBackup = true
            try? destination.setResourceValues(destinationValues)
        }
    }

    private func removeExpiredExports(now: Date = Date()) throws {
        try removeExpiredFiles(in: exportRoot, now: now)
    }

    private func removeExpiredFiles(in directory: URL, now: Date = Date()) throws {
        let manager = FileManager.default
        try manager.createDirectory(at: directory, withIntermediateDirectories: true)
        let children = try manager.contentsOfDirectory(
            at: directory,
            includingPropertiesForKeys: [.contentModificationDateKey],
            options: [.skipsHiddenFiles]
        )
        let expiration = now.addingTimeInterval(-24 * 60 * 60)
        for child in children {
            let date = try? child.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate
            guard let date else { try? manager.removeItem(at: child); continue }
            if date < expiration { try? manager.removeItem(at: child) }
        }
    }
}
