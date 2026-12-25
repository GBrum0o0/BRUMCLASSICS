import SwiftUI
import UIKit

enum BrumOverlayClientMetadata {
    static var userAgent: String {
        let version = (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
            .flatMap { $0.isEmpty ? nil : $0 } ?? "0.49.2"
        return "BRUMCLASSICSMobile/\(version)"
    }
}

struct BrumAchievementOverlayPayload: Equatable, Sendable {
    let eventID: String
    let achievementID: String
    let eyebrow: String
    let title: String
    let description: String
    let points: Int
    let pillText: String
    let badgeURL: URL?
    let pokedexNationalDexNumber: Int
    let isShinyDiscovery: Bool

    init(
        eventID: String = "",
        achievementID: String = "",
        eyebrow: String = "CONQUISTA DESBLOQUEADA",
        title: String,
        description: String = "",
        points: Int = 0,
        pillText: String = "",
        badgeURL: String? = nil,
        pokedexNationalDexNumber: Int = 0,
        isShinyDiscovery: Bool = false
    ) {
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanDesc = description.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanAchID = achievementID.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanEvt = eventID.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanEyebrow = eyebrow.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanPill = pillText.trimmingCharacters(in: .whitespacesAndNewlines)
        self.achievementID = cleanAchID
        self.eventID = cleanEvt.isEmpty ? (cleanAchID.isEmpty ? "title:\(cleanTitle.lowercased())" : "id:\(cleanAchID)") : cleanEvt
        self.eyebrow = cleanEyebrow.isEmpty ? "CONQUISTA DESBLOQUEADA" : cleanEyebrow
        self.title = cleanTitle.isEmpty ? "Conquista desbloqueada" : cleanTitle
        self.description = cleanDesc
        self.points = max(0, points)
        self.pillText = cleanPill
        self.badgeURL = Self.validatedBadgeURL(badgeURL)
        self.pokedexNationalDexNumber = max(0, pokedexNationalDexNumber)
        self.isShinyDiscovery = isShinyDiscovery
    }

    static func fromPokedexDiscovery(_ discovery: PokedexDiscoveryEvent) -> BrumAchievementOverlayPayload {
        let eyebrow = discovery.isShiny ? "✦ NOVO POKÉMON SHINY DESCOBERTO!" : "NOVO POKÉMON DESCOBERTO!"
        let desc = [discovery.gameTitle, discovery.subtitle]
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
        let pill = discovery.isShiny ? "✦ SHINY" : "#\(discovery.formattedNumber)"
        return BrumAchievementOverlayPayload(
            eventID: discovery.eventId,
            achievementID: "pokedex:\(discovery.nationalDexNumber):\(discovery.category)",
            eyebrow: eyebrow,
            title: discovery.headline,
            description: desc,
            points: 0,
            pillText: pill,
            badgeURL: nil,
            pokedexNationalDexNumber: discovery.nationalDexNumber,
            isShinyDiscovery: discovery.isShiny
        )
    }

    static func fromPokedexBridgeEvent(_ event: [String: Any]) -> BrumAchievementOverlayPayload? {
        guard (event["type"] as? String) == "pokedex_discovery" else { return nil }
        let disc = (event["discovery"] as? [String: Any]) ?? event
        let dex = (disc["nationalDexNumber"] as? NSNumber)?.intValue ?? 0
        guard (1...809).contains(dex) else { return nil }
        let isShiny = (disc["isShiny"] as? NSNumber)?.boolValue ?? ((disc["category"] as? String) == "shiny")
        let formatted = (disc["formattedNumber"] as? String) ?? String(format: "%03d", dex)
        let species = (disc["speciesName"] as? String) ?? "Pokémon #\(formatted)"
        let headline = (disc["headline"] as? String) ?? "\(formatted) — \(species)"
        let gameTitle = (disc["gameTitle"] as? String) ?? "BRUMCLASSICS+"
        let subtitle = (disc["subtitle"] as? String) ?? "Registrado na Pokédex Universal"
        let eventID = (disc["eventId"] as? String) ?? (event["eventId"] as? String) ?? "pokedex-discovery:primary:\(dex):\(isShiny ? "shiny" : "normal")"
        let eyebrow = isShiny ? "✦ NOVO POKÉMON SHINY DESCOBERTO!" : "NOVO POKÉMON DESCOBERTO!"
        let pill = isShiny ? "✦ SHINY" : "#\(formatted)"
        return BrumAchievementOverlayPayload(
            eventID: eventID,
            achievementID: "pokedex:\(dex):\(isShiny ? "shiny" : "normal")",
            eyebrow: eyebrow,
            title: headline,
            description: "\(gameTitle) · \(subtitle)",
            points: 0,
            pillText: pill,
            badgeURL: nil,
            pokedexNationalDexNumber: dex,
            isShinyDiscovery: isShiny
        )
    }

    static func validatedBadgeURL(_ raw: String?) -> URL? {
        guard let raw else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed),
              url.scheme?.lowercased() == "https",
              let host = url.host?.lowercased(),
              host == "media.retroachievements.org" || host == "i.retroachievements.org",
              url.path.hasPrefix("/Badge/") else {
            return nil
        }
        return url
    }

