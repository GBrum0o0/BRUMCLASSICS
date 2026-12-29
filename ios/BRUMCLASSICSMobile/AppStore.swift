import Foundation
import Network
import SwiftUI
import UIKit

extension Notification.Name {
    static let brumLanSaveSynced = Notification.Name("BrumLanSaveSynced")
}

@MainActor
final class AppStore: ObservableObject {
    enum ConnectionState: Equatable { case offline, connecting, online, error(String) }
    enum SyncIndicatorState: Equatable { case synced, syncing, unsynced }

    @Published private(set) var snapshot = LibrarySnapshot.empty
    @Published private(set) var connection: ConnectionState = .offline
    @Published private(set) var configuration: PairingConfiguration?
    @Published private(set) var pendingCount = 0
    @Published private(set) var moments: [BrumMoment] = []
    @Published private(set) var realtimeWarning: String?
    @Published private(set) var pendingGameIDs: Set<String> = []
    @Published private(set) var noteConflicts: Set<String> = []
    @Published private(set) var noteConflictRemote: [String: Game.Notes] = [:]
    @Published private(set) var capturingMoment = false
    @Published private(set) var performanceReceivedUptime: TimeInterval?
    @Published private(set) var personalUpdate: PersonalUpdateState = .idle
    @Published private(set) var lastSuccessfulSyncAt: Date?
    @Published private(set) var isSyncing = false
    @Published private(set) var lastSyncFailed = false
    @Published private(set) var isProfileLocked = false
    @Published private(set) var pokedexSyncFailed = false
    @Published private(set) var activePokedexSyncCount = 0
    @Published private(set) var activeSaveSyncCount = 0
    @Published private(set) var pendingPspSaveSyncCount = 0
    @Published private(set) var activeRemoteGamepadSession: MurbRemoteLaunchTarget?
    @Published private(set) var remoteInputEnabled = false
    @Published private(set) var remoteInputStatusMessage: String?
    @Published private(set) var isGameplayActive = false
    @Published var selectedGame: Game?
    @Published var message: String?

    private let bridge = BridgeClient()
    private let offline = OfflineStore()
    private let updates = PersonalUpdateService()
    private let images = NSCache<NSString, UIImage>()
    private var eventTask: Task<Void, Never>?
    private var refreshTask: Task<Void, Never>?
    private var artworkTask: Task<Void, Never>?
    private var postSyncTask: Task<Void, Never>?
    private var pathMonitor: NWPathMonitor?
    private var lastPathStatus: NWPath.Status?
    private var lastSnapshotETag: String?
    private var wsReconnectDelaySeconds: Double = 0.5
    private var isRestoring = false
    private var lastRestoreOrResumeUptime: TimeInterval = 0
    private var pokedexSyncObserver: NSObjectProtocol?
    private var artworkSignature = ""
    private var flushing = false
    private var appActive = true
    private var deferredRefreshWhileInGameplay = false
    private static let configurationKey = "brum_pairing_configuration"
    private static let tokenAccount = "launcher-token"
    private static let localLaunchesKey = "brum_local_game_launches_v1"
    private static let lastSyncKey = "brum_last_successful_sync_v1"
    private static let lastSnapshotETagKey = "brum_last_snapshot_etag_v1"

