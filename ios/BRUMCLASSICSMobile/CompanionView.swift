import SwiftUI

enum CompanionWorkspaceTab: String, CaseIterable, Identifiable {
    case control
    case notes
    case moments

    var id: String { rawValue }

    var title: String {
        switch self {
        case .control: return "CONTROLE"
        case .notes: return "CADERNO"
        case .moments: return "MOMENTS"
        }
    }

    var icon: String {
        switch self {
        case .control: return "gamecontroller.fill"
        case .notes: return "note.text"
        case .moments: return "photo.on.rectangle.angled"
        }
    }
}

enum CompanionNoteStamp: String, CaseIterable, Identifiable {
    case checklist
    case checkpoint
    case timestamp

    var id: String { rawValue }

    var label: String {
        switch self {
        case .checklist: return "[ ] Tarefa"
        case .checkpoint: return "• Ponto"
        case .timestamp: return "Hora"
        }
    }

    var icon: String {
        switch self {
        case .checklist: return "checkmark.square"
        case .checkpoint: return "bookmark.fill"
        case .timestamp: return "clock.fill"
        }
    }

    static func append(_ stamp: CompanionNoteStamp, to current: String, now: Date = Date()) -> String {
        guard current.count < 6000 else { return String(current.prefix(6000)) }
        let token: String
        switch stamp {
        case .checklist:
            token = "[ ] "
        case .checkpoint:
            token = "• "
        case .timestamp:
            let formatter = DateFormatter()
            formatter.dateFormat = "HH:mm"
            token = "[\(formatter.string(from: now))] "
        }
        let separator = (current.isEmpty || current.hasSuffix("\n")) ? "" : "\n"
        return String((current + separator + token).prefix(6000))
    }
}

enum CompanionNoteTab: String, CaseIterable, Identifiable {
    case whereStopped
    case objectives
    case tips
    case commands

    var id: String { rawValue }

    var title: String {
        switch self {
        case .whereStopped: return "Onde parei"
        case .objectives: return "Objetivos"
        case .tips: return "Dicas"
        case .commands: return "Comandos"
        }
    }

    var shortTitle: String {
        switch self {
        case .whereStopped: return "ONDE PAREI"
        case .objectives: return "OBJETIVOS"
        case .tips: return "DICAS"
        case .commands: return "COMANDOS"
        }
    }

    var icon: String {
        switch self {
        case .whereStopped: return "bookmark.fill"
        case .objectives: return "flag.fill"
        case .tips: return "lightbulb.fill"
        case .commands: return "gamecontroller.fill"
        }
    }

    var placeholder: String {
        switch self {
        case .whereStopped: return "Ex.: na entrada da torre norte, antes do chefe..."
        case .objectives: return "Missões, colecionáveis ou próximos passos da campanha..."
        case .tips: return "Fraquezas de inimigos, rotas secretas ou lembretes..."
        case .commands: return "Combos, atalhos e combinações importantes de botões..."
        }
    }

    func value(in notes: Game.Notes) -> String {
        switch self {
        case .whereStopped: return notes.whereStopped
        case .objectives: return notes.objectives
        case .tips: return notes.tips
        case .commands: return notes.commands
        }
    }

    func setValue(_ text: String, in notes: inout Game.Notes) {
        let clamped = String(text.prefix(6000))
        switch self {
        case .whereStopped: notes.whereStopped = clamped
        case .objectives: notes.objectives = clamped
        case .tips: notes.tips = clamped
        case .commands: notes.commands = clamped
        }
    }

    func hasContent(in notes: Game.Notes) -> Bool {
        !value(in: notes).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    func singleLinePreview(in notes: Game.Notes) -> String? {
        value(in: notes)
            .split(whereSeparator: \.isNewline)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }

    static func filledCount(in notes: Game.Notes) -> Int {
        allCases.filter { $0.hasContent(in: notes) }.count
    }

    static func firstFilledTab(in notes: Game.Notes) -> CompanionNoteTab? {
        allCases.first { $0.hasContent(in: notes) }
    }

    static func firstPreview(in notes: Game.Notes) -> String? {
        for tab in allCases {
            if let line = tab.singleLinePreview(in: notes) {
                return "\(tab.title): \(line)"
            }
        }
        return nil
    }
}

struct CompanionView: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var workspaceTab: CompanionWorkspaceTab = .control
    @State private var telemetryExpanded = false
    @State private var gamePickerOpen = false
    @State private var activeMurbTarget: MurbRemoteLaunchTarget?
    @State private var selectedMoment: BrumMoment?
    @State private var telemetryNowUptime: TimeInterval = ProcessInfo.processInfo.systemUptime

    private var isTelemetryTickerActive: Bool {
        scenePhase == .active && store.connection == .online && activeMurbTarget == nil
    }

    private var recentNotes: [Game] {
        Array(store.snapshot.games.filter { $0.notes.hasContent }.sorted { $0.notes.updatedAt > $1.notes.updatedAt }.prefix(4))
    }

    private var previewMoments: [BrumMoment] {
        guard let activeID = store.activeGame?.id else {
            return Array(store.moments.prefix(6))
        }
        let sessionMoments = store.moments.filter { $0.gameID == activeID }
        let otherMoments = store.moments.filter { $0.gameID != activeID }
        return Array((sessionMoments + otherMoments).prefix(6))
    }

    private var notesModeBadge: String? {
        if let active = store.activeGame {
            let count = CompanionNoteTab.filledCount(in: active.notes)
            return count > 0 ? "\(count)/4" : nil
        }
        return recentNotes.isEmpty ? nil : "\(recentNotes.count)"
    }

