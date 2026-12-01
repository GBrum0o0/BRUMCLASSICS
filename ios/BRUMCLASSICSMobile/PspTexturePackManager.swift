import Foundation

public struct PspTextureCatalogEntry: Identifiable, Equatable, Sendable {
    public let id: String
    public let gameTitle: String
    public let discIDs: [String]
    public let author: String
    public let officialSource: String
    public let license: String
    public let redistributable: Bool
    public let notes: String
}

public enum PspTexturePackStatusKind: String, Codable, Equatable, Sendable {
    case unavailable
    case installedInactive = "installed_inactive"
    case active
    case activeConfirmed = "active_confirmed"
    case incompatible
    case error
}

public struct PspTextureRuntimeProof: Codable, Equatable, Sendable {
    public var status: String
    public var detail: String
    public var recordedAt: Date
}

public struct PspTexturePackRecord: Codable, Equatable, Sendable {
    public var discID: String
    public var discVersion: String
    public var sourceName: String
    public var textureCount: Int
    public var totalBytes: Int64
    public var hasTexturesIni: Bool
    public var enabled: Bool
    public var importedAt: Date
    public var warnings: [String]
    public var lastRuntimeProof: PspTextureRuntimeProof?
}

public struct PspTexturePackInspection: Equatable, Sendable {
    public let compatible: Bool
    public let reason: String
    public let detectedDiscID: String
    public let textureCount: Int
    public let totalBytes: Int64
    public let hasTexturesIni: Bool
    public let warnings: [String]
    public let relativePrefix: String
}

public struct PspTexturePackStatusSnapshot: Equatable, Sendable {
    public let discID: String
    public let discVersion: String
    public let kind: PspTexturePackStatusKind
    public let label: String
    public let installed: Bool
    public let enabled: Bool
    public let active: Bool
    public let catalogEntry: PspTextureCatalogEntry?
    public let record: PspTexturePackRecord?
    public let incompatibleReason: String
}

public enum PspTexturePackError: LocalizedError {
    case invalidDiscID
    case incompatiblePack(String)
    case sizeLimitExceeded(String)
    case notFound(String)
    case unsafePath(String)

    public var errorDescription: String? {
        switch self {
        case .invalidDiscID:
            return "Não foi possível identificar o DISC_ID no PARAM.SFO desta ROM PSP."
        case .incompatiblePack(let msg), .sizeLimitExceeded(let msg), .notFound(let msg), .unsafePath(let msg):
            return msg
        }
    }
}

public final class PspTexturePackManager: @unchecked Sendable {
    public static let shared = PspTexturePackManager()
    public static let iosMaxPackBytes: Int64 = 600 * 1024 * 1024 // 600 MB iPhone RAM/storage safety guard
    public static let iosWarningPackBytes: Int64 = 250 * 1024 * 1024
    public static let runtimeNotificationName = Notification.Name("BrumPspTexturePackRuntimeEvent")

    public static let catalog: [PspTextureCatalogEntry] = [
        PspTextureCatalogEntry(
            id: "psp-dantes-inferno-hd",
            gameTitle: "Dante's Inferno",
            discIDs: ["ULUS10469", "ULES01384"],
            author: "Curse_Arms / IceBullet (Comunidade PPSSPP)",
            officialSource: "https://forums.ppsspp.org/showthread.php?tid=28362",
            license: "Ativos derivados © Electronic Arts / Visceral Games (apenas importação local do usuário)",
            redistributable: false,
            notes: "No iPhone (PPSSPP 7b4ddb42) importe pasta descompactada contendo PNG + textures.ini."
        ),
        PspTextureCatalogEntry(
            id: "psp-gow-chains-of-olympus-hd",
            gameTitle: "God of War: Chains of Olympus",
            discIDs: ["UCUS98653", "UCES00842"],
            author: "MESKH4H4",
            officialSource: "https://github.com/MESKH4H4/God-of-War-Chains-of-Olympus",
            license: "Sem licença de redistribuição no repositório; ativos © Sony / Ready At Dawn",
            redistributable: false,
            notes: "A variante KTX2 NÃO é suportada no iPhone (7b4ddb42); utilize apenas a variante PNG."
        ),
        PspTextureCatalogEntry(
            id: "psp-gow-ghost-of-sparta-hd",
            gameTitle: "God of War: Ghost of Sparta",
            discIDs: ["UCUS98737", "UCES01401"],
            author: "ThePunisher009 (HD Lite) / Modder Espartano",
            officialSource: "https://forums.ppsspp.org/",
            license: "Ativos derivados © Sony / Ready At Dawn (apenas importação local do usuário)",
            redistributable: false,
            notes: "Recomenda-se a edição HD Lite em PNG (abaixo de 600 MB) para preservar memória no iPhone."
        )
    ]

