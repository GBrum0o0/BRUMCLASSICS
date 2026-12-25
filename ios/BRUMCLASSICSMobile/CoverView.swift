import SwiftUI
import UIKit

struct GameCoverView: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let game: Game
    var cornerRadius: CGFloat = 12
    var artworkOnly = false
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            LinearGradient(colors: [BrumTheme.elevated, BrumTheme.deepBackground], startPoint: .topLeading, endPoint: .bottomTrailing)
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .transition(.opacity)
            } else if !artworkOnly {
                VStack(spacing: 10) {
                    BrumLogo(compact: true).opacity(0.55)
                    Text(game.platform.uppercased()).font(.caption2.bold()).tracking(1.5).foregroundStyle(BrumTheme.muted)
                }
            }
            if !artworkOnly { VStack { HStack { Text(game.isClassic ? game.platform.uppercased() : game.store.uppercased()).font(.caption2.bold()).tracking(1.4).padding(8).foregroundStyle(.white); Spacer() }; Spacer() } }
        }
        .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: image != nil)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius))
        .overlay(RoundedRectangle(cornerRadius: cornerRadius).stroke(BrumTheme.line))
        .task(id: game.artworkPath) { image = await store.image(for: game) }
    }
}

struct GameTile: View {
    let game: Game
    var body: some View {
        Button { AppHaptics.select(); NotificationCenter.default.post(name: .openGame, object: game) } label: {
            VStack(alignment: .leading, spacing: 8) {
                GameCoverView(game: game).aspectRatio(0.72, contentMode: .fit)
                Text(game.title).font(.system(size: 15, weight: .bold)).foregroundStyle(BrumTheme.text).lineLimit(2).multilineTextAlignment(.leading)
                Text(game.statusLabel).font(.system(size: 10, weight: .bold)).tracking(0.7).foregroundStyle(game.wantToPlay ? BrumTheme.primary : BrumTheme.muted)
            }
        }.buttonStyle(BrumCardButtonStyle())
    }
}

enum AppHaptics {
    @MainActor private enum Generators {
        static let selection: UISelectionFeedbackGenerator = {
            let generator = UISelectionFeedbackGenerator()
            generator.prepare()
            return generator
        }()
        static let notification: UINotificationFeedbackGenerator = {
            let generator = UINotificationFeedbackGenerator()
            generator.prepare()
            return generator
        }()
        static var impacts: [UIImpactFeedbackGenerator.FeedbackStyle: UIImpactFeedbackGenerator] = [:]

        static func impact(for style: UIImpactFeedbackGenerator.FeedbackStyle) -> UIImpactFeedbackGenerator {
            if let cached = impacts[style] { return cached }
            let generator = UIImpactFeedbackGenerator(style: style)
            generator.prepare()
            impacts[style] = generator
            return generator
        }
    }

    static var isEmulationHapticsEnabled: Bool {
        let defaults = UserDefaults.standard
        if defaults.object(forKey: "BrumVirtualControlHapticsEnabled") == nil { return true }
        return defaults.bool(forKey: "BrumVirtualControlHapticsEnabled")
    }

    private static func performOnMain(_ block: @escaping @MainActor () -> Void) {
        if Thread.isMainThread {
            MainActor.assumeIsolated(block)
        } else {
            DispatchQueue.main.async {
                MainActor.assumeIsolated(block)
            }
        }
    }

    static func prepare() {
        performOnMain {
            Generators.selection.prepare()
            Generators.notification.prepare()
            _ = Generators.impact(for: .light)
            _ = Generators.impact(for: .medium)
        }
    }

    static func select() {
        performOnMain {
            Generators.selection.selectionChanged()
            Generators.selection.prepare()
        }
    }

    static func impact(_ style: UIImpactFeedbackGenerator.FeedbackStyle = .light) {
        performOnMain {
            let generator = Generators.impact(for: style)
            generator.impactOccurred()
            generator.prepare()
        }
    }

    static func success() {
        performOnMain {
            Generators.notification.notificationOccurred(.success)
            Generators.notification.prepare()
        }
    }

    static func warning() {
        performOnMain {
            Generators.notification.notificationOccurred(.warning)
            Generators.notification.prepare()
        }
    }

    static func error() {
        performOnMain {
            Generators.notification.notificationOccurred(.error)
            Generators.notification.prepare()
        }
    }
}

extension Notification.Name { static let openGame = Notification.Name("brum.open-game") }