    private var momentsModeBadge: String? {
        store.moments.isEmpty ? nil : "\(store.moments.count)"
    }

    var body: some View {
        ZStack(alignment: .top) {
            CompanionAmbientBackdrop(game: store.activeGame, online: store.connection == .online)
                .ignoresSafeArea(edges: .top)

            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    PageHeader(
                        kicker: "BRUMCOMPANION",
                        title: "Sua segunda tela.",
                        subtitle: "Estúdio de sessão, caderno tático e capturas ao vivo."
                    )

                    if case .error(let detail) = store.connection {
                        statusNoticeBanner(icon: "exclamationmark.triangle.fill", text: detail, color: .orange)
                    }
                    if let warning = store.realtimeWarning {
                        statusNoticeBanner(icon: "antenna.radiowaves.left.and.right.slash", text: warning, color: BrumTheme.muted)
                    }

                    CompanionSessionStage(
                        game: store.activeGame,
                        online: store.connection == .online,
                        syncState: store.syncIndicatorState,
                        pendingCount: store.pendingCount,
                        nowUptime: telemetryNowUptime,
                        telemetryExpanded: $telemetryExpanded,
                        onOpenSwitch: { gamePickerOpen = true }
                    )

                    if telemetryExpanded {
                        PerformancePanel(nowUptime: telemetryNowUptime)
                            .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    }

                    CompanionModeBar(
                        selected: $workspaceTab,
                        notesBadge: notesModeBadge,
                        momentsBadge: momentsModeBadge
                    )

                    switch workspaceTab {
                    case .control:
                        controlWorkspace
                    case .notes:
                        notesWorkspace
                    case .moments:
                        momentsWorkspace
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 20)
                .padding(.bottom, 36)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(BrumTheme.background.ignoresSafeArea())
        .refreshable { await store.refresh() }
        .task(id: isTelemetryTickerActive) {
            telemetryNowUptime = ProcessInfo.processInfo.systemUptime
            guard isTelemetryTickerActive else { return }
            while !Task.isCancelled {
                do { try await Task.sleep(nanoseconds: 2_000_000_000) } catch { return }
                telemetryNowUptime = ProcessInfo.processInfo.systemUptime
            }
        }
        .onChange(of: store.performanceReceivedUptime) { _ in
            telemetryNowUptime = ProcessInfo.processInfo.systemUptime
        }
        .sheet(isPresented: $gamePickerOpen) { CompanionGamePicker() }
        .sheet(item: $selectedMoment) { MomentEditor(moment: $0) }
        .fullScreenCover(item: $activeMurbTarget) { target in
            MurbRemoteGamepadView(
                target: target.payload,
                gameTitle: target.gameTitle,
                playerNumber: target.playerNumber,
                p2Payload: target.p2Payload
            )
        }
    }

    @ViewBuilder
    private var controlWorkspace: some View {
        commandDeck

        if let game = store.activeGame {
            quickNotePreviewCard(game: game)
        } else if let latest = recentNotes.first {
            quickNotePreviewCard(game: latest)
        }

        momentsStripSection
    }

    @ViewBuilder
    private var notesWorkspace: some View {
        if let game = store.activeGame {
            CompanionNotesForm(game: game).id(game.id)
        } else {
            recentNotesSection
        }
    }

    @ViewBuilder
    private var momentsWorkspace: some View {
        VStack(alignment: .leading, spacing: 14) {
            captureMomentButton

            if store.moments.isEmpty {
                BrumCard {
                    VStack(spacing: 10) {
                        Image(systemName: "photo.on.rectangle.angled")
                            .font(.largeTitle)
                            .foregroundStyle(BrumTheme.muted)
                        Text("Sua galeria está vazia")
                            .font(.headline)
                            .foregroundStyle(BrumTheme.text)
                        Text("Inicie uma partida no PC para capturar momentos direto do sofá.")
                            .font(.caption)
                            .foregroundStyle(BrumTheme.muted)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                }
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 155), spacing: 12)], spacing: 14) {
                    ForEach(previewMoments) { moment in
                        Button { AppHaptics.select(); selectedMoment = moment } label: {
                            MomentTile(moment: moment)
                        }
                        .buttonStyle(BrumCardButtonStyle())
                    }
                }
            }

