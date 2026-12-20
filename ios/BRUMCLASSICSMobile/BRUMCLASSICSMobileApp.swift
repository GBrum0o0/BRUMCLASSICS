import SwiftUI
import UIKit

@main
struct BRUMCLASSICSMobileApp: App {
    @UIApplicationDelegateAdaptor(BrumOrientationDelegate.self) private var appDelegate
    @StateObject private var store = AppStore()
    @StateObject private var pocket = PocketClassicsStore()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ZStack {
                RootView()
                    .environmentObject(store)
                    .environmentObject(pocket)
                    .task { await pocket.restore(); await pocket.sync(launcher: store) }
                BrumAchievementOverlayContainer()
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
                    if connection == .online {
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
                        await pocket.syncAllPendingSaves(launcher: store)
                        await pocket.syncHours(launcher: store)
                    }
                }
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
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

struct RootView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var pocket: PocketClassicsStore
    @State private var selection = 0

    var body: some View {
        VStack(spacing: 0) {
            Group {
                switch selection {
                case 1: NavigationStack { LibraryView() }
                case 2: NavigationStack { GamingModeView(selection: $selection) }
                case 3: NavigationStack { AchievementsView() }
                case 4: NavigationStack { CompanionView() }
                default: NavigationStack { HomeView(selection: $selection) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            if selection != 2 {
                GamingTabBar(selection: $selection)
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

    var body: some View {
        HStack(spacing: 0) {
            tab(0, "Início", "house.fill")
            tab(1, "Biblioteca", "rectangle.grid.2x2.fill")
            Button { selection = 2 } label: {
                VStack(spacing: 4) {
                    ZStack {
                        Circle().fill(BrumTheme.primary)
                            .shadow(color: BrumTheme.primary.opacity(selection == 2 ? 0.48 : 0.22), radius: selection == 2 ? 14 : 8)
                        Image(systemName: "play.fill").font(.system(size: 20, weight: .black)).foregroundStyle(Color.black).offset(x: 1)
                    }.frame(width: 58, height: 58).scaleEffect(selection == 2 ? 1.08 : 1)
                    Text("JOGAR").font(.system(size: 9, weight: .black)).tracking(1).foregroundStyle(BrumTheme.primary)
                }.offset(y: -14).frame(maxWidth: .infinity)
            }.buttonStyle(.plain).accessibilityLabel("Abrir Gaming Mode").accessibilityIdentifier("gaming-mode-tab")
            tab(3, "Conquistas", "trophy.fill")
            tab(4, "Companion", "note.text")
        }
        .padding(.horizontal, 8).padding(.top, 9).padding(.bottom, 7)
        .background(BrumTheme.deepBackground.ignoresSafeArea(edges: .bottom).overlay(alignment: .top) { Rectangle().fill(BrumTheme.line).frame(height: 1) })
    }

    private func tab(_ value: Int, _ title: String, _ icon: String) -> some View {
        Button { selection = value } label: {
            VStack(spacing: 5) {
                Image(systemName: icon).font(.system(size: 17, weight: .bold))
                Text(title.uppercased()).font(.system(size: 8, weight: .bold)).lineLimit(1).minimumScaleFactor(0.7)
            }
            .foregroundStyle(selection == value ? BrumTheme.text : BrumTheme.muted)
            .frame(maxWidth: .infinity).frame(height: 50)
        }
        .buttonStyle(.plain)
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
