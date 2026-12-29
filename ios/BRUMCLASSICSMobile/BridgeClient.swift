import Foundation
import CryptoKit
import Security
import UIKit

enum BridgeError: LocalizedError, Equatable {
    case notPaired
    case invalidPairing
    case unreachable
    case requestTimedOut
    case unauthorized
    case invalidCertificate
    case conflict
    case profileLocked(String)
    case server(String)
    case invalidResponse(String)

    var errorDescription: String? {
        switch self {
        case .notPaired: return "Conecte este iPhone ao launcher primeiro."
        case .invalidPairing: return "QR Code de pareamento inválido ou expirado."
        case .unreachable: return "Launcher não encontrado. Confirme o Wi-Fi e abra Configurações → MÓVEL no computador."
        case .requestTimedOut: return "O PC demorou a responder à solicitação. A partida local foi preservada e a sincronização será tentada novamente; isso não significa que o pareamento foi perdido."
        case .unauthorized: return "A autorização deste iPhone foi revogada. Faça um novo pareamento."
        case .invalidCertificate: return "A identidade segura do launcher não corresponde ao QR Code."
        case .conflict: return "As anotações mudaram no launcher. Escolha qual versão manter."
        case .profileLocked(let message): return message
        case .server(let message), .invalidResponse(let message): return message
        }
    }
}

private final class PinnedSessionDelegate: NSObject, URLSessionDelegate, URLSessionTaskDelegate, @unchecked Sendable {
    private let lock = NSLock()
    private var _expectedFingerprint = ""
    var expectedFingerprint: String {
        get { lock.lock(); defer { lock.unlock() }; return _expectedFingerprint }
        set { lock.lock(); defer { lock.unlock() }; _expectedFingerprint = newValue }
    }

    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge, completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        evaluate(challenge, completionHandler: completionHandler)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didReceive challenge: URLAuthenticationChallenge, completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        evaluate(challenge, completionHandler: completionHandler)
    }

    private func evaluate(_ challenge: URLAuthenticationChallenge, completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        guard challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
              let trust = challenge.protectionSpace.serverTrust,
              let certificate = SecTrustGetCertificateAtIndex(trust, 0) else {
            completionHandler(.performDefaultHandling, nil); return
        }
        let data = SecCertificateCopyData(certificate) as Data
        let digest = SHA256.hash(data: data).map { String(format: "%02X", $0) }.joined()
        let expected = expectedFingerprint.uppercased().filter(\.isHexDigit)
        guard !expected.isEmpty, digest == expected else { completionHandler(.cancelAuthenticationChallenge, nil); return }
        completionHandler(.useCredential, URLCredential(trust: trust))
    }
}