            momentsGalleryLink
        }
    }

    private func quickNotePreviewCard(game: Game) -> some View {
        let preview = CompanionNoteTab.firstPreview(in: game.notes)
        let filled = CompanionNoteTab.filledCount(in: game.notes)
        let activeSession = store.activeGame?.id == game.id

        return Button {
            AppHaptics.select()
            if activeSession {
                withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.84)) {
                    workspaceTab = .notes
                }
            } else {
                store.selectedGame = game
            }
        } label: {
            BrumCard {
                HStack(spacing: 12) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 10)
                            .fill(BrumTheme.primary.opacity(0.14))
                            .frame(width: 40, height: 40)
                        Image(systemName: "bookmark.fill")
                            .font(.subheadline.bold())
                            .foregroundStyle(BrumTheme.primary)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(activeSession ? "CADERNO DA SESSÃO" : "ÚLTIMA ANOTAÇÃO · \(game.title)")
                                .font(.caption2.bold())
                                .tracking(1.0)
                                .foregroundStyle(BrumTheme.primary)
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            if filled > 0 {
                                Text("\(filled)/4")
                                    .font(.caption2.bold().monospacedDigit())
                                    .foregroundStyle(BrumTheme.muted)
                            }
                        }
                        Text(preview ?? "Toque para registrar onde você parou, objetivos, dicas ou comandos.")
                            .font(.caption)
                            .foregroundStyle(preview == nil ? BrumTheme.muted : BrumTheme.text)
                            .lineLimit(2)
                    }
                    Image(systemName: "chevron.right")
                        .font(.caption.bold())
                        .foregroundStyle(BrumTheme.muted)
                }
            }
        }
        .buttonStyle(BrumCardButtonStyle())
        .accessibilityIdentifier("companion-quick-note-card")
    }

    private var captureMomentButton: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                Task { await store.captureMoment() }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: store.capturingMoment ? "hourglass" : "camera.viewfinder")
                        .font(.system(size: 14, weight: .bold))
                    Text(store.capturingMoment ? "CAPTURANDO…" : "TIRAR PRINT")
                }
            }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(!store.canCaptureMoment)
            .accessibilityIdentifier("companion-capture")

            if !store.canCaptureMoment && !store.capturingMoment {
                Text(store.connection != .online
                     ? "Conecte o iPhone ao launcher para capturar a tela do jogo."
                     : "Inicie um jogo pelo launcher para habilitar a captura. Não é necessário ter anotações.")
                    .font(.caption)
                    .foregroundStyle(BrumTheme.muted)
            }
        }
    }

    private func statusNoticeBanner(icon: String, text: String, color: Color) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: icon)
                .font(.caption)
                .foregroundStyle(color)
                .padding(.top, 2)
            Text(text)
                .font(.caption)
                .foregroundStyle(color)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BrumTheme.surface, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(color.opacity(0.35), lineWidth: 1))
    }

    private var commandDeck: some View {
        VStack(alignment: .leading, spacing: 10) {
            BrumSectionLabel(text: "AÇÕES DE SOFÁ")
            captureMomentButton

            let showSwitch = store.canSwitchCompanionGame
            let showTrackpad = store.isPaired && store.snapshot.capabilities?.remoteTrackpad == true
            let remoteTarget = store.activeRemoteGamepadSession

            if showSwitch || showTrackpad || remoteTarget != nil {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    if showSwitch {
                        Button { AppHaptics.select(); gamePickerOpen = true } label: {
                            CompanionQuickTile(
                                icon: "rectangle.2.swap",
                                title: "TROCAR JOGO",
                                subtitle: "PC e Classics no launcher",
                                badge: "ABRIR",
                                badgeAccent: true
                            )
                        }
                        .buttonStyle(BrumCardButtonStyle())
                        .accessibilityIdentifier("companion-switch-open")
                    }

                    if showTrackpad {
                        NavigationLink { CompanionTrackpadView() } label: {
                            CompanionQuickTile(
                                icon: "rectangle.and.hand.point.up.left",
                                title: "TRACKPAD",
                                subtitle: store.remoteInputEnabled ? "Cursor e texto no PC" : "Ative em Config. → Móvel",
                                badge: store.remoteInputEnabled ? "ATIVO" : "OPT-IN",
                                badgeAccent: store.remoteInputEnabled
                            )
                        }
                        .buttonStyle(BrumCardButtonStyle())
                        .accessibilityIdentifier("companion-trackpad-link")
                    }

                    if let remoteTarget {
                        Button { AppHaptics.impact(.medium); activeMurbTarget = remoteTarget } label: {
                            CompanionQuickTile(
                                icon: "gamecontroller.fill",
                                title: "GAMEPAD REMOTO",
                                subtitle: remoteTarget.gameTitle.isEmpty ? "Sessão P\(remoteTarget.playerNumber) no PC" : remoteTarget.gameTitle,
                                badge: "P\(remoteTarget.playerNumber)",
                                badgeAccent: true
                            )
                        }
                        .buttonStyle(BrumCardButtonStyle())
                        .accessibilityIdentifier("companion-remote-gamepad")
                    }
                }
            }
        }
    }

    private var recentNotesSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            BrumSectionLabel(text: "ANOTAÇÕES RECENTES")
            if recentNotes.isEmpty {
                BrumCard {
                    HStack(spacing: 12) {
                        Image(systemName: "note.text")
                            .font(.title3)
                            .foregroundStyle(BrumTheme.muted)
                        Text("Nenhuma anotação criada ainda. Suas anotações salvas aparecerão aqui para consulta offline.")
                            .font(.subheadline)
                            .foregroundStyle(BrumTheme.muted)
                    }
                }
            } else {
                ForEach(recentNotes) { game in
                    Button { AppHaptics.select(); store.selectedGame = game } label: {
                        BrumCard {
                            HStack(spacing: 12) {
                                GameCoverView(game: game, cornerRadius: 8)
                                    .frame(width: 48, height: 66)
                                VStack(alignment: .leading, spacing: 5) {
                                    HStack(spacing: 6) {
                                        Text(game.title)
                                            .font(.subheadline.bold())
                                            .foregroundStyle(BrumTheme.text)
                                            .lineLimit(1)
                                        Spacer(minLength: 4)
                                        Text("OFFLINE")
                                            .font(.caption2.bold())
                                            .foregroundStyle(BrumTheme.primary)
                                            .padding(.horizontal, 7)
                                            .padding(.vertical, 2)
                                            .background(BrumTheme.primary.opacity(0.14), in: Capsule())
                                    }
                                    if let preview = CompanionNoteTab.firstPreview(in: game.notes) {
                                        Text(preview)
                                            .font(.caption)
                                            .foregroundStyle(BrumTheme.muted)
                                            .lineLimit(2)
                                    }
                                    Text("\(CompanionNoteTab.filledCount(in: game.notes)) seção(ões) preenchida(s) · tocar para editar")
                                        .font(.caption2)
                                        .foregroundStyle(BrumTheme.muted)
                                }
                                Image(systemName: "chevron.right")
                                    .font(.caption.bold())
                                    .foregroundStyle(BrumTheme.muted)
                            }
                        }
                    }
                    .buttonStyle(BrumCardButtonStyle())
                }
            }
        }
    }

    private var momentsStripSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                BrumSectionLabel(text: "BRUMMOMENTS")
                Spacer()
                if !store.moments.isEmpty {
                    Text("\(store.moments.count) \(store.moments.count == 1 ? "captura" : "capturas")")
                        .font(.caption2.bold())
                        .foregroundStyle(BrumTheme.muted)
                }
            }

            if !previewMoments.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 12) {
                        ForEach(previewMoments) { moment in
                            Button { AppHaptics.select(); selectedMoment = moment } label: {
                                MomentTile(moment: moment)
                                    .frame(width: 176)
                            }
                            .buttonStyle(BrumCardButtonStyle())
                        }
                    }
                }
            }

            momentsGalleryLink
        }
    }

    private var momentsGalleryLink: some View {
        NavigationLink { MomentsView() } label: {
            SettingsRow(
                icon: "photo.on.rectangle.angled",
                title: "BRUMMOMENTS",
                detail: store.moments.isEmpty
                    ? "Sua galeria pessoal, disponível offline"
                    : "Ver galeria completa (\(store.moments.count) offline)"
            )
        }
        .buttonStyle(BrumCardButtonStyle())
        .accessibilityIdentifier("companion-moments-link")
    }
}

