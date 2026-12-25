import SwiftUI
import UIKit

private enum TuchoPresence: String, CaseIterable {
    case visible, hidden, disabled

    var label: String {
        switch self {
        case .visible: return "Visível no Início"
        case .hidden: return "Oculto"
        case .disabled: return "Desativado"
        }
    }
}

private enum TuchoPose: Int {
    case idle, blink, observe, happy, sad, surprised, confused
    case thinking, sleep, celebrate, worried, loading, waiting, interacting

    // Row order and frame durations are shared with the other two clients.
    private static let frameMilliseconds: [Int64] = [240, 110, 155, 135, 190, 105, 150, 175, 235, 105, 145, 140, 200, 100]
    var frameDuration: Duration { .milliseconds(Self.frameMilliseconds[rawValue]) }
}

private struct TuchoExpression {
    let pose: TuchoPose
    let message: String
}

struct TuchoPreferencesSection: View {
    @AppStorage("brum_tucho_presence") private var presence = TuchoPresence.visible
    @AppStorage("brum_tucho_muted") private var muted = false

    var body: some View {
        Section("Tucho") {
            Picker("Presença no Início", selection: $presence) {
                ForEach(TuchoPresence.allCases, id: \.self) { mode in
                    Text(mode.label).tag(mode)
                }
            }
            .accessibilityIdentifier("tucho-presence")
            Toggle("Silenciar reações", isOn: $muted)
                .accessibilityIdentifier("tucho-mute")
                .disabled(presence == .disabled)
            if presence == .hidden {
                NavigationLink("Abrir Tucho") {
                    TuchoPanel(message: "Consulte seus jogos e atalhos disponíveis neste aparelho.")
                }
                .accessibilityIdentifier("tucho-hidden-access")
            }
            Text("O modo silencioso mantém o assistente disponível com animações pausadas.")
                .font(.caption)
                .foregroundStyle(BrumTheme.muted)
        }
    }
}

struct TuchoHomeAccess: View {
    @Binding var selection: Int
    @AppStorage("brum_tucho_presence") private var presence = TuchoPresence.visible

    var body: some View {
        if presence == .visible {
            TuchoHomeButton(selection: $selection)
        }
    }
}

@MainActor
private struct TuchoHomeButton: View {
    @Binding var selection: Int
    @EnvironmentObject private var store: AppStore
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage("brum_tucho_muted") private var muted = false
    @ObservedObject private var overlay = BrumAchievementOverlayCoordinator.shared
    @State private var opened = false
    @State private var destination: TuchoDestination?
    @State private var reaction: TuchoExpression?
    @State private var reactionID: UUID?
    @State private var isVisible = false

    private var canReact: Bool {
        isVisible && scenePhase == .active && !muted && !opened &&
            store.selectedGame == nil && store.snapshot.companion?.active != true
    }

    private var status: TuchoExpression {
        if case .error = store.connection {
            return TuchoExpression(pose: .worried, message: "A conexão com o computador encontrou um problema.")
        }
        if !store.noteConflicts.isEmpty {
            return TuchoExpression(pose: .worried, message: "Há anotações para revisar no perfil.")
        }
        if store.lastSyncFailed || store.pokedexSyncFailed {
            return TuchoExpression(pose: .worried, message: "A sincronização precisa de atenção.")
        }
        if let reaction { return reaction }
        if store.activeSaveSyncCount > 0 || store.activePokedexSyncCount > 0 {
            return TuchoExpression(pose: .waiting, message: "Sincronização em andamento.")
        }
        if store.connection == .connecting || store.isSyncing {
            return TuchoExpression(pose: .loading, message: "Atualizando a biblioteca.")
        }
        if case .available = store.personalUpdate {
            return TuchoExpression(pose: .observe, message: "Há uma atualização disponível no perfil.")
        }
        if let game = store.activeGame, store.connection == .online {
            return TuchoExpression(pose: .observe, message: "\(game.title) está em execução no computador.")
        }
        return TuchoExpression(
            pose: store.connection == .online ? .idle : .observe,
            message: store.connection == .online ? "Computador conectado." : "Use os atalhos disponíveis offline."
        )
    }