    static func fromBridgeEvent(_ event: [String: Any]) -> BrumAchievementOverlayPayload? {
        guard (event["type"] as? String) == "achievement_unlocked" else { return nil }
        let ach = (event["achievement"] as? [String: Any]) ?? event
        let title = (ach["title"] as? String) ?? ""
        guard !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        let id = (ach["id"] as? String) ?? (ach["achievementId"] as? String) ?? ""
        let gameID = (event["gameId"] as? String) ?? (ach["gameId"] as? String) ?? ""
        let eventID = (ach["eventId"] as? String) ?? (event["eventId"] as? String) ?? (id.isEmpty ? "" : "ra:\(gameID):\(id)")
        let desc = (ach["description"] as? String) ?? ""
        let pts = (ach["points"] as? NSNumber)?.intValue ?? 0
        let badge = (ach["badgeUrl"] as? String) ?? (ach["badge"] as? String)
        return BrumAchievementOverlayPayload(eventID: eventID, achievementID: id, title: title, description: desc, points: pts, badgeURL: badge)
    }
}

enum BrumCartridgeBrandMark {
    static func makeImage(size: CGSize, color: UIColor = UIColor(red: 0.616, green: 1.0, blue: 0.231, alpha: 1.0)) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = UIScreen.main.scale
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: size, format: format)
        return renderer.image { ctx in
            let cg = ctx.cgContext
            cg.saveGState()
            cg.scaleBy(x: size.width / 256.0, y: size.height / 256.0)
            cg.setFillColor(color.cgColor)

            // Exact paths from branding brand-mark.svg (256x256 viewBox).
            let outer = UIBezierPath()
            outer.move(to: CGPoint(x: 44, y: 38))
            outer.addLine(to: CGPoint(x: 212, y: 38))
            outer.addLine(to: CGPoint(x: 230, y: 56))
            outer.addLine(to: CGPoint(x: 230, y: 196))
            outer.addLine(to: CGPoint(x: 208, y: 218))
            outer.addLine(to: CGPoint(x: 48, y: 218))
            outer.addLine(to: CGPoint(x: 26, y: 196))
            outer.addLine(to: CGPoint(x: 26, y: 56))
            outer.close()

            let innerScreen = UIBezierPath()
            innerScreen.move(to: CGPoint(x: 52, y: 66))
            innerScreen.addLine(to: CGPoint(x: 204, y: 66))
            innerScreen.addLine(to: CGPoint(x: 216, y: 78))
            innerScreen.addLine(to: CGPoint(x: 216, y: 153))
            innerScreen.addLine(to: CGPoint(x: 204, y: 165))
            innerScreen.addLine(to: CGPoint(x: 52, y: 165))
            innerScreen.addLine(to: CGPoint(x: 40, y: 153))
            innerScreen.addLine(to: CGPoint(x: 40, y: 78))
            innerScreen.close()

            let pinSlot = UIBezierPath(rect: CGRect(x: 72, y: 182, width: 112, height: 36))

            outer.append(innerScreen)
            outer.append(pinSlot)
            outer.usesEvenOddFillRule = true
            outer.fill()

            for x in [83, 108, 133, 158] {
                UIBezierPath(rect: CGRect(x: x, y: 190, width: 16, height: 28)).fill()
            }
            cg.restoreGState()
        }
    }
}

final class BrumAchievementEventDeduper: @unchecked Sendable {
    static let shared = BrumAchievementEventDeduper()
    private let lock = NSLock()
    private var seenEventKeys: Set<String> = []
    private var seenOrder: [String] = []

    func markSeen(_ eventID: String) -> Bool {
        let key = eventID.lowercased()
        lock.lock()
        defer { lock.unlock() }
        guard !seenEventKeys.contains(key) else { return false }
        if seenOrder.count >= 512, let oldest = seenOrder.first {
            seenOrder.removeFirst()
            seenEventKeys.remove(oldest)
        }
        seenOrder.append(key)
        seenEventKeys.insert(key)
        return true
    }

    func resetForTesting() {
        lock.lock()
        defer { lock.unlock() }
        seenEventKeys.removeAll()
        seenOrder.removeAll()
    }
}

@MainActor
final class BrumAchievementOverlayCoordinator: ObservableObject {
    static let shared = BrumAchievementOverlayCoordinator()

    @Published private(set) var current: BrumAchievementOverlayPayload?
    private var queue: [BrumAchievementOverlayPayload] = []
    private var activeTask: Task<Void, Never>?

    func markSeen(_ eventID: String) -> Bool {
        BrumAchievementEventDeduper.shared.markSeen(eventID)
    }

    func enqueue(_ payload: BrumAchievementOverlayPayload) {
        guard markSeen(payload.eventID) else { return }
        queue.append(payload)
        pumpNext()
    }

