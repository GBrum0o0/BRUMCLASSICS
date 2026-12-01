import SwiftUI

struct PspSaveSyncView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var pocket: PocketClassicsStore
    @Environment(\.dismiss) private var dismiss
    let rom: ROMFolderGame
    let gameID: String
    @State private var identity: CanonicalGameIdentity?
    @State private var catalog: PspSaveCatalog?
    @State private var localFolders: [PspSaveFolder] = []
    @State private var selectedFolder = ""
    @State private var boundFolder = ""
    @State private var busy = false
    @State private var message = ""
    @State private var confirmation: Bool = false
    @State private var sending = false
    @State private var localRevision: String?
    @State private var showNewerConflict = false
    @State private var localFoldersLoaded = false
    @State private var remoteFoldersLoaded = false

    private var folders: [String] {
        Set(localFolders.map(\.name) + (catalog?.folders.map(\.name) ?? [])).sorted()
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Sincronização automática") {
                    Text("Vincule a pasta uma única vez. Com Auto Save Sync ativado nas configurações, o app compara os saves antes de jogar, após encerrar e ao reconectar o PC. Versões divergentes exigem sua escolha abaixo.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Section("Save Sync PSP · \(rom.title)") {
                    Text("Feche os jogos nos dois aparelhos. Associe somente a pasta que pertence a esta partida; os nomes são os identificadores usados pelo jogo.")
                    if folders.isEmpty && localFoldersLoaded && remoteFoldersLoaded {
                        Text("Nenhuma pasta de save foi encontrada nos dois destinos consultados. Se já possui uma partida, confira a associação e o diagnóstico antes de criar outra.")
                    }
                    else {
                        Picker("Pasta da partida", selection: $selectedFolder) {
                            Text("Selecionar…").tag("")
                            ForEach(folders, id: \.self) { name in Text(name).tag(name) }
                        }
                        if let local = localFolders.first(where: { $0.name == selectedFolder }) {
                            Text("iPhone: \(local.fileCount) arquivos · \(ByteCountFormatter.string(fromByteCount: Int64(local.sizeBytes), countStyle: .file))")
                        }
                        if let remote = catalog?.folders.first(where: { $0.name == selectedFolder }) {
                            Text("PC: \(remote.fileCount) arquivos · \(ByteCountFormatter.string(fromByteCount: Int64(remote.sizeBytes), countStyle: .file))")
                        }
                        Button(boundFolder == selectedFolder ? "Pasta associada" : "Associar esta pasta ao jogo") { Task { await bind() } }
                            .disabled(busy || !remoteFoldersLoaded || selectedFolder.isEmpty || boundFolder == selectedFolder)
                    }
                }
                Section("Escolher o save") {
                    if let localRevision, let remoteRevision = catalog?.binding?.revisionId, localRevision != remoteRevision {
                        Text("Há saves diferentes no iPhone e no PC. Escolha qual deseja usar; a outra versão será preservada em backup.").foregroundStyle(.orange)
                    }
                    Button("Enviar save do iPhone para o PC") { sending = true; confirmation = true }
                        .disabled(busy || boundFolder.isEmpty || selectedFolder != boundFolder || !((localFolders.first(where: { $0.name == boundFolder })?.fileCount ?? 0) > 0))
                    Button("Receber save do PC neste iPhone") { sending = false; confirmation = true }
                        .disabled(busy || boundFolder.isEmpty || selectedFolder != boundFolder || !((catalog?.folders.first(where: { $0.name == boundFolder })?.fileCount ?? 0) > 0))
                    Text("A pasta escolhida será substituída por inteiro. A versão anterior fica preservada em backup. Outras partidas não são alteradas.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                if busy { ProgressView("Aguarde…") }
                if !message.isEmpty { Section { Text(message) } }
                Button("Atualizar pastas") { Task { await load() } }.disabled(busy)
            }
            .navigationTitle("Save Sync PSP")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fechar") { dismiss() }.disabled(busy) } }
            .interactiveDismissDisabled(busy)
            .confirmationDialog(sending ? "Usar o save deste iPhone no PC?" : "Usar o save do PC neste iPhone?", isPresented: $confirmation, titleVisibility: .visible) {
                Button(sending ? "Enviar e preservar o save anterior do PC" : "Receber e preservar o save anterior do iPhone") { Task { await transfer() } }
                Button("Cancelar", role: .cancel) {}
            } message: { Text("Confirme a direção da transferência para \(boundFolder). Nenhuma versão divergente será escolhida automaticamente.") }
            .confirmationDialog("Há uma revisão de save diferente", isPresented: $showNewerConflict, titleVisibility: .visible) {
                Button(sending ? "Usar o save do iPhone e guardar backup do PC" : "Usar o save do PC e guardar backup do iPhone") {
                    Task { await transfer(forceApply: true) }
                }
                Button("Cancelar", role: .cancel) {}
            } message: { Text("A revisão do destino não corresponde à consulta anterior. Confirme somente se deseja manter o save escolhido; nenhuma ação será tomada ao cancelar.") }
            .task { await load() }
        }.preferredColorScheme(.dark).tint(BrumTheme.primary)
    }

    @MainActor private func load() async {
        guard !busy else { return }
        busy = true; defer { busy = false }
        remoteFoldersLoaded = false
        do {
            try pocket.beginPspSaveTransfer(); defer { pocket.endPspSaveTransfer() }
            let id = try await pocket.preparePspSaveIdentity(rom)
            guard let fingerprint = store.configuration?.fingerprint else { throw BridgeError.notPaired }
            let root = try PspSaveTransfer.savedataRoot(), history = try PspSaveTransfer.historyRoot()
            localFolders = try await Task.detached(priority: .userInitiated) {
                try PspSaveTransfer.recover(root: root, historyRoot: history)
                return try PspSaveTransfer.folders(root: root)
            }.value
            localFoldersLoaded = true
            let remote = try await store.pspSaveCatalog(for: id, gameID: gameID)
            guard remote.protocolVersion == 1, remote.format == "psp-savedata-v1", remote.available, !remote.gameRunning,
                  remote.profileId.range(of: #"^[A-Za-z0-9_-]{1,100}$"#, options: .regularExpression) != nil,
                  remote.folders.count <= 128, remote.folders.allSatisfy({ PspSaveBundle.validFolder($0.name) && $0.fileCount >= 0 && $0.fileCount <= 512 && $0.sizeBytes >= 0 && $0.sizeBytes <= PspSaveBundle.maximumBytes }) else {
                throw BridgeError.invalidResponse("O PC ainda não oferece este formato de Save Sync ou possui um jogo aberto.")
            }
            let association = try PspSaveTransfer.associatedFolder(game: id.canonicalGameID, profile: remote.profileId, fingerprint: fingerprint)
            identity = id; catalog = remote; remoteFoldersLoaded = true
            boundFolder = association == remote.binding?.folder ? (association ?? "") : ""
            if selectedFolder.isEmpty { selectedFolder = boundFolder }
            if boundFolder.isEmpty { localRevision = nil }
            else { localRevision = try PspSaveTransfer.revision(root: root, folder: boundFolder) }
            message = ""
        } catch { message = saveError(error); boundFolder = "" }
    }

    @MainActor private func bind() async {
        guard !busy, let id = identity, let remote = catalog, let fingerprint = store.configuration?.fingerprint, folders.contains(selectedFolder) else { return }
        busy = true; defer { busy = false }
        do {
            try pocket.beginPspSaveTransfer(); defer { pocket.endPspSaveTransfer() }
            // Local ownership check precedes server binding; neither action changes save bytes.
            try PspSaveTransfer.associate(folder: selectedFolder, game: id.canonicalGameID, profile: remote.profileId, fingerprint: fingerprint, persist: false)
            let result = try await store.bindPspSave(for: id, gameID: remote.gameId, profileID: remote.profileId, folder: selectedFolder)
            guard result.folder == selectedFolder else { throw BridgeError.invalidResponse("Associação PSP divergente.") }
            guard store.configuration?.fingerprint == fingerprint else { throw BridgeError.invalidResponse("O computador pareado mudou durante a associação.") }
            try PspSaveTransfer.associate(folder: selectedFolder, game: id.canonicalGameID, profile: remote.profileId, fingerprint: fingerprint)
            boundFolder = selectedFolder
            localRevision = try PspSaveTransfer.revision(root: PspSaveTransfer.savedataRoot(), folder: boundFolder)
            catalog = try await store.pspSaveCatalog(for: id, gameID: remote.gameId)
            await pocket.restorePspSaveQueue(launcher: store, force: true)
            pocket.schedulePspSaveSync(rom, launcher: store)
            message = "Pasta associada. Com Auto Save Sync ativado, o app sincroniza automaticamente antes de jogar, ao encerrar ou ao reconectar. Se os saves forem divergentes, escolha abaixo."
        } catch { message = saveError(error); boundFolder = "" }
    }

    @MainActor private func transfer(forceApply: Bool = false) async {
        guard !busy, let id = identity, let remote = catalog, !boundFolder.isEmpty, let fingerprint = store.configuration?.fingerprint else { return }
        busy = true; defer { busy = false }
        store.beginSaveSyncActivity(); defer { store.endSaveSyncActivity() }
        do {
            try pocket.beginPspSaveTransfer(); defer { pocket.endPspSaveTransfer() }
            guard try PspSaveTransfer.associatedFolder(game: id.canonicalGameID, profile: remote.profileId, fingerprint: fingerprint) == boundFolder else { throw BridgeError.invalidResponse("Associação PSP mudou.") }
            let root = try PspSaveTransfer.savedataRoot(), history = try PspSaveTransfer.historyRoot()
            let folder = boundFolder
            if sending {
                let bundle = try await Task.detached(priority: .userInitiated) {
                    try PspSaveTransfer.export(root: root, folder: folder, canonicalGameId: id.canonicalGameID, profileId: remote.profileId)
                }.value
                guard store.configuration?.fingerprint == fingerprint else { throw BridgeError.invalidResponse("O computador pareado mudou durante a transferência.") }
                let receipt = try await store.uploadPspSave(bundle, baseRevision: remote.binding?.revisionId, forceApply: forceApply)
                guard ["applied", "in-sync"].contains(receipt.status), receipt.revisionId == bundle.revisionId else { throw BridgeError.invalidResponse("O PC não confirmou a aplicação deste save.") }
            } else {
                let bundle = try await store.exportPspSave(for: id, gameID: remote.gameId)
                guard bundle.folder == boundFolder else { throw BridgeError.invalidResponse("O PC retornou outra pasta de save.") }
                let fresh = try await store.pspSaveCatalog(for: id, gameID: remote.gameId)
                guard store.configuration?.fingerprint == fingerprint, fresh.profileId == remote.profileId, !fresh.gameRunning else {
                    throw BridgeError.invalidResponse("O perfil ou computador mudou durante a transferência. Nenhum save do iPhone foi aplicado.")
                }
                // Keep the commit on MainActor: pairing/profile/session state cannot
                // interleave while the synchronous journalled replacement runs.
                try PspSaveTransfer.install(bundle, root: root, historyRoot: history, canonicalGameId: id.canonicalGameID, profileId: remote.profileId, baseRevision: localRevision, forceApply: forceApply)
            }
            message = "Transferência concluída. O save anterior, quando existente, foi preservado. Abra o jogo e confira Continuar."
            do {
                localFolders = try PspSaveTransfer.folders(root: root)
                localRevision = try PspSaveTransfer.revision(root: root, folder: folder)
                let updated = try await store.pspSaveCatalog(for: id, gameID: remote.gameId)
                guard updated.profileId == remote.profileId else { throw BridgeError.invalidResponse("O perfil ativo do PC mudou.") }
                catalog = updated
                if let agreed = localRevision, updated.binding?.folder == folder, updated.binding?.revisionId == agreed,
                   store.configuration?.fingerprint == fingerprint, !updated.gameRunning {
                    try PspSaveTransfer.recordCommonRevision(agreed, game: id.canonicalGameID, profile: remote.profileId, fingerprint: fingerprint, folder: folder)
                    pocket.acknowledgePspSaveSync(rom, identity: id, launcher: store)
                }
            } catch {
                message += " A lista de pastas não pôde ser atualizada: \(saveError(error))"
            }
        } catch {
            if let bridge = error as? BridgeError, bridge == .conflict { showNewerConflict = true }
            message = saveError(error)
        }
    }

    private func saveError(_ error: Error) -> String {
        if let bridge = error as? BridgeError, bridge == .conflict {
            return "A partida, o perfil ou a associação PSP mudou. Feche os jogos, atualize as pastas e confira a direção da transferência. Nenhum conflito foi escolhido automaticamente."
        }
        return error.localizedDescription
    }
}
