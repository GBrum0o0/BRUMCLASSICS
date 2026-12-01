import Foundation
import CryptoKit
import Darwin

struct PspSaveFile: Codable, Sendable {
    let path: String
    let size: Int
    let sha256: String
    var dataBase64: String
}

struct PspSaveFolder: Codable, Identifiable, Sendable {
    var id: String { name }
    let name: String
    let fileCount: Int
    let sizeBytes: Int
}

struct PspSaveBinding: Codable, Sendable {
    let folder: String
    let revisionId: String?
}

struct PspSaveCatalog: Decodable, Sendable {
    let protocolVersion: Int
    let format: String
    let available: Bool
    let profileId: String
    let gameId: String
    let gameRunning: Bool
    let folders: [PspSaveFolder]
    let binding: PspSaveBinding?
}

struct PspSaveReceipt: Decodable, Sendable {
    let status: String
    let revisionId: String
    let previousPreserved: Bool?
}

struct PspSaveBundle: Codable, Sendable {
    var schemaVersion = 1
    var format = "psp-savedata-v1"
    var canonicalGameId: String
    var profileId: String
    var folder: String
    var revisionId: String
    var files: [PspSaveFile]
    static let maximumBytes = 64 * 1024 * 1024

    static func validFolder(_ name: String) -> Bool {
        name.range(of: #"^[A-Za-z0-9_-]{1,64}$"#, options: .regularExpression) != nil && !reserved(name)
    }

    private static func reserved(_ name: String) -> Bool {
        let stem = name.components(separatedBy: ".").first?.uppercased() ?? ""
        return ["CON", "PRN", "AUX", "NUL"].contains(stem) ||
            stem.range(of: #"^(COM|LPT)[1-9]$"#, options: .regularExpression) != nil
    }

    static func validPath(_ path: String) -> Bool {
        let parts = path.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        return path.utf8.count <= 240 && !parts.isEmpty && parts.count <= 8 && parts.allSatisfy {
            $0 != "." && $0 != ".." && !$0.hasPrefix(" ") && !$0.hasSuffix(" ") && !$0.hasSuffix(".") &&
            $0.range(of: #"^[A-Za-z0-9_. -]{1,100}$"#, options: .regularExpression) != nil && !reserved($0)
        }
    }

    static func digest(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    func computedRevision() -> String {
        let lines = files.sorted { $0.path < $1.path }.map { "\($0.path)|\($0.size)|\($0.sha256)\n" }.joined()
        return "psp:v1:" + Self.digest(Data(("BRUM-PSP-SAVEDATA-V1\n" + folder + "\n" + lines).utf8))
    }

    func validate(canonicalGameId expectedGame: String, profileId expectedProfile: String) throws {
        guard schemaVersion == 1, format == "psp-savedata-v1", canonicalGameId == expectedGame,
              canonicalGameId.range(of: #"^classic:psp:sha256:[a-f0-9]{64}$"#, options: .regularExpression) != nil,
              profileId == expectedProfile,
              profileId.range(of: #"^[A-Za-z0-9_-]{1,100}$"#, options: .regularExpression) != nil,
              Self.validFolder(folder), !files.isEmpty, files.count <= 512 else {
            throw BridgeError.invalidResponse("Pacote PSP incompatível com este jogo ou perfil.")
        }
        var paths: Set<String> = []
        var spellings: [String: String] = [:]
        var total = 0
        for file in files {
            guard Self.validPath(file.path), paths.insert(file.path.lowercased()).inserted,
                  file.size >= 0, file.size <= Self.maximumBytes,
                  file.sha256.range(of: #"^[a-f0-9]{64}$"#, options: .regularExpression) != nil,
                  file.dataBase64.utf8.count <= (Self.maximumBytes + 2) / 3 * 4,
                  let data = Data(base64Encoded: file.dataBase64), data.count == file.size,
                  data.base64EncodedString() == file.dataBase64, Self.digest(data) == file.sha256 else {
                throw BridgeError.invalidResponse("Arquivo PSP inválido ou com integridade divergente.")
            }
            total += file.size
            guard total <= Self.maximumBytes else { throw BridgeError.invalidResponse("O save PSP ultrapassa 64 MB.") }
            let components = file.path.split(separator: "/")
            for count in 1...components.count {
                let prefix = components.prefix(count).joined(separator: "/")
                guard spellings[prefix.lowercased()] == nil || spellings[prefix.lowercased()] == prefix else {
                    throw BridgeError.invalidResponse("Nomes de pastas PSP colidem entre plataformas.")
                }
                spellings[prefix.lowercased()] = prefix
            }
        }
        for path in paths {
            let parts = path.split(separator: "/")
            for index in 1..<parts.count {
                guard !paths.contains(parts.prefix(index).joined(separator: "/")) else {
                    throw BridgeError.invalidResponse("Caminhos de arquivo e pasta PSP em conflito.")
                }
            }
        }
        guard revisionId == computedRevision() else { throw BridgeError.invalidResponse("Revisão do save PSP divergente.") }
    }
}

enum PspSaveTransfer {
    private static let lock = NSRecursiveLock()
    struct BoundGame: Sendable {
        let identity: CanonicalGameIdentity
        let profileId: String
        let fingerprint: String
        let folder: String
    }
    struct BindingScan: Sendable {
        let games: [BoundGame]
        let issues: [String]
    }
    private struct Association: Codable {
        let canonicalGameId: String
        let profileId: String
        let fingerprint: String
        let folder: String
        var lastCommonRevision: String?
    }
    private struct Journal: Codable {
        let folder: String
        let historyID: String
        let previousRevision: String?
        let incomingRevision: String
        let game: String
        let profile: String
    }

    static func savedataRoot(supportDirectory: URL? = nil) throws -> URL {
        let manager = FileManager.default
        let support: URL
        if let supportDirectory {
            support = supportDirectory // Explicit trusted-base injection for sandbox tests.
            if !manager.fileExists(atPath: support.path) {
                try manager.createDirectory(at: support, withIntermediateDirectories: true)
            }
        } else {
            support = try manager.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        }
        // Foundation standardizing/resolving APIs may strip /private and
        // reintroduce iOS's legitimate /var symlink. Resolve ONLY the existing
        // OS-owned base with POSIX, then append the untrusted save subpaths.
        guard support.isFileURL, !support.path.utf8.contains(0),
              let physical = support.path.withCString({ realpath($0, nil) }) else {
            throw BridgeError.invalidResponse("Não foi possível preparar o armazenamento interno dos saves PSP.")
        }
        defer { free(physical) }
        let base = URL(fileURLWithPath: String(cString: physical), isDirectory: true)
        return base.appendingPathComponent("IntegratedEmulator/Saves/psp/PSP/SAVEDATA", isDirectory: true)
    }

    static func historyRoot() throws -> URL {
        try savedataRoot().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("BrumSaveHistory", isDirectory: true)
    }

    private static func association(game: String, profile: String, fingerprint: String, metadataRoot: URL?) throws -> Association? {
        let directory = try (metadataRoot ?? historyRoot()).appendingPathComponent("Bindings", isDirectory: true)
        try checkPath(directory)
        let file = directory.appendingPathComponent(PspSaveBundle.digest(Data(game.utf8)) + ".json")
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        try checkPath(file)
        let association = try JSONDecoder().decode(Association.self, from: Data(contentsOf: file))
        guard association.canonicalGameId == game, association.profileId == profile,
              association.fingerprint.caseInsensitiveCompare(fingerprint) == .orderedSame,
              PspSaveBundle.validFolder(association.folder) else {
            throw BridgeError.invalidResponse("Este save PSP está associado a outro perfil ou computador.")
        }
        if let revision = association.lastCommonRevision,
           revision.range(of: #"^psp:v1:[a-f0-9]{64}$"#, options: .regularExpression) == nil {
            throw BridgeError.invalidResponse("Revisão comum do save PSP inválida.")
        }
        return association
    }

    static func associatedFolder(game: String, profile: String, fingerprint: String, metadataRoot: URL? = nil) throws -> String? {
        try association(game: game, profile: profile, fingerprint: fingerprint, metadataRoot: metadataRoot)?.folder
    }

    // Existing bindings already contain the exact ROM SHA verified when the
    // user associated this folder. Rebuild the queue from them, not from a
    // title guess or another full ISO read. Each corrupt entry fails alone.
    static func associatedGames(fingerprint: String, metadataRoot: URL? = nil) throws -> BindingScan {
        lock.lock(); defer { lock.unlock() }
        guard fingerprint.range(of: #"^[a-fA-F0-9]{64}$"#, options: .regularExpression) != nil else {
            throw BridgeError.invalidResponse("Computador PSP não identificado.")
        }
        let directory = try (metadataRoot ?? historyRoot()).appendingPathComponent("Bindings", isDirectory: true)
        try checkPath(directory)
        guard FileManager.default.fileExists(atPath: directory.path) else { return BindingScan(games: [], issues: []) }
        let files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.isRegularFileKey, .isSymbolicLinkKey])
        guard files.count <= 4096 else { throw BridgeError.invalidResponse("Limite de associações PSP excedido; os arquivos foram preservados.") }
        var games: [BoundGame] = [], issues: [String] = []
        for file in files where file.pathExtension == "json" {
            do {
                try checkPath(file)
                let attributes = try file.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey])
                guard attributes.isRegularFile == true, let size = attributes.fileSize, size <= 65536 else {
                    throw BridgeError.invalidResponse("Associação PSP excessiva ou não regular.")
                }
                let value = try JSONDecoder().decode(Association.self, from: Data(contentsOf: file))
                guard value.canonicalGameId.range(of: #"^classic:psp:sha256:[a-f0-9]{64}$"#, options: .regularExpression) != nil,
                      file.lastPathComponent == PspSaveBundle.digest(Data(value.canonicalGameId.utf8)) + ".json",
                      value.profileId.range(of: #"^[A-Za-z0-9_-]{1,100}$"#, options: .regularExpression) != nil,
                      value.fingerprint.range(of: #"^[a-fA-F0-9]{64}$"#, options: .regularExpression) != nil,
                      PspSaveBundle.validFolder(value.folder),
                      value.lastCommonRevision == nil || value.lastCommonRevision?.range(of: #"^psp:v1:[a-f0-9]{64}$"#, options: .regularExpression) != nil else {
                    throw BridgeError.invalidResponse("Associação PSP inválida.")
                }
                guard value.fingerprint.caseInsensitiveCompare(fingerprint) == .orderedSame else { continue }
                let identity = CanonicalGameIdentity(systemID: .playStationPortable,
                    contentSHA256: String(value.canonicalGameId.suffix(64)), detectionSource: .extensionFallback)
                games.append(BoundGame(identity: identity, profileId: value.profileId, fingerprint: value.fingerprint, folder: value.folder))
            } catch { issues.append("Uma associação PSP não pôde ser lida com segurança; seus dados foram preservados.") }
        }
        return BindingScan(games: games.sorted { $0.identity.canonicalGameID < $1.identity.canonicalGameID }, issues: issues)
    }

    static func commonRevision(game: String, profile: String, fingerprint: String, folder: String, metadataRoot: URL? = nil) throws -> String? {
        lock.lock(); defer { lock.unlock() }
        guard let value = try association(game: game, profile: profile, fingerprint: fingerprint, metadataRoot: metadataRoot) else { return nil }
        guard value.folder == folder else { throw BridgeError.invalidResponse("A associação PSP mudou.") }
        return value.lastCommonRevision
    }

    static func recordCommonRevision(_ revision: String, game: String, profile: String, fingerprint: String, folder: String, metadataRoot: URL? = nil) throws {
        lock.lock(); defer { lock.unlock() }
        guard revision.range(of: #"^psp:v1:[a-f0-9]{64}$"#, options: .regularExpression) != nil,
              var value = try association(game: game, profile: profile, fingerprint: fingerprint, metadataRoot: metadataRoot),
              value.folder == folder else { throw BridgeError.invalidResponse("A associação PSP mudou antes da confirmação.") }
        value.lastCommonRevision = revision
        let file = try (metadataRoot ?? historyRoot()).appendingPathComponent("Bindings", isDirectory: true)
            .appendingPathComponent(PspSaveBundle.digest(Data(game.utf8)) + ".json")
        try checkPath(file)
        try JSONEncoder().encode(value).write(to: file, options: [.atomic, .completeFileProtectionUnlessOpen])
    }

    static func associate(folder: String, game: String, profile: String, fingerprint: String, persist: Bool = true, metadataRoot: URL? = nil) throws {
        lock.lock(); defer { lock.unlock() }
        guard PspSaveBundle.validFolder(folder),
              game.range(of: #"^classic:psp:sha256:[a-f0-9]{64}$"#, options: .regularExpression) != nil,
              profile.range(of: #"^[A-Za-z0-9_-]{1,100}$"#, options: .regularExpression) != nil,
              fingerprint.range(of: #"^[a-fA-F0-9]{64}$"#, options: .regularExpression) != nil else {
            throw BridgeError.invalidResponse("Associação de save PSP inválida.")
        }
        let previous = try association(game: game, profile: profile, fingerprint: fingerprint, metadataRoot: metadataRoot)
        let directory = try (metadataRoot ?? historyRoot()).appendingPathComponent("Bindings", isDirectory: true)
        try checkPath(directory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.isSymbolicLinkKey])
        guard files.count < 4096 else { throw BridgeError.invalidResponse("Limite de associações PSP atingido.") }
        for file in files where file.pathExtension == "json" {
            try checkPath(file)
            let other = try JSONDecoder().decode(Association.self, from: Data(contentsOf: file))
            if other.canonicalGameId != game && other.folder.caseInsensitiveCompare(folder) == .orderedSame {
                throw BridgeError.invalidResponse("Esta pasta já está associada a outro jogo. Nenhum save foi alterado.")
            }
        }
        guard persist else { return }
        let common = previous?.folder == folder ? previous?.lastCommonRevision : nil
        let data = try JSONEncoder().encode(Association(canonicalGameId: game, profileId: profile, fingerprint: fingerprint.uppercased(), folder: folder, lastCommonRevision: common))
        try data.write(to: directory.appendingPathComponent(PspSaveBundle.digest(Data(game.utf8)) + ".json"), options: [.atomic, .completeFileProtectionUnlessOpen])
    }

    private static func checkPath(_ url: URL) throws {
        let path = url.path
        let components = path.split(separator: "/").map(String.init)
        guard url.isFileURL, path.hasPrefix("/"), !path.utf8.contains(0),
              !components.contains("."), !components.contains("..") else {
            throw BridgeError.invalidResponse("Caminho de Save Sync PSP inválido.")
        }
        // Do not normalize this physical path back into /var. Inspect each
        // literal component without following links in SAVEDATA or history.
        var current = ""
        for component in components {
            current += "/" + component
            var information = stat()
            let result = current.withCString { lstat($0, &information) }
            let failure = errno
            if result == 0 {
                guard information.st_mode & mode_t(S_IFMT) != mode_t(S_IFLNK) else {
                    throw BridgeError.invalidResponse("Links dentro das pastas de Save Sync PSP não são permitidos.")
                }
            } else if failure != ENOENT {
                throw BridgeError.invalidResponse("Não foi possível verificar o armazenamento dos saves PSP (\(failure)). Os arquivos foram preservados.")
            }
        }
    }

    private static func entries(root: URL, folder: String) throws -> [(String, URL, Int)] {
        guard PspSaveBundle.validFolder(folder) else { throw BridgeError.invalidResponse("Pasta PSP inválida.") }
        let target = root.appendingPathComponent(folder, isDirectory: true)
        try checkPath(target)
        guard (try target.resourceValues(forKeys: [.isDirectoryKey])).isDirectory == true else {
            throw BridgeError.invalidResponse("Pasta de save PSP não encontrada.")
        }
        var queue: [(URL, String)] = [(target, "")]
        var result: [(String, URL, Int)] = []
        var total = 0
        var seen = 0
        var names: Set<String> = []
        while let (directory, prefix) = queue.popLast() {
            for url in try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.isSymbolicLinkKey, .isDirectoryKey, .isRegularFileKey, .fileSizeKey]) {
                seen += 1
                let path = prefix + url.lastPathComponent
                let values = try url.resourceValues(forKeys: [.isSymbolicLinkKey, .isDirectoryKey, .isRegularFileKey, .fileSizeKey])
                guard seen <= 2048, PspSaveBundle.validPath(path), values.isSymbolicLink != true,
                      names.insert(path.lowercased()).inserted else { throw BridgeError.invalidResponse("Árvore de save PSP insegura ou excessiva.") }
                if values.isDirectory == true { queue.append((url, path + "/")) }
                else {
                    guard values.isRegularFile == true, let size = values.fileSize, size >= 0 else { throw BridgeError.invalidResponse("Arquivo PSP inválido.") }
                    total += size
                    result.append((path, url, size))
                    guard result.count <= 512, total <= PspSaveBundle.maximumBytes else { throw BridgeError.invalidResponse("Save PSP excede o limite de transferência.") }
                }
            }
        }
        return result.sorted { $0.0 < $1.0 }
    }

    static func folders(root: URL) throws -> [PspSaveFolder] {
        try checkPath(root)
        guard FileManager.default.fileExists(atPath: root.path) else { return [] }
        let children = try FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: [.isDirectoryKey, .isSymbolicLinkKey])
        guard children.count <= 128 else { throw BridgeError.invalidResponse("Há pastas demais para listar com segurança.") }
        return try children.filter { url in
            let values = try url.resourceValues(forKeys: [.isDirectoryKey, .isSymbolicLinkKey])
            return values.isDirectory == true && values.isSymbolicLink != true && PspSaveBundle.validFolder(url.lastPathComponent)
        }.map { url in
            let files = try entries(root: root, folder: url.lastPathComponent)
            return PspSaveFolder(name: url.lastPathComponent, fileCount: files.count, sizeBytes: files.reduce(0) { $0 + $1.2 })
        }.sorted { $0.name < $1.name }
    }

    static func export(root: URL, folder: String, canonicalGameId: String, profileId: String) throws -> PspSaveBundle {
        let before = try entries(root: root, folder: folder)
        var files: [PspSaveFile] = []
        for (path, url, size) in before {
            try checkPath(url)
            let data = try Data(contentsOf: url)
            guard data.count == size else { throw BridgeError.invalidResponse("O save mudou durante a leitura; tente novamente com o jogo fechado.") }
            files.append(PspSaveFile(path: path, size: size, sha256: PspSaveBundle.digest(data), dataBase64: data.base64EncodedString()))
        }
        let after = try entries(root: root, folder: folder)
        guard before.map({ $0.0 }) == after.map({ $0.0 }), before.map({ $0.2 }) == after.map({ $0.2 }) else {
            throw BridgeError.invalidResponse("O save mudou durante a leitura.")
        }
        for (file, entry) in zip(files, after) {
            guard try NativeSaveTransfer.sha256(of: entry.1) == file.sha256 else { throw BridgeError.invalidResponse("O save foi gravado durante a cópia.") }
        }
        var bundle = PspSaveBundle(canonicalGameId: canonicalGameId, profileId: profileId, folder: folder, revisionId: "", files: files)
        bundle.revisionId = bundle.computedRevision()
        try bundle.validate(canonicalGameId: canonicalGameId, profileId: profileId)
        return bundle
    }

    static func revision(root: URL, folder: String) throws -> String? {
        guard FileManager.default.fileExists(atPath: root.appendingPathComponent(folder).path) else { return nil }
        if try entries(root: root, folder: folder).isEmpty {
            return PspSaveBundle(canonicalGameId: "", profileId: "", folder: folder, revisionId: "", files: []).computedRevision()
        }
        let game = "classic:psp:sha256:" + String(repeating: "0", count: 64)
        return try export(root: root, folder: folder, canonicalGameId: game, profileId: "primary").revisionId
    }

    static func recover(root: URL, historyRoot: URL) throws {
        lock.lock(); defer { lock.unlock() }
        try checkPath(root); try checkPath(historyRoot)
        let journalURL = historyRoot.appendingPathComponent("pending.json")
        try checkPath(journalURL)
        guard FileManager.default.fileExists(atPath: journalURL.path) else { return }
        let journal = try JSONDecoder().decode(Journal.self, from: Data(contentsOf: journalURL))
        guard PspSaveBundle.validFolder(journal.folder), UUID(uuidString: journal.historyID) != nil else { throw BridgeError.invalidResponse("Recuperação PSP inválida.") }
        let backup = historyRoot.appendingPathComponent(journal.historyID).appendingPathComponent("previous")
        try checkPath(backup)
        let destination = root.appendingPathComponent(journal.folder)
        let current = try revision(root: root, folder: journal.folder)
        if let previous = journal.previousRevision {
            if current == previous { try FileManager.default.removeItem(at: journalURL); return }
            guard FileManager.default.fileExists(atPath: backup.path), current == nil || current == journal.incomingRevision else {
                throw BridgeError.invalidResponse("Save PSP preservado para recuperação manual; não substitua os arquivos.")
            }
            guard try backupRevision(backup, folder: journal.folder) == previous else { throw BridgeError.invalidResponse("Backup PSP não passou na verificação.") }
            if current != nil { try FileManager.default.moveItem(at: destination, to: historyRoot.appendingPathComponent(journal.historyID).appendingPathComponent("interrupted-" + UUID().uuidString)) }
            try FileManager.default.copyItem(at: backup, to: destination)
            guard try revision(root: root, folder: journal.folder) == previous else {
                throw BridgeError.invalidResponse("Recuperação PSP divergente; o backup foi preservado.")
            }
        } else if current != nil {
            guard current == journal.incomingRevision else { throw BridgeError.invalidResponse("Pasta PSP alterada; recuperação automática suspensa.") }
            try FileManager.default.moveItem(at: destination, to: historyRoot.appendingPathComponent(journal.historyID).appendingPathComponent("interrupted-" + UUID().uuidString))
        }
        try FileManager.default.removeItem(at: journalURL)
    }

    private static func backupRevision(_ backup: URL, folder: String) throws -> String {
        if try entries(root: backup.deletingLastPathComponent(), folder: backup.lastPathComponent).isEmpty {
            return PspSaveBundle(canonicalGameId: "", profileId: "", folder: folder, revisionId: "", files: []).computedRevision()
        }
        let game = "classic:psp:sha256:" + String(repeating: "0", count: 64)
        var bundle = try export(root: backup.deletingLastPathComponent(), folder: backup.lastPathComponent, canonicalGameId: game, profileId: "primary")
        bundle.folder = folder
        return bundle.computedRevision()
    }

    static func install(_ bundle: PspSaveBundle, root: URL, historyRoot: URL, canonicalGameId: String,
                        profileId: String, baseRevision: String?, forceApply: Bool) throws {
        lock.lock(); defer { lock.unlock() }
        try bundle.validate(canonicalGameId: canonicalGameId, profileId: profileId)
        try checkPath(root); try checkPath(historyRoot)
        try recover(root: root, historyRoot: historyRoot)
        let previous = try revision(root: root, folder: bundle.folder)
        if previous == bundle.revisionId { return }
        guard forceApply || previous == baseRevision else { throw BridgeError.conflict }
        let manager = FileManager.default
        let id = UUID().uuidString
        let history = historyRoot.appendingPathComponent(id, isDirectory: true)
        let stage = history.appendingPathComponent("incoming", isDirectory: true)
        try manager.createDirectory(at: stage, withIntermediateDirectories: true)
        for file in bundle.files {
            let target = stage.appendingPathComponent(file.path)
            try manager.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            try Data(base64Encoded: file.dataBase64)!.write(to: target, options: .atomic)
        }
        let verification = history.appendingPathComponent("staged", isDirectory: true)
        try manager.createDirectory(at: verification, withIntermediateDirectories: true)
        try manager.moveItem(at: stage, to: verification.appendingPathComponent(bundle.folder))
        guard try revision(root: verification, folder: bundle.folder) == bundle.revisionId else { throw BridgeError.invalidResponse("Staging PSP divergente.") }
        try manager.createDirectory(at: root, withIntermediateDirectories: true)
        let journalURL = historyRoot.appendingPathComponent("pending.json")
        let journal = Journal(folder: bundle.folder, historyID: id, previousRevision: previous, incomingRevision: bundle.revisionId, game: canonicalGameId, profile: profileId)
        try JSONEncoder().encode(journal).write(to: journalURL, options: .atomic)
        let destination = root.appendingPathComponent(bundle.folder)
        var changedDestination = false
        do {
            guard try revision(root: root, folder: bundle.folder) == previous else { throw BridgeError.conflict }
            if let previous {
                try manager.moveItem(at: destination, to: history.appendingPathComponent("previous"))
                changedDestination = true
                guard try backupRevision(history.appendingPathComponent("previous"), folder: bundle.folder) == previous else {
                    throw BridgeError.invalidResponse("Backup PSP divergente; aplicação suspensa.")
                }
            }
            try manager.moveItem(at: verification.appendingPathComponent(bundle.folder), to: destination)
            changedDestination = true
            guard try revision(root: root, folder: bundle.folder) == bundle.revisionId else { throw BridgeError.invalidResponse("Aplicação PSP divergente.") }
            try manager.removeItem(at: journalURL)
        } catch {
            if changedDestination { try recover(root: root, historyRoot: historyRoot) }
            else { try manager.removeItem(at: journalURL) }
            throw error
        }
    }
}
