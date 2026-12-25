import Combine
import Foundation
import FylzKit

/// An archive that is open. The file may belong to another app; access to it is held for as long
/// as this lives.
final class ArchiveSession: Hashable {
    let url: URL
    let info: ArchiveInfo
    private let scoped: Bool

    init(url: URL, info: ArchiveInfo, scoped: Bool) {
        self.url = url
        self.info = info
        self.scoped = scoped
    }

    deinit {
        let id = info.id
        Core.closeArchive(id)
        if scoped { url.stopAccessingSecurityScopedResource() }
    }

    static func == (a: ArchiveSession, b: ArchiveSession) -> Bool { a === b }
    func hash(into hasher: inout Hasher) { hasher.combine(ObjectIdentifier(self)) }
}

/// A screen in the navigation stack.
enum Place: Hashable {
    /// A folder of Fylz's own, by its path below Documents. Documents itself is the first screen.
    case folder(String)
    case archive(ArchiveSession, inner: String)
}

@MainActor
final class Model: ObservableObject {
    struct Busy: Equatable {
        var text: String
        var fraction: Double?
    }
    struct Notice: Equatable, Identifiable {
        let id = UUID()
        var text: String
        var bad = false
        /// Where "Show" goes: a path in Documents.
        var show: String?
    }
    /// A password someone has to type before `retry` can go on.
    struct Lock: Identifiable {
        let id = UUID()
        var name: String
        var wrong: Bool
        var retry: (String) -> Void
    }

    @Published var path: [Place] = []
    @Published var busy: Busy?
    @Published var notice: Notice?
    @Published var lock: Lock?
    @Published var preview: URL?
    /// Counts up whenever something in Documents changed, so that lists read again.
    @Published private(set) var revision = 0

    private var work: Task<Void, Never>?
    private var passwords: [URL: String] = [:] // for this run of the app only

    nonisolated static let documents: URL = FileManager.default
        .urls(for: .documentDirectory, in: .userDomainMask)[0].resolvingSymlinksInPath()

    // MARK: opening

    func open(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        start("Opening") {
            let result = await Task.detached(priority: .userInitiated) { () -> Result<ArchiveInfo, Error> in
                Result { try Self.reading(url) { try Core.openArchive($0.path) } }
            }.value
            switch result {
            case .success(let info):
                self.path.append(.archive(ArchiveSession(url: url, info: info, scoped: scoped), inner: ""))
            case .failure(let error):
                if (error as? CoreError)?.code == "unsupported", self.isOwn(url) {
                    self.preview = url // not an archive, but still something iOS may show
                } else {
                    self.fail(error)
                }
                if scoped { url.stopAccessingSecurityScopedResource() }
            }
        }
    }

    /// A file in iCloud may have to be fetched first; the coordinator waits for that.
    nonisolated private static func reading<T>(_ url: URL, _ body: (URL) throws -> T) throws -> T {
        var refused: NSError?
        var result: Result<T, Error>?
        NSFileCoordinator().coordinate(readingItemAt: url, options: .withoutChanges, error: &refused) { real in
            result = Result { try body(real) }
        }
        if let result { return try result.get() }
        throw CoreError(code: "denied", path: url.path, detail: refused?.localizedDescription ?? "")
    }

    func isOwn(_ url: URL) -> Bool {
        url.resolvingSymlinksInPath().path.hasPrefix(Self.documents.path + "/")
    }

    // MARK: archives

    /// Unpacks everything, or only the given entries, into Fylz's own folder or another one.
    func unpack(_ session: ArchiveSession, only: [String] = [], into folder: URL? = nil) {
        extract(session, only: only, into: folder ?? Self.documents, busy: "Unpacking") { result in
            self.changed()
            let first = result.landed.first.map { URL(fileURLWithPath: $0) }
            let files = Words.count(Int(result.files ?? 0), "file", "files")
            self.notice = Notice(text: "Unpacked \(files)",
                                 show: folder == nil ? first?.path : nil)
        }
    }