    func enqueuePreferringActiveEmulator(_ payload: BrumAchievementOverlayPayload) {
        if BrumAchievementOverlayPresenter.presentOnActiveEmulatorIfAvailable(payload) {
            return
        }
        enqueue(payload)
    }

    func enqueuePreview(_ payload: BrumAchievementOverlayPayload) {
        let previewPayload = BrumAchievementOverlayPayload(
            eventID: "preview:\(UUID().uuidString)",
            achievementID: payload.achievementID,
            eyebrow: payload.eyebrow,
            title: payload.title,
            description: payload.description,
            points: payload.points,
            pillText: payload.pillText,
            badgeURL: payload.badgeURL?.absoluteString,
            pokedexNationalDexNumber: payload.pokedexNationalDexNumber,
            isShinyDiscovery: payload.isShinyDiscovery
        )
        enqueuePreferringActiveEmulator(previewPayload)
    }

    func resetForTesting() {
        activeTask?.cancel()
        activeTask = nil
        queue.removeAll()
        BrumAchievementEventDeduper.shared.resetForTesting()
        current = nil
    }

    private func pumpNext() {
        guard activeTask == nil, !queue.isEmpty else { return }
        let next = queue.removeFirst()
        current = next
        if AppHaptics.isEmulationHapticsEnabled {
            if next.isShinyDiscovery { AppHaptics.impact(.medium) }
            AppHaptics.success()
        }
        activeTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(4.2))
            guard !Task.isCancelled, let self else { return }
            self.current = nil
            self.activeTask = nil
            try? await Task.sleep(for: .milliseconds(160))
            guard !Task.isCancelled else { return }
            self.pumpNext()
        }
    }
}

/// Pure UIKit overlay host safe to attach over Objective-C++ OpenGL/CALayer surfaces without stealing focus or touch.
final class BrumAchievementCardView: UIView {
    private enum BadgePresentation {
        case brandMark
        case badgePhoto
        case pokedexSprite
    }

    private let backgroundGradient = CAGradientLayer()
    private let badgeRadialGradient = CAGradientLayer()
    private let topHairline = UIView()
    private let badgeContainer = UIView()
    private let badgeImageView = UIImageView()
    private let statusDot = UIView()
    private let eyebrowLabel = UILabel()
    private let titleLabel = UILabel()
    private let descriptionLabel = UILabel()
    private let pointsPill = UIView()
    private let pointsLabel = UILabel()
    private var badgeLoadTask: URLSessionDataTask?
    private var badgeWidthConstraint: NSLayoutConstraint?
    private var badgeHeightConstraint: NSLayoutConstraint?

    private static let gradStart = UIColor(red: 7 / 255.0, green: 10 / 255.0, blue: 10 / 255.0, alpha: 0.97)
    private static let gradEnd = UIColor(red: 14 / 255.0, green: 18 / 255.0, blue: 17 / 255.0, alpha: 0.95)
    private static let neonGreen = UIColor(red: 157 / 255.0, green: 255 / 255.0, blue: 59 / 255.0, alpha: 1.0)
    private static let shinyGold = UIColor(red: 255 / 255.0, green: 214 / 255.0, blue: 64 / 255.0, alpha: 1.0)
    private static let titleWhite = UIColor(red: 243 / 255.0, green: 245 / 255.0, blue: 244 / 255.0, alpha: 1.0)
    private static let mutedText = UIColor(red: 133 / 255.0, green: 141 / 255.0, blue: 135 / 255.0, alpha: 1.0)
    private static let pillTextColor = UIColor(red: 215 / 255.0, green: 223 / 255.0, blue: 212 / 255.0, alpha: 1.0)
    private static let badgeRadialInner = UIColor(red: 38 / 255.0, green: 51 / 255.0, blue: 31 / 255.0, alpha: 1.0)
    private static let badgeRadialOuter = UIColor(red: 10 / 255.0, green: 14 / 255.0, blue: 11 / 255.0, alpha: 1.0)
    private static let shinyRadialInner = UIColor(red: 54 / 255.0, green: 44 / 255.0, blue: 20 / 255.0, alpha: 1.0)
    private static let shinyRadialOuter = UIColor(red: 14 / 255.0, green: 12 / 255.0, blue: 8 / 255.0, alpha: 1.0)

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isAccessibilityElement = false

        backgroundColor = .clear
        layer.cornerRadius = 8
        layer.borderWidth = 1.0
        layer.borderColor = Self.neonGreen.withAlphaComponent(0.35).cgColor
        layer.masksToBounds = false
        layer.shadowColor = UIColor.black.cgColor
        layer.shadowOpacity = 0.62
        layer.shadowRadius = 18
        layer.shadowOffset = CGSize(width: 0, height: 8)

        let clip = UIView()
        clip.translatesAutoresizingMaskIntoConstraints = false
        clip.layer.cornerRadius = 8
        clip.clipsToBounds = true
        clip.isUserInteractionEnabled = false
        addSubview(clip)

