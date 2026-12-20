import SwiftUI

enum CompanionSwitchAction: String, Encodable, Equatable {
    case prepare, start, status, cancel
}

struct CompanionSwitchCommand: Encodable {
    let action: CompanionSwitchAction
    var gameId: String?
    var operationId: String?
    var confirmed: Bool?
}

struct CompanionSwitchResult: Decodable, Equatable {
    let state: String
    let message: String
    let operationId: String?
    let gameTitle: String?
    let sourceGameTitle: String?

    var needsConfirmation: Bool { state == "confirmation_required" && operationId != nil }
    var isWorking: Bool {
        ["checking", "closing", "launching", "verifying_launch", "cancel_requested", "too_late"].contains(state)
    }
    var canCancel: Bool { ["checking", "closing"].contains(state) && operationId != nil }
    var launched: Bool { state == "completed" || state == "already_running" }
}

struct CompanionGamePicker: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.dismiss) private var dismiss
    var initialGame: Game? = nil
    @State private var search = ""
    @State private var operation: CompanionSwitchResult?
    @State private var requesting = false
    @State private var confirming = false
    @State private var notice = ""
    @State private var pendingStatusID: String?
    @State private var didAutoPrepareInitial = false

    private var games: [Game] {
        let query = search.trimmingCharacters(in: .whitespacesAndNewlines)
        return store.snapshot.games
            .filter { $0.installed && (query.isEmpty || $0.title.localizedCaseInsensitiveContains(query)) }
            .sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }

    private var tracking: Bool { requesting || operation?.isWorking == true }
    private var busy: Bool { tracking || pendingStatusID != nil }

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if !notice.isEmpty {
                        Text(notice).font(.subheadline).foregroundStyle(BrumTheme.text)
                            .accessibilityIdentifier("companion-switch-status")
                    }
                    if operation?.canCancel == true, let id = operation?.operationId {
                        Button("CANCELAR TROCA") { send(.init(action: .cancel, operationId: id)) }
                            .disabled(requesting || store.connection != .online)
                    }
                    if pendingStatusID != nil && !requesting && !notice.isEmpty {
                        Button("CONSULTAR ESTADO") { resumeStatus() }
                            .disabled(store.connection != .online)
                    }
                    if games.isEmpty {
                        Text(search.isEmpty ? "Nenhum jogo instalado no computador." : "Nenhum jogo encontrado.")
                            .foregroundStyle(BrumTheme.muted)
                    }
                    ForEach(games) { game in
                        Button {
                            send(.init(action: .prepare, gameId: game.id))
                        } label: {
                            SettingsRow(icon: game.isClassic ? "gamecontroller" : "desktopcomputer",
                                        title: game.title, detail: game.isClassic ? "Classics" : "Jogo de PC")
                        }
                        .buttonStyle(.plain)
                        .disabled(busy || !store.canSwitchCompanionGame)
                        .accessibilityIdentifier("companion-switch-game-\(game.id)")
                    }
                }
                .padding(20)
            }
            .background(BrumTheme.background.ignoresSafeArea())
            .navigationTitle("Jogar no computador")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $search, prompt: "Buscar jogo")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fechar") { dismiss() }
                        .disabled(tracking)
                }
            }
            .alert("Salvar antes de trocar?", isPresented: $confirming) {
                Button("Confirmar troca") {
                    if let id = operation?.operationId { send(.init(action: .start, operationId: id, confirmed: true)) }
                }
                Button("Cancelar", role: .cancel) {
                    if let id = operation?.operationId { send(.init(action: .cancel, operationId: id)) }
                }
            } message: {
                if let source = operation?.sourceGameTitle, let target = operation?.gameTitle {
                    Text("Fechar \(source) e abrir \(target)? \(operation?.message ?? "")")
                } else {
                    Text(operation?.message ?? "Salve o progresso no jogo antes de confirmar.")
                }
            }
            .task(id: operation?.isWorking == true ? operation?.operationId : nil) {
                guard let id = operation?.operationId, operation?.isWorking == true else { return }
                await poll(id)
            }
            .task {
                guard !didAutoPrepareInitial, let initialGame,
                      store.canSwitchCompanionGame, operation == nil, pendingStatusID == nil else { return }
                didAutoPrepareInitial = true
                send(.init(action: .prepare, gameId: initialGame.id))
            }
        }
        .interactiveDismissDisabled(tracking)
    }

    private func apply(_ result: CompanionSwitchResult) {
        operation = result
        notice = result.message
        if result.launched { Task { await store.refresh() } }
        if !result.isWorking { pendingStatusID = nil }
    }

    private func send(_ command: CompanionSwitchCommand) {
        guard !requesting else { return }
        requesting = true
        Task {
            defer { requesting = false }
            do {
                let result = try await store.companionSwitch(command)
                apply(result)
                if result.needsConfirmation {
                    confirming = true
                } else if result.state == "ready", command.action == .prepare, let id = result.operationId {
                    apply(try await store.companionSwitch(.init(action: .start, operationId: id, confirmed: false)))
                }
            } catch {
                if command.action == .start || command.action == .cancel || operation?.state == "ready" {
                    pendingStatusID = command.operationId ?? operation?.operationId
                    notice = "O PC não confirmou o pedido. Consulte o estado antes de tentar de novo."
                } else {
                    notice = error.localizedDescription
                }
            }
        }
    }

    private func resumeStatus() {
        guard let id = pendingStatusID else { return }
        send(.init(action: .status, operationId: id))
    }

    private func poll(_ id: String) async {
        for _ in 0..<100 {
            do {
                try await Task.sleep(nanoseconds: 1_000_000_000)
                if requesting { continue }
                let result = try await store.companionSwitch(.init(action: .status, operationId: id))
                if Task.isCancelled || operation?.operationId != id { return }
                if requesting { continue }
                apply(result)
                if !result.isWorking { return }
            } catch is CancellationError {
                return
            } catch {
                if Task.isCancelled { return }
                operation = nil
                pendingStatusID = id
                notice = "Conexão interrompida. Consulte o estado quando o computador voltar."
                return
            }
        }
        operation = nil
        pendingStatusID = id
        notice = "O computador ainda não confirmou o resultado."
    }
}
