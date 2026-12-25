import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var pocket: PocketClassicsStore
    @Binding var selection: Int
    private static let isoFractionalFormatter: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter
    }()
    private static let isoFormatter = ISO8601DateFormatter()
    private var lastPlayed: Game? { store.snapshot.games.filter { !$0.lastPlayedAt.isEmpty || ($0.playtimeMinutes ?? 0) > 0 }.sorted { $0.lastPlayedAt > $1.lastPlayedAt }.first }
    private var lastPocketGame: PocketClassic? { pocket.games.filter { $0.lastPlayedAt != nil }.sorted { ($0.lastPlayedAt ?? .distantPast) > ($1.lastPlayedAt ?? .distantPast) }.first }
    private var showPocketAsLatest: Bool {
        guard let pocketDate = lastPocketGame?.lastPlayedAt else { return false }
        guard let stamp = lastPlayed?.lastPlayedAt, !stamp.isEmpty else { return true }
        let remoteDate = Self.isoFractionalFormatter.date(from: stamp) ?? Self.isoFormatter.date(from: stamp) ?? .distantPast
        return pocketDate > remoteDate
    }
    private var favorites: [Game] { Array(store.snapshot.games.filter(\.favorite).prefix(8)) }
    private var wantToPlay: [Game] { Array(store.snapshot.games.filter(\.wantToPlay).prefix(8)) }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                HStack(spacing: 6) {
                    BrumLogo()
                    Spacer(minLength: 4)
                    ConnectionDot(state: store.syncIndicatorState)
                    NavigationLink {
                        ProfileView()
                    } label: {
                        TopBarIconBadge(systemName: "person.crop.circle")
                    }
                    .buttonStyle(BrumPressButtonStyle())
                    .accessibilityLabel("Perfil")
                    .accessibilityIdentifier("profile-home-link")
                    TopControlAndSettingsActions(identifierPrefix: "home")
                }.padding(.top, 8)
                VStack(alignment: .leading, spacing: 8) {
                    Text(greeting).font(.system(size: 20, weight: .bold)).foregroundStyle(BrumTheme.primary)
                    Text("Sua biblioteca,\nem qualquer lugar.").font(.system(size: 40, weight: .black)).foregroundStyle(BrumTheme.text)
                }
                TuchoHomeAccess(selection: $selection)
                if BrumMobileFeatureFlags.showNotificationCenter {
                    NavigationLink { NotificationsView() } label: {
                        SettingsRow(icon: "bell.fill", title: "NOTIFICAÇÕES", detail: notificationDetail)
                    }
                    .buttonStyle(BrumCardButtonStyle())
                }
                if let active = store.activeGame, store.connection == .online {
                    Button { AppHaptics.select(); selection = 4 } label: { CompanionCard(game: active) }.buttonStyle(BrumCardButtonStyle())
                }
                if showPocketAsLatest, let lastPocketGame {
                    NavigationLink { PocketGameView(id: lastPocketGame.id) } label: {
                        PocketFeaturedGameCard(game: lastPocketGame, launcherGame: store.snapshot.games.first { $0.id == lastPocketGame.launcherGameID })
                    }.buttonStyle(BrumCardButtonStyle())
                } else if let lastPlayed { FeaturedGameCard(game: lastPlayed) }
                RecentAchievementsStrip(items: Array(store.snapshot.recentAchievements.prefix(8)))
                GameStrip(title: "FAVORITOS", games: favorites, empty: "Marque jogos como favoritos no launcher ou no perfil do jogo.")
                GameStrip(title: "QUERO JOGAR", games: wantToPlay, empty: "Sua lista Quero jogar aparecerá aqui.")
                JourneyCard(games: store.snapshot.games)
            }
            .padding(.horizontal, 20)
            .padding(.top, 20)
            .padding(.bottom, 36)
            .frame(maxWidth: 1100, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(BrumTheme.background.ignoresSafeArea())
        .refreshable { await store.refresh() }
        .onReceive(NotificationCenter.default.publisher(for: .openGame)) { if let game = $0.object as? Game { store.selectedGame = game } }
    }

    private var greeting: String { let hour = Calendar.current.component(.hour, from: Date()); return hour < 12 ? "Bom dia." : hour < 18 ? "Boa tarde." : "Boa noite." }
    private var notificationDetail: String {
        let center = store.snapshot.notifications ?? .empty
        if center.unread > 0 { return "\(center.unread) não \(center.unread == 1 ? "lida" : "lidas") · sincronizadas com o launcher" }
        return center.total > 0 ? "Tudo em dia · \(center.total) no histórico" : "Avisos, conquistas, sessões e atualizações"
    }
}