        backgroundGradient.colors = [Self.gradStart.cgColor, Self.gradEnd.cgColor]
        backgroundGradient.startPoint = CGPoint(x: 0.0, y: 0.0)
        backgroundGradient.endPoint = CGPoint(x: 1.0, y: 0.45)
        clip.layer.insertSublayer(backgroundGradient, at: 0)

        topHairline.translatesAutoresizingMaskIntoConstraints = false
        topHairline.backgroundColor = UIColor.white.withAlphaComponent(0.05)
        topHairline.isUserInteractionEnabled = false
        clip.addSubview(topHairline)

        badgeContainer.translatesAutoresizingMaskIntoConstraints = false
        badgeContainer.layer.cornerRadius = 4
        badgeContainer.layer.borderWidth = 1.0
        badgeContainer.layer.borderColor = Self.neonGreen.withAlphaComponent(0.38).cgColor
        badgeContainer.clipsToBounds = true
        badgeRadialGradient.type = .radial
        badgeRadialGradient.colors = [Self.badgeRadialInner.cgColor, Self.badgeRadialOuter.cgColor]
        badgeRadialGradient.locations = [0.0, 0.72]
        badgeRadialGradient.startPoint = CGPoint(x: 0.5, y: 0.5)
        badgeRadialGradient.endPoint = CGPoint(x: 1.0, y: 1.0)
        badgeContainer.layer.insertSublayer(badgeRadialGradient, at: 0)
        clip.addSubview(badgeContainer)

        badgeImageView.translatesAutoresizingMaskIntoConstraints = false
        badgeContainer.addSubview(badgeImageView)

        statusDot.translatesAutoresizingMaskIntoConstraints = false
        statusDot.backgroundColor = Self.neonGreen
        statusDot.layer.cornerRadius = 3
        statusDot.layer.shadowColor = Self.neonGreen.cgColor
        statusDot.layer.shadowRadius = 5
        statusDot.layer.shadowOpacity = 0.95
        statusDot.layer.shadowOffset = .zero

