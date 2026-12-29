import SwiftUI
import YeonsikShared

#if DEBUG && targetEnvironment(simulator)
import Foundation
import Security
#endif

enum SomaDevelopment {
    static func configured(_ environment: [String: String]) -> Bool {
        #if DEBUG && targetEnvironment(simulator)
        return environment["TERON_SOMA_IDENTITY_ENV"] == "local-dev"
        #else
        return false
        #endif
    }

    static let project: String? = {
        guard let ref = Bundle.main.object(forInfoDictionaryKey: "TeronSomaProject") as? String,
              ref.range(of: "^[a-z0-9]{20}$", options: .regularExpression) != nil else { return nil }
        return ref
    }()
    static let enabled = project != nil || configured(ProcessInfo.processInfo.environment)
}

struct SomaDevelopmentView: View {
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        if let account = TeronAccountContainer.account {
            TeronAccountContainer(account: account, close: { dismiss() })
                .navigationBarBackButtonHidden()
                .toolbar(.hidden, for: .navigationBar)
        } else {
            development
        }
    }

    @ViewBuilder private var development: some View {
        #if DEBUG && targetEnvironment(simulator)
        if SomaDevelopment.enabled {
            SomaAccountContainer().navigationTitle("SOMA 계정").navigationBarTitleDisplayMode(.inline)
        } else {
            EmptyView()
        }
        #else
        EmptyView()
        #endif
    }
}

#if DEBUG && targetEnvironment(simulator)
private struct SomaAccountContainer: UIViewControllerRepresentable {
    private static let account = IosSomaAccount(
        platform: SomaLocalPlatform(),
        environmentId: ProcessInfo.processInfo.environment["TERON_SOMA_IDENTITY_ENV"] ?? "",
        proofEnabled: ProcessInfo.processInfo.environment["TERON_SOMA_DEV_PRODUCT_PROOF"] == "1"
    )

    func makeUIViewController(context: Context) -> UIViewController {
        Self.account.makeViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

#endif

private final class SomaRedirectPolicy: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

#if DEBUG && targetEnvironment(simulator)
/// The endpoint and platform adapter are absent from the Swift release target.
/// Only the one TERON development session is addressable, independent of workout sync and Memo.
final class SomaLocalPlatform: NSObject, SomaDevelopmentPlatform {
    private var lookup: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "teron.soma.local-dev.v1",
         kSecAttrAccount as String: "teron",
         kSecAttrSynchronizable as String: false]
    }

    func readSession() -> String? {
        guard SomaDevelopment.enabled else { return nil }
        var query = lookup
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return "" }
        guard status == errSecSuccess, let data = result as? Data, !data.isEmpty else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func writeSession(value: String?) -> Bool {
        guard SomaDevelopment.enabled else { return false }
        guard let value else {
            let status = SecItemDelete(lookup as CFDictionary)
            return status == errSecSuccess || status == errSecItemNotFound
        }
        guard !value.isEmpty else { return false }
        let attributes: [String: Any] = [kSecValueData as String: Data(value.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        var status = SecItemUpdate(lookup as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(lookup.merging(attributes) { _, new in new } as CFDictionary, nil)
        }
        return status == errSecSuccess
    }

    static func destination(base: String, path: String) -> URL? {
        guard base == "http://127.0.0.1:58421",
              path.hasPrefix("/v1/") || path == "/dev/teron/proofs",
              !path.contains("//"), path.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "/") })
        else { return nil }
        return URL(string: base + path)
    }

    func request(base: String, method: String, path: String, bearer: String?, body: String?, reply: SomaDevelopmentReply) {
        guard SomaDevelopment.enabled, let url = Self.destination(base: base, path: path) else {
            reply.complete(response: nil)
            return
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 5)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let bearer { request.setValue("Bearer " + bearer, forHTTPHeaderField: "Authorization") }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = Data(body.utf8)
        }
        let outgoing = request
        Task {
            let response = await SomaHTTP.send(outgoing)
            reply.complete(response: response)
        }
    }

}
#endif

private enum SomaHTTP {
    static func send(_ request: URLRequest) async -> SomaHttpResponse? {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = nil
        configuration.urlCredentialStorage = nil
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.connectionProxyDictionary = [:]
        configuration.timeoutIntervalForResource = 15
        let session = URLSession(configuration: configuration, delegate: SomaRedirectPolicy(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        do {
            let (bytes, result) = try await session.bytes(for: request)
            let limit = request.url?.path == "/functions/v1/soma-teron/v1/records/list" ? 262_144 : 65_536
            guard let http = result as? HTTPURLResponse, http.url == request.url,
                  !(300...399).contains(http.statusCode), http.expectedContentLength <= Int64(limit) else { return nil }
            var data = Data()
            for try await byte in bytes {
                guard data.count < limit else { return nil }
                data.append(byte)
            }
            guard let body = String(data: data, encoding: .utf8) else { return nil }
            return SomaHttpResponse(status: Int32(http.statusCode), body: body)
        } catch {
            // Never publish the URLSession error, response, tokens, or credentials to the UI or logs.
            return nil
        }
    }
}

struct TeronAccountContainer: UIViewControllerRepresentable {
    static let account: IosTeronAccount? = SomaDevelopment.project.map { project in
        IosTeronAccount(platform: TeronAccountPlatform(project: project), project: project,
                        installation: UUID().uuidString.lowercased())
    }
    let account: IosTeronAccount
    let close: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        account.makeViewController(close: close)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private final class TeronAccountPlatform: NSObject, SomaDevelopmentPlatform {
    let project: String
    init(project: String) { self.project = project }
    func readSession() -> String? { nil }
    func writeSession(value: String?) -> Bool { false }

    func request(base: String, method: String, path: String, bearer: String?, body: String?, reply: SomaDevelopmentReply) {
        guard base == "https://" + project + ".supabase.co", method == "POST",
              path.hasPrefix("/functions/v1/soma-teron/v1/"),
              path.range(of: "^/[a-z0-9/-]+$", options: .regularExpression) != nil,
              let url = URL(string: base + path), let body else {
            reply.complete(response: nil)
            return
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if let bearer { request.setValue("Bearer " + bearer, forHTTPHeaderField: "Authorization") }
        request.httpBody = Data(body.utf8)
        let outgoing = request
        Task {
            let response = await SomaHTTP.send(outgoing)
            reply.complete(response: response)
        }
    }
}
