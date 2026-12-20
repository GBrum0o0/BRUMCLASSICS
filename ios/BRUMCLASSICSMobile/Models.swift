import Foundation

struct LibrarySnapshot: Codable, Equatable {
    var protocolVersion: Int
    var revision: Int
    var generatedAt: String
    var games: [Game]
    var collections: [GameCollection]
    var activity: [ActivityItem]
    var companion: CompanionState?
    var performance: PerformanceState?
    var notifications: MobileNotificationSnapshot?
    var experience: MobileExperience?
    var launcher: LauncherCapabilities? = nil
    var capabilities: SnapshotCapabilities? = nil
    var libraryAuthoritativeEmpty: Bool? = nil
    var hasMore: Bool? = nil
    var nextCursor: String? = nil

    static let empty = LibrarySnapshot(protocolVersion: 10, revision: 0, generatedAt: "", games: [], collections: [], activity: [], companion: nil, performance: nil, notifications: nil, experience: nil)
}

struct LauncherCapabilities: Codable, Equatable {
    let companionSwitchVersion: Int?
}

struct SnapshotCapabilities: Codable, Equatable {
    let compactSnapshot: Bool?
    let paginatedLibrary: Bool?
    let companionSwitchVersion: Int?
    let snapshotVersion: Int?
    let onDemandGameAchievements: Bool?
    let profileLockStatus: Bool?
    let remoteTrackpad: Bool?
    let remoteInputEnabled: Bool?
}

struct MobileExperience: Codable, Equatable {
    let streaming: StreamingStatus?
}

struct StreamingStatus: Codable, Equatable {
    struct Host: Codable, Equatable { let installed: Bool; let running: Bool; let dashboardURL: String }
    struct Network: Codable, Equatable {
        let localReady: Bool
        let remoteReady: Bool
        let localAddresses: [String]
        let remoteAddress: String
        let preference: String
    }
    struct Client: Codable, Equatable {
        let name: String
        let androidPackage: String
        let androidStoreURL: String
        let iosScheme: String
        let iosStoreURL: String
        let integrated: Bool
    }
    let available: Bool
    let state: String
    let provider: String
    let host: Host
    let network: Network
    let client: Client
    let quality: String
    let message: String
}

struct StreamingSession: Codable, Equatable {
    let id: String
    let state: String
    let gameId: String
    let gameTitle: String
    let createdAt: String
    let expiresAt: String
    let network: String
    let hosts: [String]
    let client: StreamingStatus.Client
    let quality: String
}

struct MobileNotificationSnapshot: Codable, Equatable {
    var entries: [MobileNotification]
    var unread: Int
    var total: Int

    static let empty = MobileNotificationSnapshot(entries: [], unread: 0, total: 0)
}

struct MobileNotification: Codable, Identifiable, Equatable {
    let id: String
    let category: String
    let title: String
    let message: String
    let gameId: String
    let gameTitle: String
    let createdAt: String
    var readAt: String
    let action: String
    let severity: String

    var isRead: Bool { !readAt.isEmpty }
}

struct GameCollection: Codable, Identifiable, Equatable { let id: String; let name: String }

struct ActivityItem: Codable, Identifiable, Equatable {
    var id: String { "\(type ?? "activity"):\(timestamp ?? createdAt ?? ""):\(gameId ?? "")" }
    let type: String?
    let timestamp: String?
    let createdAt: String?
    let gameId: String?
    let gameTitle: String?
}

struct Game: Codable, Identifiable, Hashable {
    struct Achievement: Codable, Identifiable, Hashable {
        let id: String
        let title: String
        let description: String
        let points: Int
        let unlocked: Bool
        let hardcore: Bool?
        let unlockedAt: String
        let badgeUrl: String?
        let manual: Bool?
    }
    struct Notes: Codable, Hashable {
        var whereStopped: String
        var objectives: String
        var tips: String
        var commands: String
        var revision: Int
        var updatedAt: String
        static let empty = Notes(whereStopped: "", objectives: "", tips: "", commands: "", revision: 0, updatedAt: "")
        var hasContent: Bool { [whereStopped, objectives, tips, commands].contains { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty } }
    }

    let id: String
    let title: String
    let description: String
    let category: String
    let platform: String
    let store: String
    let genre: String
    let collectionId: String
    let sizeBytes: Int64
    let playtimeMinutes: Double?
    let playtimeAvailable: Bool
    let achievementsCollected: Int?
    let achievementsTotal: Int?
    let achievementsAvailable: Bool
    let manualAchievementAllowed: Bool?
    let achievementCatalogSource: String?
    let achievementCatalogTitle: String?
    let achievements: [Achievement]
    let storyCompleted: Bool
    var favorite: Bool
    var wantToPlay: Bool
    let libraryStateRevision: Int
    var notes: Notes
    let installed: Bool
    let integrityStatus: String
    var lastPlayedAt: String
    let artworkPath: String