        eyebrowLabel.translatesAutoresizingMaskIntoConstraints = false
        eyebrowLabel.font = .systemFont(ofSize: 9, weight: .heavy)
        eyebrowLabel.textColor = Self.neonGreen
        eyebrowLabel.lineBreakMode = .byTruncatingTail
        eyebrowLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)
        eyebrowLabel.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)

        pointsPill.translatesAutoresizingMaskIntoConstraints = false
        pointsPill.backgroundColor = Self.neonGreen.withAlphaComponent(0.11)
        pointsPill.layer.cornerRadius = 4
        pointsPill.layer.borderWidth = 0.5
        pointsPill.layer.borderColor = Self.neonGreen.withAlphaComponent(0.28).cgColor
        pointsPill.setContentHuggingPriority(.required, for: .horizontal)
        pointsPill.setContentCompressionResistancePriority(.required, for: .horizontal)

        pointsLabel.translatesAutoresizingMaskIntoConstraints = false
        pointsLabel.font = .systemFont(ofSize: 10, weight: .bold)
        pointsLabel.textColor = Self.pillTextColor
        pointsLabel.setContentHuggingPriority(.required, for: .horizontal)
        pointsLabel.setContentCompressionResistancePriority(.required, for: .horizontal)
        pointsPill.addSubview(pointsLabel)

        let eyebrowRow = UIStackView(arrangedSubviews: [statusDot, eyebrowLabel, pointsPill])
        eyebrowRow.translatesAutoresizingMaskIntoConstraints = false
        eyebrowRow.axis = .horizontal
        eyebrowRow.spacing = 7
        eyebrowRow.alignment = .center
        eyebrowRow.distribution = .fill

        titleLabel.translatesAutoresizingMaskIntoConstraints = false
        titleLabel.font = .systemFont(ofSize: 15, weight: .bold)
        titleLabel.textColor = Self.titleWhite
        titleLabel.numberOfLines = 2

        descriptionLabel.translatesAutoresizingMaskIntoConstraints = false
        descriptionLabel.font = .systemFont(ofSize: 11.5, weight: .regular)
        descriptionLabel.textColor = Self.mutedText
        descriptionLabel.numberOfLines = 2

        let textStack = UIStackView(arrangedSubviews: [eyebrowRow, titleLabel, descriptionLabel])
        textStack.translatesAutoresizingMaskIntoConstraints = false
        textStack.axis = .vertical
        textStack.spacing = 4
        textStack.alignment = .fill
        clip.addSubview(textStack)

        let bWidth = badgeImageView.widthAnchor.constraint(equalToConstant: 32)
        let bHeight = badgeImageView.heightAnchor.constraint(equalToConstant: 32)
        badgeWidthConstraint = bWidth
        badgeHeightConstraint = bHeight

        let preferredCompactHeight = heightAnchor.constraint(equalToConstant: 86)
        preferredCompactHeight.priority = .defaultLow

        NSLayoutConstraint.activate([
            heightAnchor.constraint(greaterThanOrEqualToConstant: 86),
            preferredCompactHeight,

            clip.topAnchor.constraint(equalTo: topAnchor),
            clip.bottomAnchor.constraint(equalTo: bottomAnchor),
            clip.leadingAnchor.constraint(equalTo: leadingAnchor),
            clip.trailingAnchor.constraint(equalTo: trailingAnchor),

            topHairline.topAnchor.constraint(equalTo: clip.topAnchor),
            topHairline.leadingAnchor.constraint(equalTo: clip.leadingAnchor),
            topHairline.trailingAnchor.constraint(equalTo: clip.trailingAnchor),
            topHairline.heightAnchor.constraint(equalToConstant: 1),

            badgeContainer.leadingAnchor.constraint(equalTo: clip.leadingAnchor, constant: 13),
            badgeContainer.centerYAnchor.constraint(equalTo: clip.centerYAnchor),
            badgeContainer.topAnchor.constraint(greaterThanOrEqualTo: clip.topAnchor, constant: 12),
            badgeContainer.bottomAnchor.constraint(lessThanOrEqualTo: clip.bottomAnchor, constant: -12),
            badgeContainer.widthAnchor.constraint(equalToConstant: 60),
            badgeContainer.heightAnchor.constraint(equalToConstant: 60),

            badgeImageView.centerXAnchor.constraint(equalTo: badgeContainer.centerXAnchor),
            badgeImageView.centerYAnchor.constraint(equalTo: badgeContainer.centerYAnchor),
            bWidth,
            bHeight,

            statusDot.widthAnchor.constraint(equalToConstant: 6),
            statusDot.heightAnchor.constraint(equalToConstant: 6),

            pointsLabel.topAnchor.constraint(equalTo: pointsPill.topAnchor, constant: 2.5),
            pointsLabel.bottomAnchor.constraint(equalTo: pointsPill.bottomAnchor, constant: -2.5),
            pointsLabel.leadingAnchor.constraint(equalTo: pointsPill.leadingAnchor, constant: 7),
            pointsLabel.trailingAnchor.constraint(equalTo: pointsPill.trailingAnchor, constant: -7),

            textStack.leadingAnchor.constraint(equalTo: badgeContainer.trailingAnchor, constant: 14),
            textStack.trailingAnchor.constraint(equalTo: clip.trailingAnchor, constant: -15),
            textStack.centerYAnchor.constraint(equalTo: clip.centerYAnchor),
            textStack.topAnchor.constraint(greaterThanOrEqualTo: clip.topAnchor, constant: 12),
            textStack.bottomAnchor.constraint(lessThanOrEqualTo: clip.bottomAnchor, constant: -12),
        ])

        applyBadgePresentation(.brandMark, accent: Self.neonGreen)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func layoutSubviews() {
        super.layoutSubviews()
        if let clip = badgeContainer.superview {
            backgroundGradient.frame = clip.bounds
        } else {
            backgroundGradient.frame = bounds
        }
        badgeRadialGradient.frame = badgeContainer.bounds
    }

    private func applyBadgePresentation(_ mode: BadgePresentation, accent: UIColor) {
        switch mode {
        case .brandMark:
            badgeWidthConstraint?.constant = 32
            badgeHeightConstraint?.constant = 32
            badgeImageView.contentMode = .scaleAspectFit
            badgeImageView.layer.shadowColor = accent.cgColor
            badgeImageView.layer.shadowRadius = 7
            badgeImageView.layer.shadowOpacity = 0.5
            badgeImageView.layer.shadowOffset = .zero
        case .badgePhoto:
            badgeWidthConstraint?.constant = 60
            badgeHeightConstraint?.constant = 60
            badgeImageView.contentMode = .scaleAspectFill
            badgeImageView.layer.shadowOpacity = 0
        case .pokedexSprite:
            badgeWidthConstraint?.constant = 52
            badgeHeightConstraint?.constant = 52
            badgeImageView.contentMode = .scaleAspectFit
            badgeImageView.layer.shadowOpacity = 0
        }
    }

    func configure(with payload: BrumAchievementOverlayPayload) {
        let activeAccent = payload.isShinyDiscovery ? Self.shinyGold : Self.neonGreen
        layer.borderColor = activeAccent.withAlphaComponent(payload.isShinyDiscovery ? 0.65 : 0.35).cgColor
        badgeContainer.layer.borderColor = activeAccent.withAlphaComponent(payload.isShinyDiscovery ? 0.70 : 0.38).cgColor
        badgeRadialGradient.colors = payload.isShinyDiscovery
            ? [Self.shinyRadialInner.cgColor, Self.shinyRadialOuter.cgColor]
            : [Self.badgeRadialInner.cgColor, Self.badgeRadialOuter.cgColor]

        statusDot.backgroundColor = activeAccent
        statusDot.layer.shadowColor = activeAccent.cgColor
        eyebrowLabel.attributedText = NSAttributedString(
            string: payload.eyebrow.uppercased(),
            attributes: [
                .font: UIFont.systemFont(ofSize: 9, weight: .heavy),
                .foregroundColor: activeAccent,
                .kern: 1.3
            ]
        )

        titleLabel.text = payload.title
        descriptionLabel.text = payload.description
        descriptionLabel.isHidden = payload.description.isEmpty

        if !payload.pillText.isEmpty {
            pointsLabel.text = payload.pillText
            pointsLabel.textColor = activeAccent
            pointsPill.backgroundColor = activeAccent.withAlphaComponent(0.14)
            pointsPill.layer.borderColor = activeAccent.withAlphaComponent(0.35).cgColor
            pointsPill.isHidden = false
        } else if payload.points > 0 {
            pointsLabel.text = "+\(payload.points) PTS"
            pointsLabel.textColor = Self.pillTextColor
            pointsPill.backgroundColor = Self.neonGreen.withAlphaComponent(0.11)
            pointsPill.layer.borderColor = Self.neonGreen.withAlphaComponent(0.28).cgColor
            pointsPill.isHidden = false
        } else {
            pointsPill.isHidden = true
        }

        badgeLoadTask?.cancel()
        badgeLoadTask = nil
        if payload.pokedexNationalDexNumber > 0 {
            let mode: PokedexSpriteRenderMode = payload.isShinyDiscovery ? .shiny : .normal
            applyBadgePresentation(.brandMark, accent: activeAccent)
            badgeImageView.image = BrumCartridgeBrandMark.makeImage(size: CGSize(width: 32, height: 32), color: activeAccent)
            accessibilityIdentifier = payload.eventID
            let currentEvent = payload.eventID
            badgeLoadTask = PokedexPixelSprite.load(for: payload.pokedexNationalDexNumber, mode: mode) { [weak self] image in
                guard let self, self.accessibilityIdentifier == currentEvent, let image else { return }
                self.applyBadgePresentation(.pokedexSprite, accent: activeAccent)
                self.badgeImageView.image = image
            }
            return
        }

        applyBadgePresentation(.brandMark, accent: activeAccent)
        badgeImageView.image = BrumCartridgeBrandMark.makeImage(size: CGSize(width: 32, height: 32), color: activeAccent)

        if let url = payload.badgeURL {
            var request = URLRequest(url: url, timeoutInterval: 8)
            request.setValue(BrumOverlayClientMetadata.userAgent, forHTTPHeaderField: "User-Agent")
            let currentEvent = payload.eventID
            badgeLoadTask = URLSession.shared.dataTask(with: request) { [weak self] data, response, _ in
                guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
                      let data, data.count <= 2 * 1024 * 1024, let image = UIImage(data: data) else {
                    return
                }
                DispatchQueue.main.async {
                    guard let self, self.accessibilityIdentifier == currentEvent else { return }
                    self.applyBadgePresentation(.badgePhoto, accent: activeAccent)
                    self.badgeImageView.image = image
                }
            }
            accessibilityIdentifier = payload.eventID
            badgeLoadTask?.resume()
        } else {
            accessibilityIdentifier = payload.eventID
        }
    }
}