struct SyncStatusCard: View {
    @EnvironmentObject private var store: AppStore
    var body: some View {
        let state = store.syncSummary
        BrumCard {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: state.isHealthy ? "checkmark.icloud.fill" : "exclamationmark.icloud.fill")
                    .font(.title2).foregroundStyle(state.isHealthy ? BrumTheme.primary : .orange)
                VStack(alignment: .leading, spacing: 5) {
                    Text(state.title).font(.headline).foregroundStyle(BrumTheme.text)
                    Text(state.detail).font(.caption).foregroundStyle(BrumTheme.muted)
                    Text(state.action.uppercased()).font(.caption2.bold()).tracking(0.8).foregroundStyle(state.isHealthy ? BrumTheme.primary : .orange)
                }
                Spacer()
            }
        }
    }
}

struct RecentAchievementsStrip: View {
    let items: [RecentAchievement]
    var body: some View {
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                BrumSectionLabel(text: "CONQUISTAS RECENTES")
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 12) {
                        ForEach(items) { item in
                            BrumCard {
                                HStack(spacing: 10) {
                                    Image(systemName: "trophy.fill").foregroundStyle(BrumTheme.primary)
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(item.achievement.title).font(.subheadline.bold()).foregroundStyle(BrumTheme.text).lineLimit(2)
                                        Text("\(item.game.title) · \(item.achievement.points) PTS").font(.caption2).foregroundStyle(BrumTheme.muted).lineLimit(1)
                                    }
                                }.frame(width: 245, alignment: .leading)
                            }
                        }
                    }
                }
            }
        }
    }
}

struct PocketFeaturedGameCard: View {
    let game: PocketClassic
    let launcherGame: Game?
    @State private var artworkImage: UIImage?
    var body: some View {
        BrumCard {
            HStack(spacing: 18) {
                Group {
                    if let launcherGame, !launcherGame.artworkPath.isEmpty {
                        GameCoverView(game: launcherGame, cornerRadius: 8)
                    } else {
                        RoundedRectangle(cornerRadius: 8).fill(BrumTheme.surface).overlay {
                            if let artworkImage { Image(uiImage: artworkImage).resizable().scaledToFill() }
                            else { ProgressView().tint(BrumTheme.primary) }
                        }.clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                }.frame(width: 112, height: 158)
                VStack(alignment: .leading, spacing: 9) {
                    Text("ÚLTIMO JOGO JOGADO").font(.caption2.bold()).tracking(1.3).foregroundStyle(BrumTheme.primary)
                    Text(game.title).font(.title2.bold()).foregroundStyle(BrumTheme.text).lineLimit(3)
                    Text("CLASSICS · JOGADO NO IPHONE").font(.caption).foregroundStyle(BrumTheme.muted)
                    if let date = game.lastPlayedAt { Text(date.formatted(date: .abbreviated, time: .shortened)).font(.caption2).foregroundStyle(BrumTheme.muted) }
                }
                Spacer(minLength: 0)
            }
        }
        .task(id: game.filename + (launcherGame?.artworkPath ?? "")) {
            guard launcherGame?.artworkPath.isEmpty != false else { return }
            let rom = ROMFolderGame(relativePath: game.filename, filename: game.filename, title: game.title, fileSize: 1)
            let artwork = await ROMArtworkCache.shared.artwork(for: rom)
            guard !Task.isCancelled else { return }
            artworkImage = artwork.flatMap { UIImage(contentsOfFile: $0.imageURL.path) }
        }
    }
}

struct ConnectionDot: View {
    let state: AppStore.SyncIndicatorState
    var body: some View {
        ZStack {
            Circle()
                .fill(color.opacity(0.24))
                .frame(width: 16, height: 16)
            Circle()
                .fill(color)
                .frame(width: 9, height: 9)
        }
        .frame(width: 22, height: 22)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityValue(accessibilityValue)
        .accessibilityIdentifier("sync-status-indicator")
    }
    private var color: Color {
        switch state {
        case .synced: return BrumTheme.primary
        case .syncing: return .yellow
        case .unsynced: return .red
        }
    }
    private var accessibilityLabel: String {
        switch state {
        case .synced: return "Conectado ao computador"
        case .syncing: return "Sincronizando com o computador"
        case .unsynced: return "Desconectado do computador"
        }
    }
    private var accessibilityValue: String {
        switch state {
        case .synced: return "Conectado"
        case .syncing: return "Em andamento"
        case .unsynced: return "Desconectado"
        }
    }
}

struct FeaturedGameCard: View {
    @EnvironmentObject private var store: AppStore
    let game: Game
    var body: some View {
        Button { AppHaptics.select(); store.selectedGame = game } label: {
            BrumCard {
                HStack(spacing: 18) {
                    GameCoverView(game: game, cornerRadius: 8).frame(width: 112, height: 158)
                    VStack(alignment: .leading, spacing: 9) {
                        Text("ÚLTIMO JOGO JOGADO").font(.caption2.bold()).tracking(1.3).foregroundStyle(BrumTheme.primary)
                        Text(game.title).font(.title2.bold()).foregroundStyle(BrumTheme.text).lineLimit(3)
                        Text("\(game.platform) · \(game.playtimeLabel)").font(.caption).foregroundStyle(BrumTheme.muted)
                        ProgressView(value: Double(game.achievementProgress), total: 100).tint(BrumTheme.primary)
                        Text("\(game.achievementProgress)% DAS CONQUISTAS").font(.caption2.bold()).foregroundStyle(BrumTheme.primary)
                    }
                }
            }
        }.buttonStyle(BrumCardButtonStyle())
    }
}

struct GameStrip: View {
    let title: String; let games: [Game]; let empty: String
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            BrumSectionLabel(text: title)
            if games.isEmpty { Text(empty).font(.subheadline).foregroundStyle(BrumTheme.muted).padding(.vertical, 20) }
            else { ScrollView(.horizontal, showsIndicators: false) { LazyHStack(spacing: 14) { ForEach(games) { game in GameTile(game: game).frame(width: 145) } } } }
        }
    }
}