    var isClassic: Bool { category == "classic" }
    var allowsManualAchievements: Bool { manualAchievementAllowed == true }
    var achievementCatalogLabel: String {
        achievementCatalogSource == "steam" ? "CATÁLOGO STEAM · PROGRESSO MANUAL" : "PROGRESSO MANUAL"
    }
    var achievementProgress: Int { guard let total = achievementsTotal, total > 0 else { return 0 }; return min(100, Int((Double(achievementsCollected ?? 0) / Double(total)) * 100)) }
    var playtimeLabel: String { guard playtimeAvailable, let raw = playtimeMinutes, raw.isFinite, raw >= 0, raw < Double(Int.max) else { return "INDISPONÍVEL" }; let value = Int(raw); return value >= 60 ? "\(value / 60) h \(value % 60) min" : "\(value) min" }
    var statusLabel: String { if storyCompleted { return "HISTÓRIA COMPLETADA" }; if wantToPlay { return "QUERO JOGAR" }; if (playtimeMinutes ?? 0) > 0 { return "JOGANDO" }; return installed ? "INSTALADO" : "NÃO INSTALADO" }
}

struct CompanionState: Codable, Equatable { let active: Bool; let gameId: String; let startedAt: String; let state: String }

struct PerformanceState: Codable, Equatable {
    struct CPU: Codable, Equatable { let available: Bool; let usagePercent: Double?; let temperatureC: Double?; var temperatureReason: String? }
    struct GPU: Codable, Equatable { let available: Bool; let name: String; let usagePercent: Double?; let temperatureC: Double?; let memoryUsedBytes: Double?; let memoryTotalBytes: Double?; var reason: String? }
    struct Memory: Codable, Equatable { let available: Bool; let usedBytes: Double?; let totalBytes: Double? }
    struct FPS: Codable, Equatable { let available: Bool; let value: Double?; var reason: String? }
    struct ProcessMetrics: Codable, Equatable { let available: Bool; let cpuPercent: Double?; let ramBytes: Double? }
    let active: Bool
    let gameId: String
    let sampledAt: String
    let sessionSeconds: Double
    let cpu: CPU
    let gpu: GPU
    let memory: Memory
    let fps: FPS
    var process: ProcessMetrics?

    func isLive(gameID: String?, connected: Bool, receivedUptime: TimeInterval?, nowUptime: TimeInterval) -> Bool {
        guard connected, active, !gameId.isEmpty, gameId == gameID, let receivedUptime else { return false }
        let age = nowUptime - receivedUptime
        return age >= 0 && age < 20
    }

    static func reasonLabel(_ code: String?) -> String {
        switch code {
        case "PRESENTMON_NOT_INSTALLED": return "Ative FPS com PresentMon em Configurações → MÓVEL no computador."
        case "PROCESS_NOT_IDENTIFIED", "PROCESS_NOT_FOUND": return "O processo do jogo ainda não foi identificado pelo launcher."
        case "FPS_NO_PRESENTS", "FPS_CAPTURE_EMPTY": return "Aguardando quadros do jogo para medir o FPS."
        case "FPS_CAPTURE_TIMEOUT", "FPS_CAPTURE_FAILED", "FPS_METRIC_UNAVAILABLE": return "O coletor de FPS não retornou uma medição válida."
        case "CPU_TEMPERATURE_UNAVAILABLE": return "O computador não forneceu um sensor de temperatura da CPU."
        case "GPU_COUNTERS_UNAVAILABLE", "NVIDIA_SMI_UNAVAILABLE", "GPU_NOT_FOUND", "GPU_PROVIDER_UNSUPPORTED": return "O computador não forneceu as métricas da GPU."
        default: return "Esta medição ainda não foi fornecida pelo computador."
        }
    }

    func isFresh(gameID: String?, connected: Bool, now: Date = Date()) -> Bool {
        guard connected, active, !gameId.isEmpty, gameId == gameID else { return false }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let sampled = formatter.date(from: sampledAt) ?? ISO8601DateFormatter().date(from: sampledAt)
        guard let sampled else { return false }
        let age = now.timeIntervalSince(sampled)
        return age >= -30 && age < 20
    }
}

enum BCardLaunchMode {
    static func validated(_ value: String, classic: Bool) -> String {
        classic && ["new", "continue-auto", "continue-manual"].contains(value) ? value : "new"
    }
}

struct BrumMoment: Codable, Identifiable, Equatable {
    let id: UUID
    let gameID: String
    let gameTitle: String
    let capturedAt: String
    let imageFile: String
    var location: String
    var note: String
    var category: String
    var favorite: Bool
}

struct PairingPayload: Equatable {
    let host: String
    let alternateHosts: [String]
    let port: Int
    let code: String
    let pin: String

    init?(url: URL) {
        guard url.scheme?.lowercased() == "brumclassics", url.host?.lowercased() == "pair",
              let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let host = components.queryItems?.first(where: { $0.name == "host" })?.value,
              let code = components.queryItems?.first(where: { $0.name == "code" })?.value,
              let pin = components.queryItems?.first(where: { $0.name == "pin" })?.value,
              code.range(of: #"^\d{6}$"#, options: .regularExpression) != nil else { return nil }
        self.host = host
        self.alternateHosts = components.queryItems?.filter { $0.name == "alt" }.compactMap(\.value).filter { !$0.isEmpty && $0 != host } ?? []
        self.port = Int(components.queryItems?.first(where: { $0.name == "port" })?.value ?? "46991") ?? 46991
        self.code = code
        self.pin = pin
    }
}
