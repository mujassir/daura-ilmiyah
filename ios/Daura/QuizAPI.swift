import Foundation

// The quiz's own service, `daura-quiz`. It is not part of Family: a player needs no Daura account, and a family's key
// is never sent here.

enum QuizError: LocalizedError, Equatable {
    case server(status: Int, code: String, message: String)
    case offline

    var errorDescription: String? {
        switch self {
        case .server(_, _, let message): message
        case .offline: "No connection. Check the internet and try again."
        }
    }

    /// No fault of what was sent: it can work later. A server from before the question answers 404.
    var isPassing: Bool { if case .server(let status, _, _) = self { status == 404 || status == 429 || status >= 500 } else { true } }

    var code: String? { if case .server(_, let code, _) = self { code } else { nil } }
}

struct QuizAPI: Sendable {
    /// From the app's Info.plist (`QuizAPIURL`). A debug build can use another one, given as a launch argument:
    /// `-quiz.api http://localhost:8791`.
    static let base: URL? = {
        #if DEBUG
        // The unit tests start the whole app, and must never reach the live service: an address where nothing answers.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil { return URL(string: "http://127.0.0.1:9") }
        if let local = UserDefaults.standard.string(forKey: "quiz.api"), let url = URL(string: local) { return url }
        #endif
        return (Bundle.main.object(forInfoDictionaryKey: "QuizAPIURL") as? String).flatMap { $0.hasPrefix("http") ? URL(string: $0) : nil }
    }()

    var token: String?

    private struct Failure: Decodable {
        struct Detail: Decodable { var code: String; var message: String }
        var error: Detail
    }

    private func perform(_ method: String, _ path: String, body: [String: Any]? = nil, key: String? = nil) async throws -> Data {
        guard let base = Self.base else { throw QuizError.offline }
        var request = URLRequest(url: base.appending(path: path), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = method
        if let key = key ?? token { request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let data: Data, response: URLResponse
        do { (data, response) = try await URLSession.shared.data(for: request) } catch {
            if Task.isCancelled { throw CancellationError() }
            throw QuizError.offline
        }
        guard let http = response as? HTTPURLResponse else { throw QuizError.offline }
        if (200..<300).contains(http.statusCode) { return data }
        let failure = try? JSONDecoder().decode(Failure.self, from: data)
        throw QuizError.server(status: http.statusCode, code: failure?.error.code ?? "server_error", message: failure?.error.message ?? "Something went wrong. Try again.")
    }

    private func read<T: Decodable>(_ data: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: data) } catch {
            throw QuizError.server(status: 200, code: "unreadable", message: "Something went wrong. Try again.")
        }
    }

    func next() async throws -> QuizNext { try read(try await perform("GET", "v1/next")) }

    func sendCode(email: String, device: String) async throws { _ = try await perform("POST", "v1/code", body: ["email": email, "device": device]) }

    func register(round: String, name: String, email: String? = nil, code: String? = nil, device: String) async throws -> QuizRegistered {
        var body: [String: Any] = ["roundId": round, "name": name, "device": device, "platform": "ios"]
        body["email"] = email
        body["code"] = code
        return try read(try await perform("POST", "v1/register", body: body))
    }

    func cancel(round: String) async throws -> QuizRegistered {
        try read(try await perform("POST", "v1/register", body: ["roundId": round, "cancel": true]))
    }

    /// Enrolled with a name only; without a name, taken back.
    func named(round: String, name: String?, device: String) async throws {
        var body: [String: Any] = ["roundId": round, "device": device]
        if let name { body["name"] = name; body["platform"] = "ios" } else { body["cancel"] = true }
        _ = try await perform("POST", "v1/named", body: body)
    }

    func deletePlayer() async throws { _ = try await perform("DELETE", "v1/player") }

    /// `key`: from this round's `welcome`, for someone who just played.
    func results(round: String, key: String?) async throws -> QuizResults { try read(try await perform("GET", "v1/rounds/\(round)/results", key: key)) }

    func report(round: String, name: String, device: String) async throws {
        _ = try await perform("POST", "v1/report", body: ["roundId": round, "name": name, "device": device])
    }

    // Certificates

    func sendCertificateCode(email: String, device: String) async throws { _ = try await perform("POST", "v1/code", body: ["email": email, "device": device, "for": "certificates"]) }

    /// Confirms an email without enrolling for a quiz.
    func signIn(email: String, code: String) async throws -> QuizSignedIn { try read(try await perform("POST", "v1/signin", body: ["email": email, "code": code])) }

    func quizzes() async throws -> QuizzesPlayed { try read(try await perform("GET", "v1/quizzes")) }
    func certificates() async throws -> QuizCertificates { try read(try await perform("GET", "v1/certificates")) }

    /// `key`: as for `results`.
    func nameCertificate(round: String, name: String, key: String?) async throws -> QuizCertificateNamed {
        try read(try await perform("POST", "v1/certificates/\(round)/name", body: ["name": name], key: key))
    }

    /// Where the live round is.
    static func play(round: String) -> URL? {
        guard let base, var parts = URLComponents(url: base.appending(path: "v1/rounds/\(round)/play"), resolvingAgainstBaseURL: false) else { return nil }
        parts.scheme = parts.scheme == "http" ? "ws" : "wss"
        return parts.url
    }
}

/// The player's token, and the keys to come back to rounds joined on this device. Each lets its holder act as the player.
struct QuizSecrets: Codable, Equatable {
    struct Round: Codable, Equatable { var id: String; var key: String }
    var token: String?
    /// The latest last; older ones are of no use once their results are gone.
    var rounds: [Round] = []

    func key(_ round: String) -> String? { rounds.last { $0.id == round }?.key }
    mutating func set(_ key: String?, for round: String) {
        rounds.removeAll { $0.id == round }
        if let key { rounds.append(Round(id: round, key: key)) }
        rounds = rounds.suffix(6)
    }

    private static let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.mujassir.daura.quiz",
                                               kSecAttrAccount as String: "player"]
    private static let installed = "quiz.installed"

    /// The Keychain outlives the app, so what an earlier install left there is not used.
    static func load() -> QuizSecrets {
        guard UserDefaults.standard.bool(forKey: installed) else {
            SecItemDelete(query as CFDictionary)
            UserDefaults.standard.set(true, forKey: installed)
            return QuizSecrets()
        }
        var query = query
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var found: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return QuizSecrets() }
        return (try? JSONDecoder().decode(QuizSecrets.self, from: data)) ?? QuizSecrets()
    }

    func save() {
        SecItemDelete(Self.query as CFDictionary)
        guard token != nil || !rounds.isEmpty, let data = try? JSONEncoder().encode(self) else { return }
        var item = Self.query
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }
}
