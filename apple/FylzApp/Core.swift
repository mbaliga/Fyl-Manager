import Foundation
import FylzCore
import FylzKit

/// The Rust core. Every call blocks on the disk, so everything here runs off the main thread.
enum Core {
    static func call<Value: Decodable>(_ type: Value.Type, _ request: [String: Any]) throws -> Value {
        try Answer.read(type, from: take(fylz_call(encode(request))))
    }

    static func list(_ folder: String) throws -> [Item] {
        try call(ItemList.self, ["op": "list", "path": folder]).items
    }

    static func openArchive(_ path: String) throws -> ArchiveInfo {
        try call(ArchiveInfo.self, ["op": "archive_open", "path": path])
    }

    static func entries(of archive: UInt64, in folder: String) throws -> [Item] {
        try call(ItemList.self, ["op": "archive_list", "id": archive, "folder": folder]).items
    }

    static func closeArchive(_ id: UInt64) {
        fylz_free(fylz_call(encode(["op": "archive_close", "id": id])))
    }

    /// Runs a long operation to its end. Cancelling the task stops it, and the core then removes
    /// what it had written.
    static func run(_ request: [String: Any],
                    progress: @escaping @MainActor (Double?) -> Void) async throws -> JobResult {
        let job = fylz_start(encode(request))
        return try await withTaskCancellationHandler {
            while true {
                let state = try Answer.read(JobState.self, from: take(fylz_poll(job)))
                if state.done {
                    if let error = state.error { throw error }
                    guard let result = state.result else { throw CoreError(code: "other") }
                    if let failure = result.failed.first { throw failure }
                    return result
                }
                await progress(state.fraction)
                // A cancelled task does not sleep; without the pause it would spin until the core stops.
                if (try? await Task.sleep(nanoseconds: 80_000_000)) == nil { usleep(20_000) }
            }
        } onCancel: {
            fylz_cancel(job)
        }
    }

    private static func encode(_ request: [String: Any]) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: request),
              let text = String(data: data, encoding: .utf8) else { return "{}" }
        return text
    }

    private static func take(_ answer: UnsafeMutablePointer<CChar>?) -> Data {
        guard let answer else { return Data() }
        defer { fylz_free(answer) }
        return Data(bytes: answer, count: strlen(answer))
    }
}
