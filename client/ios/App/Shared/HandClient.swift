import Foundation
import Security

enum HandError: Error { case disconnected, invalidResponse, rejected(Int) }

struct HandView: Codable {
    let state: String
    let revision: Int
    let handId: UUID?
    let deadline: String?
}

struct HandSession: Codable {
    let origin: URL
    let token: String
    static func query() throws -> [String:Any] {
        guard let group = Bundle.main.object(forInfoDictionaryKey:"HandKeychainGroup") as? String else { throw HandError.disconnected }
        return [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:"handon.session",
                kSecAttrAccount as String:"trial",kSecAttrAccessGroup as String:group]
    }
    static func load() throws -> Self {
        var query = try query()
        query[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary,&item) == errSecSuccess, let data = item as? Data
        else { throw HandError.disconnected }
        return try JSONDecoder().decode(Self.self,from:data)
    }
    func save() throws {
        let query = try Self.query()
        let values: [String:Any] = [kSecValueData as String:try JSONEncoder().encode(self),
            kSecAttrAccessible as String:kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(query as CFDictionary,values as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(query.merging(values){_,new in new} as CFDictionary,nil)
        }
        guard status == errSecSuccess else { throw HandError.rejected(Int(status)) }
    }
    static func clear() throws {
        let status = SecItemDelete(try query() as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw HandError.rejected(Int(status)) }
    }
    func request(_ path: String, method: String = "GET", data: Data? = nil, key: UUID? = nil) async throws -> Data {
        var req = URLRequest(url: origin.appendingPathComponent(path))
        req.httpMethod = method
        req.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(key?.uuidString, forHTTPHeaderField: "Idempotency-Key")
        req.httpBody = data
        let (body, response) = try await URLSession.shared.data(for: req)
        guard let http = response as? HTTPURLResponse else { throw HandError.invalidResponse }
        guard (200..<300).contains(http.statusCode) else { throw HandError.rejected(http.statusCode) }
        return body
    }
    func view() async throws -> HandView {
        try JSONDecoder().decode(HandView.self, from: await request("api/hand"))
    }
    func submit(action: String, revision: Int, hand: String?, key: UUID) async throws {
        let pending = Pending(action:action,baseRevision:revision,handId:hand,input:key)
        // A widget can receive a new timeline after the server commits but before the phone gets its reply.
        // Keep the first tap's key while this confirmed state and intended target are still the same.
        let store = UserDefaults.standard
        let storageKey = "handon.pending." + origin.absoluteString
        let prior = store.data(forKey:storageKey).flatMap { try? JSONDecoder().decode(Pending.self,from:$0) }
        let attempt = prior.flatMap { $0.sameOperation(as:pending) ? $0 : nil } ?? pending
        store.set(try JSONEncoder().encode(attempt),forKey:storageKey)
        struct Input: Encodable { let baseRevision: Int; let handId: String? }
        let body = try JSONEncoder().encode(Input(baseRevision: revision, handId: hand))
        do {
            _ = try await request("api/hand/" + action, method: "POST", data: body, key: attempt.input)
            store.removeObject(forKey:storageKey)
        } catch HandError.rejected(let status) where (400..<500).contains(status) {
            store.removeObject(forKey:storageKey)
            throw HandError.rejected(status)
        }
    }
    private struct Pending: Codable {
        let action: String
        let baseRevision: Int
        let handId: String?
        let input: UUID
        func sameOperation(as other: Pending) -> Bool {
            action == other.action && baseRevision == other.baseRevision && handId == other.handId
        }
    }
}
