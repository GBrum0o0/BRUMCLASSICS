import SwiftUI
import UIKit

@main
struct BRUMCLASSICSMobileApp: App {
    @UIApplicationDelegateAdaptor(BrumOrientationDelegate.self) private var appDelegate
    @StateObject private var store = AppStore()
    @StateObject private var pocket = PocketClassicsStore()
    @Environment(\.scenePhase) private var scenePhase
    @State private var showLaunchReveal = true

    var body: some Scene {
        WindowGroup {
            ZStack {
                RootView()
                    .environmentObject(store)
                    .environmentObject(pocket)
                    .task {
                        AppHaptics.prepare()
                        await pocket.restore()
                        await pocket.sync(launcher: store)
                    }
                BrumAchievementOverlayContainer()
                if showLaunchReveal {
                    BrumLaunchRevealOverlay {
                        showLaunchReveal = false
                    }
                }
            }
            .preferredColorScheme(.dark)
                .tint(BrumTheme.primary)
                .onOpenURL { url in
                    Task {
                        if url.scheme?.lowercased() == "brumclassics", url.host?.lowercased() == "retroarch" {
                            await pocket.receiveRetroArchLibrary(url, launcher: store)
                        } else if url.scheme?.lowercased() == "murb" {
                            if let payload = MurbPairingPayload.parse(url, allowLoopback: false) {
                                MyBrumControlStore().remember(payload)
                            }
                        } else {
                            await store.pair(from: url)
                        }
                    }
                }
                .onChange(of: store.connection) { connection in
                    if connection == .online && !store.isGameplayActive {
                        Task {
                            await pocket.restorePspSaveQueue(launcher: store, force: true)
                            await pocket.sync(launcher: store)
                        }
                    }
                }
                .onReceive(NotificationCenter.default.publisher(for: .brumLanSaveSynced)) { note in
                    Task {
                        await pocket.handleLanSaveSyncedEvent(note.userInfo, launcher: store)
                    }
                }
                .task(id: scenePhase) {
                    guard scenePhase == .active else { return }
                    while !Task.isCancelled {
                        do { try await Task.sleep(nanoseconds: 30_000_000_000) } catch { return }
                        guard !store.isGameplayActive else { continue }
                        await pocket.syncAllPendingSaves(launcher: store)
                        await pocket.syncHours(launcher: store)
                    }
                }
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
                        guard !store.isGameplayActive else { return }
                        Task {
                            async let updateTask: Void = store.checkForPersonalUpdate()
                            await store.resume()
                            await pocket.restore()
                            await pocket.finishPlaySession(launcher: store)
                            await pocket.refreshROMFolder()
                            await pocket.restorePspSaveQueue(launcher: store, force: true)
                            await pocket.sync(launcher: store)
                            await updateTask
                        }
                    } else if phase == .inactive {
                        // This transition occurs before iOS suspends the process,
                        // so the persisted start time is not lost on app handoff.
                        Task { await pocket.notePlaySessionBackgrounded() }
                    } else if phase == .background {
                        store.suspend()
                    }
                }
        }
    }
}