private struct CompanionAmbientBackdrop: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let game: Game?
    let online: Bool

    var body: some View {
        ZStack {
            if let game {
                GamingArtwork(game: game)
                    .id(game.id)
                    .blur(radius: 26)
                    .opacity(online ? 0.24 : 0.14)
                    .scaleEffect(1.08)
                    .transition(.opacity)
            } else {
                RadialGradient(
                    colors: [BrumTheme.primary.opacity(online ? 0.11 : 0.05), .clear],
                    center: .topTrailing,
                    startRadius: 10,
                    endRadius: 240
                )
                .transition(.opacity)
            }
            LinearGradient(
                colors: [BrumTheme.background.opacity(0.18), BrumTheme.background.opacity(0.84), BrumTheme.background],
                startPoint: .top,
                endPoint: .bottom
            )
        }
        .frame(height: 220)
        .clipped()
        .drawingGroup()
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.32), value: game?.id)
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.24), value: online)
        .allowsHitTesting(false)
    }
}

private struct CompanionModeBar: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var modeBarNamespace
    @Binding var selected: CompanionWorkspaceTab
    let notesBadge: String?
    let momentsBadge: String?

    private func badge(for tab: CompanionWorkspaceTab) -> String? {
        switch tab {
        case .control: return nil
        case .notes: return notesBadge
        case .moments: return momentsBadge
        }
    }

    var body: some View {
        HStack(spacing: 0) {
            ForEach(CompanionWorkspaceTab.allCases) { tab in
                let isSelected = selected == tab
                Button {
                    guard selected != tab else { return }
                    AppHaptics.select()
                    withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.82)) {
                        selected = tab
                    }
                } label: {
                    VStack(spacing: 9) {
                        HStack(spacing: 5) {
                            Image(systemName: tab.icon)
                                .font(.system(size: 10, weight: .bold))
                            Text(tab.title)
                                .font(.system(size: 11, weight: .heavy))
                                .tracking(1.3)
                            if let count = badge(for: tab) {
                                Text(count)
                                    .font(.caption2.bold().monospacedDigit())
                                    .foregroundStyle(isSelected ? .black : BrumTheme.primary)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 1)
                                    .background(isSelected ? BrumTheme.primary : BrumTheme.primary.opacity(0.16), in: Capsule())
                            }
                        }
                        .foregroundStyle(isSelected ? BrumTheme.text : BrumTheme.muted)

                        ZStack {
                            Color.clear.frame(height: 2)
                            if isSelected {
                                Rectangle()
                                    .fill(BrumTheme.primary)
                                    .frame(height: 2)
                                    .matchedGeometryEffect(id: "companionModeIndicator", in: modeBarNamespace)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.top, 4)
                }
                .buttonStyle(BrumPressButtonStyle(pressedScale: 0.96, pressedOpacity: 0.90))
                .accessibilityIdentifier("companion-mode-\(tab.rawValue)")
            }
        }
        .overlay(alignment: .bottom) {
            Rectangle().fill(BrumTheme.line).frame(height: 1)
        }
    }
}

private struct CompanionSessionStage: View {
    @EnvironmentObject private var store: AppStore
    let game: Game?
    let online: Bool
    let syncState: AppStore.SyncIndicatorState
    let pendingCount: Int
    let nowUptime: TimeInterval
    @Binding var telemetryExpanded: Bool
    let onOpenSwitch: () -> Void