    private let customTexturesRoot: URL?
    private let customMetadataRoot: URL?
    private let lock = NSLock()
    private var observerToken: NSObjectProtocol?

    public init(texturesRoot: URL? = nil, metadataRoot: URL? = nil, observeRuntimeNotifications: Bool = true) {
        self.customTexturesRoot = texturesRoot
        self.customMetadataRoot = metadataRoot
        if observeRuntimeNotifications {
            observerToken = NotificationCenter.default.addObserver(
                forName: Self.runtimeNotificationName,
                object: nil,
                queue: .main
            ) { [weak self] note in
                guard let self,
                      let userInfo = note.userInfo,
                      let status = userInfo["status"] as? String else { return }
                let discID = PspDiscIdentityReader.normalizeDiscID((userInfo["discId"] as? String) ?? "")
                let detail = (userInfo["detail"] as? String) ?? ""
                guard !discID.isEmpty else { return }
                self.recordRuntimeProof(discID: discID, status: status, detail: detail)
            }
        }
    }

    deinit {
        if let observerToken { NotificationCenter.default.removeObserver(observerToken) }
    }

    public static func catalogEntry(forDiscID discID: String) -> PspTextureCatalogEntry? {
        let clean = PspDiscIdentityReader.normalizeDiscID(discID)
        guard !clean.isEmpty else { return nil }
        return catalog.first { $0.discIDs.contains(clean) }
    }

    // In pinned libretro/ppsspp@7b4ddb42, GetSysDirectory(DIRECTORY_TEXTURES) resolves
    // deterministically to <memStickDirectory>/PSP/TEXTURES/<DISC_ID>.
    public func texturesRootDirectory() throws -> URL {
        if let customTexturesRoot { return customTexturesRoot }
        let fm = FileManager.default
        let support = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        return support
            .appendingPathComponent("IntegratedEmulator", isDirectory: true)
            .appendingPathComponent("Saves", isDirectory: true)
            .appendingPathComponent("psp", isDirectory: true)
            .appendingPathComponent("PSP", isDirectory: true)
            .appendingPathComponent("TEXTURES", isDirectory: true)
    }

    private func metadataRootDirectory() throws -> URL {
        if let customMetadataRoot { return customMetadataRoot }
        let fm = FileManager.default
        let support = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        return support
            .appendingPathComponent("IntegratedEmulator", isDirectory: true)
            .appendingPathComponent("PspTexturePacksMeta", isDirectory: true)
    }

    private func metadataFile(discID: String) throws -> URL {
        try metadataRootDirectory().appendingPathComponent("\(discID).json")
    }

    private func activeDirectory(for discID: String) throws -> URL {
        try texturesRootDirectory().appendingPathComponent(discID, isDirectory: true)
    }

    private func disabledDirectory(for discID: String) throws -> URL {
        try texturesRootDirectory()
            .appendingPathComponent(".disabled", isDirectory: true)
            .appendingPathComponent(discID, isDirectory: true)
    }

    public func hasActivePack(discID: String) -> Bool {
        let clean = PspDiscIdentityReader.normalizeDiscID(discID)
        guard !clean.isEmpty, let dir = try? activeDirectory(for: clean) else { return false }
        var isDir: ObjCBool = false
        guard FileManager.default.fileExists(atPath: dir.path, isDirectory: &isDir), isDir.boolValue else { return false }
        if let record = try? loadMetadata(discID: clean) {
            return record.enabled
        }
        return true
    }