/// Objective-C++ callable host presenter attached directly on BrumLibretroViewController or any UIViewController.
@objc public final class BrumAchievementOverlayPresenter: NSObject {
    @MainActor private static weak var activePresenter: BrumAchievementOverlayPresenter?
    private weak var hostView: UIView?
    private var card: BrumAchievementCardView?
    private var queue: [BrumAchievementOverlayPayload] = []
    private var dismissTimer: Timer?
    private var showing = false

    @objc public init(hostView: UIView) {
        self.hostView = hostView
        super.init()
        if Thread.isMainThread {
            MainActor.assumeIsolated {
                Self.activePresenter = self
            }
        } else {
            DispatchQueue.main.async { [weak self] in
                MainActor.assumeIsolated {
                    Self.activePresenter = self
                }
            }
        }
    }

    @MainActor
    static func presentOnActiveEmulatorIfAvailable(_ payload: BrumAchievementOverlayPayload) -> Bool {
        guard let presenter = activePresenter,
              let host = presenter.hostView,
              host.window != nil else {
            return false
        }
        presenter.enqueueOnMain(payload)
        return true
    }

    @objc public func enqueueUnlock(eventID: String,
                             achievementID: String,
                             title: String,
                             detail: String,
                             points: NSInteger,
                             badgeURL: String?) {
        let payload = BrumAchievementOverlayPayload(
            eventID: eventID,
            achievementID: achievementID,
            title: title,
            description: detail,
            points: points,
            badgeURL: badgeURL
        )
        DispatchQueue.main.async { [weak self] in
            self?.enqueueOnMain(payload)
        }
    }

    @objc public func invalidate() {
        DispatchQueue.main.async { [weak self] in
            MainActor.assumeIsolated {
                if let self, Self.activePresenter === self {
                    Self.activePresenter = nil
                }
            }
            self?.dismissTimer?.invalidate()
            self?.dismissTimer = nil
            self?.queue.removeAll()
            self?.card?.removeFromSuperview()
            self?.card = nil
            self?.showing = false
        }
    }