    private var statusHeadline: String {
        switch syncState {
        case .synced: return "PC CONECTADO · REDE LOCAL"
        case .syncing: return "SINCRONIZANDO COM O PC…"
        case .unsynced: return "MODO OFFLINE · CACHE LOCAL"
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 8) {
                ConnectionDot(state: syncState)
                Text(statusHeadline)
                    .font(.caption2.bold())
                    .tracking(0.9)
                    .foregroundStyle(online ? BrumTheme.text : BrumTheme.muted)
                    .lineLimit(1)
                Spacer(minLength: 4)
                if pendingCount > 0 {
                    Text("\(pendingCount) PEND.")
                        .font(.caption2.bold())
                        .foregroundStyle(.black)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(BrumTheme.primary, in: Capsule())
                } else if online {
                    Text("LAN TLS")
                        .font(.caption2.bold())
                        .tracking(0.8)
                        .foregroundStyle(BrumTheme.primary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(BrumTheme.primary.opacity(0.14), in: Capsule())
                }
            }

            if let game {
                HStack(alignment: .center, spacing: 14) {
                    GameCoverView(game: game, cornerRadius: 10)
                        .frame(width: 76, height: 106)
                        .overlay(RoundedRectangle(cornerRadius: 10).stroke(BrumTheme.line, lineWidth: 1))
                    VStack(alignment: .leading, spacing: 7) {
                        Text(online ? "● AO VIVO NO PC" : "ÚLTIMA SESSÃO · CACHE")
                            .font(.caption2.bold())
                            .tracking(1.1)
                            .foregroundStyle(online ? BrumTheme.primary : BrumTheme.muted)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background((online ? BrumTheme.primary : BrumTheme.muted).opacity(0.14), in: Capsule())

                        Text(game.title)
                            .font(.title3.weight(.black))
                            .foregroundStyle(BrumTheme.text)
                            .lineLimit(2)

                        Text([game.platform.uppercased(), game.genre.uppercased(), game.playtimeLabel]
                            .filter { !$0.isEmpty }
                            .joined(separator: " · "))
                            .font(.caption)
                            .foregroundStyle(BrumTheme.muted)
                            .lineLimit(1)

                        if game.achievementsAvailable, let total = game.achievementsTotal, total > 0 {
                            VStack(alignment: .leading, spacing: 4) {
                                ProgressView(value: Double(game.achievementProgress), total: 100)
                                    .tint(BrumTheme.primary)
                                Text("\(game.achievementsCollected ?? 0)/\(total) conquistas (\(game.achievementProgress)%)")
                                    .font(.caption2.bold())
                                    .foregroundStyle(BrumTheme.primary)
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }
            } else {
                HStack(alignment: .top, spacing: 14) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 12)
                            .fill(BrumTheme.primary.opacity(0.14))
                            .frame(width: 46, height: 46)
                        Image(systemName: online ? "display" : "wifi.slash")
                            .font(.title3.bold())
                            .foregroundStyle(online ? BrumTheme.primary : BrumTheme.muted)
                    }
                    VStack(alignment: .leading, spacing: 5) {
                        Text(online ? "AGUARDANDO SESSÃO NO PC" : "SEM SESSÃO ATIVA")
                            .font(.caption2.bold())
                            .tracking(1.2)
                            .foregroundStyle(online ? BrumTheme.primary : BrumTheme.muted)
                        Text("Pronto para acompanhar sua partida")
                            .font(.headline.bold())
                            .foregroundStyle(BrumTheme.text)
                        Text("Inicie um jogo no BRUMCLASSICS OFICIAL ou escolha um título pelo Trocar Jogo.")
                            .font(.caption)
                            .foregroundStyle(BrumTheme.muted)
                        if store.canSwitchCompanionGame {
                            Button {
                                AppHaptics.select()
                                onOpenSwitch()
                            } label: {
                                Text("ESCOLHER JOGO NO PC")
                                    .font(.caption2.bold())
                                    .tracking(0.8)
                                    .foregroundStyle(.black)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(BrumTheme.primary, in: Capsule())
                            }
                            .buttonStyle(BrumPressButtonStyle())
                            .padding(.top, 2)
                        }
                    }
                }
            }

            CompanionPulseStrip(nowUptime: nowUptime, telemetryExpanded: $telemetryExpanded)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            ZStack {
                BrumTheme.surface
                if let game {
                    GamingArtwork(game: game)
                    LinearGradient(
                        colors: [BrumTheme.background.opacity(0.95), BrumTheme.background.opacity(0.86), BrumTheme.background.opacity(0.68)],
                        startPoint: .leading,
                        endPoint: .trailing
                    )
                    LinearGradient(
                        colors: [BrumTheme.background.opacity(0.32), BrumTheme.background.opacity(0.95)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(online && game != nil ? BrumTheme.primary.opacity(0.38) : BrumTheme.line, lineWidth: 1)
        )
    }
}

private struct CompanionPulseStrip: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let nowUptime: TimeInterval
    @Binding var telemetryExpanded: Bool

    var body: some View {
        let value = store.snapshot.performance
        let live = value?.isLive(
            gameID: store.snapshot.companion?.gameId,
            connected: store.connection == .online,
            receivedUptime: store.performanceReceivedUptime,
            nowUptime: nowUptime
        ) == true

        let fpsText = live && value?.fps.available == true ? String(format: "%.0f", value?.fps.value ?? 0) : "—"
        let cpuText = live && value?.cpu.available == true ? String(format: "%.0f%%", value?.cpu.usagePercent ?? 0) : "—"
        let gpuText = live && value?.gpu.available == true ? String(format: "%.0f%%", value?.gpu.usagePercent ?? 0) : "—"
        let tempText = live && value?.gpu.available == true ? String(format: "%.0f°", value?.gpu.temperatureC ?? 0) : "—"

        HStack(spacing: 8) {
            pulsePill(label: "FPS", value: fpsText, highlight: live && value?.fps.available == true)
            pulsePill(label: "CPU", value: cpuText, highlight: false)
            pulsePill(label: "GPU", value: gpuText, highlight: false)
            pulsePill(label: "TEMP", value: tempText, highlight: false)

            Button {
                AppHaptics.select()
                withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.30, dampingFraction: 0.84)) {
                    telemetryExpanded.toggle()
                }
            } label: {
                HStack(spacing: 4) {
                    Text("HUD")
                        .font(.caption2.bold())
                        .tracking(0.8)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 9, weight: .bold))
                        .rotationEffect(.degrees(telemetryExpanded ? 180 : 0))
                }
                .foregroundStyle(telemetryExpanded ? .black : BrumTheme.primary)
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .background(telemetryExpanded ? BrumTheme.primary : BrumTheme.elevated, in: Capsule())
                .overlay(Capsule().stroke(telemetryExpanded ? Color.clear : BrumTheme.primary.opacity(0.35), lineWidth: 1))
            }
            .buttonStyle(BrumPressButtonStyle())
            .accessibilityIdentifier("companion-hud-toggle")
        }
        .padding(.top, 2)
    }

    private func pulsePill(label: String, value: String, highlight: Bool) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(label)
                .font(.system(size: 9, weight: .bold))
                .tracking(1.0)
                .foregroundStyle(BrumTheme.muted)
            Text(value)
                .font(.caption.bold().monospacedDigit())
                .foregroundStyle(highlight ? BrumTheme.primary : BrumTheme.text)
                .lineLimit(1)
                .contentTransition(.numericText())
                .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: value)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 9)
        .padding(.vertical, 6)
        .background(BrumTheme.elevated.opacity(0.88), in: RoundedRectangle(cornerRadius: 9))
        .overlay(RoundedRectangle(cornerRadius: 9).stroke(BrumTheme.line, lineWidth: 1))
    }
}