struct JourneyCard: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let games: [Game]
    var body: some View {
        BrumCard {
            VStack(alignment: .leading, spacing: 16) {
                BrumSectionLabel(text: "MINHA JORNADA")
                HStack { metric("JOGOS", "\(games.count)"); metric("HORAS", String(format: "%.1f", games.compactMap(\.playtimeMinutes).reduce(0,+) / 60)); metric("CAMPANHAS", "\(games.filter(\.storyCompleted).count)") }
            }
        }
    }
    private func metric(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(value)
                .font(.title2.bold().monospacedDigit())
                .foregroundStyle(BrumTheme.text)
                .contentTransition(.numericText())
                .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: value)
            Text(label).font(.caption2.bold()).foregroundStyle(BrumTheme.muted)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct CompanionCard: View {
    @EnvironmentObject private var store: AppStore
    let game: Game
    var body: some View {
        HStack(spacing: 14) {
            GameCoverView(game: game, cornerRadius: 8)
                .frame(width: 58, height: 82)
            VStack(alignment: .leading, spacing: 7) {
                HStack(spacing: 6) {
                    BrumSectionLabel(text: "BRUMCOMPANION")
                    Spacer()
                    Text("● AO VIVO NO PC")
                        .font(.caption2.bold())
                        .foregroundStyle(BrumTheme.primary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(BrumTheme.primary.opacity(0.14), in: Capsule())
                }
                Text(game.title)
                    .font(.headline.weight(.black))
                    .foregroundStyle(BrumTheme.text)
                    .lineLimit(1)
                let note = [game.notes.whereStopped, game.notes.objectives, game.notes.tips, game.notes.commands]
                    .first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                Text(note ?? "Sessão ativa no computador. Acompanhe FPS, anotações e capturas.")
                    .font(.caption)
                    .foregroundStyle(BrumTheme.muted)
                    .lineLimit(2)
                Text("ABRIR SEGUNDA TELA →")
                    .font(.caption2.bold())
                    .tracking(0.8)
                    .foregroundStyle(BrumTheme.primary)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BrumTheme.surface, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(BrumTheme.primary.opacity(0.35), lineWidth: 1))
    }
}
