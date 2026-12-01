import Foundation

enum PspAutoSaveSync {
    enum Outcome: Sendable {
        case synchronized(String)
        case needsAssociation
        case conflict
        case noSave

        var message: String {
            switch self {
            case .synchronized(let text): return text
            case .needsAssociation: return "Vincule a pasta PSP uma única vez em Save Sync PSP para ativar a sincronização automática."
            case .conflict: return "Saves PSP divergentes ou removidos. As cópias foram mantidas; escolha qual usar em Save Sync PSP."
            case .noSave: return "A pasta associada não contém um save nos destinos consultados. Nenhuma partida foi entregue; a pendência será conferida novamente."
            }
        }
        var completed: Bool { if case .synchronized = self { return true }; return false }
        var requiresUserAction: Bool {
            switch self { case .needsAssociation, .conflict: return true; default: return false }
        }
    }

    struct RetryState {
        private var awaitingUser: Set<String> = []
        private var retryAfter: [String: Date] = [:]
        mutating func schedule(_ key: String) { awaitingUser.remove(key); retryAfter.removeValue(forKey: key) }
        func shouldAttempt(_ key: String, at now: Date = Date()) -> Bool {
            !awaitingUser.contains(key) && (retryAfter[key].map { $0 <= now } ?? true)
        }
        mutating func record(_ outcome: Outcome, for key: String, at now: Date = Date()) {
            if outcome.requiresUserAction { awaitingUser.insert(key) }
            else if !outcome.completed { retryAfter[key] = now.addingTimeInterval(60) }
            else { schedule(key) }
        }
        mutating func failed(_ key: String, at now: Date = Date()) { retryAfter[key] = now.addingTimeInterval(30) }
    }

    static func action(local: String?, remote: String?, base: String?) -> NativeSaveSyncAction {
        // A missing save after a common checkpoint is not permission to delete
        // or silently restore it. This check also covers both sides missing.
        if base != nil && (local == nil || remote == nil) { return .conflict }
        if local == remote { return .inSync }
        if local == nil { return .download }
        if remote == nil { return .upload }
        if local == base { return .download }
        if remote == base { return .upload }
        return .conflict
    }

    static func availableRevision(_ physical: String?, folder: String) -> String? {
        let empty = PspSaveBundle(canonicalGameId: "", profileId: "", folder: folder, revisionId: "", files: []).computedRevision()
        return physical == empty ? nil : physical
    }