    var body: some View {
        Button {
            AppHaptics.impact(.light)
            opened = true
            clearReaction()
        } label: {
            HStack(spacing: 10) {
                TuchoSprite(pose: status.pose, animated: canReact, reactionID: reactionID)
                Text("Tucho")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(BrumTheme.text)
                Image(systemName: "chevron.right")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(BrumTheme.muted)
            }
            .padding(.horizontal, 9)
            .frame(minHeight: 44)
            .background(BrumTheme.elevated, in: RoundedRectangle(cornerRadius: 10))
            .contentShape(Rectangle())
        }
        .buttonStyle(BrumCardButtonStyle())
        .accessibilityLabel("Tucho, assistente Brum Classics")
        .accessibilityValue(status.message)
        .accessibilityIdentifier("tucho-home-access")
        .sheet(isPresented: $opened, onDismiss: openDestination) {
            NavigationStack {
                TuchoPanel(message: status.message, showsCloseButton: true, open: { target in
                    destination = target
                    opened = false
                })
            }
        }
        .onAppear { isVisible = true }
        .onDisappear {
            isVisible = false
            clearReaction()
        }
        .onChange(of: overlay.current?.eventID) { _ in
            guard let event = overlay.current, !event.eventID.hasPrefix("preview:") else { return }
            if event.pokedexNationalDexNumber > 0 {
                react(.celebrate, "Uma descoberta chegou à Pokédex.")
            } else {
                react(.celebrate, "Uma conquista foi desbloqueada.")
            }
        }
        .onChange(of: store.connection) { state in
            if state == .online { react(.happy, "Computador conectado.") }
        }
        .onChange(of: store.lastSuccessfulSyncAt) { timestamp in
            guard let timestamp, store.connection == .online, !store.lastSyncFailed,
                  abs(timestamp.timeIntervalSinceNow) < 4 else { return }
            react(.happy, "Biblioteca sincronizada.")
        }
        .onChange(of: canReact) { allowed in
            if !allowed { clearReaction() }
        }
        .task(id: reactionID) {
            guard reactionID != nil else { return }
            do {
                try await Task.sleep(for: .seconds(2))
                clearReaction()
            } catch {}
        }
    }

    private func react(_ pose: TuchoPose, _ message: String) {
        guard canReact else { return }
        reaction = TuchoExpression(pose: pose, message: message)
        reactionID = UUID()
    }

    private func clearReaction() {
        reaction = nil
        reactionID = nil
    }

    private func openDestination() {
        defer { destination = nil }
        switch destination {
        case .tab(let tab): selection = tab
        case .game(let game): store.selectedGame = game
        case nil: break
        }
    }
}

private enum TuchoDestination {
    case tab(Int)
    case game(Game)
}

@MainActor
private struct TuchoPanel: View {
    let message: String
    var showsCloseButton = false
    var open: ((TuchoDestination) -> Void)? = nil
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var pocket: PocketClassicsStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var query = ""
    @State private var presentedGame: Game?