    init() {
        OfflineContentPreferences.registerDefaults()
        images.countLimit = 80
        _ = PokedexUniversalCoordinator.shared
        pokedexSyncObserver = NotificationCenter.default.addObserver(
            forName: .brumPokedexNeedsSync,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.isPaired, self.connection == .online else { return }
                _ = await self.syncPokedexWithLauncher(profileID: "primary")
            }
        }
        Task { await restore() }
    }

    var isPaired: Bool { configuration != nil && SecureStore.read(Self.tokenAccount) != nil }
    var activeGame: Game? { guard snapshot.companion?.active == true else { return nil }; return snapshot.games.first { $0.id == snapshot.companion?.gameId } }
    var companionGame: Game? { guard let game = activeGame, game.notes.hasContent else { return nil }; return game }
    var canSwitchCompanionGame: Bool { connection == .online && snapshot.launcher?.companionSwitchVersion == 1 }
    var canUseRemoteTrackpad: Bool { isPaired && snapshot.capabilities?.remoteTrackpad == true }
    var canCaptureMoment: Bool { connection == .online && activeGame != nil && !capturingMoment }
    var syncSummary: MobileSyncSummary { .make(connection: connection, paired: isPaired, cachedGames: snapshot.games.count, pending: pendingCount, lastSuccess: lastSuccessfulSyncAt, profileLocked: isProfileLocked) }
    var syncIndicatorState: SyncIndicatorState {
        Self.resolveSyncIndicatorState(
            isPaired: isPaired,
            connection: connection,
            isSyncing: isSyncing || activeSaveSyncCount > 0,
            pendingCount: pendingCount,
            conflictCount: noteConflicts.count,
            lastSuccessfulSyncAt: lastSuccessfulSyncAt,
            lastSyncFailed: lastSyncFailed || pokedexSyncFailed || pendingPspSaveSyncCount > 0,
            activePokedexSyncCount: activePokedexSyncCount
        )
    }

    nonisolated static func resolveSyncIndicatorState(
        isPaired: Bool,
        connection: ConnectionState,
        isSyncing: Bool,
        pendingCount: Int,
        conflictCount: Int,
        lastSuccessfulSyncAt: Date?,
        lastSyncFailed: Bool,
        activePokedexSyncCount: Int = 0
    ) -> SyncIndicatorState {
        // This dot reports the PC connection, not whether every save or note
        // has been synchronized. Pending/conflicting saves keep their detail.
        guard isPaired, connection == .online else { return .unsynced }
        return isSyncing || activePokedexSyncCount > 0 ? .syncing : .synced
    }

    nonisolated static func shouldSkipReadyRefresh(
        connection: ConnectionState,
        snapshotGamesEmpty: Bool,
        currentRevision: Int,
        remoteRevision: Int?
    ) -> Bool {
        guard connection == .online, !snapshotGamesEmpty, let remoteRevision else { return false }
        return remoteRevision == currentRevision
    }

    nonisolated static func shouldPreserveCachedLibrary(
        freshGamesEmpty: Bool,
        hadCachedGames: Bool,
        authoritativeEmpty: Bool?
    ) -> Bool {
        freshGamesEmpty && hadCachedGames && (authoritativeEmpty != true)
    }

    nonisolated static func shouldClearPairing(for error: Error) -> Bool {
        if let bridgeError = error as? BridgeError, case .unauthorized = bridgeError {
            return true
        }
        return false
    }

    nonisolated static func restoredSnapshotETag(
        from defaults: UserDefaults = .standard,
        key: String = lastSnapshotETagKey,
        hasCachedGames: Bool,
        isPaired: Bool
    ) -> String? {
        guard hasCachedGames, isPaired,
              let saved = defaults.string(forKey: key)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !saved.isEmpty else {
            return nil
        }
        return saved
    }

    nonisolated static func persistSnapshotETag(
        _ etag: String?,
        to defaults: UserDefaults = .standard,
        key: String = lastSnapshotETagKey
    ) {
        let clean = etag?.trimmingCharacters(in: .whitespacesAndNewlines)
        if let clean, !clean.isEmpty {
            defaults.set(clean, forKey: key)
        } else {
            defaults.removeObject(forKey: key)
        }
    }

    func nativeSaveCatalog(for identity: CanonicalGameIdentity) async throws -> NativeSaveCandidatesResponse {
        guard connection == .online else { throw BridgeError.unreachable }
        return try await bridge.nativeSaveCatalog(for: identity)
    }

    func pspSaveCatalog(for identity: CanonicalGameIdentity, gameID: String) async throws -> PspSaveCatalog {
        guard connection == .online else { throw BridgeError.unreachable }
        return try await bridge.pspSaveCatalog(canonicalGameID: identity.canonicalGameID, gameID: gameID)
    }

    func beginSaveSyncActivity() { activeSaveSyncCount += 1 }
    func endSaveSyncActivity() { if activeSaveSyncCount > 0 { activeSaveSyncCount -= 1 } }
    func setPendingPspSaveSyncCount(_ count: Int) { pendingPspSaveSyncCount = max(0, count) }

    func reconnectForSaveSyncIfNeeded() async -> Bool {
        guard isPaired, appActive else { return false }
        if connection != .online { await refresh() }
        return connection == .online
    }

    func bindPspSave(for identity: CanonicalGameIdentity, gameID: String, profileID: String, folder: String) async throws -> PspSaveBinding {
        guard connection == .online else { throw BridgeError.unreachable }
        return try await bridge.bindPspSave(canonicalGameID: identity.canonicalGameID, gameID: gameID, profileID: profileID, folder: folder)
    }

    func exportPspSave(for identity: CanonicalGameIdentity, gameID: String, timeout: TimeInterval = 120) async throws -> PspSaveBundle {
        guard connection == .online else { throw BridgeError.unreachable }
        activeSaveSyncCount += 1
        defer { activeSaveSyncCount -= 1 }
        return try await bridge.exportPspSave(canonicalGameID: identity.canonicalGameID, gameID: gameID, timeout: timeout)
    }

    func uploadPspSave(_ bundle: PspSaveBundle, baseRevision: String?, forceApply: Bool, timeout: TimeInterval = 120) async throws -> PspSaveReceipt {
        guard connection == .online else { throw BridgeError.unreachable }
        activeSaveSyncCount += 1
        defer { activeSaveSyncCount -= 1 }
        return try await bridge.uploadPspSave(bundle, baseRevision: baseRevision, forceApply: forceApply, timeout: timeout)
    }

    func uploadNativeSave(_ save: VerifiedLocalBatterySave, identity: CanonicalGameIdentity,
                          gameID: String, profileID: String) async throws {
        guard connection == .online else { throw BridgeError.unreachable }
        try await bridge.uploadNativeSave(save, identity: identity, gameID: gameID, profileID: profileID)
    }

    func directSyncNativeSave(_ save: VerifiedLocalBatterySave,
                              identity: CanonicalGameIdentity,
                              gameID: String?,
                              profileID: String,
                              baseRevision: String?,
                              forceApply: Bool) async throws -> DirectSaveSyncResponse {
        guard connection == .online else { throw BridgeError.unreachable }
        return try await bridge.directSyncNativeSave(
            save,
            identity: identity,
            gameID: gameID,
            profileID: profileID,
            baseRevision: baseRevision,
            forceApply: forceApply
        )
    }

    func stageNativeSave(for identity: CanonicalGameIdentity, candidate: NativeSaveCandidate,
                         file: NativeSaveFile) async throws -> URL {
        guard connection == .online else { throw BridgeError.unreachable }
        return try await bridge.stageNativeSave(for: identity, candidate: candidate, file: file)
    }

    func syncPocketAchievements(gameID: String, raGameID: Int, username: String) async -> String? {
        do { try await bridge.syncPocketAchievements(gameID: gameID, raGameID: raGameID, username: username); await refresh(); return nil }
        catch { return "Progresso salvo no iPhone. O PC ainda não confirmou: \(error.localizedDescription). Atualize o launcher e confira a mesma conta e o vínculo do jogo." }
    }

    func setManualAchievement(game: Game, achievement: Game.Achievement, unlocked: Bool) async -> Bool {
        guard connection == .online else {
            message = "Conecte o iPhone ao launcher na mesma rede para sincronizar o registro manual."
            return false
        }
        guard game.allowsManualAchievements else {
            message = "Esta fonte possui progresso oficial protegido contra edição manual."
            return false
        }
        do {
            try await bridge.setManualAchievement(gameID: game.id, achievementID: achievement.id, unlocked: unlocked)
            await refresh()
            message = unlocked ? "Conquista marcada como desbloqueada." : "Conquista desmarcada."
            AppHaptics.success()
            return true
        } catch {
            message = error.localizedDescription
            return false
        }
    }

    func syncPocketTime(_ record: PocketRuntimeRecord, game: PocketClassic) async throws -> PocketTimeReceipt {
        guard connection == .online, let fingerprint = configuration?.fingerprint,
              record.serverFingerprint.isEmpty || record.serverFingerprint == fingerprint else { throw PocketError.message("Conecte-se ao PC original para enviar as horas pendentes.") }
        return try await bridge.syncPocketTime(record, game: game)
    }

    func syncPokedexWithLauncher(profileID: String = "primary") async -> String {
        guard isPaired, connection == .online else {
            return "Modo offline ativo. A coleção local permanece salva neste iPhone e sincronizará quando o PC estiver online."
        }
        activePokedexSyncCount += 1
        defer { activePokedexSyncCount -= 1 }
        do {
            let localDoc = try PokedexUniversalStore.shared.loadSyncState(profileID: profileID)
            _ = try await bridge.syncPokedex(localDoc, platform: "ios")
            let remoteDoc = try await bridge.fetchPokedexState(platform: "ios")
            let merged = try PokedexUniversalStore.shared.mergeSyncPayload(remoteDoc, profileID: profileID)
            pokedexSyncFailed = false
            NotificationCenter.default.post(name: .brumPokedexCollectionUpdated, object: nil)
            return "Pokédex sincronizada com o PC (\(merged.totalRecords) registros verificados)."
        } catch {
            pokedexSyncFailed = true
            return "Coleção local preservada. Não foi possível sincronizar agora: \(error.localizedDescription)"
        }
    }

    func restore() async {
        isRestoring = true
        lastRestoreOrResumeUptime = ProcessInfo.processInfo.systemUptime
        defer { isRestoring = false }
        let storedSync = UserDefaults.standard.double(forKey: Self.lastSyncKey)
        if storedSync > 0 { lastSuccessfulSyncAt = Date(timeIntervalSince1970: storedSync) }
        if let cached = await offline.loadSnapshot() { snapshot = cached; applyLocalLaunches() }
        moments = await offline.loadMoments()
        if let data = UserDefaults.standard.data(forKey: Self.configurationKey), let decoded = try? JSONDecoder().decode(PairingConfiguration.self, from: data) { configuration = decoded }
        await overlayPending()
        await bridge.configure(configuration, token: SecureStore.read(Self.tokenAccount))
        lastSnapshotETag = Self.restoredSnapshotETag(hasCachedGames: !snapshot.games.isEmpty, isPaired: isPaired)
        if isPaired {
            startPathMonitor()
            startRealtime()
            await refresh()
        } else {
            connection = .offline
        }
        Task { [weak self] in
            await self?.checkForPersonalUpdate()
        }
    }

    var installedVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.0.0"
    }

    var installedBuild: Int {
        Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0") ?? 0
    }

    func checkForPersonalUpdate(showCurrentMessage: Bool = false) async {
        guard personalUpdate != .checking else { return }
        personalUpdate = .checking
        do {
            if let manifest = try await updates.check(currentVersion: installedVersion, currentBuild: installedBuild) {
                personalUpdate = .available(manifest)
            } else {
                personalUpdate = .current
                if showCurrentMessage { message = "Você já está usando a versão pessoal mais recente." }
            }
        } catch {
            personalUpdate = .failed(error.localizedDescription)
            if showCurrentMessage { message = error.localizedDescription }
        }
    }

    func pair(from url: URL) async {
        guard let payload = PairingPayload(url: url) else { message = BridgeError.invalidPairing.localizedDescription; return }
        isSyncing = true
        defer { isSyncing = false }
        connection = .connecting
        do {
            eventTask?.cancel(); eventTask = nil
            postSyncTask?.cancel(); postSyncTask = nil
            lastSnapshotETag = nil
            Self.persistSnapshotETag(nil)
            await bridge.closeEvents()
            let (configuration, token) = try await bridge.pair(payload)
            try SecureStore.write(token, account: Self.tokenAccount)
            self.configuration = configuration
            UserDefaults.standard.set(try JSONEncoder().encode(configuration), forKey: Self.configurationKey)
            connection = .online
            lastSyncFailed = false
            startPathMonitor()
            startRealtime()
            await refresh()
            message = connection == .online ? "iPhone conectado e biblioteca sincronizada." : "iPhone pareado. Consulte o diagnóstico em Perfil para concluir a sincronização."
        } catch {
            lastSyncFailed = true
            connection = .error(error.localizedDescription)
            message = error.localizedDescription
        }
    }

    func disconnect() async {
        try? await bridge.unpair()
        stopPathMonitor()
        eventTask?.cancel(); eventTask = nil; artworkTask?.cancel(); artworkTask = nil; postSyncTask?.cancel(); postSyncTask = nil; artworkSignature = ""
        lastSnapshotETag = nil
        Self.persistSnapshotETag(nil)
        await bridge.closeEvents()
        SecureStore.remove(Self.tokenAccount)
        UserDefaults.standard.removeObject(forKey: Self.configurationKey)
        configuration = nil; connection = .offline
        remoteInputEnabled = false
        remoteInputStatusMessage = nil
        isSyncing = false
        lastSyncFailed = false
        pokedexSyncFailed = false
        realtimeWarning = nil
        await bridge.configure(nil, token: nil)
        message = "O pareamento foi removido. A biblioteca offline permanece neste iPhone."
    }

    func refresh() async {
        guard isPaired else {
            connection = .offline
            isSyncing = false
            return
        }
        if let refreshTask { await refreshTask.value; return }
        refreshTask = Task { [weak self] in
            guard let self else { return }
            let fingerprint = self.configuration?.fingerprint
            self.isSyncing = true
            defer {
                self.isSyncing = false
                self.refreshTask = nil
            }
            if self.connection != .online { self.connection = .connecting }
            do {
                if self.pendingCount > 0 || !self.noteConflicts.isEmpty {
                    await self.flushOutbox()
                }
                guard self.appActive, self.isPaired, self.configuration?.fingerprint == fingerprint else { return }
                let requestETag = self.snapshot.games.isEmpty ? nil : self.lastSnapshotETag
                let fetchResult = try await self.bridge.fetchSnapshot(ifNoneMatch: requestETag)
                guard self.appActive, self.isPaired, self.configuration?.fingerprint == fingerprint else { return }
                switch fetchResult {
                case .notModified(let etag):
                    if let etag {
                        self.lastSnapshotETag = etag
                        Self.persistSnapshotETag(etag)
                    }
                    self.isProfileLocked = false
                    self.connection = .online
                    self.lastSyncFailed = false
                    self.lastSuccessfulSyncAt = Date()
                    UserDefaults.standard.set(self.lastSuccessfulSyncAt?.timeIntervalSince1970, forKey: Self.lastSyncKey)
                    self.schedulePostSyncWork(saveOffline: false, expectedFingerprint: fingerprint)
                case .updated(let fresh, let etag):
                    let keepCachedLibrary = Self.shouldPreserveCachedLibrary(
                        freshGamesEmpty: fresh.games.isEmpty,
                        hadCachedGames: !self.snapshot.games.isEmpty,
                        authoritativeEmpty: fresh.libraryAuthoritativeEmpty
                    )
                    if !keepCachedLibrary {
                        self.lastSnapshotETag = etag
                        Self.persistSnapshotETag(etag)
                    }
                    let previousPerformance = self.snapshot.performance
                    if !keepCachedLibrary { self.snapshot = fresh }
                    self.remoteInputEnabled = fresh.capabilities?.remoteInputEnabled ?? false
                    self.applyLocalLaunches()
                    if previousPerformance?.sampledAt != fresh.performance?.sampledAt { self.performanceReceivedUptime = fresh.performance?.active == true ? ProcessInfo.processInfo.systemUptime : nil }
                    await self.overlayPending(expectedFingerprint: fingerprint)
                    guard self.appActive, self.isPaired, self.configuration?.fingerprint == fingerprint else { return }
                    self.isProfileLocked = false
                    self.connection = .online
                    self.lastSyncFailed = keepCachedLibrary
                    if keepCachedLibrary { self.realtimeWarning = "Conectado ao PC. Uma biblioteca vazia foi ignorada para preservar a cópia offline." }
                    self.lastSuccessfulSyncAt = Date()
                    UserDefaults.standard.set(self.lastSuccessfulSyncAt?.timeIntervalSince1970, forKey: Self.lastSyncKey)
                    self.schedulePostSyncWork(saveOffline: !keepCachedLibrary, expectedFingerprint: fingerprint)
                }
            } catch {
                guard self.appActive, self.isPaired, self.configuration?.fingerprint == fingerprint else { return }
                if case BridgeError.profileLocked(let detail) = error {
                    self.isProfileLocked = true
                    self.realtimeWarning = detail
                } else {
                    self.isProfileLocked = false
                }
                self.lastSyncFailed = true
                self.connection = .error(error.localizedDescription)
                self.activeRemoteGamepadSession = nil
            }
        }
        await refreshTask?.value
    }

    private func schedulePostSyncWork(saveOffline: Bool, expectedFingerprint: String?) {
        postSyncTask?.cancel()
        postSyncTask = Task { [weak self] in
            guard let self, self.appActive, self.isPaired, self.configuration?.fingerprint == expectedFingerprint else { return }
            if saveOffline {
                do { try await self.saveOfflineSnapshot() }
                catch {
                    guard self.appActive, self.isPaired, self.configuration?.fingerprint == expectedFingerprint else { return }
                    self.lastSyncFailed = true
                    self.realtimeWarning = "Conectado ao PC. Não foi possível atualizar a cópia offline neste iPhone; seus dados anteriores foram mantidos."
                }
                self.prefetchAllArtwork()
            }
            guard !Task.isCancelled, self.appActive, self.isPaired, self.configuration?.fingerprint == expectedFingerprint else { return }
            async let pokedexDone: String = self.syncPokedexWithLauncher(profileID: "primary")
            async let gamepadDone: Void = self.refreshActiveRemoteGamepad()
            _ = await (pokedexDone, gamepadDone)
        }
    }

    func refreshActiveRemoteGamepad() async {
        guard isPaired, connection == .online else { return }
        do {
            let resp = try await bridge.fetchActiveRemoteGamepad()
            if resp.active, let info = resp.remoteGamepad {
                activeRemoteGamepadSession = MurbRemoteLaunchTarget.from(
                    info,
                    fallbackHost: configuration?.host,
                    gameTitle: resp.gameTitle ?? "",
                    playerNumber: resp.assignedPlayer ?? 1,
                    preferFallbackHost: true
                )
            } else {
                activeRemoteGamepadSession = nil
            }
        } catch {
            // Keep existing session state on transient network jitter.
        }
    }

    func resume() async {
        let now = ProcessInfo.processInfo.systemUptime
        let shouldCoalesce = isRestoring || (appActive && connection == .online && (now - lastRestoreOrResumeUptime) < 1.2)
        appActive = true
        lastRestoreOrResumeUptime = now
        if isPaired {
            startPathMonitor()
            startRealtime()
            if !shouldCoalesce {
                await refresh()
            }
        }
    }

    func suspend() {
        appActive = false
        stopPathMonitor()
        eventTask?.cancel(); eventTask = nil
        artworkTask?.cancel(); artworkTask = nil; artworkSignature = ""
        postSyncTask?.cancel(); postSyncTask = nil
        activeRemoteGamepadSession = nil
        if connection == .online { connection = .offline }
    }

    func suspendForGameplay() {
        guard !isGameplayActive else { return }
        isGameplayActive = true
    }

    func resumeAfterGameplay() {
        guard isGameplayActive else { return }
        isGameplayActive = false
        let shouldRefresh = deferredRefreshWhileInGameplay
        deferredRefreshWhileInGameplay = false
        if shouldRefresh && appActive && isPaired && connection == .online {
            Task { [weak self] in
                await self?.refresh()
            }
        }
    }

    private func startPathMonitor() {
        guard pathMonitor == nil, isPaired else { return }
        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { [weak self] path in
            let status = path.status
            Task { @MainActor [weak self] in
                guard let self else { return }
                let previous = self.lastPathStatus
                self.lastPathStatus = status
                guard let previous,
                      status == .satisfied,
                      previous != .satisfied,
                      self.appActive,
                      self.isPaired,
                      !self.isRestoring,
                      self.connection != .online else { return }
                self.wsReconnectDelaySeconds = 0.5
                self.eventTask?.cancel()
                self.eventTask = nil
                await self.bridge.closeEvents()
                self.startRealtime()
                await self.refresh()
            }
        }
        monitor.start(queue: DispatchQueue(label: "com.brumclassics.mobile.pathmonitor", qos: .utility))
        pathMonitor = monitor
    }

    private func stopPathMonitor() {
        pathMonitor?.cancel()
        pathMonitor = nil
        lastPathStatus = nil
    }

    func image(for game: Game) async -> UIImage? {
        let key = "\(game.id)|\(game.artworkPath)" as NSString
        if let cached = images.object(forKey: key) { return cached }
        if let data = await offline.cachedArtwork(for: game), let image = UIImage(data: data) { images.setObject(image, forKey: key); return image }
        guard isPaired, UserDefaults.standard.object(forKey: OfflineContentPreferences.covers) as? Bool ?? true else { return nil }
        do {
            let data = try await bridge.artwork(for: game)
            guard let image = UIImage(data: data) else { return nil }
            try await offline.saveArtwork(data, for: game)
            images.setObject(image, forKey: key)
            return image
        } catch { return nil }
    }

    func launchBCard(_ game: Game, mode: String = "new") async -> String? {
        guard connection == .online else { return "Conecte o iPhone ao launcher na mesma rede." }
        guard game.installed else { return "Este jogo não está confirmado como instalado." }
        do {
            try await bridge.remote(command: "bcard_launch", payload: ["gameId": game.id, "mode": mode], requestID: UUID().uuidString)
            return nil
        } catch { return error.localizedDescription }
    }

    func companionSwitch(_ command: CompanionSwitchCommand) async throws -> CompanionSwitchResult {
        guard canSwitchCompanionGame else { throw BridgeError.unreachable }
        return try await bridge.companionSwitch(command)
    }

    func launchStream(_ game: Game, mode: String = "new") async -> Result<StreamingSession, Error> {
        guard connection == .online else { return .failure(BridgeError.unreachable) }
        guard game.installed else { return .failure(BridgeError.server("Este jogo não está confirmado como instalado.")) }
        do { return .success(try await bridge.launchStream(gameID: game.id, mode: BCardLaunchMode.validated(mode, classic: game.isClassic))) }
        catch { return .failure(error) }
    }

    func launchGamepadOnPC(gameID: String?, filename: String?, title: String?, mode: String = "new", players: Int = 1, hybridMode: String = "") async -> Result<BridgeClient.GamepadLaunchResult, Error> {
        guard connection == .online else { return .failure(BridgeError.unreachable) }
        do {
            let result = try await bridge.launchGamepad(gameID: gameID, filename: filename, title: title, mode: mode, players: players, hybridMode: hybridMode)
            return .success(result)
        } catch {
            return .failure(error)
        }
    }

    func sendRemoteInput(_ payload: [String: Any], preferWebSocket: Bool = false) async {
        guard isPaired, canUseRemoteTrackpad else {
            remoteInputStatusMessage = "Trackpad remoto indisponível para este pareamento."
            return
        }
        do {
            let res = try await bridge.sendRemoteInput(payload, preferWebSocket: preferWebSocket)
            if res.ok {
                remoteInputStatusMessage = nil
            } else {
                if res.code == "REMOTE_INPUT_DISABLED" {
                    remoteInputEnabled = false
                }
                remoteInputStatusMessage = Self.remoteInputErrorMessage(for: res.code)
            }
        } catch {
            remoteInputStatusMessage = error.localizedDescription
        }
    }

    nonisolated static func remoteInputErrorMessage(for code: String?) -> String {
        switch code {
        case "REMOTE_INPUT_DISABLED":
            return "Controle remoto desativado no computador. Ative em Configurações → MÓVEL."
        case "INPUT_BLOCKED_ELEVATED_WINDOW":
            return "Janela elevada ativa no PC — entrada bloqueada pelo Windows (UIPI)."
        case "SECURE_DESKTOP_ACTIVE":
            return "Tela protegida ou bloqueio do Windows ativo — entrada bloqueada."
        case "PROFILE_LOCKED":
            return "Desbloqueie o perfil ativo no computador para continuar."
        case "LAN_ORIGIN_REQUIRED":
            return "Disponível apenas na mesma rede local (LAN)."
        case "SECURE_TRANSPORT_REQUIRED":
            return "Conexão TLS obrigatória para controle remoto."
        case "RATE_LIMITED":
            return "Muitos comandos em sequência; aguarde um instante."
        case "INVALID_OP":
            return "Comando não permitido pelo controle remoto."
        default:
            return "Não foi possível enviar o comando ao computador."
        }
    }

    func markNotificationRead(_ notification: MobileNotification) async {
        guard !notification.isRead else { return }
        guard connection == .online else { message = "Conecte o iPhone ao launcher para marcar a notificação como lida."; return }
        do {
            try await bridge.markNotificationRead(notification.id)
            if var center = snapshot.notifications, let index = center.entries.firstIndex(where: { $0.id == notification.id }) {
                center.entries[index].readAt = ISO8601DateFormatter().string(from: Date())
                center.unread = max(0, center.unread - 1)
                snapshot.notifications = center
                try? await saveOfflineSnapshot()
            }
        } catch { message = error.localizedDescription }
    }

    func markAllNotificationsRead() async {
        guard (snapshot.notifications?.unread ?? 0) > 0 else { return }
        guard connection == .online else { message = "Conecte o iPhone ao launcher para marcar as notificações como lidas."; return }
        do {
            try await bridge.markAllNotificationsRead()
            if var center = snapshot.notifications {
                let stamp = ISO8601DateFormatter().string(from: Date())
                for index in center.entries.indices where !center.entries[index].isRead { center.entries[index].readAt = stamp }
                center.unread = 0
                snapshot.notifications = center
                try? await saveOfflineSnapshot()
            }
        } catch { message = error.localizedDescription }
    }

    func recordLocalLaunch(gameID: String, at date: Date = Date()) async {
        guard let index = snapshot.games.firstIndex(where: { $0.id == gameID }) else { return }
        let stamp = ISO8601DateFormatter().string(from: date)
        var launches = localLaunches()
        launches[gameID] = stamp
        if let data = try? JSONEncoder().encode(launches) { UserDefaults.standard.set(data, forKey: Self.localLaunchesKey) }
        snapshot.games[index].lastPlayedAt = stamp
        try? await saveOfflineSnapshot()
    }

    func captureMoment() async {
        guard connection == .online else { message = "Conecte-se ao launcher para tirar um print."; return }
        guard !capturingMoment else { return }
        guard let game = activeGame else { message = "Inicie um jogo pelo launcher antes de capturar um BRUMMOMENT."; return }
        capturingMoment = true
        defer { capturingMoment = false }
        do {
            let (metadata, image) = try await bridge.captureMoment(gameID: game.id)
            _ = try await offline.saveMoment(data: image, gameID: metadata.gameId, gameTitle: metadata.gameTitle, capturedAt: metadata.capturedAt)
            moments = await offline.loadMoments(); AppHaptics.success(); message = "BRUMMOMENT salvo neste iPhone."
        } catch { message = error.localizedDescription }
    }

    func reloadMoments() async { moments = await offline.loadMoments() }
    func updateMoment(_ moment: BrumMoment) async { try? await offline.updateMoment(moment); moments = await offline.loadMoments() }
    func removeMoment(_ moment: BrumMoment) async { try? await offline.removeMoment(moment); moments = await offline.loadMoments() }
    func momentImage(_ moment: BrumMoment) async -> UIImage? { guard let data = await offline.momentImage(moment) else { return nil }; return UIImage(data: data) }

    func saveNotes(game: Game, notes: Game.Notes, force: Bool = false) async -> Bool {
        let existing = await offline.loadOutbox().first { $0.kind == .notes && $0.gameID == game.id }
        let mutation = PendingMutation(id: UUID(), kind: .notes, gameID: game.id, revision: existing?.revision ?? game.notes.revision, force: force, notes: notes, favorite: nil, wantToPlay: nil, queuedAt: Date(), baseNotes: existing?.baseNotes ?? game.notes)
        return await queue(mutation)
    }

    func setLibraryState(game: Game, favorite: Bool, wantToPlay: Bool) async {
        let mutation = PendingMutation(id: UUID(), kind: .libraryState, gameID: game.id, revision: game.libraryStateRevision, force: false, notes: nil, favorite: favorite, wantToPlay: wantToPlay, queuedAt: Date())
        _ = await queue(mutation)
    }

    private func queue(_ mutation: PendingMutation) async -> Bool {
        var outbox = await offline.loadOutbox()
        outbox.removeAll { $0.kind == mutation.kind && $0.gameID == mutation.gameID }
        outbox.append(mutation)
        do { try await offline.saveOutbox(outbox) }
        catch { message = "Não foi possível salvar no iPhone. Suas alterações continuam no editor."; return false }
        await overlayPending()
        if isPaired { await flushOutbox(); await refresh() }
        else { message = "Alteração salva no iPhone. Ela será enviada quando o launcher reaparecer na rede local." }
        return true
    }

    private func flushOutbox() async {
        guard isPaired, !flushing else { return }
        flushing = true
        defer { flushing = false }
        let outbox = await offline.loadOutbox()
        for mutation in outbox {
            do {
                try await bridge.save(mutation)
                var latest = await offline.loadOutbox()
                latest.removeAll { $0.id == mutation.id }
                try await offline.saveOutbox(latest)
                noteConflicts.remove(mutation.gameID); noteConflictRemote.removeValue(forKey: mutation.gameID)
            } catch BridgeError.conflict {
                noteConflicts.insert(mutation.gameID)
                if let fresh = try? await bridge.snapshot(), let remote = fresh.games.first(where: { $0.id == mutation.gameID })?.notes {
                    noteConflictRemote[mutation.gameID] = remote
                }
            }
            catch { break }
        }
        await overlayPending()
    }

    private func overlayPending(expectedFingerprint: String? = nil) async {
        let pending = await offline.loadOutbox()
        if let expectedFingerprint {
            guard appActive, isPaired, configuration?.fingerprint == expectedFingerprint else { return }
        }
        pendingCount = pending.count
        pendingGameIDs = Set(pending.map(\.gameID))
        for mutation in pending {
            guard let index = snapshot.games.firstIndex(where: { $0.id == mutation.gameID }) else { continue }
            if let notes = mutation.notes { snapshot.games[index].notes = notes }
            if let favorite = mutation.favorite { snapshot.games[index].favorite = favorite }
            if let wantToPlay = mutation.wantToPlay { snapshot.games[index].wantToPlay = wantToPlay }
        }
    }

    private func localLaunches() -> [String: String] {
        guard let data = UserDefaults.standard.data(forKey: Self.localLaunchesKey),
              let decoded = try? JSONDecoder().decode([String: String].self, from: data) else { return [:] }
        return decoded
    }

    private func applyLocalLaunches() {
        let launches = localLaunches()
        for index in snapshot.games.indices {
            guard let local = launches[snapshot.games[index].id] else { continue }
            let remote = snapshot.games[index].lastPlayedAt
            if remote.isEmpty || local > remote { snapshot.games[index].lastPlayedAt = local }
        }
    }

    func useLauncherNotes(gameID: String) async -> Bool {
        do {
            let fresh = try await bridge.snapshot()
            var pending = await offline.loadOutbox()
            pending.removeAll { $0.gameID == gameID && $0.kind == .notes }
            try await offline.saveOutbox(pending)
            snapshot = fresh; applyLocalLaunches(); noteConflicts.remove(gameID); noteConflictRemote.removeValue(forKey: gameID)
            await overlayPending()
            try await saveOfflineSnapshot()
            connection = .online
            return true
        } catch { message = "Não foi possível obter as anotações do launcher. O rascunho foi mantido."; return false }
    }

    private func prefetchAllArtwork() {
        guard UserDefaults.standard.object(forKey: OfflineContentPreferences.covers) as? Bool ?? true else { return }
        // Jogos recentes chegam primeiro, mas a tarefa continua até persistir toda a biblioteca no iPhone.
        let candidates = snapshot.games.sorted { ($0.lastPlayedAt, $0.title) > ($1.lastPlayedAt, $1.title) }
        let signature = candidates.map { "\($0.id)|\($0.artworkPath)" }.joined(separator: "\n")
        guard signature != artworkSignature, appActive else { return }
        artworkTask?.cancel(); artworkSignature = signature
        artworkTask = Task(priority: .utility) { [weak self] in
            for game in candidates { guard !Task.isCancelled, let self else { return }; _ = await self.image(for: game) }
        }
    }

    func applyOfflinePreferences() async {
        if !(UserDefaults.standard.object(forKey: OfflineContentPreferences.covers) as? Bool ?? true) {
            artworkTask?.cancel(); artworkTask = nil; artworkSignature = ""
            images.removeAllObjects(); await offline.clearArtwork()
        } else { prefetchAllArtwork() }
        try? await saveOfflineSnapshot()
    }

    private func saveOfflineSnapshot() async throws {
        var value = snapshot
        if !(UserDefaults.standard.object(forKey: OfflineContentPreferences.activity) as? Bool ?? true) { value.activity = [] }
        if !(UserDefaults.standard.object(forKey: OfflineContentPreferences.notifications) as? Bool ?? true) { value.notifications = nil }
        try await offline.saveSnapshot(value)
    }

    private func startRealtime() {
        guard eventTask == nil, appActive else { return }
        eventTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, self.isPaired, self.appActive else { return }
                do {
                    try await self.bridge.openEvents { [weak self] raw in
                        guard !raw.isEmpty, let self else { return }
                        await self.eventArrived(raw)
                    }
                } catch {
                    if !Task.isCancelled && self.appActive {
                        self.realtimeWarning = "Atualização ao vivo interrompida. Reconectando; a sincronização manual continua disponível."
                        if self.connection != .online {
                            await self.refresh()
                        }
                        let delay = self.wsReconnectDelaySeconds
                        self.wsReconnectDelaySeconds = min(4.0, delay * 2.0)
                        try? await Task.sleep(for: .seconds(delay))
                    }
                }
            }
        }
    }

    private func eventArrived(_ raw: String) async {
        guard let data = raw.data(using: .utf8), let event = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        wsReconnectDelaySeconds = 0.5
        realtimeWarning = nil
        if event["type"] as? String == "performance_changed" {
            guard !isGameplayActive else { return }
            if let payload = event["performance"], let data = try? JSONSerialization.data(withJSONObject: payload), let value = try? JSONDecoder().decode(PerformanceState.self, from: data) {
                if value.sampledAt != snapshot.performance?.sampledAt { performanceReceivedUptime = value.active ? ProcessInfo.processInfo.systemUptime : nil }
                snapshot.performance = value
            }
            return
        }
        if event["type"] as? String == "achievement_unlocked" {
            if let payload = BrumAchievementOverlayPayload.fromBridgeEvent(event) {
                BrumAchievementOverlayCoordinator.shared.enqueuePreferringActiveEmulator(payload)
            }
            if isGameplayActive {
                deferredRefreshWhileInGameplay = true
                return
            }
            await refresh()
            return
        }
        if event["type"] as? String == "pokedex_discovery" {
            let disc = (event["discovery"] as? [String: Any]) ?? event
            guard BrumExtensionRegistry.shared.isEnabled(BrumExtensionManifest.pokedexUniversal.id, profileID: "primary"),
                  (disc["ownerProfileId"] as? String ?? "primary") == "primary" else { return }
            var newPokedexDiscovery = false
            let dex = (disc["nationalDexNumber"] as? NSNumber)?.intValue ?? 0
            let isShiny = (disc["isShiny"] as? NSNumber)?.boolValue ?? ((disc["category"] as? String) == "shiny")
            let gameTitle = (disc["gameTitle"] as? String) ?? "Pokémon FireRed Version"
            let gameID = (disc["gameId"] as? String) ?? ""
            let systemID = (disc["systemId"] as? String) ?? "gba"
            let capturedAt = disc["capturedAt"] as? String
            let location = (disc["captureLocation"] as? String) ?? PokedexUniversalStore.unknownLocation
            if (1...809).contains(dex) {
                let result = try? PokedexUniversalStore.shared.recordCapture(
                    ownerProfileId: "primary",
                    nationalDexNumber: dex,
                    isShiny: isShiny,
                    gameTitle: gameTitle,
                    gameId: gameID,
                    systemId: systemID,
                    capturedAt: capturedAt,
                    captureLocation: location
                )
                newPokedexDiscovery = result?.recorded == true
                NotificationCenter.default.post(name: .brumPokedexCollectionUpdated, object: nil)
            }
            if newPokedexDiscovery, let payload = BrumAchievementOverlayPayload.fromPokedexBridgeEvent(event) {
                BrumAchievementOverlayCoordinator.shared.enqueuePreferringActiveEmulator(payload)
            }
            return
        }
        if event["type"] as? String == "pokedex_synced" {
            if isGameplayActive {
                deferredRefreshWhileInGameplay = true
                return
            }
            _ = await syncPokedexWithLauncher(profileID: "primary")
            return
        }
        if event["type"] as? String == "save_synced" {
            var info: [String: Any] = [:]
            if let cid = event["canonicalGameId"] as? String { info["canonicalGameId"] = cid }
            if let gid = event["gameId"] as? String { info["gameId"] = gid }
            if let sys = event["systemId"] as? String { info["systemId"] = sys }
            if let rev = event["revisionId"] as? String { info["revisionId"] = rev }
            NotificationCenter.default.post(name: .brumLanSaveSynced, object: nil, userInfo: info)
            return
        }
        if event["type"] as? String == "remote_gamepad_session" {
            if (event["active"] as? Bool) == true,
               let payload = event["remoteGamepad"],
               let infoData = try? JSONSerialization.data(withJSONObject: payload),
               let info = try? JSONDecoder().decode(BridgeClient.MurbRemoteSessionInfo.self, from: infoData) {
                let title = (event["gameTitle"] as? String) ?? ""
                let player = (event["assignedPlayer"] as? NSNumber)?.intValue ?? 1
                activeRemoteGamepadSession = MurbRemoteLaunchTarget.from(
                    info,
                    fallbackHost: configuration?.host,
                    gameTitle: title,
                    playerNumber: player,
                    preferFallbackHost: true
                )
            } else {
                activeRemoteGamepadSession = nil
            }
            return
        }
        if event["type"] as? String == "remote_input_state" {
            remoteInputEnabled = (event["enabled"] as? Bool) ?? false
            if !remoteInputEnabled {
                remoteInputStatusMessage = "Desativado no computador. Ative em Configurações → MÓVEL."
            } else {
                remoteInputStatusMessage = nil
            }
            return
        }
        if event["type"] as? String == "remote_input_result" {
            let ok = (event["ok"] as? Bool) ?? false
            if ok {
                remoteInputStatusMessage = nil
            } else {
                remoteInputStatusMessage = Self.remoteInputErrorMessage(for: event["code"] as? String)
            }
            return
        }
        let eventType = event["type"] as? String ?? ""
        if eventType == "ready" {
            let remoteRevision = (event["revision"] as? NSNumber)?.intValue
            if Self.shouldSkipReadyRefresh(connection: connection, snapshotGamesEmpty: snapshot.games.isEmpty, currentRevision: snapshot.revision, remoteRevision: remoteRevision) {
                return
            }
            if isGameplayActive {
                deferredRefreshWhileInGameplay = true
                return
            }
            await refresh()
            return
        }
        guard ["library_changed", "companion_changed", "install_changed", "notes_changed", "library_state_changed", "collections_changed", "activity_changed", "profile_changed", "notifications_changed"].contains(eventType) else { return }
        if isGameplayActive {
            deferredRefreshWhileInGameplay = true
            return
        }
        await refresh()
    }
}
