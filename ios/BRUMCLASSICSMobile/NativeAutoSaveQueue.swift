import Foundation

public enum NativeAutoSaveQueueError: LocalizedError, Equatable {
    case emptyGameKey
    case unsupportedSaveFormat(String)

    public var errorDescription: String? {
        switch self {
        case .emptyGameKey:
            return "Identidade canônica do jogo ausente para a fila de saves."
        case .unsupportedSaveFormat(let path):
            return "Apenas saves nativos (.srm) podem ser sincronizados pela fila automática; savestates e formatos externos foram rejeitados (\(URL(fileURLWithPath: path).lastPathComponent))."
        }
    }
}

/// Persistent offline retry queue for native battery saves (.srm), mirroring Android NativeAutoSaveQueue.
/// Rejects savestates (.state / .onbrum) and persists atomically to `pending-native-saves-v1.json`.
public final class NativeAutoSaveQueue {
    public struct Entry: Codable, Equatable, Sendable {
        public let gameKey: String
        public let linkedGameId: String
        public let title: String
        public let systemId: String
        public let savePath: String
        public let manifestPath: String
        public let sha256: String
        public var attempts: Int
        public var updatedAt: Date
        public var nextRetryAt: Date
        public var conflict: Bool
        public var lastError: String

        public init(
            gameKey: String,
            linkedGameId: String = "",
            title: String = "",
            systemId: String = "",
            savePath: String,
            manifestPath: String = "",
            sha256: String = "",
            attempts: Int = 0,
            updatedAt: Date = Date(),
            nextRetryAt: Date = .distantPast,
            conflict: Bool = false,
            lastError: String = ""
        ) {
            self.gameKey = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
            self.linkedGameId = linkedGameId.trimmingCharacters(in: .whitespacesAndNewlines)
            self.title = title
            self.systemId = systemId.trimmingCharacters(in: .whitespacesAndNewlines)
            self.savePath = savePath.trimmingCharacters(in: .whitespacesAndNewlines)
            self.manifestPath = manifestPath.trimmingCharacters(in: .whitespacesAndNewlines)
            self.sha256 = sha256.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            self.attempts = max(0, attempts)
            self.updatedAt = updatedAt
            self.nextRetryAt = nextRetryAt
            self.conflict = conflict
            self.lastError = lastError
        }
    }

    private let queueFileURL: URL
    private let lock = NSLock()
    private var entriesByKey: [String: Entry] = [:]

    public init(queueFileURL: URL? = nil) {
        if let queueFileURL {
            self.queueFileURL = queueFileURL
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            self.queueFileURL = appSupport
                .appendingPathComponent("NativeSaveTransfers", isDirectory: true)
                .appendingPathComponent("pending-native-saves-v1.json")
        }
        load()
    }

    /// Bounded exponential backoff: 30s -> 60s -> 120s -> 300s (capped).
    public static func retryBackoffSeconds(forAttempts attempts: Int) -> TimeInterval {
        if attempts <= 1 { return 30 }
        if attempts == 2 { return 60 }
        if attempts == 3 { return 120 }
        return 300
    }

    /// Strictly admits battery `.srm` saves and rejects `.state`, `.onbrum`, or any non-`.srm` file.
    public static func isEligibleBatterySavePath(_ savePath: String) -> Bool {
        let trimmed = savePath.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let ext = (trimmed as NSString).pathExtension.lowercased()
        if ext == "state" || ext == "onbrum" { return false }
        return ext == "srm"
    }

    /// Guard for LAN `save_synced` auto-pull: prevents overwriting a live save while that game is running.
    public static func shouldAutoPullOnLanEvent(
        targetCanonicalGameID: String?,
        activeEmulatorGameID: String?,
        isEmulatorRunning: Bool,
        autoSaveSyncEnabled: Bool
    ) -> Bool {
        guard autoSaveSyncEnabled else { return false }
        if !isEmulatorRunning { return true }
        let target = (targetCanonicalGameID ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let active = (activeEmulatorGameID ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if target.isEmpty || active.isEmpty { return false }
        return target.caseInsensitiveCompare(active) != .orderedSame
    }

    public func enqueue(_ entry: Entry) throws {
        guard !entry.gameKey.isEmpty else {
            throw NativeAutoSaveQueueError.emptyGameKey
        }
        guard Self.isEligibleBatterySavePath(entry.savePath) else {
            throw NativeAutoSaveQueueError.unsupportedSaveFormat(entry.savePath)
        }
        lock.lock()
        defer { lock.unlock() }
        var next = entriesByKey
        next[entry.gameKey] = entry
        try persist(next)
        entriesByKey = next
    }

    @discardableResult
    public func remove(gameKey: String) -> Bool {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        guard !key.isEmpty, entriesByKey[key] != nil else { return false }
        var next = entriesByKey
        next.removeValue(forKey: key)
        try? persist(next)
        entriesByKey = next
        return true
    }

    @discardableResult
    public func markFailed(gameKey: String, reason: String, at now: Date = Date()) -> Bool {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        guard var existing = entriesByKey[key] else { return false }
        existing.attempts += 1
        let delay = Self.retryBackoffSeconds(forAttempts: existing.attempts)
        existing.updatedAt = now
        existing.nextRetryAt = now.addingTimeInterval(delay)
        existing.lastError = reason
        var next = entriesByKey
        next[key] = existing
        try? persist(next)
        entriesByKey = next
        return true
    }

    @discardableResult
    public func markConflict(gameKey: String, reason: String, at now: Date = Date()) -> Bool {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        guard var existing = entriesByKey[key] else { return false }
        existing.conflict = true
        existing.updatedAt = now
        existing.lastError = reason
        var next = entriesByKey
        next[key] = existing
        try? persist(next)
        entriesByKey = next
        return true
    }

    @discardableResult
    public func clearConflictAndRetry(gameKey: String) -> Bool {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        guard var existing = entriesByKey[key] else { return false }
        existing.conflict = false
        existing.attempts = 0
        existing.nextRetryAt = .distantPast
        existing.lastError = ""
        var next = entriesByKey
        next[key] = existing
        try? persist(next)
        entriesByKey = next
        return true
    }

    public func dueEntries(at now: Date = Date()) -> [Entry] {
        lock.lock()
        let snapshot = entriesByKey.values
        lock.unlock()
        return snapshot
            .filter { !$0.conflict && $0.nextRetryAt <= now }
            .sorted {
                if $0.updatedAt != $1.updatedAt { return $0.updatedAt < $1.updatedAt }
                return $0.gameKey < $1.gameKey
            }
    }

    public func allEntries() -> [Entry] {
        lock.lock()
        let snapshot = entriesByKey.values
        lock.unlock()
        return snapshot.sorted { $0.gameKey < $1.gameKey }
    }

    public var pendingCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return entriesByKey.count
    }

    public var conflictCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return entriesByKey.values.filter(\.conflict).count
    }