    private var search: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        List {
            Section {
                HStack(spacing: 10) {
                    TuchoSprite(pose: .interacting, animated: false, reactionID: nil)
                    Text(message).foregroundStyle(BrumTheme.text)
                }
            }
            Section("Jogos") {
                TextField("Buscar jogos da biblioteca", text: $query)
                    .autocorrectionDisabled()
                    .accessibilityIdentifier("tucho-search")
                if !search.isEmpty {
                    searchResults
                        .transition(.opacity)
                }
                if let open {
                    Button("Abrir biblioteca") { AppHaptics.select(); open(.tab(1)) }
                        .accessibilityIdentifier("tucho-open-library")
                }
            }
            Section("Atalhos") {
                if let open {
                    Button("Abrir Gaming Mode") { AppHaptics.select(); open(.tab(2)) }
                    Button("Abrir Companion") { AppHaptics.select(); open(.tab(4)) }
                        .accessibilityIdentifier("tucho-open-companion")
                    NavigationLink("Configurações") { MobileSettingsView() }
                }
                NavigationLink("Perfil e conexão") { ProfileView() }
                NavigationLink("Diagnóstico de sincronização") { MobileDiagnosticsView() }
            }
        }
        .animation(reduceMotion ? .easeOut(duration: 0.1) : .easeInOut(duration: 0.18), value: search)
        .scrollContentBackground(.hidden)
        .background(BrumTheme.background)
        .navigationTitle("Tucho")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if showsCloseButton {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fechar") { dismiss() }
                }
            }
        }
        .sheet(item: $presentedGame) { GameDetailView(game: $0) }
    }

    @ViewBuilder
    private var searchResults: some View {
        let games = Array(store.snapshot.games.lazy.filter { $0.title.localizedStandardContains(search) }.prefix(8))
        let localGames = Array(pocket.games.lazy.filter { $0.title.localizedStandardContains(search) }.prefix(8))
        if games.isEmpty, localGames.isEmpty {
            Text("Nenhum jogo encontrado na biblioteca disponível.")
                .foregroundStyle(BrumTheme.muted)
        }
        ForEach(games) { game in
            Button {
                if let open { open(.game(game)) }
                else { presentedGame = game }
            } label: {
                LabeledContent(game.title, value: "Computador")
            }
        }
        ForEach(localGames) { game in
            NavigationLink {
                PocketGameView(id: game.id)
            } label: {
                LabeledContent(game.title, value: "Neste aparelho")
            }
        }
    }
}

@MainActor
private struct TuchoSprite: View {
    let pose: TuchoPose
    let animated: Bool
    let reactionID: UUID?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var frameIndex: Int?
    @State private var blinking = false

    private struct Playback: Equatable {
        let pose: TuchoPose
        let animated: Bool
        let reactionID: UUID?
    }

    private var canAnimate: Bool { animated && !reduceMotion }
    private static let cachedFrames: [[CGImage]] = {
        guard let atlas = UIImage(named: "BrumMascotAtlas")?.cgImage,
              atlas.width == 156, atlas.height == 392 else { return [] }
        return (0..<14).map { row in
            (0..<6).compactMap { col in
                atlas.cropping(to: CGRect(x: col * 26, y: row * 28, width: 26, height: 28))
            }
        }
    }()

    var body: some View {
        Group {
            if let sprite = frame(blinking && canAnimate ? .blink : pose, index: canAnimate ? frameIndex ?? 2 : 2) {
                Image(decorative: sprite, scale: 1.0)
                    .resizable()
                    .interpolation(.none)
                    .scaledToFit()
            } else {
                Image(systemName: "gamecontroller")
                    .foregroundStyle(BrumTheme.muted)
            }
        }
        .frame(width: 26, height: 28)
        .accessibilityHidden(true)
        .task(id: Playback(pose: pose, animated: canAnimate, reactionID: reactionID)) {
            frameIndex = nil
            blinking = false
            guard canAnimate else { return }
            do {
                if pose == .idle || pose == .observe {
                    while !Task.isCancelled {
                        try await Task.sleep(for: .seconds(12))
                        guard !Task.isCancelled else { return }
                        blinking = true
                        try await playFrames(.blink)
                        blinking = false
                    }
                } else {
                    try await playFrames(pose)
                }
            } catch {}
        }
    }

    private func frame(_ pose: TuchoPose, index: Int) -> CGImage? {
        guard pose.rawValue < Self.cachedFrames.count else { return nil }
        let row = Self.cachedFrames[pose.rawValue]
        guard index >= 0 && index < row.count else { return nil }
        return row[index]
    }

    private func playFrames(_ pose: TuchoPose) async throws {
        for index in 0..<6 {
            try Task.checkCancellation()
            frameIndex = index
            try await Task.sleep(for: pose.frameDuration)
        }
        frameIndex = nil
    }
}