actor BridgeClient {
    nonisolated static let snapshotTimeoutSeconds: TimeInterval = 20
    nonisolated static let defaultProfileLockedMessage =
        "O perfil ativo está bloqueado no computador. Desbloqueie o perfil no Brum Classics Desktop e tente novamente."

    nonisolated static func parseHTTP423Error(data: Data, path: String) -> BridgeError {
        let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        let errorCode = ((object?["error"] as? String) ?? (object?["code"] as? String) ?? "").uppercased()
        let rawMessage = (object?["message"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        if errorCode == "PROFILE_LOCKED" || !path.hasPrefix("/v1/classics/saves/") {
            let clean = (rawMessage?.isEmpty == false) ? rawMessage! : defaultProfileLockedMessage
            return .profileLocked(clean)
        }
        return .server((rawMessage?.isEmpty == false) ? rawMessage! : "O jogo está em execução no PC. Feche-o no computador antes de sincronizar.")
    }

    nonisolated static func cancellationError(taskCancelled: Bool) -> Error {
        if taskCancelled { return CancellationError() }
        return BridgeError.invalidCertificate
    }
    struct PairResponse: Decodable { let token: String; let device: Device; let protocolVersion: Int }
    struct Device: Codable { let id: String; let name: String }
    struct ServerEnvelope<T: Decodable>: Decodable { let ok: Bool?; let result: T?; let message: String?; let error: String? }
    struct EmptyResult: Codable {}
    enum SnapshotFetchResult {
        case updated(LibrarySnapshot, etag: String?)
        case notModified(etag: String?)
    }
    private enum ProbeOutcome: Sendable {
        case reachable(String)
        case untrusted
    }
    struct MurbRemoteSessionInfo: Codable, Equatable {
        let available: Bool?
        let host: String?
        let port: Int?
        let token: String?
        let session: String?
        let qrUri: String?
        let p2QrUri: String?
        let system: String?
    }
    struct GamepadLaunchResult: Decodable {
        let ok: Bool
        let message: String?
        let alreadyRunning: Bool?
        let remoteGamepad: MurbRemoteSessionInfo?
    }
    struct ActiveRemoteGamepadResponse: Decodable {
        let ok: Bool?
        let active: Bool
        let gameId: String?
        let gameTitle: String?
        let system: String?
        let assignedPlayer: Int?
        let remoteGamepad: MurbRemoteSessionInfo?
    }
    struct StreamingLaunchResult: Decodable { let ok: Bool; let session: StreamingSession }
    struct NotificationReadResponse: Decodable { let ok: Bool; let unread: Int }
    struct MomentResponse: Decodable { let id: String; let gameId: String; let gameTitle: String; let capturedAt: String; let imagePath: String }
    struct RemoteInputResult: Decodable, Equatable { let ok: Bool; let code: String? }

    func sendRemoteInput(_ payload: [String: Any], preferWebSocket: Bool = false) async throws -> RemoteInputResult {
        if preferWebSocket, let socket, socket.state == .running {
            let envelope: [String: Any] = [
                "type": "remote_input",
                "requestId": UUID().uuidString,
                "payload": payload
            ]
            let data = try JSONSerialization.data(withJSONObject: envelope)
            if let text = String(data: data, encoding: .utf8) {
                try await socket.send(.string(text))
                return RemoteInputResult(ok: true, code: nil)
            }
        }
        let body = try JSONSerialization.data(withJSONObject: payload)
        let host = try await resolveReachableHost(force: false)
        guard var request = try makeRequest(path: "/v1/remote-input", authenticated: true, overrideHost: host, timeout: 4) else {
            throw BridgeError.notPaired
        }
        request.httpMethod = "POST"
        request.httpBody = body
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw BridgeError.invalidResponse("Resposta de rede inválida.")
        }
        if http.statusCode == 401 { throw BridgeError.unauthorized }
        if http.statusCode == 423 { return RemoteInputResult(ok: false, code: "PROFILE_LOCKED") }
        if let decoded = try? JSONDecoder().decode(RemoteInputResult.self, from: data) {
            return decoded
        }
        if (200...299).contains(http.statusCode) {
            return RemoteInputResult(ok: true, code: nil)
        }
        return RemoteInputResult(ok: false, code: "REMOTE_INPUT_FAILED")
    }

    private let delegate = PinnedSessionDelegate()
    private lazy var session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.waitsForConnectivity = false
        cfg.httpMaximumConnectionsPerHost = 6
        cfg.timeoutIntervalForRequest = 8
        cfg.timeoutIntervalForResource = 120
        return URLSession(configuration: cfg, delegate: delegate, delegateQueue: nil)
    }()
    private var configuration: PairingConfiguration?
    private var activeHost: String?
    private var lastHostVerifiedUptime: TimeInterval = 0
    private var hostResolutionTask: Task<String, Error>?
    private var hostResolutionToken: UUID?
    private var token = ""
    private var socket: URLSessionWebSocketTask?

    private static func activeHostDefaultsKey(fingerprint: String) -> String {
        "brum.bridge.activeHost.\(fingerprint)"
    }

    nonisolated static func orderedCandidateHosts(active: String?, primary: String, alternates: [String]?) -> [String] {
        ([active, primary] + (alternates ?? []).map(Optional.some))
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: []) { result, value in
                if !result.contains(value) { result.append(value) }
            }
    }

    func configure(_ configuration: PairingConfiguration?, token: String?) {
        self.configuration = configuration
        if let configuration {
            let saved = UserDefaults.standard.string(forKey: Self.activeHostDefaultsKey(fingerprint: configuration.fingerprint))
            let validSaved = saved.flatMap { candidate -> String? in
                let allowed = Self.orderedCandidateHosts(active: nil, primary: configuration.host, alternates: configuration.alternateHosts)
                return allowed.contains(candidate) ? candidate : nil
            }
            activeHost = validSaved ?? configuration.host
        } else {
            activeHost = nil
        }
        lastHostVerifiedUptime = 0
        hostResolutionTask?.cancel()
        hostResolutionTask = nil
        hostResolutionToken = nil
        self.token = token ?? ""
        delegate.expectedFingerprint = configuration?.fingerprint ?? ""
    }

    func pair(_ payload: PairingPayload) async throws -> (PairingConfiguration, String) {
        hostResolutionTask?.cancel()
        hostResolutionTask = nil
        hostResolutionToken = nil
        delegate.expectedFingerprint = payload.pin
        let body: [String: Any] = ["code": payload.code, "deviceName": UIDevice.current.name]
        let data = try JSONSerialization.data(withJSONObject: body)
        let response: PairResponse = try await request(path: "/v1/pair", method: "POST", body: data, authenticated: false, overrideHost: payload.host, overridePort: payload.port)
        guard response.protocolVersion >= 10 else { throw BridgeError.invalidResponse("Atualize o launcher para usar conquistas manuais e o protocolo móvel atual.") }
        let config = PairingConfiguration(host: payload.host, alternateHosts: payload.alternateHosts, port: payload.port, fingerprint: payload.pin, deviceID: response.device.id, deviceName: response.device.name)
        configuration = config
        activeHost = payload.host
        UserDefaults.standard.set(payload.host, forKey: Self.activeHostDefaultsKey(fingerprint: payload.pin))
        lastHostVerifiedUptime = ProcessInfo.processInfo.systemUptime
        token = response.token
        return (config, response.token)
    }

    func snapshot() async throws -> LibrarySnapshot { try await request(path: "/v1/snapshot", timeout: Self.snapshotTimeoutSeconds) }

    func fetchSnapshot(ifNoneMatch: String? = nil) async throws -> SnapshotFetchResult {
        try await fetchSnapshotInternal(ifNoneMatch: ifNoneMatch, forceCompact: false)
    }

    private func fetchSnapshotInternal(ifNoneMatch: String?, forceCompact: Bool) async throws -> SnapshotFetchResult {
        let headers = (!forceCompact ? ifNoneMatch.flatMap { $0.isEmpty ? nil : ["If-None-Match": $0] } : nil) ?? [:]
        let path = forceCompact ? "/v1/snapshot?compact=1" : "/v1/snapshot"
        do {
            let (data, http) = try await dataRequestWithResponse(path: path, additionalHeaders: headers, acceptNotModified: !forceCompact, timeout: Self.snapshotTimeoutSeconds)
            _ = http.value(forHTTPHeaderField: "X-Brum-Snapshot-Version")
            let responseETag = http.value(forHTTPHeaderField: "ETag")
            if !forceCompact && http.statusCode == 304 {
                return .notModified(etag: responseETag ?? ifNoneMatch)
            }
            var decoded = try decodeJSON(LibrarySnapshot.self, from: data)
            var pages = 1
            while decoded.hasMore == true,
                  let cursor = decoded.nextCursor?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !cursor.isEmpty,
                  pages < 50 {
                pages += 1
                let escaped = cursor.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? cursor
                let (pageData, _) = try await dataRequestWithResponse(
                    path: "/v1/snapshot?compact=1&cursor=\(escaped)",
                    timeout: Self.snapshotTimeoutSeconds
                )
                let page = try decodeJSON(LibrarySnapshot.self, from: pageData)
                decoded.games.append(contentsOf: page.games)
                decoded.hasMore = page.hasMore
                decoded.nextCursor = page.nextCursor
            }
            decoded.hasMore = nil
            decoded.nextCursor = nil
            return .updated(decoded, etag: responseETag)
        } catch BridgeError.server(let msg) where !forceCompact && msg.contains("(413)") {
            return try await fetchSnapshotInternal(ifNoneMatch: nil, forceCompact: true)
        }
    }

    private func pspSaveQuery(_ canonicalGameID: String, gameID: String) -> String {
        var components = URLComponents()
        components.queryItems = [URLQueryItem(name: "canonicalGameId", value: canonicalGameID), URLQueryItem(name: "gameId", value: gameID)]
        return components.percentEncodedQuery ?? ""
    }

    func pspSaveCatalog(canonicalGameID: String, gameID: String) async throws -> PspSaveCatalog {
        try await request(path: "/v1/classics/saves/psp?" + pspSaveQuery(canonicalGameID, gameID: gameID), timeout: 30)
    }

    func bindPspSave(canonicalGameID: String, gameID: String, profileID: String, folder: String) async throws -> PspSaveBinding {
        let body = try JSONSerialization.data(withJSONObject: ["canonicalGameId": canonicalGameID, "gameId": gameID, "profileId": profileID, "folder": folder])
        return try await request(path: "/v1/classics/saves/psp/bind", method: "POST", body: body)
    }

    func exportPspSave(canonicalGameID: String, gameID: String, timeout: TimeInterval = 120) async throws -> PspSaveBundle {
        let data = try await dataRequest(path: "/v1/classics/saves/psp/export?" + pspSaveQuery(canonicalGameID, gameID: gameID), maximumBytes: 96 * 1024 * 1024, timeout: timeout)
        return try JSONDecoder().decode(PspSaveBundle.self, from: data)
    }

    func uploadPspSave(_ bundle: PspSaveBundle, baseRevision: String?, forceApply: Bool, timeout: TimeInterval = 120) async throws -> PspSaveReceipt {
        try bundle.validate(canonicalGameId: bundle.canonicalGameId, profileId: bundle.profileId)
        struct Upload: Encodable { let bundle: PspSaveBundle; let baseRevision: String?; let forceApply: Bool }
        let data = try JSONEncoder().encode(Upload(bundle: bundle, baseRevision: baseRevision, forceApply: forceApply))
        guard data.count <= 96 * 1024 * 1024 else { throw BridgeError.invalidResponse("Pacote PSP muito grande.") }
        let response = try await dataRequest(path: "/v1/classics/saves/psp/\(UUID().uuidString)", method: "PUT", body: data, timeout: timeout, profileID: bundle.profileId)
        return try JSONDecoder().decode(PspSaveReceipt.self, from: response)
    }

    func fetchPokedexState(platform: String = "ios") async throws -> PokedexSyncStateDocument {
        try await request(path: "/v1/extensions/pokedex/state?platform=\(platform)&view=0")
    }

    func syncPokedex(_ payload: PokedexSyncStateDocument, platform: String = "ios") async throws -> PokedexMergeResult {
        let body = try JSONEncoder().encode(payload)
        return try await request(path: "/v1/extensions/pokedex/sync?platform=\(platform)", method: "POST", body: body)
    }

    func exportPokedexBackup() async throws -> PokedexBackupBundle {
        try await request(path: "/v1/extensions/pokedex/backup")
    }

    func restorePokedexBackup(_ bundle: PokedexBackupBundle) async throws -> PokedexMergeResult {
        let body = try JSONEncoder().encode(bundle)
        return try await request(path: "/v1/extensions/pokedex/restore", method: "POST", body: body)
    }

    func nativeSaveCandidates(for identity: CanonicalGameIdentity) async throws -> [NativeSaveCandidate] {
        let catalog = try await nativeSaveCatalog(for: identity)
        return try catalog.validated(for: identity.canonicalGameID)
    }

    func nativeSaveCatalog(for identity: CanonicalGameIdentity) async throws -> NativeSaveCandidatesResponse {
        let gameID = identity.canonicalGameID
        guard let escaped = gameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) else {
            throw BridgeError.invalidResponse("Identidade da ROM inválida.")
        }
        let response: NativeSaveCandidatesResponse = try await request(path: "/v1/classics/saves/native-candidates?canonicalGameId=\(escaped)")
        _ = try response.validated(for: gameID)
        return response
    }

    func uploadNativeSave(_ save: VerifiedLocalBatterySave, identity: CanonicalGameIdentity,
                          gameID: String, profileID: String) async throws {
        guard !gameID.isEmpty, !profileID.isEmpty,
              let escapedIdentity = identity.canonicalGameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let escapedGame = gameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              try NativeSaveTransfer.sha256(of: save.file) == save.sha256 else {
            throw BridgeError.invalidResponse("O save local mudou antes do envio. Nenhum progresso foi substituído.")
        }
        let requestID = UUID().uuidString.lowercased()
        let path = "/v1/classics/saves/native-inbox/\(requestID)?canonicalGameId=\(escapedIdentity)&gameId=\(escapedGame)"
        var lastNetworkError: Error?
        for host in try pairedHosts() {
            guard var request = try makeRequest(path: path, authenticated: true, overrideHost: host) else { throw BridgeError.notPaired }
            request.httpMethod = "PUT"
            request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
            request.setValue(String(save.size), forHTTPHeaderField: "Content-Length")
            request.setValue(save.sha256, forHTTPHeaderField: "X-BRUMCLASSICS-SHA256")
            request.setValue(profileID, forHTTPHeaderField: "X-BRUMCLASSICS-Profile-ID")
            do {
                let (data, response) = try await session.upload(for: request, fromFile: save.file)
                guard let http = response as? HTTPURLResponse else { throw BridgeError.invalidResponse("Resposta de upload inválida.") }
                if http.statusCode == 401 { throw BridgeError.unauthorized }
                if http.statusCode == 409 { throw BridgeError.conflict }
                guard http.statusCode == 201,
                      let receipt = try? JSONDecoder().decode(NativeSaveUploadReceipt.self, from: data),
                      receipt.requestId == requestID, receipt.status == "quarantined",
                      receipt.sha256 == save.sha256, receipt.size == save.size else {
                    throw BridgeError.invalidResponse("O PC não confirmou o recebimento íntegro do save.")
                }
                rememberActiveHost(host)
                return
            } catch let error as BridgeError { throw error }
            catch let error as URLError where [.cannotConnectToHost, .timedOut, .networkConnectionLost, .notConnectedToInternet, .dnsLookupFailed, .cannotFindHost].contains(error.code) {
                lastNetworkError = error
                continue
            } catch let error as URLError where error.code == .cancelled || error.code == .serverCertificateUntrusted {
                throw BridgeError.invalidCertificate
            } catch { throw BridgeError.invalidResponse("Não foi possível enviar o save: \(error.localizedDescription)") }
        }
        if lastNetworkError != nil { throw BridgeError.unreachable }
        throw BridgeError.notPaired
    }

    func directSyncNativeSave(_ save: VerifiedLocalBatterySave,
                              identity: CanonicalGameIdentity,
                              gameID: String?,
                              profileID: String,
                              baseRevision: String?,
                              forceApply: Bool) async throws -> DirectSaveSyncResponse {
        guard !profileID.isEmpty,
              let escapedIdentity = identity.canonicalGameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              try NativeSaveTransfer.sha256(of: save.file) == save.sha256 else {
            throw BridgeError.invalidResponse("O save local mudou antes da sincronização. Nenhum progresso foi substituído.")
        }
        let requestID = UUID().uuidString.lowercased()
        var queryItems = ["canonicalGameId=\(escapedIdentity)"]
        if let gameID, !gameID.isEmpty,
           let escapedGame = gameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) {
            queryItems.append("gameId=\(escapedGame)")
        }
        if let baseRevision, !baseRevision.isEmpty,
           let escapedBase = baseRevision.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) {
            queryItems.append("baseRevision=\(escapedBase)")
        }
        if forceApply {
            queryItems.append("forceApply=1")
        }
        let path = "/v1/classics/saves/direct-sync/\(requestID)?\(queryItems.joined(separator: "&"))"
        var lastNetworkError: Error?
        for host in try pairedHosts() {
            guard var request = try makeRequest(path: path, authenticated: true, overrideHost: host) else { throw BridgeError.notPaired }
            request.httpMethod = "PUT"
            request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
            request.setValue(String(save.size), forHTTPHeaderField: "Content-Length")
            request.setValue(save.sha256, forHTTPHeaderField: "X-BRUMCLASSICS-SHA256")
            request.setValue(profileID, forHTTPHeaderField: "X-BRUMCLASSICS-Profile-ID")
            do {
                let (data, response) = try await session.upload(for: request, fromFile: save.file)
                guard let http = response as? HTTPURLResponse else { throw BridgeError.invalidResponse("Resposta de sincronização inválida.") }
                if http.statusCode == 401 { throw BridgeError.unauthorized }
                if http.statusCode == 404 {
                    let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                    if (object?["error"] as? String) == "NATIVE_SAVE_GAME_NOT_FOUND" {
                        throw BridgeError.server((object?["message"] as? String) ?? "Este jogo não foi encontrado na biblioteca do PC para sincronizar o save.")
                    }
                    if let fallbackGameID = gameID, !fallbackGameID.isEmpty {
                        try await uploadNativeSave(save, identity: identity, gameID: fallbackGameID, profileID: profileID)
                        return DirectSaveSyncResponse(
                            requestId: requestID,
                            status: "quarantined",
                            applied: false,
                            versionId: nil,
                            revisionId: save.revisionId,
                            gameId: fallbackGameID,
                            previousSavePreserved: nil,
                            pcRevisionId: nil,
                            mobileRevisionId: save.revisionId,
                            message: "O Launcher PC recebeu o save na caixa de entrada."
                        )
                    }
                    throw BridgeError.server("Atualize o Launcher PC para usar sincronização direta de saves.")
                }
                if http.statusCode == 409 {
                    if let conflictResponse = try? JSONDecoder().decode(DirectSaveSyncResponse.self, from: data),
                       conflictResponse.status == "conflict" {
                        rememberActiveHost(host)
                        return conflictResponse
                    }
                    let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                    if let message = object?["message"] as? String, !message.isEmpty {
                        throw BridgeError.server(message)
                    }
                    throw BridgeError.conflict
                }
                if http.statusCode == 423 {
                    throw Self.parseHTTP423Error(data: data, path: path)
                }
                guard (200...299).contains(http.statusCode),
                      let receipt = try? JSONDecoder().decode(DirectSaveSyncResponse.self, from: data),
                      receipt.requestId == requestID else {
                    let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                    throw BridgeError.server((object?["message"] as? String) ?? "O PC não confirmou a sincronização direta do save.")
                }
                rememberActiveHost(host)
                return receipt
            } catch let error as BridgeError { throw error }
            catch let error as URLError where [.cannotConnectToHost, .timedOut, .networkConnectionLost, .notConnectedToInternet, .dnsLookupFailed, .cannotFindHost].contains(error.code) {
                lastNetworkError = error
                continue
            } catch let error as URLError where error.code == .cancelled || error.code == .serverCertificateUntrusted {
                throw BridgeError.invalidCertificate
            } catch { throw BridgeError.invalidResponse("Não foi possível sincronizar o save: \(error.localizedDescription)") }
        }
        if lastNetworkError != nil { throw BridgeError.unreachable }
        throw BridgeError.notPaired
    }

    // Only stages verified bytes. Applying a save requires a separate conflict
    // decision and must never happen while the emulated game is running.
    func stageNativeSave(for identity: CanonicalGameIdentity, candidate: NativeSaveCandidate, file: NativeSaveFile) async throws -> URL {
        guard candidate.isValid(for: identity.canonicalGameID),
              candidate.files.contains(where: { $0.fileIndex == file.fileIndex && $0.name == file.name && $0.sha256 == file.sha256 && $0.size == file.size }) else {
            throw BridgeError.invalidResponse("O save não pertence a esta ROM.")
        }
        guard let escaped = identity.canonicalGameID.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) else {
            throw BridgeError.invalidResponse("Identidade da ROM inválida.")
        }
        let path = "/v1/classics/saves/native/\(candidate.versionId)/\(file.fileIndex)?canonicalGameId=\(escaped)"
        let hosts = try pairedHosts()
        var lastNetworkError: Error?
        for host in hosts {
            guard var request = try makeRequest(path: path, authenticated: true, overrideHost: host) else { throw BridgeError.notPaired }
            request.setValue("application/octet-stream", forHTTPHeaderField: "Accept")
            request.setValue(candidate.profileId, forHTTPHeaderField: "X-BRUMCLASSICS-Profile-ID")
            do {
                let (temporary, response) = try await session.download(for: request)
                defer { try? FileManager.default.removeItem(at: temporary) }
                guard let http = response as? HTTPURLResponse else { throw BridgeError.invalidResponse("Resposta de save inválida.") }
                if http.statusCode == 401 { throw BridgeError.unauthorized }
                guard http.statusCode == 200 else { throw BridgeError.server("O launcher não disponibilizou este backup de save (\(http.statusCode)).") }
                guard http.value(forHTTPHeaderField: "X-BRUMCLASSICS-SHA256") == file.sha256,
                      let size = try FileManager.default.attributesOfItem(atPath: temporary.path)[.size] as? NSNumber,
                      size.int64Value == Int64(file.size),
                      try NativeSaveTransfer.sha256(of: temporary) == file.sha256 else {
                    throw BridgeError.invalidResponse("O save recebido falhou na verificação de integridade. Nenhum progresso foi alterado.")
                }
                guard let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
                    throw BridgeError.invalidResponse("Não foi possível preparar o armazenamento seguro do save.")
                }
                let directory = support.appendingPathComponent("NativeSaveTransfers", isDirectory: true)
                    .appendingPathComponent(UUID().uuidString, isDirectory: true)
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                let destination = directory.appendingPathComponent(file.name)
                do { try FileManager.default.moveItem(at: temporary, to: destination) }
                catch { try? FileManager.default.removeItem(at: directory); throw error }
                rememberActiveHost(host)
                return destination
            } catch let error as BridgeError { throw error }
            catch let error as URLError where [.cannotConnectToHost, .timedOut, .networkConnectionLost, .notConnectedToInternet, .dnsLookupFailed, .cannotFindHost].contains(error.code) {
                lastNetworkError = error
                continue
            } catch let error as URLError where error.code == .cancelled || error.code == .serverCertificateUntrusted {
                throw BridgeError.invalidCertificate
            } catch { throw BridgeError.invalidResponse("Não foi possível preparar o save recebido: \(error.localizedDescription)") }
        }
        if lastNetworkError != nil { throw BridgeError.unreachable }
        throw BridgeError.notPaired
    }

    func markNotificationRead(_ id: String) async throws {
        guard !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        let body = try JSONSerialization.data(withJSONObject: ["id": id])
        let _: NotificationReadResponse = try await request(path: "/v1/notifications/read", method: "POST", body: body)
    }

    func markAllNotificationsRead() async throws {
        let _: NotificationReadResponse = try await request(path: "/v1/notifications/read-all", method: "POST", body: Data())
    }

    func syncPocketAchievements(gameID: String, raGameID: Int, username: String) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["gameId": gameID, "raGameId": raGameID, "username": username])
        let _: [String: Bool] = try await request(path: "/v1/classics/achievements/sync", method: "POST", body: body)
    }

    func setManualAchievement(gameID: String, achievementID: String, unlocked: Bool) async throws {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let body = try JSONSerialization.data(withJSONObject: [
            "gameId": gameID,
            "achievementId": achievementID,
            "unlocked": unlocked,
            "updatedAt": formatter.string(from: Date())
        ])
        let _: ServerEnvelope<EmptyResult> = try await request(path: "/v1/achievements/manual", method: "POST", body: body)
    }

    func syncPocketTime(_ record: PocketRuntimeRecord, game: PocketClassic) async throws -> PocketTimeReceipt {
        var payload: [String: Any] = ["gameId": record.launcherGameID, "streamId": record.streamID,
            "filename": record.filename, "title": game.title, "totalSeconds": record.creditedSeconds]
        if let playedAt = game.lastPlayedAt { payload["playedAt"] = ISO8601DateFormatter().string(from: playedAt) }
        let body = try JSONSerialization.data(withJSONObject: payload)
        return try await request(path: "/v1/classics/playtime", method: "POST", body: body)
    }

    func artwork(for game: Game) async throws -> Data {
        guard !game.artworkPath.isEmpty else { throw BridgeError.invalidResponse("Capa indisponível.") }
        return try await dataRequest(path: game.artworkPath, maximumBytes: 20 * 1024 * 1024)
    }

    func captureMoment(gameID: String) async throws -> (MomentResponse, Data) {
        let body = try JSONSerialization.data(withJSONObject: ["gameId": gameID])
        let metadata: MomentResponse = try await request(path: "/v1/companion/capture", method: "POST", body: body)
        guard metadata.imagePath.hasPrefix("/v1/moments/") else { throw BridgeError.invalidResponse("A captura retornou um endereço inválido.") }
        let image = try await dataRequest(path: metadata.imagePath, maximumBytes: 40 * 1024 * 1024)
        return (metadata, image)
    }

    func unpair() async throws { let _: [String: Bool] = try await request(path: "/v1/unpair", method: "POST", body: Data()) }

    func remote(command: String, payload: [String: Any] = [:], requestID: String? = nil) async throws {
        var body: [String: Any] = ["command": command, "payload": payload]
        if let requestID { body["requestId"] = requestID; body["issuedAt"] = Int(Date().timeIntervalSince1970 * 1000) }
        let data = try JSONSerialization.data(withJSONObject: body)
        let _: ServerEnvelope<EmptyResult> = try await request(path: "/v1/remote", method: "POST", body: data)
    }

    func companionSwitch(_ command: CompanionSwitchCommand) async throws -> CompanionSwitchResult {
        let body = try JSONEncoder().encode(command)
        return try await request(path: "/v1/companion/switch-game", method: "POST", body: body)
    }

    func launchStream(gameID: String, mode: String) async throws -> StreamingSession {
        let body = try JSONSerialization.data(withJSONObject: [
            "command": "stream_game", "requestId": UUID().uuidString,
            "issuedAt": Int(Date().timeIntervalSince1970 * 1000),
            "payload": ["gameId": gameID, "mode": mode]
        ])
        let envelope: ServerEnvelope<StreamingLaunchResult> = try await request(path: "/v1/remote", method: "POST", body: body)
        guard let result = envelope.result, result.ok else { throw BridgeError.server(envelope.message ?? "O launcher não preparou a transmissão.") }
        return result.session
    }

    func fetchActiveRemoteGamepad() async throws -> ActiveRemoteGamepadResponse {
        try await request(path: "/v1/remote-gamepad/active")
    }

    func launchGamepad(gameID: String?, filename: String?, title: String?, mode: String = "new", players: Int = 1, hybridMode: String = "") async throws -> GamepadLaunchResult {
        var payload: [String: Any] = ["mode": mode, "players": max(1, min(4, players))]
        if let gameID, !gameID.isEmpty { payload["gameId"] = gameID }
        if let filename, !filename.isEmpty { payload["filename"] = filename }
        if let title, !title.isEmpty { payload["title"] = title }
        if !hybridMode.isEmpty { payload["hybridMode"] = hybridMode }
        let body = try JSONSerialization.data(withJSONObject: [
            "command": "gamepad_launch", "requestId": UUID().uuidString,
            "issuedAt": Int(Date().timeIntervalSince1970 * 1000),
            "payload": payload
        ])
        let envelope: ServerEnvelope<GamepadLaunchResult> = try await request(path: "/v1/remote", method: "POST", body: body, timeout: 45)
        guard let result = envelope.result, result.ok else {
            throw BridgeError.server(envelope.message ?? envelope.result?.message ?? "O launcher não abriu o jogo no modo Gamepad.")
        }
        return result
    }

    func save(_ mutation: PendingMutation) async throws {
        var body: [String: Any] = ["gameId": mutation.gameID, "revision": mutation.revision, "force": mutation.force]
        let path: String
        if mutation.kind == .notes {
            path = "/v1/companion/notes"
            if let notes = mutation.notes { body["notes"] = notes.dictionary; body["base"] = (mutation.baseNotes ?? notes).dictionary }
        } else {
            path = "/v1/companion/library-state"
            body["favorite"] = mutation.favorite ?? false; body["wantToPlay"] = mutation.wantToPlay ?? false
        }
        let data = try JSONSerialization.data(withJSONObject: body)
        let _: ServerEnvelope<EmptyResult> = try await request(path: path, method: "POST", body: data)
    }

    func openEvents(onEvent: @escaping @Sendable (String) async -> Void) async throws {
        let host = try await resolveReachableHost(force: false)
        guard let request = try makeRequest(path: "/v1/ws", authenticated: true, overrideHost: host, webSocket: true, timeout: 8) else { throw BridgeError.notPaired }
        let task = session.webSocketTask(with: request)
        socket = task
        do {
            try await withTaskCancellationHandler {
                task.resume()
                while !Task.isCancelled {
                    let message = try await task.receive()
                    switch message {
                    case .string(let value): await onEvent(value)
                    case .data(let value): await onEvent(String(data: value, encoding: .utf8) ?? "")
                    @unknown default: break
                    }
                }
            } onCancel: {
                task.cancel(with: .goingAway, reason: nil)
            }
        } catch {
            if !Task.isCancelled {
                lastHostVerifiedUptime = 0
            }
            throw error
        }
    }

    func closeEvents() { socket?.cancel(with: .goingAway, reason: nil); socket = nil }

    private func decodeJSON<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: data) }
        catch let error as DecodingError {
            let context: DecodingError.Context
            switch error {
            case .typeMismatch(_, let value), .valueNotFound(_, let value), .keyNotFound(_, let value), .dataCorrupted(let value): context = value
            @unknown default: throw BridgeError.invalidResponse("Dados da biblioteca incompatíveis.")
            }
            let field = context.codingPath.map(\.stringValue).joined(separator: ".")
            throw BridgeError.invalidResponse("Não foi possível ler os dados do launcher (\(field.isEmpty ? "biblioteca" : field)). Seu cache foi preservado.")
        }
    }

    private func request<T: Decodable>(path: String, method: String = "GET", body: Data? = nil, authenticated: Bool = true, overrideHost: String? = nil, overridePort: Int? = nil, timeout: TimeInterval = 8) async throws -> T {
        let data = try await dataRequest(path: path, method: method, body: body, authenticated: authenticated, overrideHost: overrideHost, overridePort: overridePort, timeout: timeout)
        return try decodeJSON(T.self, from: data)
    }

    private func rememberActiveHost(_ host: String) {
        activeHost = host
        lastHostVerifiedUptime = ProcessInfo.processInfo.systemUptime
        if let fp = configuration?.fingerprint, !fp.isEmpty {
            UserDefaults.standard.set(host, forKey: Self.activeHostDefaultsKey(fingerprint: fp))
        }
    }

    private func probeHost(_ host: String, port: Int, timeout: TimeInterval = 2.5) async -> ProbeOutcome? {
        guard !Task.isCancelled else { return nil }
        guard let req = try? makeRequest(path: "/v1/health", authenticated: false, overrideHost: host, overridePort: port, timeout: timeout) else { return nil }
        do {
            let (_, response) = try await session.data(for: req)
            guard let http = response as? HTTPURLResponse, http.statusCode == 200 else { return nil }
            return .reachable(host)
        } catch let error as URLError where error.code == .serverCertificateUntrusted || (error.code == .cancelled && !Task.isCancelled) {
            return .untrusted
        } catch {
            return nil
        }
    }

    private func resolveReachableHost(force: Bool = false) async throws -> String {
        let candidates = try pairedHosts()
        if candidates.count == 1 && !force {
            return candidates[0]
        }
        let now = ProcessInfo.processInfo.systemUptime
        if !force, let activeHost, candidates.contains(activeHost), (now - lastHostVerifiedUptime) < 8 {
            return activeHost
        }
        if !force, let existing = hostResolutionTask {
            return try await existing.value
        }
        guard let port = configuration?.port else { throw BridgeError.notPaired }
        let task = Task<String, Error> {
            try await withThrowingTaskGroup(of: ProbeOutcome?.self) { group in
                for (index, candidate) in candidates.enumerated() {
                    group.addTask {
                        if index > 0 {
                            try? await Task.sleep(nanoseconds: 60_000_000)
                        }
                        if Task.isCancelled { return nil }
                        return await self.probeHost(candidate, port: port, timeout: 2.5)
                    }
                }
                var sawUntrusted = false
                for try await outcome in group {
                    if case .reachable(let winner) = outcome {
                        group.cancelAll()
                        return winner
                    }
                    if case .untrusted = outcome {
                        sawUntrusted = true
                    }
                }
                throw sawUntrusted ? BridgeError.invalidCertificate : BridgeError.unreachable
            }
        }
        let token = UUID()
        hostResolutionToken = token
        hostResolutionTask = task
        defer {
            if hostResolutionToken == token {
                hostResolutionTask = nil
                hostResolutionToken = nil
            }
        }
        let winner = try await task.value
        guard hostResolutionToken == token, !Task.isCancelled else {
            throw CancellationError()
        }
        rememberActiveHost(winner)
        return winner
    }

    private func dataRequest(path: String, method: String = "GET", body: Data? = nil, authenticated: Bool = true, overrideHost: String? = nil, overridePort: Int? = nil, maximumBytes: Int = 24 * 1024 * 1024, timeout: TimeInterval = 8, profileID: String? = nil) async throws -> Data {
        let (data, _) = try await dataRequestWithResponse(
            path: path, method: method, body: body, authenticated: authenticated,
            overrideHost: overrideHost, overridePort: overridePort,
            maximumBytes: maximumBytes, timeout: timeout, profileID: profileID
        )
        return data
    }

    private func executeDataRequest(host: String, path: String, method: String, body: Data?, authenticated: Bool, overridePort: Int?, maximumBytes: Int, timeout: TimeInterval, profileID: String?, additionalHeaders: [String: String], acceptNotModified: Bool) async throws -> (Data, HTTPURLResponse) {
        guard var request = try makeRequest(path: path, authenticated: authenticated, overrideHost: host, overridePort: overridePort, timeout: timeout) else { throw BridgeError.notPaired }
        request.httpMethod = method; request.httpBody = body
        if let profileID { request.setValue(profileID, forHTTPHeaderField: "X-BrumClassics-Profile-Id") }
        for (k, v) in additionalHeaders { request.setValue(v, forHTTPHeaderField: k) }
        if body != nil { request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type") }
        let (data, response) = try await session.data(for: request)
        guard data.count <= maximumBytes else { throw BridgeError.invalidResponse("A resposta excede o limite de segurança.") }
        guard let http = response as? HTTPURLResponse else { throw BridgeError.invalidResponse("Resposta de rede inválida.") }
        if http.statusCode == 401 { throw BridgeError.unauthorized }
        if http.statusCode == 423 { throw Self.parseHTTP423Error(data: data, path: path) }
        if acceptNotModified && http.statusCode == 304 { return (data, http) }
        if http.statusCode == 404 && path.hasPrefix("/v1/classics/saves/psp?") {
            let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
            throw BridgeError.server(object?["message"] as? String ?? "Atualize o Launcher PC para uma versão com Save Sync PSP. Nenhum save foi alterado.")
        }
        if http.statusCode == 409 {
            if path.hasPrefix("/v1/classics/saves/psp") {
                let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                if object?["status"] as? String != "conflict" {
                    throw BridgeError.server(object?["message"] as? String ?? "O perfil, a associação ou a sessão PSP mudou. Atualize as pastas antes de tentar novamente.")
                }
            }
            throw BridgeError.conflict
        }
        guard (200...299).contains(http.statusCode) else {
            let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
            throw BridgeError.server((object?["message"] as? String) ?? pairingMessage(object?["error"] as? String) ?? "O launcher recusou a solicitação (\(http.statusCode)).")
        }
        return (data, http)
    }

    private func dataRequestWithResponse(path: String, method: String = "GET", body: Data? = nil, authenticated: Bool = true, overrideHost: String? = nil, overridePort: Int? = nil, maximumBytes: Int = 24 * 1024 * 1024, additionalHeaders: [String: String] = [:], acceptNotModified: Bool = false, timeout: TimeInterval = 8, profileID: String? = nil) async throws -> (Data, HTTPURLResponse) {
        let isRemoteLaunchPost = (method == "POST" && path == "/v1/remote")
        let isCompanionSwitchPost = (method == "POST" && path == "/v1/companion/switch-game")
        let networkFailureCodes: Set<URLError.Code> = [.cannotConnectToHost, .timedOut, .networkConnectionLost, .notConnectedToInternet, .dnsLookupFailed, .cannotFindHost]

        if let overrideHost {
            do {
                return try await executeDataRequest(host: overrideHost, path: path, method: method, body: body, authenticated: authenticated, overridePort: overridePort, maximumBytes: maximumBytes, timeout: timeout, profileID: profileID, additionalHeaders: additionalHeaders, acceptNotModified: acceptNotModified)
            } catch let error as BridgeError { throw error }
            catch let error as URLError where networkFailureCodes.contains(error.code) {
                if error.code == .timedOut && path.hasPrefix("/v1/classics/saves/psp") { throw BridgeError.requestTimedOut }
                throw BridgeError.unreachable
            } catch let error as URLError where error.code == .cancelled {
                throw Self.cancellationError(taskCancelled: Task.isCancelled)
            } catch let error as URLError where error.code == .serverCertificateUntrusted {
                throw BridgeError.invalidCertificate
            } catch is CancellationError { throw CancellationError() }
            catch { throw BridgeError.unreachable }
        }

        let candidates = try pairedHosts()
        let firstHost = try await resolveReachableHost(force: false)
        do {
            let result = try await executeDataRequest(host: firstHost, path: path, method: method, body: body, authenticated: authenticated, overridePort: nil, maximumBytes: maximumBytes, timeout: timeout, profileID: profileID, additionalHeaders: additionalHeaders, acceptNotModified: acceptNotModified)
            rememberActiveHost(firstHost)
            return result
        } catch let error as BridgeError { throw error }
        catch let error as URLError where networkFailureCodes.contains(error.code) {
            lastHostVerifiedUptime = 0
            if isCompanionSwitchPost || (error.code == .timedOut && isRemoteLaunchPost) {
                throw BridgeError.unreachable
            }
            if candidates.count > 1 {
                let fallback = try await resolveReachableHost(force: true)
                if fallback != firstHost {
                    do {
                        let result = try await executeDataRequest(host: fallback, path: path, method: method, body: body, authenticated: authenticated, overridePort: nil, maximumBytes: maximumBytes, timeout: timeout, profileID: profileID, additionalHeaders: additionalHeaders, acceptNotModified: acceptNotModified)
                        rememberActiveHost(fallback)
                        return result
                    } catch let retryErr as BridgeError { throw retryErr }
                    catch let retryUrlErr as URLError where retryUrlErr.code == .timedOut && path.hasPrefix("/v1/classics/saves/psp") { throw BridgeError.requestTimedOut }
                    catch let retryUrlErr as URLError where retryUrlErr.code == .serverCertificateUntrusted { throw BridgeError.invalidCertificate }
                    catch let retryUrlErr as URLError where retryUrlErr.code == .cancelled { throw Self.cancellationError(taskCancelled: Task.isCancelled) }
                    catch { throw BridgeError.unreachable }
                }
            }
            if error.code == .timedOut && path.hasPrefix("/v1/classics/saves/psp") { throw BridgeError.requestTimedOut }
            throw BridgeError.unreachable
        } catch let error as URLError where error.code == .cancelled {
            throw Self.cancellationError(taskCancelled: Task.isCancelled)
        } catch let error as URLError where error.code == .serverCertificateUntrusted {
            throw BridgeError.invalidCertificate
        } catch is CancellationError { throw CancellationError() }
        catch {
            lastHostVerifiedUptime = 0
            throw BridgeError.unreachable
        }
    }

    private func pairedHosts(overrideHost: String? = nil) throws -> [String] {
        if let overrideHost { return [overrideHost] }
        guard let configuration else { throw BridgeError.notPaired }
        return Self.orderedCandidateHosts(active: activeHost, primary: configuration.host, alternates: configuration.alternateHosts)
    }

    private func makeRequest(path: String, authenticated: Bool, overrideHost: String? = nil, overridePort: Int? = nil, webSocket: Bool = false, timeout: TimeInterval = 8) throws -> URLRequest? {
        let host = overrideHost ?? activeHost ?? configuration?.host
        let port = overridePort ?? configuration?.port
        guard let host, let port else { return nil }
        let scheme = webSocket ? "wss" : "https"
        guard let url = URL(string: "\(scheme)://\(host):\(port)\(path)") else { throw BridgeError.invalidResponse("Endereço local inválido.") }
        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("BRUMCLASSICS-MOVEL/0.15.1 iOS", forHTTPHeaderField: "User-Agent")
        if authenticated { guard !token.isEmpty else { throw BridgeError.notPaired }; request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        return request
    }

    private func pairingMessage(_ code: String?) -> String? {
        switch code {
        case "PAIRING_CODE_INVALID": return "Código incorreto. Gere um novo no launcher."
        case "PAIRING_EXPIRED": return "O código expirou. Gere outro no launcher."
        case "PAIRING_RATE_LIMIT": return "Muitas tentativas. Aguarde alguns minutos."
        default: return nil
        }
    }
}

private extension Game.Notes {
    var dictionary: [String: Any] { ["whereStopped": whereStopped, "objectives": objectives, "tips": tips, "commands": commands, "revision": revision, "updatedAt": updatedAt] }
}