    private func enqueueOnMain(_ payload: BrumAchievementOverlayPayload) {
        guard BrumAchievementEventDeduper.shared.markSeen(payload.eventID) else { return }
        queue.append(payload)
        if !showing {
            showNext()
        }
    }

    private func showNext() {
        guard !showing, !queue.isEmpty, let container = hostView else { return }
        showing = true
        let next = queue.removeFirst()

        let cardView = self.card ?? {
            let v = BrumAchievementCardView()
            v.translatesAutoresizingMaskIntoConstraints = false
            v.layer.zPosition = 1000
            container.addSubview(v)
            let maxWidth = v.widthAnchor.constraint(lessThanOrEqualToConstant: 420)
            let preferredWidth = v.widthAnchor.constraint(equalTo: container.safeAreaLayoutGuide.widthAnchor, constant: -24)
            preferredWidth.priority = .defaultHigh
            NSLayoutConstraint.activate([
                v.topAnchor.constraint(equalTo: container.safeAreaLayoutGuide.topAnchor, constant: 12),
                v.trailingAnchor.constraint(lessThanOrEqualTo: container.safeAreaLayoutGuide.trailingAnchor, constant: -12),
                v.leadingAnchor.constraint(greaterThanOrEqualTo: container.safeAreaLayoutGuide.leadingAnchor, constant: 12),
                v.centerXAnchor.constraint(equalTo: container.safeAreaLayoutGuide.centerXAnchor),
                maxWidth,
                preferredWidth,
            ])
            self.card = v
            return v
        }()

        container.bringSubviewToFront(cardView)
        cardView.layer.zPosition = 1000
        cardView.configure(with: next)
        cardView.isHidden = false
        if AppHaptics.isEmulationHapticsEnabled {
            if next.isShinyDiscovery { AppHaptics.impact(.medium) }
            AppHaptics.success()
        }
        let reduceMotion = UIAccessibility.isReduceMotionEnabled
        cardView.alpha = 0
        cardView.transform = reduceMotion ? .identity : CGAffineTransform(translationX: 24, y: -4).scaledBy(x: 0.98, y: 0.98)

        if reduceMotion {
            UIView.animate(withDuration: 0.12, delay: 0, options: [.curveEaseOut, .allowUserInteraction]) {
                cardView.alpha = 1
                cardView.transform = .identity
            }
        } else {
            UIView.animate(withDuration: 0.36, delay: 0, usingSpringWithDamping: 0.86, initialSpringVelocity: 0.4, options: [.allowUserInteraction]) {
                cardView.alpha = 1
                cardView.transform = .identity
            }
        }

        dismissTimer?.invalidate()
        dismissTimer = Timer.scheduledTimer(withTimeInterval: 4.0, repeats: false) { [weak self] _ in
            self?.hideCurrent()
        }
    }

    private func hideCurrent() {
        guard let cardView = card else {
            showing = false
            return
        }
        let reduceMotion = UIAccessibility.isReduceMotionEnabled
        UIView.animate(withDuration: reduceMotion ? 0.12 : 0.26, delay: 0, options: [.curveEaseIn]) {
            cardView.alpha = 0
            if !reduceMotion {
                cardView.transform = CGAffineTransform(translationX: 20, y: -4).scaledBy(x: 0.985, y: 0.985)
            }
        } completion: { [weak self] _ in
            cardView.isHidden = true
            cardView.transform = .identity
            guard let self else { return }
            self.showing = false
            self.showNext()
        }
    }
}

struct BrumAchievementOverlayContainer: View {
    @ObservedObject var coordinator = BrumAchievementOverlayCoordinator.shared
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack {
            if let payload = coordinator.current {
                BrumAchievementSwiftCard(payload: payload)
                    .padding(.horizontal, 12)
                    .padding(.top, 10)
                    .transition(
                        reduceMotion
                            ? .opacity
                            : .asymmetric(
                                insertion: .move(edge: .trailing).combined(with: .opacity).combined(with: .scale(scale: 0.98)),
                                removal: .move(edge: .trailing).combined(with: .opacity)
                            )
                    )
            }
            Spacer()
        }
        .animation(
            reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.36, dampingFraction: 0.86),
            value: coordinator.current?.eventID
        )
        .allowsHitTesting(false)
    }
}

private struct BrumAchievementSwiftCard: View {
    let payload: BrumAchievementOverlayPayload
    @State private var badgeImage: UIImage?

    private static let gradStart = Color(red: 7 / 255.0, green: 10 / 255.0, blue: 10 / 255.0)
    private static let gradEnd = Color(red: 14 / 255.0, green: 18 / 255.0, blue: 17 / 255.0)
    private static let neonGreen = Color(red: 157 / 255.0, green: 255 / 255.0, blue: 59 / 255.0)
    private static let shinyGold = Color(red: 255 / 255.0, green: 214 / 255.0, blue: 64 / 255.0)
    private static let titleWhite = Color(red: 243 / 255.0, green: 245 / 255.0, blue: 244 / 255.0)
    private static let muted = Color(red: 133 / 255.0, green: 141 / 255.0, blue: 135 / 255.0)
    private static let pillText = Color(red: 215 / 255.0, green: 223 / 255.0, blue: 212 / 255.0)
    private static let badgeRadialInner = Color(red: 38 / 255.0, green: 51 / 255.0, blue: 31 / 255.0)
    private static let badgeRadialOuter = Color(red: 10 / 255.0, green: 14 / 255.0, blue: 11 / 255.0)
    private static let shinyRadialInner = Color(red: 54 / 255.0, green: 44 / 255.0, blue: 20 / 255.0)
    private static let shinyRadialOuter = Color(red: 14 / 255.0, green: 12 / 255.0, blue: 8 / 255.0)

