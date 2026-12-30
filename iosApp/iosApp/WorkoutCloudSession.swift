import Foundation
import Security
import SwiftUI
import YeonsikShared

private struct CloudError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
}

struct WorkoutCloudCredentials: Codable {
    let host: String
    let key: String
    let owner: String
    let email: String
    let access: String
    let refresh: String
}

private final class CloudRedirectPolicy: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct WorkoutCloudConnection: Codable, Equatable, Sendable {
    let host: String
    let key: String

    init(project: String, key: String) throws {
        let raw = project.trimmingCharacters(in: .whitespacesAndNewlines)
        let url = URLComponents(string: raw)
        guard url?.scheme == "https", let host = url?.host?.lowercased(), host.count <= 100,
              host.range(of: "^[a-z0-9][a-z0-9.-]*[a-z0-9]$", options: .regularExpression) != nil,
              host.split(separator: ".", omittingEmptySubsequences: false).allSatisfy({
                  !$0.isEmpty && !$0.hasPrefix("-") && !$0.hasSuffix("-")
              }),
              url?.user == nil, url?.password == nil, url?.port == nil, url?.query == nil, url?.fragment == nil,
              raw.lowercased() == "https://" + host || raw.lowercased() == "https://" + host + "/"
        else { throw CloudError("경로가 없는 프로젝트 HTTPS 주소를 입력하세요.") }
        let publicKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Self.isClientKey(publicKey) else { throw CloudError("공개 publishable 키 또는 anon 키를 입력하세요.") }
        self.host = host
        self.key = publicKey
    }

    private static func isClientKey(_ key: String) -> Bool {
        guard key.utf8.allSatisfy({ (33...126).contains($0) }) else { return false }
        if key.hasPrefix("sb_publishable_") { return key.count > "sb_publishable_".count }
        let parts = key.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3, parts.allSatisfy({ !$0.isEmpty }) else { return false }
        var payload = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        payload += String(repeating: "=", count: (4 - payload.count % 4) % 4)
        guard let data = Data(base64Encoded: payload),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return false }
        return json["role"] as? String == "anon"
    }
}

/// The original Keychain item holds either the existing session JSON or just its two connection fields.
/// Replacing a session by a connection is one SecItemUpdate, never a token-bearing fallback in defaults.
struct CloudAccountStorage {
    let read: () throws -> Data?
    let write: (Data?) throws -> Void

    static func keychain(memo: Bool) -> Self {
        let keychain: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: memo ? "fitness.memo.v1" : "fitness.completed-workout-sync.v1",
            kSecAttrAccount as String: "fitness"
        ]
        return Self(read: {
            var query = keychain
            query[kSecReturnData as String] = true
            var value: CFTypeRef?
            let status = SecItemCopyMatching(query as CFDictionary, &value)
            if status == errSecItemNotFound { return nil }
            guard status == errSecSuccess, let data = value as? Data else {
                throw CloudError("기기 보안 저장소를 확인할 수 없습니다.")
            }
            return data
        }, write: { data in
            guard let data else {
                let status = SecItemDelete(keychain as CFDictionary)
                guard status == errSecSuccess || status == errSecItemNotFound else {
                    throw CloudError("연결을 지우지 못했습니다.")
                }
                return
            }
            let attributes: [String: Any] = [kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
            var status = SecItemUpdate(keychain as CFDictionary, attributes as CFDictionary)
            if status == errSecItemNotFound {
                status = SecItemAdd(keychain.merging(attributes) { _, new in new } as CFDictionary, nil)
            }
            guard status == errSecSuccess else { throw CloudError("기기 보안 저장소에 연결을 저장하지 못했습니다.") }
        })
    }

    func credentials() throws -> WorkoutCloudCredentials? {
        guard let data = try read() else { return nil }
        guard let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw CloudError("저장된 연결을 확인할 수 없습니다.")
        }
        if Set(object.keys) == ["host", "key"] { return nil }
        return try JSONDecoder().decode(WorkoutCloudCredentials.self, from: data)
    }
}

enum CloudRegistration: Equatable { case signedIn, confirmationRequired }

