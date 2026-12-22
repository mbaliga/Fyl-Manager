import FylzKit
import SwiftUI

@main
struct FylzApp: App {
    @StateObject private var model = Model()

    init() {
        // What was unpacked for a look last time.
        try? FileManager.default.removeItem(
            at: FileManager.default.temporaryDirectory.appendingPathComponent("Previews"))
        #if DEBUG
        Samples.makeIfAsked()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .tint(.moss)
                .onOpenURL { model.open($0) } // "Open in Fylz" from Files, Mail or Safari
        }
    }
}

#if DEBUG
/// Files for the interface test, which starts the app with `-samples`. Not in a release build.
enum Samples {
    static func makeIfAsked() {
        guard ProcessInfo.processInfo.arguments.contains("-samples") else { return }
        let manager = FileManager.default
        let documents = Model.documents
        for name in (try? manager.contentsOfDirectory(atPath: documents.path)) ?? [] {
            try? manager.removeItem(at: documents.appendingPathComponent(name))
        }
        let trip = documents.appendingPathComponent("Trip to Hampi")
        try? manager.createDirectory(at: trip.appendingPathComponent("Tickets"), withIntermediateDirectories: true)
        try? Data("Leave at six. Water, hats, the small camera.\n".utf8).write(to: trip.appendingPathComponent("Notes.txt"))
        try? Data("Seat 21, window\n".utf8).write(to: trip.appendingPathComponent("Tickets/Train.txt"))
        try? Data("Leave at six.\n".utf8).write(to: documents.appendingPathComponent("Reading list.txt"))
        Task.detached {
            let run: (String, String) async -> Void = { name, password in
                _ = try? await Core.run(["op": "compress", "sources": [trip.path], "folder": documents.path,
                                         "name": name, "format": "zip", "password": password]) { _ in }
            }
            await run("Trip", "")
            await run("Trip, locked", "hampi")
        }
    }
}
#endif
