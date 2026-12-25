import SwiftUI

struct LibraryView: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var query = ""
    @State private var scope = "Todos"
    @State private var installedOnly = false
    @State private var platform = "Todas"
    @State private var genre = "Todos"
    @State private var status = "Todos"
    @State private var progress = "Todos"
    private var platforms: [String] { ["Todas"] + Set(store.snapshot.games.map(\.platform).filter { !$0.isEmpty }).sorted() }
    private var genres: [String] { ["Todos"] + Set(store.snapshot.games.map(\.genre).filter { !$0.isEmpty }).sorted() }
    private let columns = [GridItem(.adaptive(minimum: 145), spacing: 16)]

    private var games: [Game] {
        store.snapshot.games.filter { game in
            (query.isEmpty || game.title.localizedCaseInsensitiveContains(query)) &&
            (scope == "Todos" || scope == "Jogos" && !game.isClassic || scope == "Classics" && game.isClassic || scope == "Favoritos" && game.favorite) &&
            (!installedOnly || game.installed) &&
            (platform == "Todas" || game.platform == platform) &&
            (genre == "Todos" || game.genre == genre) &&
            (status == "Todos" || status == "Quero jogar" && game.wantToPlay || status == "História completada" && game.storyCompleted || status == "Jogando" && (game.playtimeMinutes ?? 0) > 0 && !game.storyCompleted) &&
            (progress == "Todos" || progress == "100%" && game.achievementProgress == 100 || progress == "Em progresso" && game.achievementProgress > 0 && game.achievementProgress < 100)
        }.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }

    private var filterSignature: String {
        "\(scope)|\(installedOnly)|\(platform)|\(genre)|\(status)|\(progress)|\(query)"
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                PageHeader(kicker: "BIBLIOTECA", title: "Todos os jogos", subtitle: "\(games.count) itens disponíveis")
                TextField("Pesquisar por nome...", text: $query).textFieldStyle(.plain).padding(15).background(BrumTheme.surface).clipShape(RoundedRectangle(cornerRadius: 11)).overlay(RoundedRectangle(cornerRadius: 11).stroke(BrumTheme.line))
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach(["Todos", "Jogos", "Classics", "Favoritos"], id: \.self) { item in FilterChip(title: item, selected: scope == item) { scope = item } }; FilterChip(title: "Instalados", selected: installedOnly) { installedOnly.toggle() } }
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 14) {
                        Picker("Plataforma", selection: $platform) { ForEach(platforms, id: \.self) { Text($0).tag($0) } }
                        Picker("Gênero", selection: $genre) { ForEach(genres, id: \.self) { Text($0).tag($0) } }
                        Picker("Status", selection: $status) { ForEach(["Todos", "Quero jogar", "Jogando", "História completada"], id: \.self) { Text($0).tag($0) } }
                        Picker("Progresso", selection: $progress) { ForEach(["Todos", "Em progresso", "100%"], id: \.self) { Text($0).tag($0) } }
                    }.pickerStyle(.menu).font(.caption.bold())
                }
                if games.isEmpty { VStack(spacing: 12) { Image(systemName: "magnifyingglass").font(.largeTitle).foregroundStyle(BrumTheme.muted); Text("Nenhum jogo encontrado").font(.headline).foregroundStyle(BrumTheme.text); Text("Altere os filtros ou sincronize novamente.").font(.subheadline).foregroundStyle(BrumTheme.muted) }.frame(maxWidth: .infinity).padding(.vertical, 70) }
                else { LazyVGrid(columns: columns, spacing: 22) { ForEach(games) { GameTile(game: $0) } } }
            }
            .animation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.86), value: filterSignature)
            .padding(.horizontal, 20)
            .padding(.top, 20)
            .padding(.bottom, 36)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(BrumTheme.background.ignoresSafeArea())
        .refreshable { await store.refresh() }
        .onReceive(NotificationCenter.default.publisher(for: .openGame)) { if let game = $0.object as? Game { store.selectedGame = game } }
    }
}

struct FilterChip: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let title: String; let selected: Bool; let action: () -> Void
    var body: some View {
        Button {
            AppHaptics.select()
            withAnimation(reduceMotion ? .easeOut(duration: 0.1) : .spring(response: 0.24, dampingFraction: 0.82)) {
                action()
            }
        } label: {
            Text(title.uppercased())
                .font(.caption.bold())
                .padding(.horizontal, 16)
                .padding(.vertical, 11)
                .foregroundStyle(selected ? Color.black : BrumTheme.text)
                .background(selected ? BrumTheme.primary : BrumTheme.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(selected ? Color.clear : BrumTheme.line))
        }
        .buttonStyle(BrumPressButtonStyle())
    }
}

struct PageHeader: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let kicker: String; let title: String; let subtitle: String
    var showsProfileButton: Bool = true
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 6) {
                BrumLogo()
                Spacer(minLength: 4)
                TopControlAndSettingsActions(identifierPrefix: "page", showProfileButton: showsProfileButton)
            }
            Text(title).font(.system(size: 36, weight: .black)).foregroundStyle(BrumTheme.text).padding(.top, 18)
            HStack {
                Text(subtitle.uppercased())
                    .font(.caption.bold())
                    .tracking(1)
                    .foregroundStyle(BrumTheme.muted)
                    .contentTransition(.numericText())
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: subtitle)
                Spacer()
                Text(kicker).font(.caption2.bold()).tracking(1.7).foregroundStyle(BrumTheme.muted)
            }
        }
    }
}
