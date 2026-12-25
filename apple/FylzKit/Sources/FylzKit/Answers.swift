import Foundation

// The core answers in JSON (core/crates/fylz-ffi-c/src/lib.rs): {"ok": ...} or {"error": {...}}.

/// Why something did not work. `code` is one of the core's fixed set, `detail` its own text.
public struct CoreError: Error, Decodable, Equatable, Sendable {
    public var code: String
    public var path: String
    public var detail: String

    public init(code: String, path: String = "", detail: String = "") {
        self.code = code
        self.path = path
        self.detail = detail
    }

    public var needsPassword: Bool { code == "needs_password" || code == "wrong_password" }
    public var isStop: Bool { code == "cancelled" }
}

/// Reads an answer: its value, or its error thrown.
public enum Answer {
    private struct Envelope<Value: Decodable>: Decodable {
        var ok: Value?
        var error: CoreError?
    }

    public static func read<Value: Decodable>(_ type: Value.Type, from data: Data) throws -> Value {
        let envelope: Envelope<Value>
        do {
            envelope = try JSONDecoder().decode(Envelope<Value>.self, from: data)
        } catch {
            throw CoreError(code: "other", detail: "unreadable answer: \(error)")
        }
        if let error = envelope.error { throw error }
        guard let value = envelope.ok else { throw CoreError(code: "other", detail: "empty answer") }
        return value
    }
}

/// A file or folder, on the disk or inside an archive.
public struct Item: Decodable, Equatable, Hashable, Identifiable, Sendable {
    public var path: String
    public var name: String
    public var folder: Bool
    public var link: Bool
    public var size: UInt64
    public var modified: Int64
    public var kind: String
    public var encrypted: Bool?

    public var id: String { path }
    public var date: Date? { modified > 0 ? Date(timeIntervalSince1970: TimeInterval(modified)) : nil }

    enum CodingKeys: String, CodingKey {
        case path, name, folder, link, size, modified, encrypted
        case kind = "class"
    }

    public init(path: String, name: String, folder: Bool = false, link: Bool = false, size: UInt64 = 0,
                modified: Int64 = 0, kind: String = "other", encrypted: Bool? = nil) {
        self.path = path
        self.name = name
        self.folder = folder
        self.link = link
        self.size = size
        self.modified = modified
        self.kind = kind
        self.encrypted = encrypted
    }
}

public struct ItemList: Decodable, Equatable, Sendable {
    public var items: [Item]
}

public struct Landed: Decodable, Equatable, Sendable {
    public var path: String
}

public struct ArchiveInfo: Decodable, Equatable, Sendable {
    public var id: UInt64
    public var format: String
    public var encrypted: Bool
    public var truncated: Bool
    public var count: Int
}

/// What a finished job did.
public struct JobResult: Decodable, Equatable, Sendable {
    public var landed: [String]
    public var failed: [CoreError]
    public var skipped: UInt64
    public var files: UInt64?
}

/// One look at a job that may still be running.
public struct JobState: Decodable, Sendable {
    struct Progress: Decodable, Sendable {
        var bytes: UInt64
        var of_bytes: UInt64
        var items: UInt64
        var of_items: UInt64
        var current: String
    }

    public var done: Bool
    var progress: Progress
    public var result: JobResult?
    public var error: CoreError?

    /// 0 to 1, or nil while the size of the work is unknown.
    public var fraction: Double? {
        if progress.of_bytes > 0 { return min(1, Double(progress.bytes) / Double(progress.of_bytes)) }
        if progress.of_items > 0 { return min(1, Double(progress.items) / Double(progress.of_items)) }
        return nil
    }
    public var current: String { progress.current }
}