    /// One entry into a private folder, to look at.
    func look(at entry: Item, in session: ArchiveSession) {
        let folder = FileManager.default.temporaryDirectory
            .appendingPathComponent("Previews/\(UUID().uuidString)", isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        } catch {
            fail(CoreError(code: "no_space"))
            return
        }
        extract(session, only: [entry.path], into: folder, busy: "Opening") { result in
            self.preview = result.landed.first.map { URL(fileURLWithPath: $0) }
        }
    }

    private func extract(_ session: ArchiveSession, only: [String], into folder: URL, busy: String,
                         password: String? = nil, done: @escaping (JobResult) -> Void) {
        let scoped = folder.startAccessingSecurityScopedResource()
        start(busy) {
            defer { if scoped { folder.stopAccessingSecurityScopedResource() } }
            var request: [String: Any] = [
                "op": "extract", "archive": session.url.path, "only": only, "folder": folder.path,
                "password": password ?? self.passwords[session.url] ?? "",
            ]
            if let free = Self.freeSpace(folder) { request["free"] = free }
            do {
                let result = try await Core.run(request) { self.busy?.fraction = $0 }
                if let password { self.passwords[session.url] = password }
                done(result)
            } catch let error as CoreError where error.needsPassword {
                self.passwords[session.url] = nil
                self.lock = Lock(name: session.url.lastPathComponent, wrong: error.code == "wrong_password") {
                    self.extract(session, only: only, into: folder, busy: busy, password: $0, done: done)
                }
            } catch {
                self.fail(error)
            }
        }
    }

    nonisolated private static func freeSpace(_ folder: URL) -> Int64? {
        let key = URLResourceKey.volumeAvailableCapacityForImportantUsageKey
        return try? folder.resourceValues(forKeys: [key]).volumeAvailableCapacityForImportantUsage
    }

    /// Packs files from anywhere into an archive in Fylz's own folder.
    func pack(_ urls: [URL], name: String, format: String, password: String, into folder: URL) {
        let scoped = urls.filter { $0.startAccessingSecurityScopedResource() }
        start("Packing") {
            defer { scoped.forEach { $0.stopAccessingSecurityScopedResource() } }
            do {
                let result = try await Core.run([
                    "op": "compress", "sources": urls.map(\.path), "folder": folder.path, "name": name,
                    "format": format, "password": password,
                ]) { self.busy?.fraction = $0 }
                self.changed()
                let made = result.landed.first.map { ($0 as NSString).lastPathComponent } ?? name
                self.notice = Notice(text: "Made \(made)")
            } catch {
                self.fail(error)
            }
        }
    }

    // MARK: Fylz's own folder

    func delete(_ items: [Item]) {
        start("Deleting") {
            do {
                _ = try await Core.run(["op": "delete", "paths": items.map(\.path)]) { self.busy?.fraction = $0 }
            } catch {
                self.fail(error)
            }
            self.changed()
        }
    }

    func rename(_ item: Item, to name: String) {
        do {
            _ = try Core.call(Landed.self, ["op": "rename", "path": item.path, "name": name])
            changed()
        } catch {
            fail(error)
        }
    }

    func show(_ path: String) {
        var isFolder: ObjCBool = false
        FileManager.default.fileExists(atPath: path, isDirectory: &isFolder)
        self.path = isFolder.boolValue ? [.folder(path)] : []
    }

    // MARK: the work in hand

    func changed() { revision += 1 }

    func stop() { work?.cancel() }

    private func fail(_ error: Error) {
        let error = error as? CoreError ?? CoreError(code: "other", detail: error.localizedDescription)
        notice = Notice(text: Words.text(for: error), bad: !error.isStop)
    }

    private func start(_ text: String, _ body: @escaping @MainActor () async -> Void) {
        let before = work
        work = Task {
            await before?.value // one thing at a time
            busy = Busy(text: text)
            await body()
            busy = nil
        }
    }
}
