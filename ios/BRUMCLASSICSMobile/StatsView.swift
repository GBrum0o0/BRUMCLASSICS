import SwiftUI
import Charts

struct StatsView: View {
    private struct PlatformCount: Identifiable { let name: String; let count: Int; var id: String { name } }
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var showsPageHeader: Bool = false
    @State private var chartRevealed = false
    private var games: [Game] { store.snapshot.games }
    private var distribution: [PlatformCount] { Dictionary(grouping: games, by: { $0.platform }).map { PlatformCount(name: $0.key, count: $0.value.count) }.sorted { $0.count > $1.count }.prefix(8).map { $0 } }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if showsPageHeader {
                    PageHeader(kicker: "MINHA JORNADA", title: "Estatísticas", subtitle: "Dados preservados no aparelho")
                }
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    StatCard(value: "\(games.count)", label: "JOGOS")
                    StatCard(value: String(format: "%.1f", games.compactMap(\.playtimeMinutes).reduce(0,+) / 60), label: "HORAS")
                    StatCard(value: "\(games.filter(\.storyCompleted).count)", label: "CAMPANHAS")
                    StatCard(value: "\(games.flatMap(\.achievements).filter(\.unlocked).count)", label: "CONQUISTAS")
                }
                NavigationLink { AchievementsView() } label: { SettingsRow(icon: "trophy.fill", title: "CONQUISTAS", detail: "Ver progresso e jogos próximos de 100%") }
                    .buttonStyle(BrumCardButtonStyle())
                if games.isEmpty {
                    BrumCard {
                        VStack(alignment: .leading, spacing: 8) {
                            BrumSectionLabel(text: "DISTRIBUIÇÃO POR PLATAFORMA")
                            Label("Nenhum jogo sincronizado ainda", systemImage: "chart.bar.xaxis")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(BrumTheme.text)
                            Text("Conecte este iPhone ao BRUMCLASSICS no computador para visualizar sua distribuição por plataforma e estatísticas de campanha.")
                                .font(.caption)
                                .foregroundStyle(BrumTheme.muted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                } else {
                    BrumCard {
                        VStack(alignment: .leading, spacing: 14) {
                            BrumSectionLabel(text: "DISTRIBUIÇÃO POR PLATAFORMA")
                            Chart(distribution) { item in
                                BarMark(
                                    x: .value("Jogos", (chartRevealed || reduceMotion) ? item.count : 0),
                                    y: .value("Plataforma", item.name)
                                )
                                .foregroundStyle(BrumTheme.primary)
                            }
                            .frame(height: 280)
                            .chartXAxis(.hidden)
                            .opacity(chartRevealed || reduceMotion ? 1 : 0.25)
                            .animation(reduceMotion ? nil : .spring(response: 0.45, dampingFraction: 0.84), value: chartRevealed)
                        }
                    }
                }
            }.padding(20)
        }
        .background(BrumTheme.background.ignoresSafeArea())
        .refreshable { await store.refresh() }
        .onAppear { chartRevealed = true }
    }
}

struct StatCard: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let value: String; let label: String
    var body: some View {
        BrumCard {
            VStack(alignment: .leading, spacing: 7) {
                Text(value)
                    .font(.system(size: 31, weight: .black).monospacedDigit())
                    .foregroundStyle(BrumTheme.text)
                    .contentTransition(.numericText())
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: value)
                Text(label).font(.caption2.bold()).tracking(1.2).foregroundStyle(BrumTheme.muted)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
