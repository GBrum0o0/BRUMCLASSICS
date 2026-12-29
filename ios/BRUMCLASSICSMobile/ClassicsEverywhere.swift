import Combine
import SwiftUI
import UIKit

struct PocketClassic: Codable, Identifiable, Equatable {
    var id: UUID
    var title: String
    var filename: String
    var retroAchievementID = ""
    var retroAchievementHash: String? = nil
    var retroAchievementAutoIdentified: Bool? = nil
    var launcherGameID = ""
    var importedIntoRetroArch = false
    var lastPlayedAt: Date?
    var progress: PocketProgress?
}

struct PocketProgress: Codable, Equatable {
    var username: String
    var gameID: Int
    var title: String
    var achievements: [Game.Achievement]
    var updatedAt: Date
    var unlocked: Int { achievements.filter(\.unlocked).count }

    private static func badgeURL(_ name: String?) -> String? {
        guard let name, (1...16).contains(name.utf8.count),
              name.utf8.allSatisfy({ $0 >= 48 && $0 <= 57 }) else { return nil }
        return "https://media.retroachievements.org/Badge/\(name).png"
    }

    static func decode(_ data: Data, username: String, expectedID: Int) throws -> Self {
        guard let raw = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              raw["Error"] == nil, (raw["ID"] as? NSNumber)?.intValue == expectedID,
              let title = raw["Title"] as? String,
              let rows = raw["Achievements"] as? [String: [String: Any]] else {
            throw PocketError.message("O RetroAchievements não retornou o jogo solicitado. O cache foi preservado.")
        }
        let achievements = rows.compactMap { key, item -> Game.Achievement? in
            guard let title = item["Title"] as? String else { return nil }
            let soft = item["DateEarned"] as? String ?? ""
            let hard = item["DateEarnedHardcore"] as? String ?? ""
            return Game.Achievement(id: key, title: title, description: item["Description"] as? String ?? "", points: (item["Points"] as? NSNumber)?.intValue ?? 0, unlocked: !soft.isEmpty || !hard.isEmpty, hardcore: !hard.isEmpty, unlockedAt: hard.isEmpty ? soft : hard, badgeUrl: badgeURL(item["BadgeName"] as? String), manual: nil)
        }.sorted { $0.title < $1.title }
        return Self(username: username, gameID: expectedID, title: title, achievements: achievements, updatedAt: Date())
    }

    static func decodePatchAndUnlocks(patchData: Data,
                                      softcoreUnlocksData: Data,
                                      hardcoreUnlocksData: Data?,
                                      username: String,
                                      expectedID: Int) throws -> Self {
        guard let patchRoot = try JSONSerialization.jsonObject(with: patchData) as? [String: Any],
              (patchRoot["Success"] as? Bool) == true,
              let patch = patchRoot["PatchData"] as? [String: Any],
              (patch["ID"] as? NSNumber)?.intValue == expectedID else {
            throw PocketError.message("O RetroAchievements não retornou o conjunto de conquistas para o jogo.")
        }

        func unlockSet(from data: Data?) -> Set<Int> {
            guard let data,
                  let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  (root["Success"] as? Bool) == true,
                  let ids = root["UserUnlocks"] as? [NSNumber] else {
                return []
            }
            return Set(ids.map(\.intValue))
        }

        let hardcoreUnlocked = unlockSet(from: hardcoreUnlocksData)
        let allUnlocked = unlockSet(from: softcoreUnlocksData).union(hardcoreUnlocked)
        let title = (patch["Title"] as? String) ?? "Jogo RetroAchievements"
        let rows = (patch["Achievements"] as? [[String: Any]]) ?? []
        let achievements = rows.compactMap { row -> Game.Achievement? in
            if let flags = (row["Flags"] as? NSNumber)?.intValue, flags != 3 {
                return nil
            }
            guard let idNum = (row["ID"] as? NSNumber)?.intValue,
                  let achTitle = row["Title"] as? String else {
                return nil
            }
            let isHardcore = hardcoreUnlocked.contains(idNum)
            let isUnlocked = allUnlocked.contains(idNum)
            return Game.Achievement(
                id: String(idNum),
                title: achTitle,
                description: row["Description"] as? String ?? "",
                points: (row["Points"] as? NSNumber)?.intValue ?? 0,
                unlocked: isUnlocked,
                hardcore: isHardcore,
                unlockedAt: "",
                badgeUrl: badgeURL(row["BadgeName"] as? String),
                manual: nil
            )
        }.sorted { $0.title < $1.title }
        return Self(username: username, gameID: expectedID, title: title, achievements: achievements, updatedAt: Date())
    }
}

enum PocketError: LocalizedError {
    case message(String)
    var errorDescription: String? { if case .message(let value) = self { return value }; return nil }
}

enum PocketRules {
    static let extensions: Set<String> = ["gba", "gb", "gbc", "nes", "sfc", "smc", "n64", "z64", "v64", "nds", "sms", "gg", "md", "gen", "smd", "32x", "pce", "neo", "ws", "wsc", "a26", "bin", "chd", "pbp", "iso", "cso", "cdi", "rvz", "gcz", "ciso", "gcm", "cue", "m3u", "gdi", "wad", "zip", "7z", "3ds", "3dsx", "z3dsx", "cci", "zcci", "cxi", "zcxi", "app", "elf", "axf"]
    static func safeFilename(_ value: String) -> Bool {
        !value.isEmpty && value != "." && value != ".." && !value.contains("/") && !value.contains("\\") && !value.contains("\0")
    }
    static func launchURL(_ filename: String) -> URL? {
        guard safeFilename(filename) else { return nil }
        var parts = URLComponents(); parts.scheme = "retroarch"; parts.host = "game"; parts.path = "/" + filename
        return parts.url
    }
}

actor PocketFiles {
    private let root: URL
    init(root: URL? = nil) {
        self.root = root ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("ClassicsEverywhere", isDirectory: true)
    }
    func load() throws -> [PocketClassic] {
        let index = root.appendingPathComponent("games.json")
        guard FileManager.default.fileExists(atPath: index.path) else { return [] }
        return try JSONDecoder().decode([PocketClassic].self, from: Data(contentsOf: index))
    }
    func save(_ games: [PocketClassic]) throws {
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        try JSONEncoder().encode(games).write(to: root.appendingPathComponent("games.json"), options: [.atomic, .completeFileProtectionUnlessOpen])
    }
    func file(_ game: PocketClassic) throws -> URL {
        guard PocketRules.safeFilename(game.filename) else { throw PocketError.message("Nome de arquivo inválido.") }
        return root.appendingPathComponent(game.id.uuidString, isDirectory: true).appendingPathComponent(game.filename)
    }
    func importROM(_ source: URL) throws -> PocketClassic {
        let accessing = source.startAccessingSecurityScopedResource()
        defer { if accessing { source.stopAccessingSecurityScopedResource() } }
        guard PocketRules.extensions.contains(source.pathExtension.lowercased()), PocketRules.safeFilename(source.lastPathComponent) else {
            throw PocketError.message("Formato não aceito. Para jogos com vários arquivos, importe um pacote ZIP completo; não envie um CUE sem seus BINs.")
        }
        let values = try source.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey])
        guard values.isRegularFile == true, let size = values.fileSize, size > 0, size <= 8_589_934_592 else { throw PocketError.message("O arquivo precisa ser uma ROM válida de até 8 GB.") }
        let game = PocketClassic(id: UUID(), title: source.deletingPathExtension().lastPathComponent, filename: source.lastPathComponent)
        let destination = try file(game)
        try FileManager.default.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
        // File copy runs on this actor, away from the UI; original ROM and emulator saves are untouched.
        try FileManager.default.copyItem(at: source, to: destination)
        try FileManager.default.setAttributes([.protectionKey: FileProtectionType.completeUnlessOpen], ofItemAtPath: destination.path)
        return game
    }
}

