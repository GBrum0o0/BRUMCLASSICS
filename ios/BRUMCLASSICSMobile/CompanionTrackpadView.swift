import SwiftUI

struct CompanionTrackpadView: View {
    @EnvironmentObject private var store: AppStore
    @State private var ephemeralText = ""
    @State private var lastDragLocation: CGPoint?
    @State private var dragStartLocation: CGPoint?
    @State private var lastMoveSentAt: TimeInterval = 0
    @State private var pendingDx: Double = 0
    @State private var pendingDy: Double = 0
    @State private var dragLockActive = false

    private let sensitivity: Double = 1.65

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                PageHeader(
                    kicker: "TRACKPAD & TECLADO",
                    title: "Controle remoto.",
                    subtitle: "Protótipo opt-in na rede local · controlado pelo computador."
                )

                BrumCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("AVISO DE SEGURANÇA")
                            .font(.caption.bold())
                            .foregroundStyle(.orange)
                        Text("Nunca use em telas UAC ou senha do Windows")
                            .font(.subheadline.bold())
                            .foregroundStyle(BrumTheme.text)
                        Text(store.remoteInputEnabled
                             ? "Ativo no computador. O texto digitado abaixo é efêmero e nunca fica salvo."
                             : "Desativado no computador. Ative em Configurações → Móvel no Brum Classics Desktop.")
                            .font(.caption)
                            .foregroundStyle(store.remoteInputEnabled ? BrumTheme.primary : BrumTheme.muted)
                    }
                }

                if let status = store.remoteInputStatusMessage, !status.isEmpty {
                    Text(status)
                        .font(.caption)
                        .foregroundStyle(.orange)
                }

                trackpadSurface

                HStack(spacing: 10) {
                    Button("ESQUERDO") {
                        Task { await store.sendRemoteInput(["op": "click", "button": "left", "action": "tap"]) }
                    }
                    .buttonStyle(PrimaryButtonStyle())

                    Button(dragLockActive ? "SOLTAR ARRASTO" : "ARRASTAR") {
                        let next = !dragLockActive
                        dragLockActive = next
                        Task {
                            await store.sendRemoteInput([
                                "op": "click",
                                "button": "left",
                                "action": next ? "down" : "up"
                            ])
                        }
                    }
                    .buttonStyle(SecondaryButtonStyle())

                    Button("DIREITO") {
                        Task { await store.sendRemoteInput(["op": "click", "button": "right", "action": "tap"]) }
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }

                BrumSectionLabel(text: "ROLAGEM")
                HStack(spacing: 10) {
                    scrollButton("↑ CIMA", dx: 0, dy: 120)
                    scrollButton("↓ BAIXO", dx: 0, dy: -120)
                    scrollButton("← ESQ.", dx: -120, dy: 0)
                    scrollButton("→ DIR.", dx: 120, dy: 0)
                }

                BrumSectionLabel(text: "TECLAS RÁPIDAS")
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                    keyButton("ENTER", key: "enter")
                    keyButton("ESC", key: "escape")
                    keyButton("APAGAR", key: "backspace")
                    keyButton("TAB", key: "tab")
                    keyButton("ESPAÇO", key: "space")
                    keyButton("↑", key: "up")
                    keyButton("←", key: "left")
                    keyButton("↓", key: "down")
                    keyButton("→", key: "right")
                }

                BrumSectionLabel(text: "TEXTO EFÊMERO")
                BrumCard {
                    VStack(alignment: .leading, spacing: 10) {
                        TextField("Texto para enviar (máx. 256 caracteres)", text: $ephemeralText)
                            .autocorrectionDisabled(true)
                            .textInputAutocapitalization(.never)
                            .privacySensitive()
                            .submitLabel(.send)
                            .onSubmit { sendEphemeralText() }
                            .foregroundStyle(BrumTheme.text)
                        Text("O campo é limpo imediatamente após o envio e não grava histórico.")
                            .font(.caption2)
                            .foregroundStyle(BrumTheme.muted)
                        Button("ENVIAR TEXTO") { sendEphemeralText() }
                            .buttonStyle(PrimaryButtonStyle())
                            .disabled(ephemeralText.isEmpty)
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 18)
            .padding(.bottom, 36)
        }
        .background(BrumTheme.background.ignoresSafeArea())
        .navigationTitle("Trackpad & Teclado")
        .navigationBarTitleDisplayMode(.inline)
        .onDisappear {
            ephemeralText = ""
            dragLockActive = false
            Task { await store.sendRemoteInput(["op": "release_all"]) }
        }
    }

    private var trackpadSurface: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10)
                .fill(BrumTheme.surface)
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(store.remoteInputEnabled ? BrumTheme.primary.opacity(0.45) : BrumTheme.line, lineWidth: 1)
                )
            VStack(spacing: 6) {
                Image(systemName: "hand.draw")
                    .font(.title2)
                    .foregroundStyle(store.remoteInputEnabled ? BrumTheme.primary : BrumTheme.muted)
                Text("DESLIZE PARA MOVER · TOQUE PARA CLICAR")
                    .font(.caption2.bold())
                    .foregroundStyle(BrumTheme.muted)
            }
        }
        .frame(height: 220)
        .contentShape(Rectangle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    if dragStartLocation == nil {
                        dragStartLocation = value.location
                        lastDragLocation = value.location
                        return
                    }
                    guard let prev = lastDragLocation else {
                        lastDragLocation = value.location
                        return
                    }
                    pendingDx += Double(value.location.x - prev.x) * sensitivity
                    pendingDy += Double(value.location.y - prev.y) * sensitivity
                    lastDragLocation = value.location

                    let now = ProcessInfo.processInfo.systemUptime
                    if now - lastMoveSentAt >= 0.02 {
                        flushMove(now: now)
                    }
                }
                .onEnded { value in
                    let start = dragStartLocation ?? value.location
                    let totalDist = hypot(value.location.x - start.x, value.location.y - start.y)
                    dragStartLocation = nil
                    lastDragLocation = nil
                    if totalDist < 6 {
                        pendingDx = 0
                        pendingDy = 0
                        Task { await store.sendRemoteInput(["op": "click", "button": "left", "action": "tap"]) }
                    } else {
                        flushMove(now: ProcessInfo.processInfo.systemUptime)
                    }
                }
        )
        .accessibilityIdentifier("companion-trackpad-surface")
    }

    private func flushMove(now: TimeInterval) {
        let dx = max(-256, min(256, Int(pendingDx.rounded())))
        let dy = max(-256, min(256, Int(pendingDy.rounded())))
        guard dx != 0 || dy != 0 else { return }
        pendingDx -= Double(dx)
        pendingDy -= Double(dy)
        lastMoveSentAt = now
        Task { await store.sendRemoteInput(["op": "move", "dx": dx, "dy": dy], preferWebSocket: true) }
    }

    private func scrollButton(_ label: String, dx: Int, dy: Int) -> some View {
        Button(label) {
            Task { await store.sendRemoteInput(["op": "scroll", "dx": dx, "dy": dy], preferWebSocket: true) }
        }
        .buttonStyle(SecondaryButtonStyle())
    }

    private func keyButton(_ label: String, key: String) -> some View {
        Button(label) {
            Task { await store.sendRemoteInput(["op": "key", "key": key]) }
        }
        .buttonStyle(SecondaryButtonStyle())
    }

    private func sendEphemeralText() {
        let payloadText = String(ephemeralText.prefix(256))
        ephemeralText = ""
        guard !payloadText.isEmpty else { return }
        Task { await store.sendRemoteInput(["op": "text", "text": payloadText]) }
    }
}
