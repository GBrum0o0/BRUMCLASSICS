import SwiftUI

enum BrumTheme {
    static let background = Color(red: 0.035, green: 0.039, blue: 0.047)
    static let deepBackground = Color(red: 0.012, green: 0.016, blue: 0.020)
    static let surface = Color(red: 0.067, green: 0.075, blue: 0.090)
    static let elevated = Color(red: 0.090, green: 0.102, blue: 0.122)
    static let primary = Color(red: 0.616, green: 1.000, blue: 0.231)
    static let text = Color(red: 0.961, green: 0.965, blue: 0.973)
    static let muted = Color(red: 0.459, green: 0.482, blue: 0.525)
    static let line = Color.white.opacity(0.11)
}

struct BrumLogo: View {
    var compact = false
    var body: some View {
        HStack(spacing: 8) {
            ZStack {
                RoundedRectangle(cornerRadius: 4).stroke(BrumTheme.primary, lineWidth: 3)
                Rectangle().fill(BrumTheme.primary).frame(height: 4).offset(y: 13)
                HStack(spacing: 3) { ForEach(0..<4, id: \.self) { _ in Rectangle().fill(BrumTheme.primary).frame(width: 3, height: 6) } }.offset(y: 18)
            }.frame(width: 34, height: 28)
            if !compact {
                Text("BRUMCLASSICS+")
                    .font(.system(size: 16, weight: .black, design: .rounded))
                    .tracking(1.1)
                    .foregroundStyle(BrumTheme.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.55)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("BRUMCLASSICS+")
    }
}

struct BrumSectionLabel: View {
    let text: String
    var body: some View { Text(text.uppercased()).font(.system(size: 11, weight: .bold)).tracking(1.8).foregroundStyle(BrumTheme.muted) }
}

struct BrumCard<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View { content.padding(16).background(BrumTheme.surface).overlay(RoundedRectangle(cornerRadius: 14).stroke(BrumTheme.line)).clipShape(RoundedRectangle(cornerRadius: 14)) }
}

struct BrumPressButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var pressedScale: CGFloat = 0.97
    var pressedOpacity: Double = 0.92

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? pressedScale : 1)
            .opacity(configuration.isPressed ? pressedOpacity : 1)
            .animation(reduceMotion ? .easeOut(duration: 0.08) : .spring(response: 0.22, dampingFraction: 0.78), value: configuration.isPressed)
    }
}

struct BrumCardButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var pressedScale: CGFloat = 0.97
    var pressedOpacity: Double = 0.92

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(Rectangle())
            .scaleEffect(configuration.isPressed && !reduceMotion ? pressedScale : 1)
            .opacity(configuration.isPressed ? pressedOpacity : 1)
            .animation(reduceMotion ? .easeOut(duration: 0.08) : .spring(response: 0.22, dampingFraction: 0.78), value: configuration.isPressed)
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 13, weight: .black))
            .tracking(1)
            .foregroundStyle(Color.black)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 14)
            .background(BrumTheme.primary.opacity(configuration.isPressed ? 0.78 : (isEnabled ? 1 : 0.45)))
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.92 : 1)
            .animation(reduceMotion ? .easeOut(duration: 0.08) : .spring(response: 0.22, dampingFraction: 0.78), value: configuration.isPressed)
    }
}

struct SecondaryButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 13, weight: .bold))
            .tracking(0.8)
            .foregroundStyle(BrumTheme.text)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 12)
            .background(configuration.isPressed ? BrumTheme.elevated : BrumTheme.surface)
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(BrumTheme.line))
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.92 : (isEnabled ? 1 : 0.55))
            .animation(reduceMotion ? .easeOut(duration: 0.08) : .spring(response: 0.22, dampingFraction: 0.78), value: configuration.isPressed)
    }
}