private struct CompanionQuickTile: View {
    let icon: String
    let title: String
    let subtitle: String
    let badge: String
    let badgeAccent: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                ZStack {
                    RoundedRectangle(cornerRadius: 9)
                        .fill(BrumTheme.elevated)
                        .frame(width: 34, height: 34)
                    Image(systemName: icon)
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(badgeAccent ? BrumTheme.primary : BrumTheme.text)
                }
                Spacer(minLength: 4)
                Text(badge)
                    .font(.caption2.bold())
                    .foregroundStyle(badgeAccent ? BrumTheme.primary : BrumTheme.muted)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background((badgeAccent ? BrumTheme.primary : BrumTheme.muted).opacity(0.14), in: Capsule())
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.caption.bold())
                    .tracking(0.8)
                    .foregroundStyle(BrumTheme.text)
                    .lineLimit(1)
                Text(subtitle)
                    .font(.caption2)
                    .foregroundStyle(BrumTheme.muted)
                    .lineLimit(1)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BrumTheme.surface, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(BrumTheme.line, lineWidth: 1))
    }
}

struct CompanionNotesForm: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var noteTabNamespace
    let game: Game
    @State private var draft: Game.Notes
    @State private var baseGame: Game
    @State private var baseline: Game.Notes
    @State private var activeTab: CompanionNoteTab
    @State private var saving = false
    @State private var status = ""
    @State private var showConflict = false

    init(game: Game) {
        self.game = game
        _draft = State(initialValue: game.notes)
        _baseline = State(initialValue: game.notes)
        _baseGame = State(initialValue: game)
        _activeTab = State(initialValue: CompanionNoteTab.firstFilledTab(in: game.notes) ?? .whereStopped)
    }

    private var hasUnsavedChanges: Bool { draft != baseline }

    private var noteStateBadge: (text: String, color: Color) {
        if store.noteConflicts.contains(game.id) { return ("CONFLITO", .orange) }
        if hasUnsavedChanges { return ("RASCUNHO NÃO SALVO", .yellow) }
        if store.pendingGameIDs.contains(game.id) { return ("PENDENTE NO IPHONE", BrumTheme.muted) }
        return ("SINCRONIZADO", BrumTheme.primary)
    }

    private var currentTextBinding: Binding<String> {
        Binding(
            get: { activeTab.value(in: draft) },
            set: { activeTab.setValue($0, in: &draft) }
        )
    }

    private var currentCount: Int {
        activeTab.value(in: draft).count
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                BrumSectionLabel(text: "CADERNO DA SESSÃO")
                Spacer()
                let badge = noteStateBadge
                Text(badge.text)
                    .font(.caption2.bold())
                    .foregroundStyle(badge.color)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(badge.color.opacity(0.14), in: Capsule())
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 14) {
                    ForEach(CompanionNoteTab.allCases) { tab in
                        let selected = activeTab == tab
                        let filled = tab.hasContent(in: draft)
                        Button {
                            guard activeTab != tab else { return }
                            AppHaptics.select()
                            withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.26, dampingFraction: 0.82)) {
                                activeTab = tab
                            }
                        } label: {
                            VStack(spacing: 7) {
                                HStack(spacing: 5) {
                                    Image(systemName: tab.icon)
                                        .font(.caption2.bold())
                                    Text(tab.shortTitle)
                                        .font(.caption2.bold())
                                        .tracking(0.9)
                                    if filled {
                                        Circle()
                                            .fill(BrumTheme.primary)
                                            .frame(width: 5, height: 5)
                                    }
                                }
                                .foregroundStyle(selected ? BrumTheme.text : BrumTheme.muted)

                                ZStack {
                                    Color.clear.frame(height: 2)
                                    if selected {
                                        Rectangle()
                                            .fill(BrumTheme.primary)
                                            .frame(height: 2)
                                            .matchedGeometryEffect(id: "companionNoteTabIndicator", in: noteTabNamespace)
                                    }
                                }
                            }
                        }
                        .buttonStyle(BrumPressButtonStyle(pressedScale: 0.96, pressedOpacity: 0.90))
                        .accessibilityIdentifier("companion-note-tab-\(tab.rawValue)")
                    }
                }
            }
            .overlay(alignment: .bottom) {
                Rectangle().fill(BrumTheme.line).frame(height: 1)
            }

            HStack(spacing: 8) {
                ForEach(CompanionNoteStamp.allCases) { stamp in
                    Button {
                        AppHaptics.select()
                        let next = CompanionNoteStamp.append(stamp, to: activeTab.value(in: draft))
                        activeTab.setValue(next, in: &draft)
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: stamp.icon)
                                .font(.caption2.bold())
                                .foregroundStyle(BrumTheme.primary)
                            Text(stamp.label)
                                .font(.caption2.bold())
                                .foregroundStyle(BrumTheme.text)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(BrumTheme.surface, in: Capsule())
                        .overlay(Capsule().stroke(BrumTheme.line, lineWidth: 1))
                    }
                    .buttonStyle(BrumPressButtonStyle())
                    .accessibilityIdentifier("companion-note-stamp-\(stamp.rawValue)")
                }
                Spacer(minLength: 0)
            }

            BrumCard {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text(activeTab.shortTitle)
                            .font(.caption.bold())
                            .tracking(0.8)
                            .foregroundStyle(BrumTheme.primary)
                        Spacer()
                        Text("\(currentCount) / 6.000")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(BrumTheme.muted)
                    }

                    ZStack(alignment: .topLeading) {
                        if activeTab.value(in: draft).isEmpty {
                            Text(activeTab.placeholder)
                                .font(.subheadline)
                                .foregroundStyle(BrumTheme.muted.opacity(0.75))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 12)
                                .allowsHitTesting(false)
                        }
                        TextEditor(text: currentTextBinding)
                            .frame(minHeight: 148)
                            .padding(4)
                            .scrollContentBackground(.hidden)
                            .foregroundStyle(BrumTheme.text)
                            .accessibilityLabel(activeTab.shortTitle)
                    }
                    .background(BrumTheme.elevated, in: RoundedRectangle(cornerRadius: 10))
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(BrumTheme.line, lineWidth: 1))
                }
            }

            let otherFilled = CompanionNoteTab.allCases.filter { $0 != activeTab && $0.hasContent(in: draft) }
            if !otherFilled.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(otherFilled) { tab in
                            if let line = tab.singleLinePreview(in: draft) {
                                Button {
                                    AppHaptics.select()
                                    withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.26, dampingFraction: 0.82)) {
                                        activeTab = tab
                                    }
                                } label: {
                                    HStack(spacing: 5) {
                                        Text(tab.shortTitle)
                                            .font(.caption2.bold())
                                            .foregroundStyle(BrumTheme.primary)
                                        Text(line)
                                            .font(.caption2)
                                            .foregroundStyle(BrumTheme.muted)
                                            .lineLimit(1)
                                    }
                                    .frame(maxWidth: 210, alignment: .leading)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(BrumTheme.surface, in: Capsule())
                                    .overlay(Capsule().stroke(BrumTheme.line, lineWidth: 1))
                                }
                                .buttonStyle(BrumPressButtonStyle())
                            }
                        }
                    }
                }
            }

            Text(status.isEmpty ? "Seu rascunho não é descartado pelas atualizações automáticas da sessão." : status)
                .font(.caption)
                .foregroundStyle(BrumTheme.muted)

            Button(saving ? "SALVANDO…" : "SALVAR NO BRUMCOMPANION") { save(force: false) }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(saving)

            if store.noteConflicts.contains(game.id) {
                Button("RESOLVER CONFLITO") { showConflict = true }
                    .font(.caption.bold())
                    .foregroundStyle(.orange)
            }
        }
        .onChange(of: game.notes) { notes in
            // Refresh untouched fields only; never discard an in-progress draft.
            if draft == baseline { draft = notes; baseline = notes; baseGame = game }
        }
        .confirmationDialog("As anotações também mudaram no computador", isPresented: $showConflict, titleVisibility: .visible) {
            Button("Manter as anotações do iPhone") { save(force: true) }
            Button("Usar as anotações do launcher", role: .destructive) {
                Task {
                    if await store.useLauncherNotes(gameID: game.id), let latest = store.snapshot.games.first(where: { $0.id == game.id }) {
                        draft = latest.notes; baseline = latest.notes; baseGame = latest
                        status = "Anotações do launcher carregadas."
                    }
                }
            }
            Button("Cancelar", role: .cancel) {}
        }
    }

    private func save(force: Bool) {
        guard !saving else { return }
        saving = true
        Task {
            if await store.saveNotes(game: baseGame, notes: draft, force: force) {
                baseline = draft
                if store.noteConflicts.contains(game.id) {
                    status = "Conflito: seu rascunho está preservado no iPhone."
                    AppHaptics.warning()
                } else if store.pendingGameIDs.contains(game.id) {
                    status = "Salvo no iPhone · envio pendente."
                    AppHaptics.success()
                } else {
                    status = "Sincronizado com o launcher."
                    AppHaptics.success()
                }
            } else {
                AppHaptics.error()
            }
            saving = false
        }
    }
}