    public func status(for romURL: URL) -> PspTexturePackStatusSnapshot {
        guard let identity = PspDiscIdentityReader.inspect(romURL: romURL) else {
            return PspTexturePackStatusSnapshot(
                discID: "",
                discVersion: "",
                kind: .incompatible,
                label: "Incompatível · DISC_ID não detectado em PARAM.SFO",
                installed: false,
                enabled: false,
                active: false,
                catalogEntry: nil,
                record: nil,
                incompatibleReason: "Arquivo não é ISO/CSO PSP válido com PSP_GAME/PARAM.SFO."
            )
        }
        return status(forDiscID: identity.discID, discVersion: identity.discVersion)
    }

    public func status(forDiscID rawDiscID: String, discVersion: String = "") -> PspTexturePackStatusSnapshot {
        let discID = PspDiscIdentityReader.normalizeDiscID(rawDiscID)
        guard !discID.isEmpty else {
            return PspTexturePackStatusSnapshot(
                discID: "",
                discVersion: discVersion,
                kind: .incompatible,
                label: "Incompatível · DISC_ID inválido",
                installed: false,
                enabled: false,
                active: false,
                catalogEntry: nil,
                record: nil,
                incompatibleReason: "Código DISC_ID inválido."
            )
        }
        let cat = Self.catalogEntry(forDiscID: discID)
        let activeDir = try? activeDirectory(for: discID)
        let disabledDir = try? disabledDirectory(for: discID)
        let fm = FileManager.default
        var isDir: ObjCBool = false
        let activeExists = activeDir.map { fm.fileExists(atPath: $0.path, isDirectory: &isDir) && isDir.boolValue } ?? false
        isDir = false
        let disabledExists = disabledDir.map { fm.fileExists(atPath: $0.path, isDirectory: &isDir) && isDir.boolValue } ?? false
        let record = try? loadMetadata(discID: discID)
        let installed = (record != nil) && (activeExists || disabledExists)
        let enabled = installed && activeExists && (record?.enabled == true)

        let kind: PspTexturePackStatusKind
        let label: String
        if !installed {
            kind = .unavailable
            label = "Sem pacote HD importado (usando melhorias nativas)"
        } else if !enabled {
            kind = .installedInactive
            label = "Instalado · desativado"
        } else if let proof = record?.lastRuntimeProof {
            if proof.status == "error" {
                kind = .error
                label = "Ativo · erro ao carregar texturas no PPSSPP"
            } else if proof.status == "activated" || proof.status == "texture_applied" {
                kind = .activeConfirmed
                label = "Instalado e ativo · confirmado pelo PPSSPP"
            } else {
                kind = .active
                label = "Instalado e ativo (aguardando execução)"
            }
        } else {
            kind = .active
            label = "Instalado e ativo (aguardando execução)"
        }

        return PspTexturePackStatusSnapshot(
            discID: discID,
            discVersion: record?.discVersion.isEmpty == false ? (record?.discVersion ?? discVersion) : discVersion,
            kind: kind,
            label: label,
            installed: installed,
            enabled: enabled,
            active: enabled,
            catalogEntry: cat,
            record: record,
            incompatibleReason: ""
        )
    }

    public func inspectSourceFolder(_ sourceURL: URL, expectedDiscID: String) throws -> PspTexturePackInspection {
        let normExpected = PspDiscIdentityReader.normalizeDiscID(expectedDiscID)
        let fm = FileManager.default
        var isDir: ObjCBool = false
        guard fm.fileExists(atPath: sourceURL.path, isDirectory: &isDir), isDir.boolValue else {
            throw PspTexturePackError.incompatiblePack("Selecione uma pasta descompactada no iPhone (arquivos .zip não são montados pelo PPSSPP 7b4ddb42).")
        }
        let values = try sourceURL.resourceValues(forKeys: [.isSymbolicLinkKey])
        guard values.isSymbolicLink != true else {
            throw PspTexturePackError.unsafePath("Links simbólicos não são permitidos em pacotes de texturas.")
        }

        guard let enumerator = fm.enumerator(
            at: sourceURL,
            includingPropertiesForKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey],
            options: [.skipsHiddenFiles]
        ) else {
            throw PspTexturePackError.incompatiblePack("Não foi possível ler a pasta selecionada.")
        }