    public func entry(for gameKey: String) -> Entry? {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        return entriesByKey[key]
    }

    private func load() {
        lock.lock()
        defer { lock.unlock() }
        guard FileManager.default.fileExists(atPath: queueFileURL.path),
              let data = try? Data(contentsOf: queueFileURL),
              let decoded = try? JSONDecoder().decode([Entry].self, from: data) else {
            return
        }
        var loaded: [String: Entry] = [:]
        for item in decoded where !item.gameKey.isEmpty && Self.isEligibleBatterySavePath(item.savePath) {
            loaded[item.gameKey] = item
        }
        entriesByKey = loaded
    }

    private func persist(_ snapshot: [String: Entry]) throws {
        let dir = queueFileURL.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let ordered = snapshot.values.sorted { $0.gameKey < $1.gameKey }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let data = try encoder.encode(ordered)
        try data.write(to: queueFileURL, options: [.atomic, .completeFileProtectionUnlessOpen])
    }
}

/// Preserves both conflicting save revisions when HTTP 409 or divergence is detected,
/// ensuring neither PC nor mobile save is silently overwritten.
public final class SaveConflictStore {
    public struct ConflictRecord: Codable, Equatable, Sendable {
        public let gameKey: String
        public let gameId: String
        public let title: String
        public let pcRevisionId: String
        public let mobileRevisionId: String
        public let savePath: String
        public let message: String
        public let detectedAt: Date

        public init(
            gameKey: String,
            gameId: String = "",
            title: String = "",
            pcRevisionId: String,
            mobileRevisionId: String,
            savePath: String = "",
            message: String = "",
            detectedAt: Date = Date()
        ) {
            self.gameKey = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
            self.gameId = gameId.trimmingCharacters(in: .whitespacesAndNewlines)
            self.title = title
            self.pcRevisionId = pcRevisionId.trimmingCharacters(in: .whitespacesAndNewlines)
            self.mobileRevisionId = mobileRevisionId.trimmingCharacters(in: .whitespacesAndNewlines)
            self.savePath = savePath
            self.message = message
            self.detectedAt = detectedAt
        }
    }

    private let storeURL: URL
    private let lock = NSLock()
    private var recordsByKey: [String: ConflictRecord] = [:]

    public init(storeURL: URL? = nil) {
        if let storeURL {
            self.storeURL = storeURL
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            self.storeURL = appSupport
                .appendingPathComponent("NativeSaveTransfers", isDirectory: true)
                .appendingPathComponent("save-conflicts-v1.json")
        }
        load()
    }

    public func record(_ conflict: ConflictRecord) {
        guard !conflict.gameKey.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        var next = recordsByKey
        next[conflict.gameKey] = conflict
        persist(next)
        recordsByKey = next
    }

    public func remove(gameKey: String) {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        guard !key.isEmpty, recordsByKey[key] != nil else { return }
        var next = recordsByKey
        next.removeValue(forKey: key)
        persist(next)
        recordsByKey = next
    }

    public func conflict(for gameKey: String) -> ConflictRecord? {
        let key = gameKey.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        return recordsByKey[key]
    }

    public func allConflicts() -> [ConflictRecord] {
        lock.lock()
        let values = recordsByKey.values
        lock.unlock()
        return values.sorted { $0.gameKey < $1.gameKey }
    }

    private func load() {
        lock.lock()
        defer { lock.unlock() }
        guard FileManager.default.fileExists(atPath: storeURL.path),
              let data = try? Data(contentsOf: storeURL),
              let decoded = try? JSONDecoder().decode([ConflictRecord].self, from: data) else {
            return
        }
        var loaded: [String: ConflictRecord] = [:]
        for item in decoded where !item.gameKey.isEmpty {
            loaded[item.gameKey] = item
        }
        recordsByKey = loaded
    }

    private func persist(_ snapshot: [String: ConflictRecord]) {
        let dir = storeURL.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let ordered = snapshot.values.sorted { $0.gameKey < $1.gameKey }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        if let data = try? encoder.encode(ordered) {
            try? data.write(to: storeURL, options: [.atomic, .completeFileProtectionUnlessOpen])
        }
    }
}
