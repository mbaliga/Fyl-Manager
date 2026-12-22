import XCTest
@testable import FylzKit

final class AnswerTests: XCTestCase {
    private func read<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
        try Answer.read(type, from: Data(json.utf8))
    }

    func testAListingIsRead() throws {
        let list = try read(ItemList.self, """
        {"ok":{"items":[{"path":"a/b.txt","name":"b.txt","folder":false,"link":false,"broken":false,
        "hidden":false,"size":12,"modified":1600000000,"class":"text","encrypted":true}]}}
        """)
        XCTAssertEqual(list.items.first?.kind, "text")
        XCTAssertEqual(list.items.first?.encrypted, true)
        XCTAssertEqual(list.items.first?.date, Date(timeIntervalSince1970: 1_600_000_000))
    }

    func testAnErrorIsThrown() {
        let json = #"{"error":{"code":"wrong_password","path":"/x/a.zip","detail":"Incorrect passphrase"}}"#
        XCTAssertThrowsError(try read(ItemList.self, json)) { error in
            XCTAssertEqual((error as? CoreError)?.code, "wrong_password")
            XCTAssertEqual((error as? CoreError)?.needsPassword, true)
        }
        XCTAssertThrowsError(try read(ItemList.self, "not json")) { error in
            XCTAssertEqual((error as? CoreError)?.code, "other")
        }
        XCTAssertThrowsError(try read(ItemList.self, #"{"ok":null}"#))
    }

    func testAJobIsReadWhileItRunsAndWhenItEnds() throws {
        let running = try read(JobState.self, """
        {"ok":{"done":false,"found":[],"progress":{"bytes":25,"of_bytes":100,"items":0,"of_items":3,"current":"a"}}}
        """)
        XCTAssertEqual(running.fraction, 0.25)
        XCTAssertNil(running.result)
        let ended = try read(JobState.self, """
        {"ok":{"done":true,"found":[],"progress":{"bytes":0,"of_bytes":0,"items":0,"of_items":0,"current":""},
        "result":{"landed":["/x/a"],"failed":[],"skipped":2,"files":3,"bytes":10}}}
        """)
        XCTAssertNil(ended.fraction)
        XCTAssertEqual(ended.result?.landed, ["/x/a"])
        XCTAssertEqual(ended.result?.files, 3)
    }
}

final class WordsTests: XCTestCase {
    /// Every code the core can send (core/crates/fylz-files/src/error.rs).
    private let codes = [
        "not_found", "exists", "denied", "no_space", "read_only", "cross_device", "into_itself",
        "invalid_name", "changed", "unsupported", "damaged", "needs_password", "wrong_password",
        "unsafe", "cancelled", "other",
    ]

    func testEveryErrorHasWordsWithAndWithoutAName() {
        for code in codes {
            for path in ["", "/x/photos.zip"] {
                let text = Words.text(for: CoreError(code: code, path: path, detail: ""))
                XCTAssertFalse(text.isEmpty, code)
                // "changed" and "damaged" are words; "no_space" is not.
                if code.contains("_") { XCTAssertFalse(text.contains(code), "\(code) shows through: \(text)") }
            }
        }
    }

    func testAnUnreadableProtectionIsNotCalledDamage() {
        let error = CoreError(code: "unsupported", path: "/x/a.7z", detail: "The file content is encrypted")
        XCTAssertTrue(Words.text(for: error).contains("password protection"))
    }

    func testNamesForNewArchives() {
        XCTAssertEqual(Words.archiveName(for: ["report.pdf"]), "report")
        XCTAssertEqual(Words.archiveName(for: ["photos"]), "photos")
        XCTAssertEqual(Words.archiveName(for: ["a", "b"]), "Archive")
        XCTAssertEqual(Words.count(1, "file", "files"), "1 file")
        XCTAssertEqual(Words.count(3, "file", "files"), "3 files")
    }
}