struct PerformancePanel: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AppStorage("performance_detailed") private var detailed = false
    var nowUptime: TimeInterval = ProcessInfo.processInfo.systemUptime
    private let columns = [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)]

    var body: some View {
        let value = store.snapshot.performance
        let live = value?.isLive(
            gameID: store.snapshot.companion?.gameId,
            connected: store.connection == .online,
            receivedUptime: store.performanceReceivedUptime,
            nowUptime: nowUptime
        ) == true

        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                BrumSectionLabel(text: "DESEMPENHO")
                Text(live ? "● AO VIVO" : store.connection != .online ? "OFFLINE" : "OCIOSO")
                    .font(.caption2.bold())
                    .foregroundStyle(live ? BrumTheme.primary : BrumTheme.muted)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background((live ? BrumTheme.primary : BrumTheme.muted).opacity(0.14), in: Capsule())
                Spacer()
                Button(detailed ? "VISÃO SIMPLES" : "DETALHES") {
                    AppHaptics.select()
                    withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.84)) {
                        detailed.toggle()
                    }
                }
                .font(.caption2.bold())
                .foregroundStyle(BrumTheme.primary)
                .buttonStyle(BrumPressButtonStyle())
            }

            if !live {
                Text(store.connection != .online
                     ? "OFFLINE · conecte ao launcher para receber as medições."
                     : store.activeGame == nil
                        ? "AGUARDANDO JOGO · inicie uma sessão pelo launcher."
                        : "AGUARDANDO MEDIÇÕES · confira o monitor em Configurações → MÓVEL.")
                    .font(.caption)
                    .foregroundStyle(BrumTheme.muted)
            }

            LazyVGrid(columns: columns, spacing: 10) {
                TelemetryCell(label: "CPU", value: live && value?.cpu.available == true ? value?.cpu.usagePercent : nil, suffix: "%", loadFraction: live && value?.cpu.available == true ? (value?.cpu.usagePercent).map { $0 / 100.0 } : nil, live: live)
                TelemetryCell(label: "TEMP. GPU", value: live && value?.gpu.available == true ? value?.gpu.temperatureC : nil, suffix: " °C", loadFraction: nil, live: live)
                TelemetryCell(label: "USO GPU", value: live && value?.gpu.available == true ? value?.gpu.usagePercent : nil, suffix: "%", loadFraction: live && value?.gpu.available == true ? (value?.gpu.usagePercent).map { $0 / 100.0 } : nil, live: live)
                TelemetryCell(label: "FPS", value: live && value?.fps.available == true ? value?.fps.value : nil, suffix: "", loadFraction: nil, live: live)

                if detailed {
                    TelemetryCell(label: "RAM", value: live && value?.memory.available == true ? value?.memory.usedBytes.map { $0 / 1_073_741_824 } : nil, suffix: " GB", loadFraction: nil, live: live)
                    TelemetryCell(label: "VRAM", value: live && value?.gpu.available == true ? value?.gpu.memoryUsedBytes.map { $0 / 1_073_741_824 } : nil, suffix: " GB", loadFraction: nil, live: live)
                    TelemetryCell(label: "CPU DO JOGO", value: live && value?.process?.available == true ? value?.process?.cpuPercent : nil, suffix: "%", loadFraction: nil, live: live)
                    TelemetryCell(label: "RAM DO JOGO", value: live && value?.process?.available == true ? value?.process?.ramBytes.map { $0 / 1_073_741_824 } : nil, suffix: " GB", loadFraction: nil, live: live)
                    TelemetryCell(label: "TEMP. CPU", value: live ? value?.cpu.temperatureC : nil, suffix: " °C", loadFraction: nil, live: live)
                }
            }

            if live, let value {
                if !value.fps.available {
                    Text("FPS · " + PerformanceState.reasonLabel(value.fps.reason))
                        .font(.caption)
                        .foregroundStyle(BrumTheme.muted)
                }
                if !value.gpu.available {
                    Text("GPU · " + PerformanceState.reasonLabel(value.gpu.reason))
                        .font(.caption)
                        .foregroundStyle(BrumTheme.muted)
                }
                if detailed {
                    Text("GPU · \(value.gpu.name)\nSESSÃO · \(Int(max(0, value.sessionSeconds) / 60)) min")
                        .font(.caption)
                        .foregroundStyle(BrumTheme.muted)
                    if value.cpu.temperatureC == nil {
                        Text(PerformanceState.reasonLabel(value.cpu.temperatureReason))
                            .font(.caption)
                            .foregroundStyle(BrumTheme.muted)
                    }
                }
            }
        }
    }
}