        struct Item { let rel: String; let size: Int64 }
        var items: [Item] = []
        let baseStd = sourceURL.standardizedFileURL.path
        for case let fileURL as URL in enumerator {
            let rv = try fileURL.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey])
            if rv.isSymbolicLink == true {
                throw PspTexturePackError.unsafePath("Pacote rejeitado por conter link simbólico.")
            }
            guard rv.isRegularFile == true else { continue }
            let fileStd = fileURL.standardizedFileURL.path
            guard fileStd.hasPrefix(baseStd + "/") else {
                throw PspTexturePackError.unsafePath("Caminho fora da pasta selecionada.")
            }
            let rel = String(fileStd.dropFirst(baseStd.count + 1))
            items.append(Item(rel: rel, size: Int64(rv.fileSize ?? 0)))
            if items.count > 40000 {
                throw PspTexturePackError.sizeLimitExceeded("O pacote excede o limite de 40.000 arquivos suportado no iOS.")
            }
        }

        var prefix = ""
        let folderNameID = PspDiscIdentityReader.normalizeDiscID(sourceURL.lastPathComponent)
        var detectedDiscID = folderNameID
        let discSubfolders = Set(items.compactMap { item -> String? in
            let parts = item.rel.split(separator: "/").map(String.init)
            guard parts.count >= 2 else { return nil }
            let id = PspDiscIdentityReader.normalizeDiscID(parts[0])
            return id.isEmpty ? nil : parts[0]
        })
        let hasRootIni = items.contains { $0.rel.caseInsensitiveCompare("textures.ini") == .orderedSame }
        if !hasRootIni && discSubfolders.count == 1, let onlySub = discSubfolders.first {
            prefix = onlySub + "/"
            detectedDiscID = PspDiscIdentityReader.normalizeDiscID(onlySub)
        } else if !hasRootIni && discSubfolders.count > 1 && !normExpected.isEmpty {
            if let matchingSub = discSubfolders.first(where: { PspDiscIdentityReader.normalizeDiscID($0) == normExpected }) {
                prefix = matchingSub + "/"
                detectedDiscID = normExpected
            }
        }

        let selected = prefix.isEmpty ? items : items.compactMap { item -> Item? in
            item.rel.hasPrefix(prefix) ? Item(rel: String(item.rel.dropFirst(prefix.count)), size: item.size) : nil
        }

        var totalBytes: Int64 = 0
        var pngCount = 0
        var hasIni = false
        var unsupportedExts: Set<String> = []

        for item in selected {
            totalBytes += item.size
            if totalBytes > Self.iosMaxPackBytes {
                throw PspTexturePackError.sizeLimitExceeded("Pacote excede o limite seguro de 600 MB no iPhone. Use uma edição HD Lite em PNG.")
            }
            let lower = item.rel.lowercased()
            if lower == "textures.ini" { hasIni = true }
            if lower == "textures.zip" { unsupportedExts.insert("textures.zip") }
            let ext = (item.rel as NSString).pathExtension.lowercased()
            if ext == "png" {
                pngCount += 1
            } else if ["ktx2", "dds", "zim"].contains(ext) {
                unsupportedExts.insert(ext)
            }
        }

        if !unsupportedExts.isEmpty {
            let list = unsupportedExts.sorted().joined(separator: ", ")
            return PspTexturePackInspection(
                compatible: false,
                reason: "Formato incompatível com iPhone (PPSSPP 7b4ddb42): \(list). No iOS utilize apenas PNG + textures.ini em pasta.",
                detectedDiscID: detectedDiscID,
                textureCount: pngCount,
                totalBytes: totalBytes,
                hasTexturesIni: hasIni,
                warnings: [],
                relativePrefix: prefix
            )
        }

        if !normExpected.isEmpty && !detectedDiscID.isEmpty && detectedDiscID != normExpected {
            return PspTexturePackInspection(
                compatible: false,
                reason: "Pacote pertence ao DISC_ID \(detectedDiscID), incompatível com a ROM \(normExpected).",
                detectedDiscID: detectedDiscID,
                textureCount: pngCount,
                totalBytes: totalBytes,
                hasTexturesIni: hasIni,
                warnings: [],
                relativePrefix: prefix
            )
        }

        if pngCount == 0 && !hasIni {
            return PspTexturePackInspection(
                compatible: false,
                reason: "Nenhuma textura .png ou textures.ini encontrado na pasta selecionada.",
                detectedDiscID: detectedDiscID,
                textureCount: 0,
                totalBytes: totalBytes,
                hasTexturesIni: false,
                warnings: [],
                relativePrefix: prefix
            )
        }

        var warnings: [String] = []
        if !hasIni {
            warnings.append("Sem textures.ini na raiz; apenas texturas nomeadas por hash na raiz serão carregadas.")
        }
        if totalBytes > Self.iosWarningPackBytes {
            let mb = max(1, Int(totalBytes / (1024 * 1024)))
            warnings.append("Pacote grande (\(mb) MB): monitore memória livre no iPhone durante sessões longas.")
        }

        return PspTexturePackInspection(
            compatible: true,
            reason: "",
            detectedDiscID: detectedDiscID.isEmpty ? normExpected : detectedDiscID,
            textureCount: pngCount,
            totalBytes: totalBytes,
            hasTexturesIni: hasIni,
            warnings: warnings,
            relativePrefix: prefix
        )
    }

    @discardableResult
    public func importPack(from sourceURL: URL, for romURL: URL) throws -> PspTexturePackStatusSnapshot {
        guard let identity = PspDiscIdentityReader.inspect(romURL: romURL) else {
            throw PspTexturePackError.invalidDiscID
        }
        return try importPack(from: sourceURL, discID: identity.discID, discVersion: identity.discVersion)
    }

    @discardableResult
    public func importPack(from sourceURL: URL, discID rawDiscID: String, discVersion: String = "") throws -> PspTexturePackStatusSnapshot {
        let discID = PspDiscIdentityReader.normalizeDiscID(rawDiscID)
        guard !discID.isEmpty else {
            throw PspTexturePackError.invalidDiscID
        }
        let scoped = sourceURL.startAccessingSecurityScopedResource()
        defer { if scoped { sourceURL.stopAccessingSecurityScopedResource() } }

        let inspection = try inspectSourceFolder(sourceURL, expectedDiscID: discID)
        guard inspection.compatible else {
            throw PspTexturePackError.incompatiblePack(inspection.reason)
        }

        let fm = FileManager.default
        let root = try texturesRootDirectory()
        try fm.createDirectory(at: root, withIntermediateDirectories: true)
        let activeDir = try activeDirectory(for: discID)
        let disabledDir = try disabledDirectory(for: discID)
        let stageDir = root.appendingPathComponent(".staging-\(discID)-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: stageDir, withIntermediateDirectories: true)

        do {
            let copySource = inspection.relativePrefix.isEmpty
                ? sourceURL
                : sourceURL.appendingPathComponent(String(inspection.relativePrefix.dropLast()), isDirectory: true)
            let items = try fm.contentsOfDirectory(at: copySource, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles])
            for item in items {
                try fm.copyItem(at: item, to: stageDir.appendingPathComponent(item.lastPathComponent))
            }
            if fm.fileExists(atPath: disabledDir.path) { try? fm.removeItem(at: disabledDir) }
            if fm.fileExists(atPath: activeDir.path) { try fm.removeItem(at: activeDir) }
            try fm.moveItem(at: stageDir, to: activeDir)
        } catch {
            try? fm.removeItem(at: stageDir)
            throw error
        }

        let record = PspTexturePackRecord(
            discID: discID,
            discVersion: discVersion,
            sourceName: sourceURL.lastPathComponent,
            textureCount: inspection.textureCount,
            totalBytes: inspection.totalBytes,
            hasTexturesIni: inspection.hasTexturesIni,
            enabled: true,
            importedAt: Date(),
            warnings: inspection.warnings,
            lastRuntimeProof: nil
        )
        try saveMetadata(record)
        return status(forDiscID: discID, discVersion: discVersion)
    }

    @discardableResult
    public func setEnabled(_ enabled: Bool, discID rawDiscID: String, discVersion: String = "") throws -> PspTexturePackStatusSnapshot {
        let discID = PspDiscIdentityReader.normalizeDiscID(rawDiscID)
        guard !discID.isEmpty, var record = try loadMetadata(discID: discID) else {
            throw PspTexturePackError.notFound("Nenhum pacote de texturas importado para este jogo PSP.")
        }
        let fm = FileManager.default
        let activeDir = try activeDirectory(for: discID)
        let disabledDir = try disabledDirectory(for: discID)

        if enabled {
            if !fm.fileExists(atPath: activeDir.path) && fm.fileExists(atPath: disabledDir.path) {
                try fm.createDirectory(at: activeDir.deletingLastPathComponent(), withIntermediateDirectories: true)
                try fm.moveItem(at: disabledDir, to: activeDir)
            }
            guard fm.fileExists(atPath: activeDir.path) else {
                throw PspTexturePackError.notFound("Arquivos do pacote não encontrados; importe novamente.")
            }
        } else {
            if fm.fileExists(atPath: activeDir.path) {
                try fm.createDirectory(at: disabledDir.deletingLastPathComponent(), withIntermediateDirectories: true)
                if fm.fileExists(atPath: disabledDir.path) { try? fm.removeItem(at: disabledDir) }
                try fm.moveItem(at: activeDir, to: disabledDir)
            }
        }
        record.enabled = enabled
        try saveMetadata(record)
        return status(forDiscID: discID, discVersion: discVersion)
    }

    @discardableResult
    public func removePack(discID rawDiscID: String, discVersion: String = "") throws -> PspTexturePackStatusSnapshot {
        let discID = PspDiscIdentityReader.normalizeDiscID(rawDiscID)
        guard !discID.isEmpty else { throw PspTexturePackError.invalidDiscID }
        let fm = FileManager.default
        if let activeDir = try? activeDirectory(for: discID), fm.fileExists(atPath: activeDir.path) {
            try? fm.removeItem(at: activeDir)
        }
        if let disabledDir = try? disabledDirectory(for: discID), fm.fileExists(atPath: disabledDir.path) {
            try? fm.removeItem(at: disabledDir)
        }
        if let metaFile = try? metadataFile(discID: discID), fm.fileExists(atPath: metaFile.path) {
            try? fm.removeItem(at: metaFile)
        }
        return status(forDiscID: discID, discVersion: discVersion)
    }

    public func recordRuntimeProof(discID rawDiscID: String, status: String, detail: String) {
        let discID = PspDiscIdentityReader.normalizeDiscID(rawDiscID)
        guard !discID.isEmpty, var record = try? loadMetadata(discID: discID) else { return }
        record.lastRuntimeProof = PspTextureRuntimeProof(
            status: status,
            detail: String(detail.prefix(300)),
            recordedAt: Date()
        )
        try? saveMetadata(record)
    }

    private func loadMetadata(discID: String) throws -> PspTexturePackRecord? {
        lock.lock(); defer { lock.unlock() }
        let file = try metadataFile(discID: discID)
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        return try JSONDecoder().decode(PspTexturePackRecord.self, from: Data(contentsOf: file))
    }

    private func saveMetadata(_ record: PspTexturePackRecord) throws {
        lock.lock(); defer { lock.unlock() }
        let dir = try metadataRootDirectory()
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let data = try JSONEncoder().encode(record)
        try data.write(to: try metadataFile(discID: record.discID), options: [.atomic])
    }
}