actor PocketRAClient {
    private let session = URLSession(configuration: .ephemeral)
    private var userAgent: String { BrumOverlayClientMetadata.userAgent }

    static func parseGameIDResponse(_ data: Data) throws -> Int {
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              (json["Success"] as? Bool) == true else {
            let reason = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["Error"] as? String
            throw PocketError.message(reason ?? "RetroAchievements indisponível ao consultar o hash oficial.")
        }
        return max(0, (json["GameID"] as? NSNumber)?.intValue ?? 0)
    }

    private func postDoRequest(_ params: [(String, String)], timeout: TimeInterval = 20) async throws -> Data {
        var body = URLComponents()
        body.queryItems = params.map { URLQueryItem(name: $0.0, value: $0.1) }
        var request = URLRequest(url: URL(string: "https://retroachievements.org/dorequest.php")!, timeoutInterval: timeout)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.httpBody = Data((body.percentEncodedQuery ?? "").utf8)
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200, data.count <= 12 * 1024 * 1024 else {
            throw PocketError.message("RetroAchievements indisponível ou credencial inválida.")
        }
        return data
    }

    func resolveGameID(hash: String) async throws -> Int {
        let cleanHash = hash.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard cleanHash.count == 32, cleanHash.utf8.allSatisfy({ ($0 >= 48 && $0 <= 57) || ($0 >= 97 && $0 <= 102) }) else {
            throw PocketError.message("Hash RetroAchievements inválido para consulta.")
        }
        let data = try await postDoRequest([("r", "gameid"), ("m", cleanHash)], timeout: 15)
        return try Self.parseGameIDResponse(data)
    }

    func progress(gameID: Int, username: String, key: String) async throws -> PocketProgress {
        guard gameID > 0, !username.isEmpty, !key.isEmpty else { throw PocketError.message("Informe usuário e credenciais em Perfil → RetroAchievements.") }
        var url = URLComponents(string: "https://retroachievements.org/API/API_GetGameInfoAndUserProgress.php")!
        url.queryItems = [URLQueryItem(name: "y", value: key), URLQueryItem(name: "u", value: username), URLQueryItem(name: "g", value: String(gameID))]
        var request = URLRequest(url: url.url!, timeoutInterval: 20)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200, data.count <= 12 * 1024 * 1024 else { throw PocketError.message("RetroAchievements indisponível ou credencial inválida. Tente mais tarde; o progresso salvo foi mantido.") }
        return try PocketProgress.decode(data, username: username, expectedID: gameID)
    }

    func progressWithRuntimeToken(gameID: Int, username: String, token: String) async throws -> PocketProgress {
        guard gameID > 0, !username.isEmpty, !token.isEmpty else {
            throw PocketError.message("Entre com usuário e senha em Perfil → RetroAchievements.")
        }
        async let patchData = postDoRequest([("r", "patch"), ("u", username), ("t", token), ("g", String(gameID))])
        async let softcoreData = postDoRequest([("r", "unlocks"), ("u", username), ("t", token), ("g", String(gameID)), ("h", "0")])
        async let hardcoreData = postDoRequest([("r", "unlocks"), ("u", username), ("t", token), ("g", String(gameID)), ("h", "1")])
        return try PocketProgress.decodePatchAndUnlocks(
            patchData: try await patchData,
            softcoreUnlocksData: try await softcoreData,
            hardcoreUnlocksData: try? await hardcoreData,
            username: username,
            expectedID: gameID
        )
    }

    func loginRuntime(username: String, password: String) async throws -> (username: String, token: String) {
        let cleanUser = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanUser.isEmpty, !password.isEmpty else {
            throw PocketError.message("Informe usuário e senha RetroAchievements para entrar no runtime.")
        }
        var body = URLComponents()
        body.queryItems = [
            URLQueryItem(name: "r", value: "login2"),
            URLQueryItem(name: "u", value: cleanUser),
            URLQueryItem(name: "p", value: password)
        ]
        var request = URLRequest(url: URL(string: "https://retroachievements.org/dorequest.php")!, timeoutInterval: 20)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.httpBody = Data((body.percentEncodedQuery ?? "").utf8)
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              (json["Success"] as? Bool) == true,
              let token = json["Token"] as? String, !token.isEmpty else {
            let reason = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["Error"] as? String
            throw PocketError.message(reason ?? "Não foi possível autenticar no RetroAchievements. Confira usuário e senha.")
        }
        let canonUser = (json["User"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        return (username: (canonUser?.isEmpty == false ? canonUser! : cleanUser), token: token)
    }
}

@objc public final class BrumRASessionCredentials: NSObject {
    @objc public static func storedUsername() -> String? {
        guard let text = SecureStore.read(PocketClassicsStore.accountKey),
              let data = text.data(using: .utf8),
              let creds = try? JSONDecoder().decode(PocketClassicsStore.Credentials.self, from: data) else {
            return nil
        }
        let user = creds.username.trimmingCharacters(in: .whitespacesAndNewlines)
        return user.isEmpty ? nil : user
    }

    @objc public static func storedRuntimeToken() -> String? {
        guard let text = SecureStore.read(PocketClassicsStore.accountKey),
              let data = text.data(using: .utf8),
              let creds = try? JSONDecoder().decode(PocketClassicsStore.Credentials.self, from: data),
              let token = creds.runtimeToken?.trimmingCharacters(in: .whitespacesAndNewlines),
              !token.isEmpty else {
            return nil
        }
        return token
    }
}

enum DirectSaveConflictChoice: Sendable {
    case keepPhone
    case usePC
}

enum DirectSaveSyncOutcome: Sendable {
    case synced(String)
    case upToDate(String)
    case quarantined(String)
    case conflict(pcRevisionID: String?, phoneRevisionID: String?, gameID: String?)
}

@MainActor final class PocketClassicsStore: ObservableObject {
    static let autoSaveSyncKey = "brum-auto-save-sync-v1"
    static var autoSaveSyncEnabled: Bool {
        (UserDefaults.standard.object(forKey: autoSaveSyncKey) as? Bool) ?? true
    }

    @Published private(set) var games: [PocketClassic] = []
    @Published private(set) var busy = false
    @Published var message: String?
    @Published private(set) var status = ""
    @Published private(set) var lastSaveSyncSummary = ""
    @Published private(set) var runtimeRecords: [PocketRuntimeRecord] = []
    @Published private(set) var runtimeConfigured = false
    @Published private(set) var runtimeStatus = ""
    @Published private(set) var retroArchGames: [RetroArchLibraryGame] = []
    @Published private(set) var retroArchLibraryStatus = ""
    @Published private(set) var romFolderGames: [ROMFolderGame] = []
    @Published private(set) var romFolderConfigured = false
    @Published private(set) var romFolderName = "Downloads"
    @Published private(set) var romFolderStatus = ""
    @Published var pendingROMShare: ROMShareTicket?
    @Published private(set) var identifyingROMIDs: Set<String> = []
    @Published private(set) var identificationNotes: [String: String] = [:]
    private var unrecognizedROMKeys: [String: String] = [:]
    private var raCancellables: Set<AnyCancellable> = []
    private let runtime = PocketRuntimeFiles()
    private let playSessions = PocketPlaySessionFiles()
    private var integratedSessionActive = false
    private var preparingIntegratedLaunch = false
    @Published private(set) var pspSaveTransferActive = false
    private var activeIntegratedROM: ROMFolderGame?
    private var activeIntegratedIdentity: CanonicalGameIdentity?
    private static let pendingPspSaveKey = "brum-psp-auto-save-pending-v1"
    private var pspQueueRestoredFor = ""
    private var pspKnownBindings: [String: PspSaveTransfer.BoundGame] = [:]
    private var pspRetryState = PspAutoSaveSync.RetryState()
    private var pspQueueRunning = false
    private var allSaveQueuesRunning = false
    private var nativeRetryAfter: [String: Date] = [:]
    private var nativeAwaitingUser: Set<String> = []
    private let nativeSaveQueue = NativeAutoSaveQueue()
    private let saveConflictStore = SaveConflictStore()
    var saveSyncLocalFilesAvailable: Bool {
        !integratedSessionActive && !preparingIntegratedLaunch && !pspSaveTransferActive
    }
    private let retroArchFiles = RetroArchLibraryFiles()
    private let romFolder = ROMFolderAccess()
    private var timeBusy = false
    private let files = PocketFiles()
    private let api = PocketRAClient()
    private var loaded = false
    private var lastSync = Date.distantPast
    static let accountKey = "pocket-ra-credentials"

    init() {
        NotificationCenter.default.publisher(for: .BrumRetroAchievementsGameIdentified)
            .receive(on: RunLoop.main)
            .sink { [weak self] note in
                guard let info = note.userInfo else { return }
                let filename = (info["filename"] as? String) ?? ""
                let gameId = (info["gameId"] as? NSNumber)?.intValue ?? 0
                let hash = (info["hash"] as? String) ?? ""
                guard !filename.isEmpty, gameId > 0 else { return }
                Task { @MainActor [weak self] in
                    await self?.recordRuntimeIdentifiedGame(filename: filename, gameID: gameId, hash: hash)
                }
            }
            .store(in: &raCancellables)

        NotificationCenter.default.publisher(for: .BrumRetroAchievementsUnlocked)
            .receive(on: RunLoop.main)
            .sink { [weak self] note in
                guard let info = note.userInfo else { return }
                let filename = (info["filename"] as? String) ?? ""
                let gameId = (info["gameId"] as? NSNumber)?.intValue ?? 0
                Task { @MainActor [weak self] in
                    await self?.refreshProgressAfterUnlock(filename: filename, gameID: gameId)
                }
            }
            .store(in: &raCancellables)
    }
    struct Credentials: Codable {
        let username: String
        let key: String
        var runtimeToken: String? = nil
    }
    var credentials: Credentials? {
        guard let text = SecureStore.read(Self.accountKey), let data = text.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(Credentials.self, from: data)
    }
    func configure(username: String, key: String) throws {
        let cleanUser = username.trimmingCharacters(in: .whitespacesAndNewlines)
        let sameUser = credentials?.username.caseInsensitiveCompare(cleanUser) == .orderedSame
        let existingToken = sameUser ? credentials?.runtimeToken : nil
        let account = Credentials(
            username: cleanUser,
            key: key.trimmingCharacters(in: .whitespacesAndNewlines),
            runtimeToken: existingToken
        )
        guard !account.username.isEmpty, (!account.key.isEmpty || !(existingToken ?? "").isEmpty) else {
            throw PocketError.message("Preencha usuário e Web API Key.")
        }
        let json = try JSONEncoder().encode(account)
        try SecureStore.write(String(decoding: json, as: UTF8.self), account: Self.accountKey)
        lastSync = .distantPast
    }
    func authenticateRuntime(username: String, password: String) async throws {
        let result = try await api.loginRuntime(username: username, password: password)
        let sameUser = credentials?.username.caseInsensitiveCompare(result.username) == .orderedSame
        let existingKey = sameUser ? (credentials?.key ?? "") : ""
        let account = Credentials(username: result.username, key: existingKey, runtimeToken: result.token)
        let json = try JSONEncoder().encode(account)
        try SecureStore.write(String(decoding: json, as: UTF8.self), account: Self.accountKey)
        lastSync = .distantPast
    }
    func clearRuntimeToken() throws {
        guard let existing = credentials else { return }
        let updated = Credentials(username: existing.username, key: existing.key, runtimeToken: nil)
        let json = try JSONEncoder().encode(updated)
        try SecureStore.write(String(decoding: json, as: UTF8.self), account: Self.accountKey)
    }
    func restore(force: Bool = false) async {
        guard force || !loaded else { return }
        do {
            games = try await files.load()
            loaded = true
            retroArchGames = (try? await retroArchFiles.load()) ?? []
            romFolderConfigured = await romFolder.configured
            romFolderName = await romFolder.displayName
            await refreshROMFolder()
            await reloadRuntime()
        }
        catch { status = "Não foi possível ler o catálogo local. Seus arquivos foram preservados." }
    }
    func configureROMFolder(_ folder: URL) async {
        do {
            let scan = try await romFolder.configure(folder)
            romFolderConfigured = true
            romFolderName = await romFolder.displayName
            try await applyROMFolderScan(scan)
        } catch { message = error.localizedDescription }
    }
    func refreshROMFolder() async {
        let hasBookmark = await romFolder.configured
        romFolderConfigured = hasBookmark
        romFolderName = await romFolder.displayName
        do {
            try await applyROMFolderScan(try await romFolder.scan())
        } catch {
            romFolderGames = []
            if !hasBookmark {
                romFolderStatus = "Selecione uma pasta de ROMs em Perfil → Configurações do app → CLASSICS."
            } else {
                romFolderStatus = "A pasta precisa ser autorizada novamente em Perfil → Configurações do app → CLASSICS. Seus dados foram preservados."
            }
        }
    }
    private func applyROMFolderScan(_ scan: ROMFolderScan) async throws {
        var reconciled = games
        for rom in scan.games {
            if let index = reconciled.firstIndex(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }) {
                // Migrate only the display name. IDs, RetroAchievements progress and PC links stay intact.
                reconciled[index].title = rom.title
            } else {
                reconciled.append(PocketClassic(id: UUID(), title: rom.title, filename: rom.filename))
            }
        }
        if reconciled != games { try await files.save(reconciled); games = reconciled }
        romFolderGames = scan.games
        let duplicates = scan.duplicateFilenames > 0 ? " · \(scan.duplicateFilenames) arquivo(s) repetido(s) omitido(s)" : ""
        romFolderStatus = "\(scan.games.count) jogo(s) encontrado(s) em \(romFolderName)\(duplicates)."
    }
    func requestRetroArchLibrary() {
        retroArchLibraryStatus = "Consultando a biblioteca do RetroArch…"
        UIApplication.shared.open(RetroArchLibraryRules.queryURL()) { opened in
            if !opened { Task { @MainActor in self.retroArchLibraryStatus = "Instale a edição do RetroArch compatível com o BRUMCLASSICS+." } }
        }
    }
    func receiveRetroArchLibrary(_ url: URL, launcher: AppStore) async {
        do {
            let decoded = try RetroArchLibraryRules.decode(url)
            try await retroArchFiles.save(decoded)
            retroArchGames = decoded
            // Build the BRUM metadata/link record from RetroArch's real library.
            // Never infer ownership or delete an old record when a playlist changes.
            var reconciled = games
            for retro in decoded {
                let existingIndex = reconciled.firstIndex { $0.filename.caseInsensitiveCompare(retro.filename) == .orderedSame }
                let normalized = normalizedLibraryTitle(retro.titleName)
                let matchingPC = launcher.snapshot.games.filter { $0.isClassic && normalizedLibraryTitle($0.title) == normalized }
                if let index = existingIndex {
                    reconciled[index].importedIntoRetroArch = true
                    if reconciled[index].launcherGameID.isEmpty, matchingPC.count == 1 { reconciled[index].launcherGameID = matchingPC[0].id }
                } else {
                    reconciled.append(PocketClassic(id: UUID(), title: retro.titleName, filename: retro.filename,
                        launcherGameID: matchingPC.count == 1 ? matchingPC[0].id : "", importedIntoRetroArch: true))
                }
            }
            if reconciled != games { try await files.save(reconciled); games = reconciled }
            retroArchLibraryStatus = decoded.isEmpty ? "O RetroArch respondeu, mas sua biblioteca está vazia." : "\(decoded.count) jogo(s) disponível(is) para abrir diretamente."
        } catch { message = error.localizedDescription }
    }
    func retroArchGame(for launcherGame: Game) -> RetroArchLibraryGame? {
        if let link = games.first(where: { $0.launcherGameID == launcherGame.id }),
           let exact = retroArchGames.first(where: { $0.filename.caseInsensitiveCompare(link.filename) == .orderedSame }) { return exact }
        let normalized = normalizedLibraryTitle(launcherGame.title)
        let matches = retroArchGames.filter { normalizedLibraryTitle($0.titleName) == normalized }
        return matches.count == 1 ? matches[0] : nil
    }
    func launcherGame(for retro: RetroArchLibraryGame, launcher: AppStore) -> Game? {
        if let link = games.first(where: { $0.filename.caseInsensitiveCompare(retro.filename) == .orderedSame }),
           let exact = launcher.snapshot.games.first(where: { $0.isClassic && $0.id == link.launcherGameID }) { return exact }
        let normalized = normalizedLibraryTitle(retro.titleName)
        let matches = launcher.snapshot.games.filter { $0.isClassic && normalizedLibraryTitle($0.title) == normalized }
        return matches.count == 1 ? matches[0] : nil
    }
    func pocketGame(for retro: RetroArchLibraryGame) -> PocketClassic? {
        games.first { $0.filename.caseInsensitiveCompare(retro.filename) == .orderedSame }
    }
    func retroArchGame(for rom: ROMFolderGame) -> RetroArchLibraryGame? {
        retroArchGames.first { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }
    }
    func isImportedIntoRetroArch(_ rom: ROMFolderGame) -> Bool {
        retroArchGame(for: rom) != nil || games.contains {
            $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame && $0.importedIntoRetroArch
        }
    }
    func ensureClassicRecord(for rom: ROMFolderGame) async -> PocketClassic? {
        if let existing = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }) {
            return existing
        }
        guard loaded else { return nil }
        let created = PocketClassic(id: UUID(), title: rom.title, filename: rom.filename)
        let next = games + [created]
        do {
            try await files.save(next)
            games = next
            return created
        } catch {
            return nil
        }
    }
    private func recordLaunch(_ game: PocketClassic, launcher: AppStore) async {
        var launched = game
        launched.lastPlayedAt = Date()
        await update(launched)
        if !launched.launcherGameID.isEmpty { await launcher.recordLocalLaunch(gameID: launched.launcherGameID, at: launched.lastPlayedAt ?? Date()) }
    }
    func launcherGame(for rom: ROMFolderGame, launcher: AppStore) -> Game? {
        if let link = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame && !$0.launcherGameID.isEmpty }),
           let exact = launcher.snapshot.games.first(where: { $0.isClassic && $0.id == link.launcherGameID }) { return exact }
        if let retro = retroArchGame(for: rom), let exact = launcherGame(for: retro, launcher: launcher) { return exact }
        let normalized = normalizedLibraryTitle(rom.title)
        let matches = launcher.snapshot.games.filter { $0.isClassic && normalizedLibraryTitle($0.title) == normalized }
        return matches.count == 1 ? matches[0] : nil
    }
    private func normalizedLibraryTitle(_ value: String) -> String {
        RetroArchLibraryRules.normalizedTitle(ROMTitleRules.clean(value))
    }
    func prepareIntegratedROM(_ rom: ROMFolderGame, launcher: AppStore) async throws -> EmulationLaunchDescriptor {
        guard !integratedSessionActive, !pspSaveTransferActive, !preparingIntegratedLaunch else { throw PocketError.message("Feche o jogo atual e aguarde a preparação ou o Save Sync PSP terminar antes de abrir outro jogo.") }
        preparingIntegratedLaunch = true
        defer { preparingIntegratedLaunch = false }
        guard IntegratedEmulatorSupport.supports(rom) else {
            throw PocketError.message(IntegratedEmulatorSupport.availabilityReason(for: rom))
        }
        guard var record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }) else {
            throw PocketError.message("Atualize a pasta de ROMs novamente antes de jogar.")
        }
        if record.launcherGameID.isEmpty, let matched = launcherGame(for: rom, launcher: launcher) {
            record.launcherGameID = matched.id
            record.title = matched.title
            await update(record)
        }
        if rom.relativePath.hasPrefix(ROMFolderScanner.drivePrefix) {
            let cp = await ClassicDriveCloudService.shared.currentCheckpoint()
            if let driveMatch = cp.items.first(where: { item in
                if let local = item.downloadedLocalPath {
                    return URL(fileURLWithPath: local).lastPathComponent.caseInsensitiveCompare(rom.filename) == .orderedSame
                }
                return item.name.caseInsensitiveCompare(rom.filename) == .orderedSame
            }) {
                _ = try await ClassicDriveCloudService.shared.verifyLocalCopyIntegrity(fileID: driveMatch.id)
            }
        }
        activeIntegratedROM = rom
        if IntegratedEmulatorSupport.system(for: rom) == .playStationPortable {
            try PspSaveTransfer.recover(root: PspSaveTransfer.savedataRoot(), historyRoot: PspSaveTransfer.historyRoot())
        }
        if Self.autoSaveSyncEnabled && launcher.connection == .online && IntegratedEmulatorSupport.system(for: rom) != .playStationPortable {
            await runBoundedPreLaunchSync(rom, launcher: launcher)
        }
        let staged = try await romFolder.stageForIntegratedPlay(rom)
        let descriptor = try await Task.detached(priority: .userInitiated) {
            try EmulationLaunchBuilder.prepare(
                romURL: staged,
                title: rom.title,
                originalFilename: rom.filename,
                expectedSystem: IntegratedEmulatorSupport.system(for: rom),
                retroAchievementsGameID: Int(record.retroAchievementID) ?? 0
            )
        }.value
        activeIntegratedIdentity = descriptor.identity
        if descriptor.identity.systemID == .playStationPortable {
            if Self.autoSaveSyncEnabled {
                setPspSavePending(rom, launcher: launcher, pending: true)
                if launcher.connection == .online {
                    await syncPspSaveAutomatically(rom, identity: descriptor.identity, launcher: launcher, beforeLaunch: true)
                } else { lastSaveSyncSummary = "Save PSP local preservado. O envio será tentado ao reconectar o PC." }
                // Preflight may have acknowledged an old save. Persist a fresh
                // session entry before the core can run or emit onReady.
                setPspSavePending(rom, launcher: launcher, pending: true)
            }
        }
        try Task.checkCancellation()
        // Reserve the session before returning the descriptor. The controller
        // can begin running before its onReady callback reaches MainActor.
        integratedSessionActive = true
        return descriptor
    }
    func beginIntegratedPlay(_ rom: ROMFolderGame, launcher: AppStore) async {
        activeIntegratedROM = rom
        guard let record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }) else { return }
        integratedSessionActive = true
        if IntegratedEmulatorSupport.system(for: rom) == .playStationPortable, Self.autoSaveSyncEnabled {
            setPspSavePending(rom, launcher: launcher, pending: true)
        }
        do { try await runtime.prepare(record, allGames: games) }
        catch { runtimeStatus = "O jogo iniciou, mas o contador preciso não pôde ser preparado: \(error.localizedDescription)" }
        do {
            try await playSessions.begin(record, integrated: true)
            await recordLaunch(record, launcher: launcher)
        } catch { runtimeStatus = "O jogo iniciou, mas o registro da sessão falhou: \(error.localizedDescription)" }
    }
    func finishIntegratedPlay(launcher: AppStore) async {
        let finishedROM = activeIntegratedROM
        let finishedIdentity = activeIntegratedIdentity
        activeIntegratedROM = nil
        activeIntegratedIdentity = nil
        integratedSessionActive = false
        if let finishedROM, Self.autoSaveSyncEnabled, IntegratedEmulatorSupport.system(for: finishedROM) == .playStationPortable {
            // Persist before any await: a lost connection or a new session must
            // not discard the save waiting to be synchronized.
            setPspSavePending(finishedROM, launcher: launcher, pending: true)
        }
        await finishPlaySession(launcher: launcher, synchronizeHours: false)
        if let finishedROM, Self.autoSaveSyncEnabled, IntegratedEmulatorSupport.system(for: finishedROM) == .playStationPortable,
           launcher.connection == .online {
            await syncPspSaveAutomatically(finishedROM, identity: finishedIdentity, launcher: launcher)
        }
        if let finishedROM, Self.autoSaveSyncEnabled,
           IntegratedEmulatorSupport.system(for: finishedROM) != .playStationPortable {
            await handlePostEmulatorNativeSaveSync(finishedROM, identity: finishedIdentity, launcher: launcher)
        }
        await syncHours(launcher: launcher)
    }

    private func handlePostEmulatorNativeSaveSync(_ rom: ROMFolderGame, identity explicitIdentity: CanonicalGameIdentity?, launcher: AppStore) async {
        do {
            let resolvedIdentity: CanonicalGameIdentity
            if let explicitIdentity {
                resolvedIdentity = explicitIdentity
            } else {
                let stagedROM = try await romFolder.stageForIntegratedPlay(rom)
                let expectedSystem = IntegratedEmulatorSupport.system(for: rom)
                resolvedIdentity = try await Task.detached(priority: .userInitiated) {
                    try ROMContentInspector.inspect(url: stagedROM, filename: rom.filename, expectedSystem: expectedSystem)
                }.value
            }
            guard let local = try NativeSaveTransfer.inspectLocalBatterySave(for: resolvedIdentity) else { return }
            let record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame })
            let gameID = [record?.launcherGameID, launcherGame(for: rom, launcher: launcher)?.id]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }.first { !$0.isEmpty } ?? ""
            let queueEntry = NativeAutoSaveQueue.Entry(
                gameKey: resolvedIdentity.canonicalGameID,
                linkedGameId: gameID,
                title: rom.title,
                systemId: resolvedIdentity.systemID.rawValue,
                savePath: local.file.path,
                manifestPath: local.file.deletingPathExtension().appendingPathExtension("save.json").path,
                sha256: local.sha256
            )
            guard launcher.connection == .online else {
                try nativeSaveQueue.enqueue(queueEntry)
                lastSaveSyncSummary = "Sincronização em rede local (LAN): save .srm salvo na fila offline e será enviado ao reconectar."
                return
            }
            do {
                let outcome = try await syncNativeSaveDirectly(rom, launcher: launcher)
                switch outcome {
                case .conflict(let pcRev, let phoneRev, let resolvedID):
                    try? nativeSaveQueue.enqueue(queueEntry)
                    nativeSaveQueue.markConflict(gameKey: queueEntry.gameKey, reason: "Conflito entre iPhone e PC; nenhuma versão foi sobrescrita.")
                    saveConflictStore.record(SaveConflictStore.ConflictRecord(
                        gameKey: queueEntry.gameKey,
                        gameId: resolvedID ?? gameID,
                        title: rom.title,
                        pcRevisionId: pcRev ?? "",
                        mobileRevisionId: phoneRev ?? local.revisionId,
                        savePath: local.file.path,
                        message: "Conflito 409/divergência preservando as duas revisões."
                    ))
                    lastSaveSyncSummary = "Conflito no Auto Save Sync: toque em Sincronizar Save com PC."
                case .quarantined(let text):
                    try? nativeSaveQueue.enqueue(queueEntry)
                    nativeSaveQueue.markConflict(gameKey: queueEntry.gameKey, reason: text)
                    saveConflictStore.record(SaveConflictStore.ConflictRecord(
                        gameKey: queueEntry.gameKey,
                        gameId: gameID,
                        title: rom.title,
                        pcRevisionId: "",
                        mobileRevisionId: local.revisionId,
                        savePath: local.file.path,
                        message: text
                    ))
                    lastSaveSyncSummary = text
                case .synced(let text), .upToDate(let text):
                    nativeSaveQueue.remove(gameKey: queueEntry.gameKey)
                    saveConflictStore.remove(gameKey: queueEntry.gameKey)
                    lastSaveSyncSummary = text
                }
            } catch {
                try? nativeSaveQueue.enqueue(queueEntry)
                nativeSaveQueue.markFailed(gameKey: queueEntry.gameKey, reason: error.localizedDescription)
                lastSaveSyncSummary = "Save local (.srm) na fila offline; nova tentativa ao reconectar: \(error.localizedDescription)"
            }
        } catch {
            lastSaveSyncSummary = "Save local mantido; sincronização pendente: \(error.localizedDescription)"
        }
    }
    private func runBoundedPreLaunchSync(_ rom: ROMFolderGame, launcher: AppStore) async {
        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor [weak self] in
                guard let self else { return }
                do {
                    let outcome = try await self.syncNativeSaveDirectly(rom, launcher: launcher, pullOnly: true)
                    switch outcome {
                    case .conflict:
                        self.lastSaveSyncSummary = "Conflito detectado no Save Sync — toque em Sincronizar Save para escolher."
                    case .synced(let text):
                        self.lastSaveSyncSummary = text
                    case .upToDate, .quarantined:
                        break
                    }
                } catch {
                    self.lastSaveSyncSummary = "Save local mantido para esta sessão."
                }
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: 2_500_000_000)
            }
            _ = await group.next()
            group.cancelAll()
        }
    }
    func syncNativeSaveDirectly(_ rom: ROMFolderGame,
                                launcher: AppStore,
                                conflictChoice: DirectSaveConflictChoice? = nil,
                                pullOnly: Bool = false) async throws -> DirectSaveSyncOutcome {
        guard !integratedSessionActive, !pspSaveTransferActive else {
            throw PocketError.message("Feche o jogo e aguarde a transferência atual antes de sincronizar o save.")
        }
        pspSaveTransferActive = true
        launcher.beginSaveSyncActivity()
        defer { pspSaveTransferActive = false; launcher.endSaveSyncActivity() }
        try requireBatterySaveFormat(rom)
        guard IntegratedEmulatorSupport.supports(rom) else {
            throw PocketError.message("Este jogo não usa um núcleo integrado compatível com save nativo.")
        }
        let stagedROM = try await romFolder.stageForIntegratedPlay(rom)
        let expectedSystem = IntegratedEmulatorSupport.system(for: rom)
        let identity = try await Task.detached(priority: .userInitiated) {
            try ROMContentInspector.inspect(url: stagedROM, filename: rom.filename, expectedSystem: expectedSystem)
        }.value
        nativeAwaitingUser.remove(identity.canonicalGameID)
        let record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame })
        let gameID = [record?.launcherGameID, launcherGame(for: rom, launcher: launcher)?.id]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }.first { !$0.isEmpty }
        return try await syncBoundNativeSave(identity, launcher: launcher, preferredGameID: gameID,
                                            conflictChoice: conflictChoice, pullOnly: pullOnly)
    }

    private func syncBoundNativeSave(_ identity: CanonicalGameIdentity, launcher: AppStore,
                                     preferredGameID: String? = nil,
                                     conflictChoice: DirectSaveConflictChoice? = nil,
                                     pullOnly: Bool = false) async throws -> DirectSaveSyncOutcome {
        guard launcher.connection == .online,
              let fingerprint = launcher.configuration?.fingerprint else {
            throw BridgeError.unreachable
        }
        let catalog = try await launcher.nativeSaveCatalog(for: identity)
        try Task.checkCancellation()
        guard launcher.configuration?.fingerprint == fingerprint, launcher.connection == .online, !integratedSessionActive else {
            throw BridgeError.invalidResponse("O computador ou a sessão mudou durante o Save Sync. A partida foi preservada.")
        }
        if catalog.pcGameRunning == true {
            throw PocketError.message("Feche este jogo no computador antes de sincronizar o save.")
        }
        try NativeSaveTransfer.checkProfileBinding(for: identity, profileID: catalog.activeProfileId,
                                                   launcherFingerprint: fingerprint)
        let catalogGameID = catalog.resolvedGameId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedGameID = [preferredGameID,
                              catalogGameID,
                              catalog.candidates.first?.gameId]
            .compactMap { value -> String? in
                guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else { return nil }
                return trimmed
            }
            .first
        let matchingCandidate = catalog.candidates.first(where: { candidate in
            (resolvedGameID == nil || candidate.gameId == resolvedGameID) &&
            candidate.files.count == 1 &&
            (candidate.files.first?.name.lowercased().hasSuffix(".srm") ?? false)
        }) ?? catalog.candidates.first(where: { candidate in
            candidate.files.count == 1 &&
            (candidate.files.first?.name.lowercased().hasSuffix(".srm") ?? false)
        })
        let pcActiveTrimmed = catalog.pcActiveRevisionId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let pcRevision = (pcActiveTrimmed?.isEmpty == false ? pcActiveTrimmed : nil) ?? matchingCandidate?.revisionId
        let local = try NativeSaveTransfer.inspectLocalBatterySave(for: identity)
        let baseRevision = NativeSaveTransfer.readLastSyncedRevision(for: identity)

        let action: NativeSaveSyncAction
        switch conflictChoice {
        case .keepPhone: action = .upload
        case .usePC: action = .download
        case nil: action = NativeSaveTransfer.classifySync(localRevision: local?.revisionId,
                                                           remoteRevision: pcRevision,
                                                           baseRevision: baseRevision)
        }

        switch action {
        case .inSync:
            guard local != nil || pcRevision != nil else {
                return .upToDate("Nenhum save nativo foi encontrado nos destinos consultados. Nenhuma partida foi entregue.")
            }
            if let agreedRevision = local?.revisionId ?? pcRevision {
                try NativeSaveTransfer.recordSyncedRevision(agreedRevision, for: identity,
                                                            profileID: catalog.activeProfileId,
                                                            launcherFingerprint: fingerprint)
            }
            nativeSaveQueue.remove(gameKey: identity.canonicalGameID)
            saveConflictStore.remove(gameKey: identity.canonicalGameID)
            let msg = "Save já sincronizado com o PC."
            lastSaveSyncSummary = msg
            return .upToDate(msg)

        case .download:
            guard catalog.downloadEnabled,
                  let candidate = matchingCandidate,
                  let file = candidate.files.first else {
                let msg = local == nil
                    ? "Nenhum save nativo encontrado ainda para este jogo."
                    : "O PC ainda não possui um backup de bateria compatível para esta ROM."
                if local == nil {
                    lastSaveSyncSummary = msg
                    return .upToDate(msg)
                }
                throw PocketError.message(msg)
            }
            if local?.revisionId == candidate.revisionId {
                try NativeSaveTransfer.recordSyncedRevision(candidate.revisionId, for: identity,
                                                            profileID: catalog.activeProfileId,
                                                            launcherFingerprint: fingerprint)
                let msg = "Save já sincronizado com o PC."
                lastSaveSyncSummary = msg
                return .upToDate(msg)
            }
            let stagedFile = try await launcher.stageNativeSave(for: identity, candidate: candidate, file: file)
            defer {
                let temporaryDirectory = stagedFile.deletingLastPathComponent()
                if UUID(uuidString: temporaryDirectory.lastPathComponent) != nil {
                    try? FileManager.default.removeItem(at: temporaryDirectory)
                }
            }
            try Task.checkCancellation()
            guard launcher.configuration?.fingerprint == fingerprint, launcher.connection == .online, !integratedSessionActive else {
                throw BridgeError.invalidResponse("O computador ou a sessão mudou antes de aplicar o save. A partida foi preservada.")
            }
            _ = try NativeSaveTransfer.installStagedBatterySave(stagedFile, identity: identity,
                                                                candidate: candidate, allowReplace: true)
            try NativeSaveTransfer.recordSyncedRevision(candidate.revisionId, for: identity,
                                                        profileID: catalog.activeProfileId,
                                                        launcherFingerprint: fingerprint)
            nativeSaveQueue.remove(gameKey: identity.canonicalGameID)
            saveConflictStore.remove(gameKey: identity.canonicalGameID)
            let msg = "Sincronização em rede local (LAN): save do PC aplicado automaticamente no iPhone."
            lastSaveSyncSummary = msg
            return .synced(msg)

        case .upload:
            if pullOnly {
                return .upToDate("Save local mais recente pronto para enviar ao sair.")
            }
            guard let local else {
                let msg = "Este jogo ainda não possui save nativo do BRUM Core no iPhone."
                lastSaveSyncSummary = msg
                return .upToDate(msg)
            }
            let receipt = try await launcher.directSyncNativeSave(
                local,
                identity: identity,
                gameID: resolvedGameID,
                profileID: catalog.activeProfileId,
                baseRevision: baseRevision,
                forceApply: conflictChoice == .keepPhone
            )
            try Task.checkCancellation()
            guard launcher.configuration?.fingerprint == fingerprint, launcher.connection == .online, !integratedSessionActive else {
                throw BridgeError.invalidResponse("O computador ou a sessão mudou antes da confirmação do save. A cópia local foi preservada.")
            }
            switch receipt.status {
            case "applied":
                let syncedRev = receipt.revisionId ?? local.revisionId
                try NativeSaveTransfer.recordSyncedRevision(syncedRev, for: identity,
                                                            profileID: catalog.activeProfileId,
                                                            launcherFingerprint: fingerprint)
                nativeSaveQueue.remove(gameKey: identity.canonicalGameID)
                saveConflictStore.remove(gameKey: identity.canonicalGameID)
                let msg = "Save do iPhone aplicado diretamente no PC."
                lastSaveSyncSummary = msg
                return .synced(msg)
            case "in-sync":
                let syncedRev = receipt.revisionId ?? local.revisionId
                try NativeSaveTransfer.recordSyncedRevision(syncedRev, for: identity,
                                                            profileID: catalog.activeProfileId,
                                                            launcherFingerprint: fingerprint)
                nativeSaveQueue.remove(gameKey: identity.canonicalGameID)
                saveConflictStore.remove(gameKey: identity.canonicalGameID)
                let msg = "Save já sincronizado com o PC."
                lastSaveSyncSummary = msg
                return .upToDate(msg)
            case "conflict":
                let msg = "Conflito de save: tanto o iPhone quanto o PC têm progresso diferente."
                saveConflictStore.record(SaveConflictStore.ConflictRecord(
                    gameKey: identity.canonicalGameID,
                    gameId: receipt.gameId ?? resolvedGameID ?? "",
                    pcRevisionId: receipt.pcRevisionId ?? pcRevision ?? "",
                    mobileRevisionId: receipt.mobileRevisionId ?? local.revisionId,
                    savePath: local.file.path,
                    message: msg
                ))
                lastSaveSyncSummary = msg
                return .conflict(pcRevisionID: receipt.pcRevisionId ?? pcRevision,
                                 phoneRevisionID: receipt.mobileRevisionId ?? local.revisionId,
                                 gameID: receipt.gameId ?? resolvedGameID)
            default:
                try NativeSaveTransfer.bindProfile(for: identity, profileID: catalog.activeProfileId,
                                                   launcherFingerprint: fingerprint)
                let msg = receipt.message ?? "Save enviado para a caixa de entrada no Cofre de Saves do PC."
                lastSaveSyncSummary = msg
                return .quarantined(msg)
            }

        case .conflict:
            let msg = "Conflito de save: tanto o iPhone quanto o PC têm progresso diferente."
            saveConflictStore.record(SaveConflictStore.ConflictRecord(
                gameKey: identity.canonicalGameID,
                gameId: resolvedGameID ?? "",
                pcRevisionId: pcRevision ?? "",
                mobileRevisionId: local?.revisionId ?? "",
                savePath: local?.file.path ?? "",
                message: msg
            ))
            lastSaveSyncSummary = msg
            return .conflict(pcRevisionID: pcRevision, phoneRevisionID: local?.revisionId, gameID: resolvedGameID)
        }
    }
    func sendNativeSaveToPC(_ rom: ROMFolderGame, launcher: AppStore) async throws -> String {
        try requireBatterySaveFormat(rom)
        guard IntegratedEmulatorSupport.supports(rom) else {
            throw PocketError.message("Este jogo não usa um núcleo integrado compatível com save nativo.")
        }
        guard let record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }),
              !record.launcherGameID.isEmpty else {
            throw PocketError.message("Vincule este jogo à cópia do PC antes de enviar o save.")
        }
        let staged = try await romFolder.stageForIntegratedPlay(rom)
        let expectedSystem = IntegratedEmulatorSupport.system(for: rom)
        let identity = try await Task.detached(priority: .userInitiated) {
            try ROMContentInspector.inspect(url: staged, filename: rom.filename, expectedSystem: expectedSystem)
        }.value
        guard let local = try NativeSaveTransfer.inspectLocalBatterySave(for: identity) else {
            throw PocketError.message("Este jogo ainda não possui save nativo do BRUM Core no iPhone.")
        }
        let catalog = try await launcher.nativeSaveCatalog(for: identity)
        guard catalog.transferEnabled else {
            throw PocketError.message("Atualize o Launcher Beta para habilitar o envio de saves.")
        }
        guard let fingerprint = launcher.configuration?.fingerprint else { throw BridgeError.notPaired }
        try NativeSaveTransfer.checkProfileBinding(for: identity, profileID: catalog.activeProfileId,
                                                   launcherFingerprint: fingerprint)
        if catalog.candidates.contains(where: { $0.revisionId == local.revisionId }) {
            try NativeSaveTransfer.bindProfile(for: identity, profileID: catalog.activeProfileId,
                                               launcherFingerprint: fingerprint)
            return "O save do iPhone já está no Cofre do PC."
        }
        let hasOtherPCSave = !catalog.candidates.isEmpty
        try await launcher.uploadNativeSave(local, identity: identity,
                                            gameID: record.launcherGameID, profileID: catalog.activeProfileId)
        try NativeSaveTransfer.bindProfile(for: identity, profileID: catalog.activeProfileId,
                                           launcherFingerprint: fingerprint)
        return hasOtherPCSave
            ? "Conflito preservado: o PC tem outro progresso. Seu save foi enviado à caixa de entrada; escolha manualmente no Cofre de Saves qual versão aplicar."
            : "Save enviado e verificado. No PC, abra Cofre de Saves e escolha APLICAR AO BRUM CORE PC."
    }
    func receiveNativeSaveFromPC(_ rom: ROMFolderGame, launcher: AppStore) async throws -> String {
        try requireBatterySaveFormat(rom)
        guard IntegratedEmulatorSupport.supports(rom) else {
            throw PocketError.message("Este jogo não usa um núcleo integrado compatível com save nativo.")
        }
        guard let record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }),
              !record.launcherGameID.isEmpty else {
            throw PocketError.message("Vincule este jogo à cópia do PC antes de receber o save.")
        }
        let stagedROM = try await romFolder.stageForIntegratedPlay(rom)
        let expectedSystem = IntegratedEmulatorSupport.system(for: rom)
        let identity = try await Task.detached(priority: .userInitiated) {
            try ROMContentInspector.inspect(url: stagedROM, filename: rom.filename, expectedSystem: expectedSystem)
        }.value
        let catalog = try await launcher.nativeSaveCatalog(for: identity)
        guard catalog.downloadEnabled,
              let candidate = catalog.candidates.first(where: { $0.gameId == record.launcherGameID }),
              candidate.files.count == 1, let file = candidate.files.first,
              file.name.lowercased().hasSuffix(".srm") else {
            throw PocketError.message("O PC ainda não possui um backup de bateria compatível para esta ROM.")
        }
        guard let fingerprint = launcher.configuration?.fingerprint else { throw BridgeError.notPaired }
        try NativeSaveTransfer.checkProfileBinding(for: identity, profileID: catalog.activeProfileId,
                                                   launcherFingerprint: fingerprint)
        let local = try NativeSaveTransfer.inspectLocalBatterySave(for: identity)
        if local?.revisionId == candidate.revisionId {
            try NativeSaveTransfer.bindProfile(for: identity, profileID: catalog.activeProfileId,
                                               launcherFingerprint: fingerprint)
            return "O save do iPhone já corresponde ao backup do PC."
        }
        let staged = try await launcher.stageNativeSave(for: identity, candidate: candidate, file: file)
        defer {
            let temporaryDirectory = staged.deletingLastPathComponent()
            if UUID(uuidString: temporaryDirectory.lastPathComponent) != nil {
                try? FileManager.default.removeItem(at: temporaryDirectory)
            }
        }
        let applied = try NativeSaveTransfer.installStagedBatterySave(staged, identity: identity,
                                                                      candidate: candidate, allowReplace: true)
        try NativeSaveTransfer.bindProfile(for: identity, profileID: catalog.activeProfileId,
                                           launcherFingerprint: fingerprint)
        return applied ? "Save do PC aplicado ao BRUM Core. A versão anterior do iPhone foi preservada." :
                         "O save do iPhone já corresponde ao backup do PC."
    }
    private func requireBatterySaveFormat(_ rom: ROMFolderGame) throws {
        if IntegratedEmulatorSupport.system(for: rom) == .playStationPortable {
            throw PocketError.message("Os saves de PSP ficam locais em PSP/SAVEDATA. O Save Sync de bateria SRM ainda não suporta esse formato; nenhum save foi alterado.")
        }
    }

    func preparePspSaveIdentity(_ rom: ROMFolderGame) async throws -> CanonicalGameIdentity {
        guard !integratedSessionActive, !preparingIntegratedLaunch, IntegratedEmulatorSupport.system(for: rom) == .playStationPortable else {
            throw PocketError.message("Feche a emulação no iPhone antes de sincronizar saves PSP.")
        }
        let staged = try await romFolder.stageForIntegratedPlay(rom)
        return try await Task.detached(priority: .userInitiated) {
            try ROMContentInspector.inspect(url: staged, filename: rom.filename, expectedSystem: .playStationPortable)
        }.value
    }

    func inspectPspDiscIdentity(for rom: ROMFolderGame) async -> PspDiscIdentity? {
        try? await romFolder.inspectPspDiscIdentity(for: rom)
    }

    func beginPspSaveTransfer() throws {
        guard !integratedSessionActive, !preparingIntegratedLaunch, !pspSaveTransferActive else { throw PocketError.message("Feche o jogo e aguarde a transferência atual.") }
        pspSaveTransferActive = true
    }

    func endPspSaveTransfer() { pspSaveTransferActive = false }

    private func pendingPspSaves() -> [String: String] {
        let stored = UserDefaults.standard.dictionary(forKey: Self.pendingPspSaveKey) as? [String: String] ?? [:]
        return stored.filter { $0.key.utf8.count <= 2140 && $0.key.count > 65 &&
            $0.value.range(of: #"^[a-fA-F0-9]{64}$"#, options: .regularExpression) != nil &&
            $0.key.hasPrefix($0.value.lowercased() + "|") }
    }

    private func setPspSavePending(_ rom: ROMFolderGame, launcher: AppStore, pending: Bool) {
        guard let fingerprint = launcher.configuration?.fingerprint else { return }
        var entries = pendingPspSaves()
        let key = fingerprint.lowercased() + "|" + rom.id
        if pending {
            entries[key] = fingerprint
            pspRetryState.schedule(key)
        } else if entries[key]?.caseInsensitiveCompare(fingerprint) == .orderedSame {
            entries.removeValue(forKey: key)
        }
        UserDefaults.standard.set(entries, forKey: Self.pendingPspSaveKey)
        updatePspSaveIndicator(launcher)
    }

    private func updatePspSaveIndicator(_ launcher: AppStore) {
        let pin = launcher.configuration?.fingerprint ?? ""
        let count = Self.autoSaveSyncEnabled ? pendingPspSaves().values.filter { $0.caseInsensitiveCompare(pin) == .orderedSame }.count : 0
        launcher.setPendingPspSaveSyncCount(count)
    }

    func acknowledgePspSaveSync(_ rom: ROMFolderGame, identity: CanonicalGameIdentity? = nil, launcher: AppStore) {
        setPspSavePending(rom, launcher: launcher, pending: false)
        if let identity, let pin = launcher.configuration?.fingerprint {
            acknowledgePspBinding(identity, fingerprint: pin, launcher: launcher)
        }
    }

    func schedulePspSaveSync(_ rom: ROMFolderGame, launcher: AppStore) {
        if Self.autoSaveSyncEnabled { setPspSavePending(rom, launcher: launcher, pending: true) }
    }

    private func pspBindingQueueKey(_ identity: CanonicalGameIdentity, fingerprint: String) -> String {
        fingerprint.lowercased() + "|binding:" + identity.canonicalGameID
    }

    private func acknowledgePspBinding(_ identity: CanonicalGameIdentity, fingerprint: String, launcher: AppStore) {
        guard launcher.configuration?.fingerprint.caseInsensitiveCompare(fingerprint) == .orderedSame else { return }
        let key = pspBindingQueueKey(identity, fingerprint: fingerprint)
        var entries = pendingPspSaves()
        entries.removeValue(forKey: key)
        pspRetryState.schedule(key)
        UserDefaults.standard.set(entries, forKey: Self.pendingPspSaveKey)
        updatePspSaveIndicator(launcher)
    }

    func restorePspSaveQueue(launcher: AppStore, force: Bool = false) async {
        guard Self.autoSaveSyncEnabled, let pin = launcher.configuration?.fingerprint,
              force || pspQueueRestoredFor != pin.lowercased() else { return }
        pspQueueRestoredFor = pin.lowercased()
        do {
            let scan = try await Task.detached(priority: .utility) {
                try PspSaveTransfer.associatedGames(fingerprint: pin)
            }.value
            guard launcher.configuration?.fingerprint.caseInsensitiveCompare(pin) == .orderedSame else { return }
            pspKnownBindings = Dictionary(uniqueKeysWithValues: scan.games.map { ($0.identity.canonicalGameID, $0) })
            var entries = pendingPspSaves()
            for binding in scan.games {
                let key = pspBindingQueueKey(binding.identity, fingerprint: pin)
                entries[key] = pin
                pspRetryState.schedule(key)
            }
            UserDefaults.standard.set(entries, forKey: Self.pendingPspSaveKey)
            updatePspSaveIndicator(launcher)
            if let issue = scan.issues.first { lastSaveSyncSummary = issue }
        } catch {
            pspQueueRestoredFor = "" // A later foreground attempt can retry the metadata read.
            lastSaveSyncSummary = "Não foi possível restaurar a fila PSP: \(error.localizedDescription)"
        }
    }

    private func syncPspSaveAutomatically(_ rom: ROMFolderGame?, identity: CanonicalGameIdentity? = nil,
                                          launcher: AppStore, beforeLaunch: Bool = false, pendingKey: String? = nil,
                                          displayTitle: String? = nil) async {
        guard Self.autoSaveSyncEnabled, launcher.connection == .online, !integratedSessionActive,
              !pspSaveTransferActive, beforeLaunch || !preparingIntegratedLaunch,
              let fingerprint = launcher.configuration?.fingerprint else { return }
        pspSaveTransferActive = true
        launcher.beginSaveSyncActivity()
        defer { pspSaveTransferActive = false; launcher.endSaveSyncActivity() }
        let title = displayTitle ?? rom?.title ?? "Save PSP"
        let key = pendingKey ?? (rom.map { fingerprint.lowercased() + "|" + $0.id }) ?? identity.map { pspBindingQueueKey($0, fingerprint: fingerprint) } ?? ""
        do {
            let resolved: CanonicalGameIdentity
            if let identity { resolved = identity }
            else {
                guard let rom else { throw PocketError.message("A associação PSP precisa ser conferida em Save Sync PSP · Configurar.") }
                let staged = try await romFolder.stageForIntegratedPlay(rom)
                resolved = try await Task.detached(priority: .userInitiated) {
                    try ROMContentInspector.inspect(url: staged, filename: rom.filename, expectedSystem: .playStationPortable)
                }.value
            }
            let gameID = rom.flatMap { launcherGame(for: $0, launcher: launcher) }?.id ?? ""
            let outcome = try await withThrowingTaskGroup(of: PspAutoSaveSync.Outcome.self) { group in
                group.addTask { @MainActor in
                    try await PspAutoSaveSync.synchronize(identity: resolved, gameID: gameID, launcher: launcher) {
                        Self.autoSaveSyncEnabled && !self.integratedSessionActive && self.pspSaveTransferActive && (beforeLaunch || !self.preparingIntegratedLaunch)
                    }
                }
                group.addTask {
                    try await Task.sleep(nanoseconds: 45_000_000_000)
                    throw PocketError.message("O PC não respondeu a tempo. O save local foi mantido para uma nova tentativa.")
                }
                defer { group.cancelAll() }
                guard let result = try await group.next() else { throw BridgeError.unreachable }
                // Structured cancellation waits for the transfer worker. The
                // emulator gate stays held until that worker has finished.
                return result
            }
            lastSaveSyncSummary = "\(title): \(outcome.message)"
            pspRetryState.record(outcome, for: key)
            if outcome.completed, launcher.configuration?.fingerprint.caseInsensitiveCompare(fingerprint) == .orderedSame {
                if let rom { acknowledgePspSaveSync(rom, identity: resolved, launcher: launcher) }
                else { acknowledgePspBinding(resolved, fingerprint: fingerprint, launcher: launcher) }
            }
        } catch is CancellationError {
            pspRetryState.failed(key)
            lastSaveSyncSummary = "\(title): sincronização pausada. A partida local foi preservada para uma nova tentativa."
        } catch BridgeError.conflict {
            pspRetryState.record(.conflict, for: key)
            lastSaveSyncSummary = "\(title): \(PspAutoSaveSync.Outcome.conflict.message)"
        } catch {
            pspRetryState.failed(key)
            lastSaveSyncSummary = "\(title): save PSP local preservado; sincronização pendente: \(error.localizedDescription)"
        }
    }

    func syncPendingPspSaves(launcher: AppStore) async {
        updatePspSaveIndicator(launcher)
        guard Self.autoSaveSyncEnabled, !integratedSessionActive, !preparingIntegratedLaunch,
              !pspSaveTransferActive, !pspQueueRunning else { return }
        pspQueueRunning = true
        defer { pspQueueRunning = false }
        guard await launcher.reconnectForSaveSyncIfNeeded() else { return }
        await restorePspSaveQueue(launcher: launcher)
        guard let pin = launcher.configuration?.fingerprint else { return }
        for (key, owner) in pendingPspSaves().sorted(by: { $0.key < $1.key }) where owner.caseInsensitiveCompare(pin) == .orderedSame {
            guard !integratedSessionActive, !preparingIntegratedLaunch, !pspSaveTransferActive,
                  launcher.configuration?.fingerprint == pin, launcher.connection == .online else { return }
            let id = String(key.dropFirst(65))
            guard pspRetryState.shouldAttempt(key) else { continue }
            if id.hasPrefix("binding:") {
                let canonical = String(id.dropFirst(8))
                guard let bound = pspKnownBindings[canonical] else { continue }
                await syncPspSaveAutomatically(nil, identity: bound.identity, launcher: launcher, pendingKey: key,
                    displayTitle: "PSP · \(bound.folder)")
                continue
            }
            guard let rom = romFolderGames.first(where: { $0.id == id && IntegratedEmulatorSupport.system(for: $0) == .playStationPortable }) else { continue }
            await syncPspSaveAutomatically(rom, launcher: launcher, pendingKey: key)
        }
    }

    private static func parseCanonicalIdentity(_ canonicalGameID: String) -> CanonicalGameIdentity? {
        let parts = canonicalGameID.trimmingCharacters(in: .whitespacesAndNewlines)
            .split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count == 4, parts[0] == "classic", parts[2] == "sha256",
              let system = EmulatedSystemID(rawValue: String(parts[1])),
              String(parts[3]).range(of: #"^[a-fA-F0-9]{64}$"#, options: .regularExpression) != nil else {
            return nil
        }
        return CanonicalGameIdentity(systemID: system, contentSHA256: String(parts[3]).lowercased(), detectionSource: .extensionFallback)
    }

    func flushNativeAutoSaveQueue(launcher: AppStore) async {
        guard Self.autoSaveSyncEnabled, launcher.connection == .online,
              !integratedSessionActive, !preparingIntegratedLaunch, !pspSaveTransferActive,
              let pin = launcher.configuration?.fingerprint else { return }
        for entry in nativeSaveQueue.dueEntries() {
            guard launcher.configuration?.fingerprint == pin, launcher.connection == .online,
                  !integratedSessionActive, !preparingIntegratedLaunch, !pspSaveTransferActive else { return }
            guard let identity = Self.parseCanonicalIdentity(entry.gameKey) else {
                nativeSaveQueue.remove(gameKey: entry.gameKey)
                continue
            }
            pspSaveTransferActive = true
            launcher.beginSaveSyncActivity()
            do {
                let outcome = try await syncBoundNativeSave(
                    identity,
                    launcher: launcher,
                    preferredGameID: entry.linkedGameId.isEmpty ? nil : entry.linkedGameId
                )
                switch outcome {
                case .synced(let text), .upToDate(let text):
                    nativeSaveQueue.remove(gameKey: entry.gameKey)
                    saveConflictStore.remove(gameKey: entry.gameKey)
                    lastSaveSyncSummary = "Sincronização em rede local (LAN): \(text)"
                case .conflict(let pcRev, let phoneRev, let resolvedID):
                    nativeAwaitingUser.insert(entry.gameKey)
                    nativeSaveQueue.markConflict(gameKey: entry.gameKey, reason: "Conflito entre iPhone e PC; revisões preservadas.")
                    saveConflictStore.record(SaveConflictStore.ConflictRecord(
                        gameKey: entry.gameKey,
                        gameId: resolvedID ?? entry.linkedGameId,
                        title: entry.title,
                        pcRevisionId: pcRev ?? "",
                        mobileRevisionId: phoneRev ?? "",
                        savePath: entry.savePath,
                        message: "Conflito detectado ao reconectar."
                    ))
                    lastSaveSyncSummary = "\(identity.systemID.rawValue.uppercased()): conflito preservado sem sobrescrever."
                case .quarantined(let text):
                    nativeAwaitingUser.insert(entry.gameKey)
                    nativeSaveQueue.markConflict(gameKey: entry.gameKey, reason: text)
                    lastSaveSyncSummary = "\(identity.systemID.rawValue.uppercased()): \(text)"
                }
            } catch {
                nativeSaveQueue.markFailed(gameKey: entry.gameKey, reason: error.localizedDescription)
                lastSaveSyncSummary = "\(identity.systemID.rawValue.uppercased()): save na fila offline; nova tentativa agendada."
            }
            pspSaveTransferActive = false
            launcher.endSaveSyncActivity()
        }
    }

    func handleLanSaveSyncedEvent(_ userInfo: [AnyHashable: Any]?, launcher: AppStore) async {
        let canonicalID = (userInfo?["canonicalGameId"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let gameID = (userInfo?["gameId"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let systemID = (userInfo?["systemId"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()

        guard NativeAutoSaveQueue.shouldAutoPullOnLanEvent(
            targetCanonicalGameID: canonicalID.isEmpty ? nil : canonicalID,
            activeEmulatorGameID: activeIntegratedIdentity?.canonicalGameID,
            isEmulatorRunning: integratedSessionActive || preparingIntegratedLaunch,
            autoSaveSyncEnabled: Self.autoSaveSyncEnabled
        ) else {
            if integratedSessionActive || preparingIntegratedLaunch {
                lastSaveSyncSummary = "Sincronização em rede local (LAN) adiada: feche o jogo ativo antes de aplicar o save."
            }
            return
        }
        guard launcher.connection == .online, !pspSaveTransferActive else { return }

        if !canonicalID.isEmpty, let identity = Self.parseCanonicalIdentity(canonicalID) {
            if identity.systemID == .playStationPortable || systemID == "psp" {
                await syncPspSaveAutomatically(nil, identity: identity, launcher: launcher, displayTitle: "Sincronização em rede local (LAN) · PSP")
                return
            }
            pspSaveTransferActive = true
            launcher.beginSaveSyncActivity()
            defer { pspSaveTransferActive = false; launcher.endSaveSyncActivity() }
            do {
                let outcome = try await syncBoundNativeSave(
                    identity,
                    launcher: launcher,
                    preferredGameID: gameID.isEmpty ? nil : gameID,
                    pullOnly: true
                )
                switch outcome {
                case .synced(let text), .upToDate(let text):
                    lastSaveSyncSummary = text.hasPrefix("Sincronização em rede local") ? text : "Sincronização em rede local (LAN): \(text)"
                case .conflict(let pcRev, let phoneRev, let resolvedID):
                    nativeAwaitingUser.insert(canonicalID)
                    saveConflictStore.record(SaveConflictStore.ConflictRecord(
                        gameKey: canonicalID,
                        gameId: resolvedID ?? gameID,
                        pcRevisionId: pcRev ?? "",
                        mobileRevisionId: phoneRev ?? "",
                        message: "Sincronização em rede local (LAN): conflito detectado."
                    ))
                    lastSaveSyncSummary = "Sincronização em rede local (LAN): conflito preservado."
                case .quarantined(let text):
                    lastSaveSyncSummary = "Sincronização em rede local (LAN): \(text)"
                }
            } catch {
                lastSaveSyncSummary = "Sincronização em rede local (LAN): \(error.localizedDescription)"
            }
            return
        }

        await syncAllPendingSaves(launcher: launcher)
    }

    func syncAllPendingSaves(launcher: AppStore) async {
        guard Self.autoSaveSyncEnabled, !allSaveQueuesRunning, !integratedSessionActive,
              !preparingIntegratedLaunch, !pspSaveTransferActive else { return }
        allSaveQueuesRunning = true
        defer { allSaveQueuesRunning = false }
        await syncPendingPspSaves(launcher: launcher)
        await flushNativeAutoSaveQueue(launcher: launcher)
        guard await launcher.reconnectForSaveSyncIfNeeded(), !integratedSessionActive,
              !preparingIntegratedLaunch, !pspSaveTransferActive,
              let pin = launcher.configuration?.fingerprint else { return }
        do {
            let scan = try await Task.detached(priority: .utility) {
                try NativeSaveTransfer.associatedGames(fingerprint: pin)
            }.value
            if let issue = scan.issues.first { lastSaveSyncSummary = issue }
            for bound in scan.games {
                guard launcher.configuration?.fingerprint == pin, launcher.connection == .online,
                      !integratedSessionActive, !preparingIntegratedLaunch, !pspSaveTransferActive else { return }
                let key = bound.identity.canonicalGameID
                if nativeAwaitingUser.contains(key) || (nativeRetryAfter[key].map { $0 > Date() } ?? false) { continue }
                pspSaveTransferActive = true // Shared native/PSP filesystem-emulation gate.
                launcher.beginSaveSyncActivity()
                do {
                    let outcome = try await syncBoundNativeSave(bound.identity, launcher: launcher)
                    switch outcome {
                    case .conflict:
                        nativeAwaitingUser.insert(key)
                        lastSaveSyncSummary = "\(bound.identity.systemID.rawValue.uppercased()): há partidas divergentes; escolha manualmente no Save Sync."
                    case .quarantined(let text):
                        nativeAwaitingUser.insert(key)
                        lastSaveSyncSummary = "\(bound.identity.systemID.rawValue.uppercased()): \(text)"
                    case .synced(let text), .upToDate(let text):
                        // A successful battery-save check must not hide a PSP
                        // transfer that is still pending or needs a decision.
                        if !pendingPspSaves().values.contains(where: { $0.caseInsensitiveCompare(pin) == .orderedSame }) {
                            lastSaveSyncSummary = "\(bound.identity.systemID.rawValue.uppercased()): \(text)"
                        }
                    }
                } catch {
                    lastSaveSyncSummary = "\(bound.identity.systemID.rawValue.uppercased()): save local preservado; sincronização pendente: \(error.localizedDescription)"
                }
                pspSaveTransferActive = false
                launcher.endSaveSyncActivity()
                nativeRetryAfter[key] = Date().addingTimeInterval(60)
            }
        } catch { lastSaveSyncSummary = "Não foi possível restaurar a fila de saves nativos: \(error.localizedDescription)" }
    }
    func launchROM(_ rom: ROMFolderGame, launcher: AppStore) async {
        if IntegratedEmulatorSupport.system(for: rom) == .playStationPortable,
           !IntegratedEmulatorSupport.supports(rom) {
            message = IntegratedEmulatorSupport.availabilityReason(for: rom)
            return
        }
        if IntegratedEmulatorSupport.system(for: rom) == .nintendo3DS,
           !IntegratedEmulatorSupport.supports(rom) {
            message = "Arquivo 3DS reconhecido, mas o núcleo Azahar não está presente nesta instalação. Reinstale o IPA completo do BRUMCLASSICS+. Nenhuma importação para o RetroArch foi iniciada."
            return
        }
        guard var record = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame }) else {
            message = "Atualize a pasta de ROMs novamente antes de jogar."
            return
        }
        if record.launcherGameID.isEmpty, let matched = launcherGame(for: rom, launcher: launcher) {
            record.launcherGameID = matched.id
            record.title = matched.title
            await update(record)
        }
        if retroArchGame(for: rom) != nil {
            await launch(record, launcher: launcher)
        } else if record.importedIntoRetroArch {
            if let url = RetroArchAppStoreLaunchRules.launchURL(filename: rom.filename) {
                await beginPlaySession(record)
                let opened = await UIApplication.shared.open(url)
                if !opened {
                    await playSessions.cancel()
                    message = "O RetroArch não aceitou a abertura direta. Reabra o emulador e tente novamente."
                } else { await recordLaunch(record, launcher: launcher) }
            } else {
                message = "A ROM já foi importada. Como este formato pode pertencer a mais de um sistema, escolha o jogo na playlist do RetroArch; ele não será importado novamente."
                await beginPlaySession(record)
                let opened = await UIApplication.shared.open(URL(string: "retroarch://start")!)
                if !opened { await playSessions.cancel() }
                else { await recordLaunch(record, launcher: launcher) }
            }
        } else {
            do {
                pendingROMShare = try await romFolder.beginShare(for: rom)
                romFolderStatus = "Primeiro uso de \(record.title): escolha RetroArch na folha de compartilhamento. Depois, volte e confirme a importação."
            } catch { message = error.localizedDescription }
        }
    }
    func finishROMShare(_ ticket: ROMShareTicket, completed: Bool, error: Error?) async {
        await romFolder.finishShare(ticket.id)
        if pendingROMShare?.id == ticket.id { pendingROMShare = nil }
        if let error { message = "Não foi possível entregar a ROM ao RetroArch: \(error.localizedDescription)" }
        else if completed {
            if var record = games.first(where: { $0.filename.caseInsensitiveCompare(ticket.filename) == .orderedSame }) {
                record.importedIntoRetroArch = true
                await update(record)
            }
            romFolderStatus = RetroArchAppStoreLaunchRules.supports(filename: ticket.filename)
                ? "Importação registrada. Nos próximos toques, \(ticket.title) abrirá diretamente no RetroArch sem pedir outro envio."
                : "Importação registrada. Este formato precisa de uma playlist/núcleo confirmado para abertura direta."
        }
        else { romFolderStatus = "Importação cancelada. A ROM original foi preservada." }
    }
    func launchRetroArch(_ game: RetroArchLibraryGame, launcher: AppStore) async {
        guard let pocketGame = pocketGame(for: game) else { message = "Atualize a biblioteca do RetroArch novamente antes de jogar."; return }
        await launch(pocketGame, launcher: launcher)
    }
    private func reloadRuntime() async {
        do { runtimeRecords = try await runtime.load(); runtimeConfigured = try await runtime.configured() }
        catch { runtimeStatus = "Não foi possível ler o registro de horas. Seus arquivos foram preservados." }
    }
    func configureRuntime(_ folder: URL) async {
        do { try await runtime.configure(folder); await reloadRuntime(); runtimeStatus = "Pasta autorizada. Novos jogos iniciam a medição no próximo lançamento. Jogos já medidos precisam reestabelecer o ponto de partida." }
        catch { message = error.localizedDescription }
    }
    func runtimeSummary(_ id: UUID) -> String {
        guard let record = runtimeRecords.first(where: { $0.id == id }) else { return "Horas: habilite os logs e inicie o jogo pelo BRUMCLASSICS+." }
        let seconds = record.creditedSeconds
        let pending = max(0, seconds - max(0, record.acknowledgedSeconds))
        return "No iPhone: \(seconds / 3600)h \((seconds % 3600) / 60)min · " + (pending > 0 ? "\(pending / 60)min pendentes no PC" : record.acknowledgedSeconds < 0 ? "aguardando vínculo com o PC" : "sincronizado")
    }
    func rebaseline(_ id: UUID) async {
        do { try await runtime.rebaseline(id); await reloadRuntime(); runtimeStatus = "Novo ponto de partida salvo. Horas já registradas e pendentes foram mantidas." }
        catch { message = error.localizedDescription }
    }
    func syncHours(launcher: AppStore) async {
        guard loaded, !timeBusy else { return }
        timeBusy = true; defer { timeBusy = false }
        var errors: [String] = []; var sent = false
        do { errors = try await runtime.collect(); await reloadRuntime() }
        catch { runtimeStatus = error.localizedDescription; return }
        if launcher.connection == .online, let fingerprint = launcher.configuration?.fingerprint {
            for record in runtimeRecords where record.acknowledgedSeconds < record.creditedSeconds {
                guard var game = games.first(where: { $0.id == record.id }) else { continue }
                do {
                    let outgoing = game.launcherGameID.isEmpty ? record : try await runtime.bind(record.id, gameID: game.launcherGameID, fingerprint: fingerprint)
                    let receipt = try await launcher.syncPocketTime(outgoing, game: game)
                    let resolvedGameID = game.launcherGameID.isEmpty ? String(receipt.gameId ?? "") : game.launcherGameID
                    guard !resolvedGameID.isEmpty else { throw PocketError.message("O PC recebeu as horas, mas não confirmou qual CLASSICS corresponde à ROM.") }
                    let bound = try await runtime.bind(record.id, gameID: resolvedGameID, fingerprint: fingerprint)
                    try await runtime.acknowledge(record.id, sentSeconds: bound.creditedSeconds, receipt: receipt)
                    if game.launcherGameID.isEmpty {
                        game.launcherGameID = resolvedGameID
                        await update(game)
                        if let date = game.lastPlayedAt { await launcher.recordLocalLaunch(gameID: resolvedGameID, at: date) }
                    }
                    sent = true
                } catch { errors.append("\(game.title): \(error.localizedDescription)") }
            }
        }
        await reloadRuntime()
        if sent { await launcher.refresh() }
        runtimeStatus = errors.isEmpty ? "Horas lidas dos logs do RetroArch e salvas neste iPhone. Pendências serão enviadas com o app aberto na rede do PC." : errors.joined(separator: "\n")
    }
    private func beginPlaySession(_ game: PocketClassic) async {
        do { try await runtime.prepare(game, allGames: games) }
        catch { runtimeStatus = "A sessão será aberta, mas o contador preciso não pôde ser preparado: \(error.localizedDescription)" }
        do { try await playSessions.begin(game) }
        catch { runtimeStatus = "O jogo será aberto, mas a sessão local não pôde ser registrada: \(error.localizedDescription)" }
    }
    func notePlaySessionBackgrounded() async {
        do { try await playSessions.markBackgrounded() }
        catch { runtimeStatus = "A sessão abriu, mas o instante de início não pôde ser salvo: \(error.localizedDescription)" }
    }
    func finishPlaySession(launcher: AppStore, synchronizeHours: Bool = true) async {
        do {
            guard let finished = try await playSessions.finish(preserveIntegrated: integratedSessionActive) else { return }
            let integrated = finished.session.integrated == true
            let exactLogsConfigured = try await runtime.configured()
            if integrated {
                _ = try await runtime.creditIntegrated(finished.session.gameID, filename: finished.session.filename, seconds: finished.seconds)
            } else if !exactLogsConfigured {
                _ = try await runtime.creditEstimated(finished.session.gameID, filename: finished.session.filename, seconds: finished.seconds)
            }
            await reloadRuntime()
            if synchronizeHours { await syncHours(launcher: launcher) }
            if integrated {
                runtimeStatus = "Sessão BRUM Core registrada: \(finished.seconds / 60)min \(finished.seconds % 60)s."
            } else if !exactLogsConfigured {
                runtimeStatus = "Sessão automática registrada: \(finished.seconds / 60)min \(finished.seconds % 60)s. Autorize os logs do RetroArch para usar o tempo exato do emulador."
            }
        } catch {
            runtimeStatus = "Não foi possível concluir a sessão automática: \(error.localizedDescription)"
        }
    }
    func launch(_ game: PocketClassic, launcher: AppStore) async {
        await beginPlaySession(game)
        guard let url = PocketRules.launchURL(game.filename) else { return }
        let opened = await UIApplication.shared.open(url)
        if !opened {
            await playSessions.cancel()
            message = "Instale o RetroArch 1.22.2 ou posterior. Importe e execute a ROM dentro dele primeiro."
        } else { await recordLaunch(game, launcher: launcher) }
    }
    func importFiles(_ urls: [URL]) async {
        guard loaded else { message = "O catálogo não pôde ser aberto. Não vamos sobrescrever seus dados."; return }
        guard !busy else { return }; busy = true; defer { busy = false }
        var errors: [String] = []
        for url in urls {
            do {
                guard !games.contains(where: { $0.filename.caseInsensitiveCompare(url.lastPathComponent) == .orderedSame }) else { errors.append("\(url.lastPathComponent): já existe. Use um nome diferente para outra edição."); continue }
                let game = try await files.importROM(url)
                let next = games + [game]; try await files.save(next); games = next
            } catch { errors.append(error.localizedDescription) }
        }
        status = errors.isEmpty ? "ROMs copiadas para o iPhone. Envie-as ao RetroArch antes de jogar." : errors.joined(separator: "\n")
    }
    func update(_ game: PocketClassic) async {
        guard loaded else { return }
        let next = games.map { $0.id == game.id ? game : $0 }
        do { try await files.save(next); games = next; lastSync = .distantPast }
        catch { message = "Não foi possível salvar. Sua configuração anterior foi preservada." }
    }
    func file(_ game: PocketClassic) async throws -> URL { try await files.file(game) }

    private func fetchProgress(gameID: Int, account: Credentials) async throws -> PocketProgress {
        if !account.key.isEmpty {
            return try await api.progress(gameID: gameID, username: account.username, key: account.key)
        }
        if let token = account.runtimeToken, !token.isEmpty {
            return try await api.progressWithRuntimeToken(gameID: gameID, username: account.username, token: token)
        }
        throw PocketError.message("Entre com usuário e senha ou Web API Key em Perfil → RetroAchievements.")
    }

    private func refreshProgressForClassic(id: UUID) async {
        guard loaded, let account = credentials,
              let current = games.first(where: { $0.id == id }),
              let gameID = Int(current.retroAchievementID), gameID > 0 else { return }
        guard !account.key.isEmpty || !(account.runtimeToken ?? "").isEmpty else { return }
        do {
            let progress = try await fetchProgress(gameID: gameID, account: account)
            guard let latest = games.first(where: { $0.id == id }), latest.retroAchievementID == current.retroAchievementID else { return }
            var next = latest
            next.progress = progress
            let updated = games.map { $0.id == next.id ? next : $0 }
            try await files.save(updated)
            games = updated
        } catch {
            // Best-effort refresh; manual sync/detail retry remains available.
        }
    }

    private func recordRuntimeIdentifiedGame(filename: String, gameID: Int, hash: String) async {
        guard loaded, gameID > 0 else { return }
        if !games.contains(where: { $0.filename.caseInsensitiveCompare(filename) == .orderedSame }),
           let matchedROM = romFolderGames.first(where: { $0.filename.caseInsensitiveCompare(filename) == .orderedSame }) {
            _ = await ensureClassicRecord(for: matchedROM)
        }
        guard let current = games.first(where: { $0.filename.caseInsensitiveCompare(filename) == .orderedSame }) else { return }
        let targetID = String(gameID)
        let cleanHash = hash.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let nextHash = cleanHash.isEmpty ? current.retroAchievementHash : cleanHash
        if current.retroAchievementID != targetID || current.retroAchievementHash != nextHash || current.retroAchievementAutoIdentified != true {
            var next = current
            if next.retroAchievementID != targetID {
                next.progress = nil
            }
            next.retroAchievementID = targetID
            next.retroAchievementHash = nextHash
            next.retroAchievementAutoIdentified = true
            let updated = games.map { $0.id == next.id ? next : $0 }
            try? await files.save(updated)
            games = updated
        }
        for rom in romFolderGames where rom.filename.caseInsensitiveCompare(filename) == .orderedSame {
            identificationNotes.removeValue(forKey: rom.id)
            unrecognizedROMKeys = unrecognizedROMKeys.filter { !$0.key.hasPrefix("\(rom.id)|") }
        }
        await refreshProgressForClassic(id: current.id)
    }

    private func refreshProgressAfterUnlock(filename: String, gameID: Int) async {
        guard loaded else { return }
        let target: PocketClassic? = games.first(where: {
            (!filename.isEmpty && $0.filename.caseInsensitiveCompare(filename) == .orderedSame) ||
            (gameID > 0 && Int($0.retroAchievementID) == gameID)
        })
        if let target {
            await refreshProgressForClassic(id: target.id)
        }
    }

    func autoIdentifyRetroAchievements(for rom: ROMFolderGame, launcher: AppStore, force: Bool = false) async {
        guard loaded, !identifyingROMIDs.contains(rom.id) else { return }
        guard let system = IntegratedEmulatorSupport.system(for: rom) else { return }
        if system == .nintendo3DS {
            identificationNotes[rom.id] = "Nintendo 3DS não possui suporte oficial no RetroAchievements."
            return
        }
        guard BrumRetroAchievementsHashBridge.consoleID(forSystemID: system.rawValue) != 0 else { return }
        guard let record = await ensureClassicRecord(for: rom) else { return }

        if !force, let existingID = Int(record.retroAchievementID), existingID > 0 {
            identificationNotes.removeValue(forKey: rom.id)
            if record.progress == nil {
                await refreshProgressForClassic(id: record.id)
            }
            return
        }

        let cacheKey = "\(rom.id)|\(rom.fileSize)|\(system.rawValue)"
        if !force, let cachedNote = unrecognizedROMKeys[cacheKey] {
            identificationNotes[rom.id] = cachedNote
            return
        }

        identifyingROMIDs.insert(rom.id)
        defer { identifyingROMIDs.remove(rom.id) }
        identificationNotes.removeValue(forKey: rom.id)

        do {
            let result = try await romFolder.computeRetroAchievementsHash(for: rom, systemID: system.rawValue)
            guard let hash = result.hash, !hash.isEmpty else {
                let ext = (rom.filename as NSString).pathExtension.lowercased()
                let note: String
                if ["cso", "chd", "rvz", "7z"].contains(ext) {
                    note = "Formato .\(ext) não suportado para identificação automática por hash neste aparelho (use .iso/.cue/.gba/.sfc ou inicie o jogo)."
                } else {
                    note = result.error ?? "Não foi possível calcular o hash oficial desta ROM."
                }
                unrecognizedROMKeys[cacheKey] = note
                identificationNotes[rom.id] = note
                return
            }

            let gameID = try await api.resolveGameID(hash: hash)
            if gameID > 0 {
                unrecognizedROMKeys.removeValue(forKey: cacheKey)
                identificationNotes.removeValue(forKey: rom.id)
                let fetchedProgress: PocketProgress?
                if let account = credentials,
                   !account.key.isEmpty || !(account.runtimeToken ?? "").isEmpty {
                    fetchedProgress = try? await fetchProgress(gameID: gameID, account: account)
                } else {
                    fetchedProgress = nil
                }
                guard let current = games.first(where: { $0.id == record.id }) else { return }
                let existingID = Int(current.retroAchievementID) ?? 0
                guard existingID <= 0 || existingID == gameID || force else { return }
                var next = current
                let targetID = String(gameID)
                if next.retroAchievementID != targetID {
                    next.progress = nil
                }
                next.retroAchievementID = targetID
                next.retroAchievementHash = hash
                next.retroAchievementAutoIdentified = true
                if let fetchedProgress {
                    next.progress = fetchedProgress
                }
                let updated = games.map { $0.id == next.id ? next : $0 }
                try? await files.save(updated)
                games = updated
                if !next.launcherGameID.isEmpty, launcher.connection == .online, let account = credentials {
                    _ = await launcher.syncPocketAchievements(gameID: next.launcherGameID, raGameID: gameID, username: account.username)
                }
            } else {
                guard let current = games.first(where: { $0.id == record.id }) else { return }
                var next = current
                next.retroAchievementHash = hash
                let updated = games.map { $0.id == next.id ? next : $0 }
                try? await files.save(updated)
                games = updated
                let note = "Hash oficial (\(hash.prefix(8))…) não encontrado no catálogo RetroAchievements (pode ser hack, tradução ou versão alternativa)."
                unrecognizedROMKeys[cacheKey] = note
                identificationNotes[rom.id] = note
            }
        } catch {
            identificationNotes[rom.id] = error.localizedDescription
        }
    }

    func sync(launcher: AppStore, force: Bool = false) async {
        // Runtime logs and the offline outbox do not require a RetroAchievements key.
        await syncAllPendingSaves(launcher: launcher)
        await syncHours(launcher: launcher)
        guard loaded, !busy, let account = credentials,
              !account.key.isEmpty || !(account.runtimeToken ?? "").isEmpty,
              force || Date().timeIntervalSince(lastSync) >= 60 else { return }
        busy = true; lastSync = Date(); defer { busy = false }

        if force {
            var identifiedInSync = 0
            for rom in romFolderGames {
                if identifiedInSync >= 6 { break }
                guard let system = IntegratedEmulatorSupport.system(for: rom),
                      BrumRetroAchievementsHashBridge.consoleID(forSystemID: system.rawValue) != 0 else { continue }
                let existing = games.first(where: { $0.filename.caseInsensitiveCompare(rom.filename) == .orderedSame })
                if let existing, (Int(existing.retroAchievementID) ?? 0) > 0 { continue }
                let cacheKey = "\(rom.id)|\(rom.fileSize)|\(system.rawValue)"
                if unrecognizedROMKeys[cacheKey] != nil { continue }
                identifiedInSync += 1
                await autoIdentifyRetroAchievements(for: rom, launcher: launcher, force: false)
                try? await Task.sleep(nanoseconds: 250_000_000)
            }
        }

        var errors: [String] = []; var refreshed = 0
        for item in games {
            guard let id = Int(item.retroAchievementID), id > 0 else { continue }
            do {
                let progress = try await fetchProgress(gameID: id, account: account)
                // Re-read the latest record after awaiting the API so an edited association is not overwritten.
                guard let current = games.first(where: { $0.id == item.id }), current.retroAchievementID == item.retroAchievementID else { continue }
                var next = current; next.progress = progress
                let updated = games.map { $0.id == next.id ? next : $0 }
                try await files.save(updated); games = updated; refreshed += 1
                if !next.launcherGameID.isEmpty, launcher.connection == .online {
                    if let error = await launcher.syncPocketAchievements(gameID: next.launcherGameID, raGameID: id, username: account.username) { errors.append(error) }
                }
            } catch { errors.append("\(item.title): não foi possível sincronizar. Confira a conta, o ID do jogo e a conexão.") }
            try? await Task.sleep(nanoseconds: 1_000_000_000)
        }
        status = errors.isEmpty ? "\(refreshed) jogo(s) atualizado(s) pela conta RetroAchievements. O emulador deve estar online para registrar desbloqueios." : errors.joined(separator: "\n")
    }
}

struct ClassicsEverywhereView: View {
    @EnvironmentObject private var pocket: PocketClassicsStore
    @EnvironmentObject private var launcher: AppStore
    @State private var selectedROM: ROMFolderGame?
    private let columns = [GridItem(.adaptive(minimum: 145), spacing: 16)]
    var body: some View {
        ScrollView { LazyVStack(alignment: .leading, spacing: 20) {
            PageHeader(kicker: "CLASSICS", title: "CLASSICS Everywhere", subtitle: "Seus clássicos no iPhone · BRUM Core + compatibilidade")
            HStack {
                Button("VERIFICAR \(pocket.romFolderName.uppercased())") { Task { await pocket.refreshROMFolder() } }
                    .buttonStyle(PrimaryButtonStyle())
                    .accessibilityIdentifier("rom-folder-refresh")
            }
            Text("A biblioteca mostra somente arquivos da pasta autorizada. Os sistemas marcados como BRUM Core — incluindo WonderSwan e WonderSwan Color — abrem diretamente, sem importação. Outros usam o RetroArch enquanto recebem suporte interno. Para trocar a pasta, use Perfil → Configurações do app → CLASSICS.").font(.caption).foregroundStyle(BrumTheme.muted)
            if !pocket.romFolderConfigured {
                Text("Nenhuma pasta autorizada. Abra Perfil → Configurações do app → CLASSICS e selecione uma pasta de ROMs uma vez.").foregroundStyle(BrumTheme.muted)
            } else if pocket.romFolderGames.isEmpty {
                Text("Nenhuma ROM compatível foi encontrada em \(pocket.romFolderName).").foregroundStyle(BrumTheme.muted)
            } else {
                LazyVGrid(columns: columns, spacing: 22) {
                    ForEach(pocket.romFolderGames) { rom in
                        ROMFolderGameTile(rom: rom, launcherGame: pocket.launcherGame(for: rom, launcher: launcher), retroArchReady: pocket.isImportedIntoRetroArch(rom), integratedCoreName: IntegratedEmulatorSupport.core(for: rom)?.displayName) {
                            if IntegratedEmulatorSupport.supports(rom) { selectedROM = rom }
                            else { Task { await pocket.launchROM(rom, launcher: launcher) } }
                        }
                    }
                }
            }
            if pocket.romFolderGames.contains(where: { !IntegratedEmulatorSupport.supports($0) && !pocket.isImportedIntoRetroArch($0) }) {
                BrumSectionLabel(text: "PRIMEIRA IMPORTAÇÃO")
                Text("O BRUMCLASSICS+ envia uma cópia temporária autorizada somente uma vez. Depois que o RetroArch receber o arquivo, o vínculo fica salvo e formatos reconhecidos abrem diretamente pelo cartão. Sua ROM original não é movida.")
                    .font(.caption).foregroundStyle(BrumTheme.muted)
                HStack {
                    Button("ABRIR RETROARCH") {
                        UIApplication.shared.open(URL(string: "retroarch://start")!) { opened in
                            if !opened { Task { @MainActor in pocket.message = "RetroArch não encontrado no iPhone." } }
                        }
                    }.buttonStyle(PrimaryButtonStyle())
                    Button("CONFIRMAR NO COMPATÍVEL") { pocket.requestRetroArchLibrary() }
                        .buttonStyle(PrimaryButtonStyle())
                        .accessibilityIdentifier("retroarch-library-refresh")
                }
            }
            if !pocket.status.isEmpty { Text(pocket.status).font(.caption).foregroundStyle(BrumTheme.muted) }
            if !pocket.romFolderStatus.isEmpty { Text(pocket.romFolderStatus).font(.caption).foregroundStyle(BrumTheme.muted) }
            if !pocket.retroArchLibraryStatus.isEmpty { Text(pocket.retroArchLibraryStatus).font(.caption).foregroundStyle(BrumTheme.muted) }
        }.padding(20) }.background(BrumTheme.background.ignoresSafeArea()).navigationTitle("CLASSICS")
        .refreshable { await pocket.sync(launcher: launcher, force: true) }
        .task { await pocket.refreshROMFolder() }
        .sheet(item: $pocket.pendingROMShare) { ticket in
            DocumentExportView(url: ticket.url) { completed, error in
                Task { await pocket.finishROMShare(ticket, completed: completed, error: error) }
            }
        }
        .fullScreenCover(item: $selectedROM) { IntegratedEmulatorView(rom: $0) }
    }
}

struct ROMFolderGameTile: View {
    let rom: ROMFolderGame
    let launcherGame: Game?
    let retroArchReady: Bool
    let integratedCoreName: String?
    var platformLabel: String? = nil
    var isPlayableOnPhone: Bool = true
    var opensDetails = false
    let play: () -> Void
    @State private var artwork: ROMArtwork?
    @State private var artworkImage: UIImage?
    private var displayedTitle: String { launcherGame?.title ?? artwork?.title ?? rom.title }
    private var resolvedPlatformLabel: String {
        if let platformLabel, !platformLabel.isEmpty { return platformLabel.uppercased() }
        if let system = IntegratedEmulatorSupport.system(for: rom) { return system.rawValue.uppercased() }
        return "CLASSICS"
    }
    private var availabilityText: String {
        if isPlayableOnPhone { return GamingModePresentation.localAvailabilityLabel }
        if launcherGame?.installed == true { return GamingModePresentation.computerAvailabilityLabel }
        return GamingModePresentation.unavailableOnPhoneLabel
    }
    private var availabilityColor: Color {
        if isPlayableOnPhone { return BrumTheme.primary }
        return launcherGame?.installed == true ? BrumTheme.muted : .orange
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                AppHaptics.select()
                play()
            } label: {
                VStack(alignment: .leading, spacing: 8) {
                    if let launcherGame, !launcherGame.artworkPath.isEmpty {
                        GameCoverView(game: launcherGame, cornerRadius: 11).aspectRatio(0.72, contentMode: .fit)
                    } else {
                        RoundedRectangle(cornerRadius: 11).fill(BrumTheme.surface).aspectRatio(0.72, contentMode: .fit)
                            .overlay {
                                if let artworkImage { Image(uiImage: artworkImage).resizable().scaledToFit() }
                                else { Image(systemName: "gamecontroller.fill").font(.largeTitle).foregroundStyle(BrumTheme.primary) }
                            }.clipShape(RoundedRectangle(cornerRadius: 11))
                    }
                    Text(resolvedPlatformLabel).font(.caption2.bold()).tracking(1).foregroundStyle(BrumTheme.muted)
                    Text(displayedTitle).font(.subheadline.bold()).foregroundStyle(BrumTheme.text).lineLimit(2).multilineTextAlignment(.leading)
                }
            }.buttonStyle(BrumCardButtonStyle()).accessibilityLabel("\(opensDetails ? "Ver detalhes de" : "Jogar") \(displayedTitle)")
            Text(availabilityText)
                .font(.caption2.bold()).foregroundStyle(availabilityColor)
        }.task(id: rom.id + (launcherGame?.artworkPath ?? "")) {
            guard launcherGame?.artworkPath.isEmpty != false else { return }
            let result = await ROMArtworkCache.shared.artwork(for: rom)
            guard !Task.isCancelled else { return }
            artwork = result
            artworkImage = result.flatMap { UIImage(contentsOfFile: $0.imageURL.path) }
        }
    }
}

struct RetroArchGameTile: View {
    let game: RetroArchLibraryGame
    let launcherGame: Game?
    let pocketID: UUID?
    let play: () -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                AppHaptics.select()
                play()
            } label: {
                VStack(alignment: .leading, spacing: 8) {
                if let launcherGame { GameCoverView(game: launcherGame).aspectRatio(0.72, contentMode: .fit) }
                else { RoundedRectangle(cornerRadius: 12).fill(BrumTheme.surface).aspectRatio(0.72, contentMode: .fit).overlay(Image(systemName: "gamecontroller.fill").font(.largeTitle).foregroundStyle(BrumTheme.primary)) }
                Text(game.titleName).font(.system(size: 15, weight: .bold)).foregroundStyle(BrumTheme.text).lineLimit(2).multilineTextAlignment(.leading)
                }
            }.buttonStyle(BrumCardButtonStyle()).accessibilityLabel("Jogar \(game.titleName)")
            HStack {
                Text(GamingModePresentation.commonCardAvailabilityLabel(isAvailableOnPhone: true))
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(BrumTheme.primary)
                Spacer()
                if let pocketID { NavigationLink { PocketGameView(id: pocketID) } label: { Image(systemName: "info.circle").foregroundStyle(BrumTheme.muted) }.accessibilityLabel("Detalhes de \(game.titleName)") }
            }
        }
    }
}