    private var activeAccent: Color {
        payload.isShinyDiscovery ? Self.shinyGold : Self.neonGreen
    }

    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                RoundedRectangle(cornerRadius: 4)
                    .fill(
                        RadialGradient(
                            colors: payload.isShinyDiscovery
                                ? [Self.shinyRadialInner, Self.shinyRadialOuter]
                                : [Self.badgeRadialInner, Self.badgeRadialOuter],
                            center: .center,
                            startRadius: 2,
                            endRadius: 36
                        )
                    )
                if payload.pokedexNationalDexNumber > 0 {
                    let mode: PokedexSpriteRenderMode = payload.isShinyDiscovery ? .shiny : .normal
                    PokedexSpeciesImage(nationalDexNumber: payload.pokedexNationalDexNumber, mode: mode)
                        .padding(4)
                } else if let badgeImage {
                    Image(uiImage: badgeImage)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 60, height: 60)
                        .clipped()
                } else {
                    Image(uiImage: BrumCartridgeBrandMark.makeImage(
                        size: CGSize(width: 32, height: 32),
                        color: payload.isShinyDiscovery ? UIColor(red: 1.0, green: 0.84, blue: 0.25, alpha: 1.0) : UIColor(red: 157 / 255.0, green: 255 / 255.0, blue: 59 / 255.0, alpha: 1.0)
                    ))
                    .resizable()
                    .scaledToFit()
                    .frame(width: 32, height: 32)
                    .shadow(color: activeAccent.opacity(0.45), radius: 7)
                }
            }
            .frame(width: 60, height: 60)
            .clipShape(RoundedRectangle(cornerRadius: 4))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(activeAccent.opacity(payload.isShinyDiscovery ? 0.70 : 0.38), lineWidth: 1))

            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 7) {
                    Circle()
                        .fill(activeAccent)
                        .frame(width: 6, height: 6)
                        .shadow(color: activeAccent, radius: 5)
                    Text(payload.eyebrow.uppercased())
                        .font(.system(size: 9, weight: .heavy))
                        .tracking(1.3)
                        .foregroundStyle(activeAccent)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    if !payload.pillText.isEmpty {
                        Text(payload.pillText)
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(activeAccent)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2.5)
                            .background(activeAccent.opacity(0.14), in: RoundedRectangle(cornerRadius: 4))
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(activeAccent.opacity(0.35), lineWidth: 0.5))
                    } else if payload.points > 0 {
                        Text("+\(payload.points) PTS")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(Self.pillText)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2.5)
                            .background(Self.neonGreen.opacity(0.11), in: RoundedRectangle(cornerRadius: 4))
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Self.neonGreen.opacity(0.28), lineWidth: 0.5))
                    }
                }
                Text(payload.title)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(Self.titleWhite)
                    .lineLimit(2)
                if !payload.description.isEmpty {
                    Text(payload.description)
                        .font(.system(size: 11.5))
                        .foregroundStyle(Self.muted)
                        .lineLimit(2)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .frame(maxWidth: 420, minHeight: 86, alignment: .leading)
        .background(
            LinearGradient(
                colors: [Self.gradStart.opacity(0.97), Self.gradEnd.opacity(0.95)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            in: RoundedRectangle(cornerRadius: 8)
        )
        .overlay(alignment: .top) {
            Rectangle()
                .fill(Color.white.opacity(0.05))
                .frame(height: 1)
                .clipShape(RoundedRectangle(cornerRadius: 8))
        }
        .clipShape(RoundedRectangle(cornerRadius: 8))
        .overlay(
            RoundedRectangle(cornerRadius: 8)
                .stroke(activeAccent.opacity(payload.isShinyDiscovery ? 0.65 : 0.34), lineWidth: 1)
        )
        .shadow(color: .black.opacity(0.62), radius: 18, y: 8)
        .task(id: payload.eventID) {
            badgeImage = nil
            guard let url = payload.badgeURL else { return }
            var req = URLRequest(url: url, timeoutInterval: 8)
            req.setValue(BrumOverlayClientMetadata.userAgent, forHTTPHeaderField: "User-Agent")
            if let (data, resp) = try? await URLSession.shared.data(for: req),
               let http = resp as? HTTPURLResponse,
               (200..<300).contains(http.statusCode),
               data.count <= 2 * 1024 * 1024,
               let loaded = UIImage(data: data) {
                badgeImage = loaded
            }
        }
    }
}