actor WorkoutCloudSession {
    static let shared = WorkoutCloudSession(isMemo: false, storage: .keychain(memo: false))
    static let memo = WorkoutCloudSession(isMemo: true, storage: .keychain(memo: true))
    private let isMemo: Bool
    private let storage: CloudAccountStorage
    typealias Transport = (URLRequest) async throws -> (Data, Int)
    private let transport: Transport
    private var generation = 0

    private init(isMemo: Bool, storage: CloudAccountStorage) {
        self.isMemo = isMemo
        self.storage = storage
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpCookieStorage = nil
        configuration.urlCredentialStorage = nil
        configuration.urlCache = nil
        let http = URLSession(configuration: configuration, delegate: CloudRedirectPolicy(), delegateQueue: nil)
        self.transport = { request in
            let (bytes, result) = try await http.data(for: request)
            guard let response = result as? HTTPURLResponse, response.url == request.url else {
                throw CloudError("연결한 프로젝트의 응답을 확인할 수 없습니다.")
            }
            return (bytes, response.statusCode)
        }
    }

    #if DEBUG
    init(isMemo: Bool, storage: CloudAccountStorage, transport: @escaping Transport) {
        self.isMemo = isMemo
        self.storage = storage
        self.transport = transport
    }
    #endif

    static func current(memo: Bool = false) -> WorkoutCloudCredentials? {
        try? CloudAccountStorage.keychain(memo: memo).credentials()
    }

    private func checked(project: String, key: String) throws -> WorkoutCloudConnection {
        let connection = try WorkoutCloudConnection(project: project, key: key)
        guard !isMemo || "https://" + connection.host == MemoStore.project else {
            throw CloudError("Memo 연결은 지정된 공통 DB에서만 사용할 수 있습니다.")
        }
        return connection
    }

    func connection() throws -> WorkoutCloudConnection? {
        guard let data = try storage.read() else { return nil }
        let stored = try JSONDecoder().decode(WorkoutCloudConnection.self, from: data)
        return try checked(project: "https://" + stored.host, key: stored.key)
    }

    func saveConnection(project: String, key: String) throws {
        let next = try checked(project: project, key: key)
        if let existing = try storage.credentials() {
            guard existing.host == next.host, existing.key == next.key else {
                throw CloudError("연결을 바꾸려면 먼저 로그아웃하세요.")
            }
            return
        }
        generation += 1
        try storage.write(JSONEncoder().encode(next))
    }

    func removeConnection() throws {
        guard try storage.credentials() == nil else { throw CloudError("연결을 지우려면 먼저 로그아웃하세요.") }
        generation += 1
        try storage.write(nil)
    }

    private func persist(_ session: WorkoutCloudCredentials) throws {
        try storage.write(JSONEncoder().encode(session))
    }

    func signOut() throws {
        generation += 1
        guard let previous = try connection() else { return }
        try storage.write(JSONEncoder().encode(previous))
    }

    func signIn(project: String, key: String, email: String, password: String) async throws {
        _ = try await authenticate(project: project, key: key, email: email, password: password, registration: false)
    }

    func signUp(project: String, key: String, email: String, password: String) async throws -> CloudRegistration {
        try await authenticate(project: project, key: key, email: email, password: password, registration: true)
    }

    private func authenticate(project: String, key: String, email: String, password: String,
                              registration: Bool) async throws -> CloudRegistration {
        let target = try checked(project: project, key: key)
        let address = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !address.isEmpty, !password.isEmpty else { throw CloudError("이메일과 비밀번호를 입력하세요.") }
        if registration && password.utf16.count < 8 { throw CloudError("비밀번호는 8자 이상 입력하세요.") }
        guard try storage.credentials() == nil else { throw CloudError("먼저 로그아웃한 뒤 다시 시도하세요.") }
        generation += 1
        let attempt = generation
        let path = registration ? "/auth/v1/signup" : "/auth/v1/token?grant_type=password"
        let reply = try await authenticateRequest(target: target, path: path, body: ["email": address, "password": password])
        guard generation == attempt else { throw CloudError("연결이나 계정이 변경되었습니다.") }
        if registration && reply.access_token == nil && reply.refresh_token == nil {
            guard reply.user?.id != nil || reply.id != nil else { throw CloudError("가입 응답을 확인할 수 없습니다.") }
            try storage.write(JSONEncoder().encode(target))
            return .confirmationRequired
        }
        try persist(reply.credentials(target: target, fallback: address))
        return .signedIn
    }

    private struct AuthReply: Decodable {
        struct User: Decodable { let id: UUID; let email: String? }
        let access_token: String?
        let refresh_token: String?
        let user: User?
        let id: UUID?

        func credentials(target: WorkoutCloudConnection, fallback: String) throws -> WorkoutCloudCredentials {
            guard let user, let access = access_token, let refresh = refresh_token,
                  !access.isEmpty, !refresh.isEmpty,
                  access.utf8.allSatisfy({ (33...126).contains($0) }),
                  refresh.utf8.allSatisfy({ (33...126).contains($0) }) else {
                throw CloudError("로그인 세션을 확인할 수 없습니다.")
            }
            return WorkoutCloudCredentials(host: target.host, key: target.key, owner: user.id.uuidString.lowercased(),
                email: user.email ?? fallback, access: access, refresh: refresh)
        }
    }

    private func authenticateRequest(target: WorkoutCloudConnection, path: String,
                                     body: [String: String]) async throws -> AuthReply {
        let (response, code) = try await post(host: target.host, path: path, key: target.key, jwt: nil,
                                              data: JSONEncoder().encode(body))
        guard (200..<300).contains(code) else {
            if code == 429 { throw CloudError("요청이 많습니다. 잠시 후 다시 시도하세요.") }
            throw CloudError(path == "/auth/v1/signup" ? "가입 요청을 완료할 수 없습니다. 이메일과 비밀번호를 확인하세요." :
                "로그인 정보를 확인하고 다시 로그인하세요.")
        }
        guard let reply = try? JSONDecoder().decode(AuthReply.self, from: response) else {
            throw CloudError("계정 응답을 확인할 수 없습니다.")
        }
        return reply
    }

    func rpc(owner: String, host: String, function: String, body: String) async throws -> String {
        let allowed = isMemo ? ["sync_fitness_data_v1"] :
            ["fitness_completed_workouts_v1", "fitness_save_completed_workout_v1", "fitness_completed_workout_summary_v1"]
        guard allowed.contains(function),
              let saved = try storage.credentials(), saved.owner == owner, saved.host == host else { throw CloudError("동기화 계정이 변경되었습니다.") }
        let target = try checked(project: "https://" + saved.host, key: saved.key)
        let attempt = generation
        let path = "/rest/v1/rpc/" + function
        let data = Data(body.utf8)
        var (response, code) = try await post(host: host, path: path, key: saved.key, jwt: saved.access, data: data)
        if code == 401 {
            guard generation == attempt else { throw CloudError("동기화 계정이 변경되었습니다.") }
            let refreshed = try await authenticateRequest(target: target, path: "/auth/v1/token?grant_type=refresh_token",
                body: ["refresh_token": saved.refresh])
            let session = try refreshed.credentials(target: target, fallback: saved.email)
            guard generation == attempt, session.owner == owner else { throw CloudError("다시 로그인하세요.") }
            try persist(session)
            (response, code) = try await post(host: host, path: path, key: session.key, jwt: session.access, data: data)
        }
        guard generation == attempt else { throw CloudError("동기화 계정이 변경되었습니다.") }
        if code == 404 { throw CloudError("이 서버에서 요청한 동기화 기능을 찾지 못했습니다.") }
        if code == 409 { throw CloudError("다른 기기의 변경이 있습니다. 다시 동기화해 확인하세요.") }
        guard (200..<300).contains(code), let text = String(data: response, encoding: .utf8) else { throw CloudError("Fitness 서버에서 운동을 확인하지 못했습니다.") }
        return text
    }

    private func post(host: String, path: String, key: String, jwt: String?, data: Data) async throws -> (Data, Int) {
        guard let url = URL(string: "https://" + host + path) else { throw CloudError("프로젝트 주소를 확인하세요.") }
        var request = URLRequest(url: url, timeoutInterval: 30)
        request.httpMethod = "POST"
        request.httpBody = data
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(key, forHTTPHeaderField: "apikey")
        if let jwt { request.setValue("Bearer " + jwt, forHTTPHeaderField: "Authorization") }
        do { return try await transport(request) }
        catch { throw CloudError("프로젝트에 연결하지 못했습니다. 네트워크와 주소를 확인하세요.") }
    }
}
