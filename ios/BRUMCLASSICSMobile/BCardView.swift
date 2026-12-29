import SwiftUI

struct BCardLibraryView: View {
    @EnvironmentObject private var store: AppStore
    @State private var segment = "Jogos"
    @State private var selected: Game?
    private let columns = [GridItem(.adaptive(minimum: 140), spacing: 16)]
    private var games: [Game] { store.snapshot.games.filter { $0.installed && ($0.isClassic == (segment == "Classics")) }.sorted { $0.title < $1.title } }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Envie um cartão ao computador para iniciar um jogo instalado.").foregroundStyle(BrumTheme.muted)
                Picker("Categoria", selection: $segment) { Text("JOGOS").tag("Jogos"); Text("CLASSICS").tag("Classics") }.pickerStyle(.segmented)
                if games.isEmpty {
                    BrumCard {
                        VStack(alignment: .leading, spacing: 8) {
                            Label("Nenhum jogo disponível para B-CARD", systemImage: "rectangle.portrait.on.rectangle.portrait")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(BrumTheme.text)
                            Text(segment == "Classics"
                                 ? "Jogos CLASSICS instalados no computador pareado aparecerão aqui para envio rápido via B-CARD."
                                 : "Jogos instalados no computador pareado aparecerão aqui. Conecte o iPhone ao PC em Perfil para sincronizar sua biblioteca.")
                                .font(.caption)
                                .foregroundStyle(BrumTheme.muted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                } else {
                    LazyVGrid(columns: columns, spacing: 20) {
                        ForEach(games) { game in
                            Button {
                                AppHaptics.select()
                                selected = game
                            } label: {
                                VStack(alignment: .leading) {
                                    GameCoverView(game: game).aspectRatio(0.72, contentMode: .fit)
                                    Text(game.title).font(.subheadline.bold()).foregroundStyle(BrumTheme.text).lineLimit(2)
                                }
                            }
                            .buttonStyle(BrumCardButtonStyle())
                        }
                    }
                }
            }.padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 32)
        }.navigationTitle("B-CARD").background(BrumTheme.background.ignoresSafeArea()).fullScreenCover(item: $selected) { BCardView(game: $0) }
    }
}

struct BCardView: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    let game: Game
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AppStorage("bcard_classic_launch_mode") private var savedMode = "new"
    @State private var offset: CGFloat = 0
    @State private var sending = false
    @State private var floating = false
    @State private var sent = false
    @State private var crossedLaunchThreshold = false
    @State private var sendError: String?

    private var canFloat: Bool { !reduceMotion && !sending && scenePhase == .active }

    var body: some View {
        GeometryReader { geometry in ZStack {
            BrumTheme.deepBackground.ignoresSafeArea()
            let width = min(geometry.size.width * 0.70, geometry.size.height * 0.45, 300)
            GameCoverView(game: game, cornerRadius: 14, artworkOnly: true)
                .frame(width: width, height: width / 0.72)
                .drawingGroup()
                .shadow(color: BrumTheme.primary.opacity(0.12), radius: 35, y: 18)
                .rotation3DEffect(.degrees(canFloat && floating ? 3 : (canFloat ? -3 : 0)), axis: (x: 0.3, y: 1, z: 0))
                .offset(y: canFloat && floating ? -7 : (canFloat ? 7 : 0))
                .animation(canFloat ? .easeInOut(duration: 2.4).repeatForever(autoreverses: true) : .easeOut(duration: 0.2), value: floating)
                .offset(y: offset)
                .opacity(sent ? 0 : 1)
                .accessibilityLabel("Capa do jogo. Arraste para cima para enviar ao computador.")
                .accessibilityIdentifier("bcard-floating-cover")
                .accessibilityAction(named: "Enviar ao computador") { send(height: geometry.size.height) }
                .gesture(DragGesture().onChanged { value in
                    guard !sending else { return }
                    let nextOffset = min(0, value.translation.height)
                    offset = nextOffset
                    let crossed = nextOffset < -90
                    if crossed && !crossedLaunchThreshold {
                        AppHaptics.impact(.rigid)
                    }
                    crossedLaunchThreshold = crossed
                }.onEnded { value in
                    crossedLaunchThreshold = false
                    guard !sending else { return }
                    if value.translation.height < -90 { send(height: geometry.size.height) }
                    else { withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.34, dampingFraction: 0.78)) { offset = 0 } }
                })
            VStack {
                HStack {
                    Button {
                        AppHaptics.select()
                        dismiss()
                    } label: {
                        Label("Voltar", systemImage: "chevron.left").font(.subheadline.bold()).padding(14).background(BrumTheme.surface).clipShape(Capsule())
                    }
                    .buttonStyle(BrumPressButtonStyle())
                    .accessibilityIdentifier("bcard-back")
                    .foregroundStyle(BrumTheme.text)
                    Spacer()
                }
                Spacer()
                Text(sending ? "ENVIANDO…" : (crossedLaunchThreshold ? "SOLTE PARA ENVIAR" : "DESLIZE PARA CIMA"))
                    .font(.caption2.bold())
                    .tracking(1.3)
                    .foregroundStyle(crossedLaunchThreshold ? BrumTheme.primary : BrumTheme.muted)
            }.padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 32)
        } }
        .onAppear { updateFloatingState() }
        .onChange(of: scenePhase) { _ in updateFloatingState() }
        .onChange(of: reduceMotion) { _ in updateFloatingState() }
        .onChange(of: sending) { _ in updateFloatingState() }
        .alert("Não foi possível enviar", isPresented: Binding(get: { sendError != nil }, set: { if !$0 { sendError = nil; dismiss() } })) { Button("Voltar à biblioteca") { sendError = nil; dismiss() } } message: { Text(sendError ?? "") }
    }

    private func updateFloatingState() {
        floating = canFloat
    }

    private func send(height: CGFloat) {
        guard !sending else { return }; sending = true
        AppHaptics.impact(.medium)
        withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .easeIn(duration: 0.4)) { offset = -height }
        Task {
            // The one-shot departure is separate from the repeating idle animation.
            // Even a rejected request never brings the thrown card back to the center.
            try? await Task.sleep(nanoseconds: reduceMotion ? 120_000_000 : 420_000_000)
            sent = true
            let error = await store.launchBCard(game, mode: BCardLaunchMode.validated(savedMode, classic: game.isClassic))
            if let error {
                AppHaptics.error()
                sendError = error
            } else {
                AppHaptics.success()
                dismiss()
            }
        }
    }
}