private struct BrumLaunchRevealOverlay: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let onFinished: () -> Void
    @State private var logoScale: CGFloat = 0.94
    @State private var overlayOpacity: Double = 1

    var body: some View {
        ZStack {
            BrumTheme.deepBackground.ignoresSafeArea()
            BrumLogo()
                .scaleEffect(reduceMotion ? 1.0 : logoScale)
        }
        .opacity(overlayOpacity)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task {
            if reduceMotion {
                try? await Task.sleep(nanoseconds: 20_000_000)
                withAnimation(.easeOut(duration: 0.12)) {
                    overlayOpacity = 0
                }
                try? await Task.sleep(nanoseconds: 130_000_000)
            } else {
                withAnimation(.spring(response: 0.22, dampingFraction: 0.84)) {
                    logoScale = 1.0
                }
                try? await Task.sleep(nanoseconds: 180_000_000)
                withAnimation(.easeOut(duration: 0.17)) {
                    overlayOpacity = 0
                }
                try? await Task.sleep(nanoseconds: 180_000_000)
            }
            onFinished()
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var pocket: PocketClassicsStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var selection = 0
    @State private var mountedTabs: Set<Int> = [0]

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                if selection == 2 {
                    NavigationStack { GamingModeView(selection: $selection) }
                        .transition(.opacity)
                        .zIndex(2)
                } else {
                    ZStack {
                        if mountedTabs.contains(0) {
                            NavigationStack { HomeView(selection: $selection) }
                                .opacity(selection == 0 ? 1 : 0)
                                .allowsHitTesting(selection == 0)
                                .accessibilityHidden(selection != 0)
                                .zIndex(selection == 0 ? 1 : 0)
                        }
                        if mountedTabs.contains(1) {
                            NavigationStack { LibraryView() }
                                .opacity(selection == 1 ? 1 : 0)
                                .allowsHitTesting(selection == 1)
                                .accessibilityHidden(selection != 1)
                                .zIndex(selection == 1 ? 1 : 0)
                        }
                        if mountedTabs.contains(3) {
                            NavigationStack { AchievementsView() }
                                .opacity(selection == 3 ? 1 : 0)
                                .allowsHitTesting(selection == 3)
                                .accessibilityHidden(selection != 3)
                                .zIndex(selection == 3 ? 1 : 0)
                        }
                        if mountedTabs.contains(4) {
                            NavigationStack { CompanionView() }
                                .opacity(selection == 4 ? 1 : 0)
                                .allowsHitTesting(selection == 4)
                                .accessibilityHidden(selection != 4)
                                .zIndex(selection == 4 ? 1 : 0)
                        }
                    }
                    .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .animation(reduceMotion ? .easeOut(duration: 0.12) : .easeInOut(duration: 0.18), value: selection)

            if selection != 2 {
                GamingTabBar(selection: $selection)
                    .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.30, dampingFraction: 0.86), value: selection == 2)
        .onChange(of: selection) { next in
            if next != 2 {
                mountedTabs.insert(next)
            }
        }
        .background(BrumTheme.background.ignoresSafeArea())
        .sheet(item: $store.selectedGame) { GameDetailView(game: $0) }
        .alert("BRUMCLASSICS+", isPresented: Binding(get: { store.message != nil }, set: { if !$0 { store.message = nil } })) { Button("OK") { store.message = nil } } message: { Text(store.message ?? "") }
        .alert("CLASSICS", isPresented: Binding(get: { pocket.message != nil }, set: { if !$0 { pocket.message = nil } })) { Button("OK") { pocket.message = nil } } message: { Text(pocket.message ?? "") }
    }
}

private struct GamingTabBar: View {
    @Binding var selection: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var tabIndicatorNamespace

    var body: some View {
        HStack(spacing: 0) {
            tab(0, "Início", "house.fill")
            tab(1, "Biblioteca", "rectangle.grid.2x2.fill")
            Button {
                AppHaptics.impact(.medium)
                withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.30, dampingFraction: 0.86)) {
                    selection = 2
                }
            } label: {
                VStack(spacing: 4) {
                    ZStack {
                        Circle().fill(BrumTheme.primary)
                            .shadow(color: BrumTheme.primary.opacity(0.24), radius: 8)
                        Image(systemName: "play.fill").font(.system(size: 20, weight: .black)).foregroundStyle(Color.black).offset(x: 1)
                    }.frame(width: 58, height: 58)
                    Text("JOGAR").font(.system(size: 9, weight: .black)).tracking(1).foregroundStyle(BrumTheme.primary)
                }.offset(y: -14).frame(maxWidth: .infinity)
            }
            .buttonStyle(BrumPressButtonStyle(pressedScale: 0.94, pressedOpacity: 0.90))
            .accessibilityLabel("Abrir Gaming Mode")
            .accessibilityIdentifier("gaming-mode-tab")
            tab(3, "Conquistas", "trophy.fill")
            tab(4, "Companion", "note.text")
        }
        .padding(.horizontal, 8).padding(.top, 9).padding(.bottom, 7)
        .background(BrumTheme.deepBackground.ignoresSafeArea(edges: .bottom).overlay(alignment: .top) { Rectangle().fill(BrumTheme.line).frame(height: 1) })
    }

    private func tab(_ value: Int, _ title: String, _ icon: String) -> some View {
        let isSelected = selection == value
        return Button {
            guard selection != value else { return }
            AppHaptics.select()
            withAnimation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.82)) {
                selection = value
            }
        } label: {
            VStack(spacing: 5) {
                Capsule()
                    .fill(isSelected ? BrumTheme.primary : Color.clear)
                    .frame(width: 24, height: 2.5)
                    .matchedGeometryEffect(id: isSelected ? "activeTabIndicator" : "inactiveTab-\(value)", in: tabIndicatorNamespace)
                Image(systemName: icon).font(.system(size: 17, weight: .bold))
                Text(title.uppercased()).font(.system(size: 8, weight: .bold)).lineLimit(1).minimumScaleFactor(0.7)
            }
            .foregroundStyle(isSelected ? BrumTheme.text : BrumTheme.muted)
            .frame(maxWidth: .infinity).frame(height: 50)
        }
        .buttonStyle(BrumPressButtonStyle(pressedScale: 0.95, pressedOpacity: 0.88))
        .accessibilityLabel(Text(title))
        .accessibilityIdentifier("main-tab-\(value)")
    }
}

// Geometry requests choose an orientation; the delegate mask keeps that policy
// in force when the device moves again or UIKit presents another controller.
@MainActor final class BrumOrientationDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        GamingOrientation.allowedOrientations
    }
}