struct PocketGameView: View {
    @EnvironmentObject private var pocket: PocketClassicsStore
    @EnvironmentObject private var launcher: AppStore
    let id: UUID
    @State private var raID = ""
    @State private var linkedID = ""
    @State private var selectedROM: ROMFolderGame?
    private var game: PocketClassic? { pocket.games.first { $0.id == id } }
    private var integratedROM: ROMFolderGame? {
        guard let game else { return nil }
        return pocket.romFolderGames.first {
            $0.filename.caseInsensitiveCompare(game.filename) == .orderedSame && IntegratedEmulatorSupport.supports($0)
        }
    }
    var body: some View {
        ScrollView { VStack(alignment: .leading, spacing: 18) {
            if let game {
                GamingHero(
                    title: game.title,
                    platform: (integratedROM.flatMap { IntegratedEmulatorSupport.system(for: $0)?.rawValue.uppercased() } ?? "CLASSICS"),
                    artwork: GamingArtwork(game: launcher.snapshot.games.first { $0.id == game.launcherGameID }, rom: integratedROM)
                ) {
                    ExecutionBadge(kind: integratedROM != nil ? .onPhone : .externalApp)
                }
                if let integratedROM {
                    Button("JOGAR NO BRUM CORE") { selectedROM = integratedROM }.buttonStyle(PrimaryButtonStyle())
                    Text("Este arquivo abre dentro do BRUMCLASSICS+, sem importação para outro aplicativo.").font(.caption).foregroundStyle(BrumTheme.muted)
                } else if let playable = pocket.retroArchGames.first(where: { $0.filename.caseInsensitiveCompare(game.filename) == .orderedSame }) {
                    Button("JOGAR") { Task { await pocket.launchRetroArch(playable, launcher: launcher) } }.buttonStyle(PrimaryButtonStyle())
                    Text("O jogo foi confirmado pela biblioteca real do RetroArch. Um toque abre diretamente este título.").font(.caption).foregroundStyle(BrumTheme.muted)
                } else {
                    Button("ATUALIZAR BIBLIOTECA DO RETROARCH") { pocket.requestRetroArchLibrary() }.buttonStyle(PrimaryButtonStyle())
                    Text("Há metadados deste jogo no BRUMCLASSICS+, mas o RetroArch não confirmou o arquivo jogável no iPhone. Uma capa não contém o jogo. Disponibilize legalmente a ROM no RetroArch uma vez e atualize a biblioteca.").font(.caption).foregroundStyle(BrumTheme.muted)
                }
                BrumSectionLabel(text: "HORAS OFFLINE")
                Text(pocket.runtimeSummary(id)).font(.subheadline)
                Text(integratedROM == nil
                     ? "Depois de jogar, use Close Content no RetroArch e volte aqui. Com a pasta de logs autorizada, usamos o tempo preciso do emulador."
                     : "No BRUM Core, a sessão é medida diretamente enquanto o jogo permanece aberto e é salva ao sair.")
                    .font(.caption).foregroundStyle(BrumTheme.muted)
                Button("ATUALIZAR HORAS E CONQUISTAS") { Task { await pocket.sync(launcher: launcher, force: true) } }.disabled(pocket.busy)
                if pocket.runtimeRecords.first(where: { $0.id == id })?.counterReset == true {
                    Button("REESTABELECER PONTO DE PARTIDA DO LOG") { Task { await pocket.rebaseline(id) } }
                    Text("Mantém o histórico já medido e começa a contar os próximos acréscimos a partir do log atual.").font(.caption).foregroundStyle(BrumTheme.muted)
                }
                Text(pocket.runtimeStatus).font(.caption).foregroundStyle(BrumTheme.muted)
                BrumSectionLabel(text: "CONQUISTAS E VÍNCULO")
                if let integratedROM {
                    let identifying = pocket.identifyingROMIDs.contains(integratedROM.id)
                    if let parsedID = Int(game.retroAchievementID), parsedID > 0 {
                        Text(game.retroAchievementAutoIdentified == true
                             ? "RetroAchievements: ID \(parsedID) identificado automaticamente pela ROM."
                             : "RetroAchievements: ID \(parsedID) vinculado.")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(BrumTheme.primary)
                    } else if identifying {
                        HStack(spacing: 8) {
                            ProgressView().controlSize(.small).tint(BrumTheme.primary)
                            Text("Calculando hash oficial da ROM…").font(.caption).foregroundStyle(BrumTheme.muted)
                        }
                    } else if let note = pocket.identificationNotes[integratedROM.id], !note.isEmpty {
                        Text(note).font(.caption).foregroundStyle(.orange)
                    } else {
                        Text("O ID é identificado automaticamente pelo hash oficial da ROM.").font(.caption).foregroundStyle(BrumTheme.muted)
                    }
                    Button(identifying ? "IDENTIFICANDO PELA ROM…" : "IDENTIFICAR AUTOMATICAMENTE PELA ROM") {
                        Task {
                            await pocket.autoIdentifyRetroAchievements(for: integratedROM, launcher: launcher, force: true)
                            raID = pocket.games.first(where: { $0.id == id })?.retroAchievementID ?? raID
                        }
                    }
                    .buttonStyle(.bordered)
                    .tint(BrumTheme.primary)
                    .disabled(identifying)
                }
                DisclosureGroup("Ajuste manual do ID (opcional)") {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("ID do jogo no RetroAchievements", text: $raID).keyboardType(.numberPad).textFieldStyle(.roundedBorder)
                        Text("Use apenas se quiser vincular manualmente um subconjunto ou versão específica em retroachievements.org/game/…")
                            .font(.caption).foregroundStyle(BrumTheme.muted)
                    }
                    .padding(.top, 6)
                }
                Picker("Mesmo jogo no launcher", selection: $linkedID) {
                    Text("Sem vínculo com um jogo do PC").tag("")
                    ForEach(launcher.snapshot.games.filter(\.isClassic)) { Text($0.title).tag($0.id) }
                }
                Button("SALVAR VÍNCULO E SINCRONIZAR") {
                    guard raID.isEmpty || (Int(raID) ?? 0) > 0 else { pocket.message = "Informe um ID numérico válido."; return }
                    var next = game; next.retroAchievementID = raID; next.launcherGameID = linkedID
                    if game.retroAchievementID != raID {
                        next.progress = nil
                        next.retroAchievementAutoIdentified = false
                    }
                    Task { await pocket.update(next); await pocket.sync(launcher: launcher, force: true) }
                }.disabled(pocket.busy)
                if let progress = game.progress { PocketAchievementList(progress: progress) }
                Text(pocket.status).font(.caption).foregroundStyle(BrumTheme.muted)
            }
        }.padding(20) }.background(BrumTheme.background.ignoresSafeArea()).navigationTitle("Jogar no iPhone")
        .onAppear { raID = game?.retroAchievementID ?? ""; linkedID = game?.launcherGameID ?? "" }
        .onChange(of: game?.retroAchievementID ?? "") { newValue in
            if !newValue.isEmpty, raID.isEmpty { raID = newValue }
        }
        .fullScreenCover(item: $selectedROM) { IntegratedEmulatorView(rom: $0) }
    }
}