private struct TelemetryCell: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let label: String
    let value: Double?
    let suffix: String
    let loadFraction: Double?
    let live: Bool

    private var formattedValue: String {
        guard live else { return "—" }
        guard let value, value.isFinite else { return "INDISP." }
        return String(format: "%.1f%@", value, suffix)
    }

    private var loadColor: Color {
        guard let loadFraction else { return BrumTheme.primary }
        if loadFraction > 0.90 { return .red }
        if loadFraction >= 0.75 { return .orange }
        return BrumTheme.primary
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label)
                .font(.caption2.bold())
                .tracking(1.1)
                .foregroundStyle(BrumTheme.muted)
            Text(formattedValue)
                .font(.system(size: 21, weight: .black, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(live && value != nil ? BrumTheme.text : BrumTheme.muted)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .contentTransition(.numericText())
                .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: formattedValue)
            if let loadFraction, live {
                GeometryReader { proxy in
                    let clamped = max(0, min(1, loadFraction))
                    ZStack(alignment: .leading) {
                        Capsule().fill(BrumTheme.elevated)
                        Capsule()
                            .fill(loadColor)
                            .frame(width: proxy.size.width * clamped)
                            .animation(reduceMotion ? nil : .easeOut(duration: 0.25), value: clamped)
                    }
                }
                .frame(height: 3)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BrumTheme.surface, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(BrumTheme.line, lineWidth: 1))
    }
}
