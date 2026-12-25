import SwiftUI

enum CompanionSwitchScope: String, CaseIterable, Identifiable {
    case all
    case pc
    case classics

    var id: String { rawValue }

    var title: String {
        switch self {
        case .all: return "Todos"
        case .pc: return "Jogos de PC"
        case .classics: return "Classics"
        }
    }

    func matches(_ game: Game) -> Bool {
        switch self {
        case .all: return true
        case .pc: return !game.isClassic
        case .classics: return game.isClassic
        }
    }

    static func filter(games: [Game], query: String, scope: CompanionSwitchScope) -> [Game] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return games
            .filter {
                $0.installed &&
                scope.matches($0) &&
                (trimmed.isEmpty || $0.title.localizedCaseInsensitiveContains(trimmed))
            }
            .sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }
}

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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var initialGame: Game? = nil
    @State private var search = ""
    @State private var scope: CompanionSwitchScope = .all
    @State private var operation: CompanionSwitchResult?
    @State private var requesting = false
    @State private var confirming = false
    @State private var notice = ""
    @State private var pendingStatusID: String?
    @State private var didAutoPrepareInitial = false

    private var games: [Game] {
        CompanionSwitchScope.filter(games: store.snapshot.games, query: search, scope: scope)
    }

    private var tracking: Bool { requesting || operation?.isWorking == true }
    private var busy: Bool { tracking || pendingStatusID != nil }

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if let active = store.activeGame {
                        BrumCard {
                            HStack(spacing: 12) {
                                GameCoverView(game: active, cornerRadius: 8)
                                    .frame(width: 40, height: 54)
                                VStack(alignment: .leading, spacing: 3) {
                                    Text("EM EXECUÇÃO NO PC")
                                        .font(.caption2.bold())
                                        .tracking(1.1)
                                        .foregroundStyle(BrumTheme.primary)
                                    Text(active.title)
                                        .font(.subheadline.bold())
                                        .foregroundStyle(BrumTheme.text)
                                        .lineLimit(1)
                                    Text("Selecione outro título abaixo para trocar com segurança.")
                                        .font(.caption2)
                                        .foregroundStyle(BrumTheme.muted)
                                }
                            }
                        }
                    }

                    if !notice.isEmpty || tracking {
                        BrumCard {
                            VStack(alignment: .leading, spacing: 10) {
                                HStack(spacing: 10) {
                                    if tracking {
                                        ProgressView().tint(BrumTheme.primary)
                                    } else {
                                        Image(systemName: operation?.launched == true ? "checkmark.circle.fill" : "info.circle.fill")
                                            .foregroundStyle(operation?.launched == true ? BrumTheme.primary : .orange)
                                    }
                                    Text(notice.isEmpty ? "Comunicando com o computador…" : notice)
                                        .font(.subheadline)
                                        .foregroundStyle(BrumTheme.text)
                                        .accessibilityIdentifier("companion-switch-status")
                                }
                                if operation?.canCancel == true, let id = operation?.operationId {
                                    Button("CANCELAR TROCA") { send(.init(action: .cancel, operationId: id)) }
                                        .buttonStyle(SecondaryButtonStyle())
                                        .disabled(requesting || store.connection != .online)
                                }
                                if pendingStatusID != nil && !requesting && !notice.isEmpty {
                                    Button("CONSULTAR ESTADO") { resumeStatus() }
                                        .buttonStyle(SecondaryButtonStyle())
                                        .disabled(store.connection != .online)
                                }
                            }
                        }
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(CompanionSwitchScope.allCases) { item in
                                FilterChip(title: item.title, selected: scope == item) {
                                    scope = item
                                }
                            }
                        }
                    }

                    if games.isEmpty {
                        BrumCard {
                            VStack(alignment: .leading, spacing: 6) {
                                Text("NENHUM JOGO DISPONÍVEL")
                                    .font(.caption2.bold())
                                    .foregroundStyle(BrumTheme.muted)
                                Text(search.isEmpty ? "Nenhum jogo instalado no computador para este filtro." : "Nenhum jogo encontrado para \"\(search)\".")
                                    .font(.subheadline)
                                    .foregroundStyle(BrumTheme.muted)
                            }
                        }
                    } else {
                        ForEach(games) { game in
                            let isRunning = store.activeGame?.id == game.id
                            Button {
                                AppHaptics.select()
                                send(.init(action: .prepare, gameId: game.id))
                            } label: {
                                BrumCard {
                                    HStack(spacing: 12) {
                                        GameCoverView(game: game, cornerRadius: 8)
                                            .frame(width: 44, height: 60)
                                        VStack(alignment: .leading, spacing: 4) {
                                            Text(game.title)
                                                .font(.subheadline.bold())
                                                .foregroundStyle(BrumTheme.text)
                                                .lineLimit(1)
                                            HStack(spacing: 6) {
                                                Text(game.isClassic ? "CLASSICS" : "PC")
                                                    .font(.caption2.bold())
                                                    .foregroundStyle(game.isClassic ? BrumTheme.primary : BrumTheme.muted)
                                                    .padding(.horizontal, 7)
                                                    .padding(.vertical, 2)
                                                    .background((game.isClassic ? BrumTheme.primary : BrumTheme.muted).opacity(0.14), in: Capsule())
                                                Text(game.platform.uppercased())
                                                    .font(.caption2)
                                                    .foregroundStyle(BrumTheme.muted)
                                                    .lineLimit(1)
                                            }
                                        }
                                        Spacer(minLength: 4)
                                        if isRunning {
                                            Text("ATIVO")
                                                .font(.caption2.bold())
                                                .foregroundStyle(.black)
                                                .padding(.horizontal, 8)
                                                .padding(.vertical, 4)
                                                .background(BrumTheme.primary, in: Capsule())
                                        } else {
                                            Image(systemName: "play.fill")
                                                .font(.caption.bold())
                                                .foregroundStyle(BrumTheme.primary)
                                                .padding(9)
                                                .background(BrumTheme.elevated, in: Circle())
                                        }
                                    }
                                }
                            }
                            .buttonStyle(BrumCardButtonStyle())
                            .disabled(busy || !store.canSwitchCompanionGame)
                            .accessibilityIdentifier("companion-switch-game-\(game.id)")
                        }
                    }
                }
                .animation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.84), value: "\(notice)|\(tracking)|\(scope.rawValue)")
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
        if result.launched {
            AppHaptics.success()
            Task { await store.refresh() }
        } else if result.needsConfirmation {
            AppHaptics.warning()
        }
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