    @MainActor static func synchronize(identity: CanonicalGameIdentity, gameID: String,
                                        launcher: AppStore, canCommit: @MainActor () -> Bool) async throws -> Outcome {
        guard let fingerprint = launcher.configuration?.fingerprint, launcher.connection == .online else { throw BridgeError.unreachable }
        @MainActor func checkCurrent() throws {
            try Task.checkCancellation()
            guard canCommit(), launcher.connection == .online, launcher.configuration?.fingerprint == fingerprint else {
                throw BridgeError.invalidResponse("O jogo ou computador mudou durante o Save Sync PSP.")
            }
        }
        try checkCurrent()
        let catalog = try await launcher.pspSaveCatalog(for: identity, gameID: gameID)
        try checkCurrent()
        try validate(catalog)
        guard let binding = catalog.binding,
              try PspSaveTransfer.associatedFolder(game: identity.canonicalGameID, profile: catalog.profileId, fingerprint: fingerprint) == binding.folder else {
            return .needsAssociation
        }
        let folder = binding.folder, profile = catalog.profileId
        let root = try PspSaveTransfer.savedataRoot(), history = try PspSaveTransfer.historyRoot()
        let local = try await Task.detached(priority: .userInitiated) {
            try PspSaveTransfer.recover(root: root, historyRoot: history)
            let physical = try PspSaveTransfer.revision(root: root, folder: folder)
            return (physical: physical, available: availableRevision(physical, folder: folder))
        }.value
        try checkCurrent()
        let remote = availableRevision(binding.revisionId, folder: folder)
        let base = try PspSaveTransfer.commonRevision(game: identity.canonicalGameID, profile: profile, fingerprint: fingerprint, folder: folder)

        @MainActor func verifyRemote(_ expected: String?) async throws {
            try checkCurrent()
            let fresh = try await launcher.pspSaveCatalog(for: identity, gameID: catalog.gameId)
            try checkCurrent()
            try validate(fresh)
            guard fresh.profileId == profile, fresh.gameId == catalog.gameId,
                  fresh.binding?.folder == folder, fresh.binding?.revisionId == expected,
                  try PspSaveTransfer.associatedFolder(game: identity.canonicalGameID, profile: profile, fingerprint: fingerprint) == folder else {
                throw BridgeError.conflict
            }
        }
        @MainActor func record(_ revision: String) throws {
            try checkCurrent()
            guard try PspSaveTransfer.revision(root: root, folder: folder) == revision else { throw BridgeError.conflict }
            try PspSaveTransfer.recordCommonRevision(revision, game: identity.canonicalGameID, profile: profile, fingerprint: fingerprint, folder: folder)
        }

        switch action(local: local.available, remote: remote, base: base) {
        case .conflict: return .conflict
        case .inSync:
            try await verifyRemote(binding.revisionId)
            guard let agreed = local.available else { return .noSave }
            try record(agreed)
            return .synchronized("Save PSP sincronizado com o PC.")
        case .upload:
            let bundle = try await Task.detached(priority: .userInitiated) {
                try PspSaveTransfer.export(root: root, folder: folder, canonicalGameId: identity.canonicalGameID, profileId: profile)
            }.value
            guard bundle.revisionId == local.available else { throw BridgeError.conflict }
            try await verifyRemote(binding.revisionId)
            // The observed physical revision can represent an empty folder. It
            // remains the CAS token; an empty folder never becomes a checkpoint.
            let receipt = try await launcher.uploadPspSave(bundle, baseRevision: binding.revisionId, forceApply: false, timeout: 30)
            try checkCurrent()
            guard ["applied", "in-sync"].contains(receipt.status), receipt.revisionId == bundle.revisionId else {
                throw BridgeError.invalidResponse("O PC não confirmou o save PSP. A sincronização continua pendente.")
            }
            try await verifyRemote(bundle.revisionId)
            try record(bundle.revisionId)
            return .synchronized("Save PSP enviado automaticamente ao PC; a versão anterior foi preservada.")
        case .download:
            let bundle = try await launcher.exportPspSave(for: identity, gameID: catalog.gameId, timeout: 30)
            try bundle.validate(canonicalGameId: identity.canonicalGameID, profileId: profile)
            guard bundle.folder == folder, bundle.revisionId == remote else { throw BridgeError.conflict }
            try await verifyRemote(bundle.revisionId)
            // MainActor and the caller's session gate remain held until the
            // journalled replacement completes; no detached late commit.
            try checkCurrent()
            try PspSaveTransfer.install(bundle, root: root, historyRoot: history,
                canonicalGameId: identity.canonicalGameID, profileId: profile,
                baseRevision: local.physical, forceApply: false)
            try record(bundle.revisionId)
            return .synchronized("Save PSP do PC recebido automaticamente; a versão anterior foi preservada.")
        }
    }

    private static func validate(_ catalog: PspSaveCatalog) throws {
        guard catalog.protocolVersion == 1, catalog.format == "psp-savedata-v1", catalog.available, !catalog.gameRunning,
              !catalog.gameId.isEmpty, catalog.profileId.range(of: #"^[A-Za-z0-9_-]{1,100}$"#, options: .regularExpression) != nil,
              catalog.folders.count <= 128,
              Set(catalog.folders.map { $0.name.lowercased() }).count == catalog.folders.count,
              catalog.folders.allSatisfy({ PspSaveBundle.validFolder($0.name) && $0.fileCount >= 0 && $0.fileCount <= 512 && $0.sizeBytes >= 0 && $0.sizeBytes <= PspSaveBundle.maximumBytes }) else {
            throw BridgeError.invalidResponse("O PC está ocupado ou não oferece um catálogo PSP válido. Save local preservado.")
        }
        if let binding = catalog.binding {
            guard PspSaveBundle.validFolder(binding.folder), binding.revisionId == nil ||
                    binding.revisionId?.range(of: #"^psp:v1:[a-f0-9]{64}$"#, options: .regularExpression) != nil else {
                throw BridgeError.invalidResponse("Associação PSP inválida.")
            }
        }
    }
}