struct DocumentExportView: UIViewControllerRepresentable {
    let url: URL
    let completion: (Bool, Error?) -> Void
    func makeUIViewController(context: Context) -> UIActivityViewController {
        let controller = UIActivityViewController(activityItems: [url], applicationActivities: nil)
        controller.completionWithItemsHandler = { _, completed, _, error in completion(completed, error) }
        return controller
    }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

struct PocketAchievementList: View {
    let progress: PocketProgress
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("\(progress.unlocked)/\(progress.achievements.count) CONQUISTAS").font(.headline).foregroundStyle(BrumTheme.primary)
            ProgressView(value: GamingAchievements.fraction(earned: progress.unlocked, total: progress.achievements.count))
                .tint(BrumTheme.primary)
            Text("\(progress.username) · atualizado \(progress.updatedAt.formatted(date: .abbreviated, time: .shortened))").font(.caption).foregroundStyle(BrumTheme.muted)
            ForEach(progress.achievements) { item in
                HStack(spacing: 12) {
                    AchievementBadge(item: item)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).font(.subheadline.bold()).foregroundStyle(BrumTheme.text)
                        Text(item.description).font(.caption).foregroundStyle(BrumTheme.muted)
                    }
                }
            }
        }
    }
}

struct PocketSetupView: View {
    @EnvironmentObject private var pocket: PocketClassicsStore
    var showAccountSection: Bool = true
    @State private var username = ""
    @State private var key = ""
    @State private var runtimePassword = ""
    @State private var authenticating = false
    @State private var runtimeTokenActive = false
    @State private var feedback = ""
    @State private var choosingRuntime = false
    var body: some View {
        Form {
            Section("1 · Emulação no iPhone") {
                Text("GB/GBC/GBA, DS, NES, SNES, Master System, Game Gear, PC Engine, Neo Geo .neo e WonderSwan/Color abrem dentro do BRUMCLASSICS+ pelo BRUM Core. Não é necessário importar esses jogos no RetroArch.")
                Link("Baixar RetroArch compatível · Libretro", destination: URL(string: "https://buildbot.libretro.com/nightly/apple/ios-arm64/RetroArch.ipa")!)
                Button("Abrir RetroArch") { UIApplication.shared.open(URL(string: "retroarch://start")!) { opened in if !opened { Task { @MainActor in feedback = "RetroArch não encontrado. Instale o IPA compatível indicado acima." } } } }
                Text("Use a edição compatível indicada acima. A versão estável 1.22.2 da App Store abre o emulador, mas ainda não oferece ao BRUMCLASSICS+ consulta da biblioteca e abertura de um jogo específico.")
                Text("O RetroArch permanece necessário apenas para os sistemas que o BRUM Core ainda não suporta. A ROM precisa existir no iPhone; nomes e capas sincronizados não são arquivos jogáveis.")
            }
            Section("2 · Tela, volume e controles") {
                Text("No RetroArch: Settings → Video → Scaling → Aspect Ratio: Core provided. Isso preserva a proporção original. Ajuste Integer Scale se preferir pixels inteiros.")
                Text("Settings → Audio: ajuste Volume Gain. Settings → Input → On-Screen Overlay: habilite os botões na tela; controles Bluetooth usam o mapeamento do RetroArch.")
                Text("Antes de alterar um retroarch.cfg existente, copie-o no app Arquivos. O BRUMCLASSICS+ não sobrescreve suas preferências ou saves.")
            }
            if showAccountSection {
                Section("3 · RetroAchievements") {
                    Text("Entre com usuário e senha para ativar popups no BRUM Core (apenas o token de sessão é salvo no Keychain). O ID de cada ROM é identificado automaticamente pelo hash oficial.")
                    TextField("Usuário RetroAchievements", text: $username).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("Senha RetroAchievements (não armazenada)", text: $runtimePassword).textInputAutocapitalization(.never).autocorrectionDisabled()
                    HStack {
                        Button(authenticating ? "Autenticando..." : (runtimeTokenActive ? "Renovar sessão no jogo" : "Entrar e ativar popups no jogo")) {
                            let pass = runtimePassword
                            runtimePassword = ""
                            authenticating = true
                            Task { @MainActor in
                                defer { authenticating = false }
                                do {
                                    try await pocket.authenticateRuntime(username: username, password: pass)
                                    runtimeTokenActive = true
                                    feedback = "Sessão RetroAchievements ativa. Popups no jogo liberados (Softcore)."
                                } catch {
                                    feedback = error.localizedDescription
                                }
                            }
                        }
                        .disabled(authenticating)
                        if runtimeTokenActive {
                            Button("Desconectar token") {
                                try? pocket.clearRuntimeToken()
                                runtimeTokenActive = false
                                feedback = "Token do runtime removido do Keychain."
                            }.foregroundStyle(.red)
                        }
                    }
                    if !runtimeTokenActive && (!username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !(pocket.credentials?.key ?? "").isEmpty) {
                        Text("Popups no jogo desativados: apenas Web API Key salva. Entre com sua senha acima para receber popups ao desbloquear conquistas.")
                            .font(.caption)
                            .foregroundStyle(.orange)
                    } else {
                        Text("Status runtime: \(runtimeTokenActive ? "ativo (Softcore · popups habilitados)" : "não autenticado"). É necessário estar online para confirmar conquistas. Nintendo 3DS não possui suporte oficial RetroAchievements.")
                            .font(.caption)
                            .foregroundStyle(BrumTheme.muted)
                    }
                    SecureField("Web API Key (opcional)", text: $key).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Link("Obter minha Web API Key", destination: URL(string: "https://retroachievements.org/settings")!)
                    Button("Salvar Web API Key") { do { try pocket.configure(username: username, key: key); feedback = "Web API Key salva no Keychain." } catch { feedback = error.localizedDescription } }
                    Button("Testar popup de conquista (design BRUM)") {
                        BrumAchievementOverlayCoordinator.shared.enqueuePreview(
                            BrumAchievementOverlayPayload(
                                eyebrow: "CONQUISTA DESBLOQUEADA",
                                title: "Mestre do BRUMCLASSICS+",
                                description: "Prévia do overlay oficial de conquistas no iPhone.",
                                points: 25
                            )
                        )
                    }
                }
                Section("4 · Sincronização") {
                    Text("Em CLASSICS Everywhere, as ROMs de plataformas identificáveis abrem diretamente com o núcleo compatível. Atualizar vínculo continua disponível para formatos ambíguos e jogos já organizados em playlists. Para atualizar o PC, vincule o mesmo jogo e use a mesma conta; o launcher deve estar atualizado, aberto e na rede local. Não copiamos ROMs nem saves para o PC.")
                }
            }
            Section("\(showAccountSection ? 5 : 3) · Horas offline do RetroArch") {
                Text("Recomendado para tempo preciso: no RetroArch, use Settings → Playlists → Save runtime log (aggregate): ON. Em Settings → Directory → Runtime Logs, confira a pasta usada e feche o conteúdo após jogar.")
                Text("Selecione essa pasta no app Arquivos abaixo. Use os logs agregados (.lrtl), não pastas de um núcleo. Sem essa autorização, o BRUMCLASSICS+ registra automaticamente o período entre abrir o RetroArch e voltar ao app; esse tempo é uma contingência e pode incluir pausas no emulador.")
                Button(pocket.runtimeConfigured ? "REAUTORIZAR PASTA DE LOGS" : "AUTORIZAR PASTA DE LOGS") { choosingRuntime = true }
                Text("Antes da primeira sessão offline, vincule cada jogo ao mesmo CLASSICS do PC e inicie-o uma vez pelo BRUMCLASSICS+ com o launcher conectado. Isso registra o ponto de partida sem duplicar horas da conta. Horas antigas do emulador não são importadas automaticamente.")
                Text("Ao voltar à rede, mantenha este app aberto e o launcher ligado. O envio é automático e tolera novas tentativas. O iOS não permite garantir sincronização com o app encerrado. Sem internet, conquistas oficiais não são garantidas; tempo local e conquistas são independentes.")
                Text(pocket.runtimeStatus).font(.caption)
            }
            if !feedback.isEmpty { Section { Text(feedback) } }
        }.navigationTitle("CLASSICS · Configuração")
        .fileImporter(isPresented: $choosingRuntime, allowedContentTypes: [.folder]) { result in
            switch result { case .success(let folder): Task { await pocket.configureRuntime(folder) }; case .failure(let error): feedback = error.localizedDescription }
        }
        .onAppear {
            username = pocket.credentials?.username ?? ""
            key = pocket.credentials?.key ?? ""
            runtimeTokenActive = !(pocket.credentials?.runtimeToken ?? "").isEmpty
        }
    }
}
