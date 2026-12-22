import XCTest

/// Goes through the app in the simulator: open, look inside, preview, unpack, and a password.
final class FylzUITests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
        app.launchArguments = ["-samples"]
        app.launch()
    }

    /// Kept for a reviewer without a simulator. A simulator may write to the Mac's own disk.
    private func shot(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["FYLZ_SHOTS"], !folder.isEmpty else { return }
        Thread.sleep(forTimeInterval: 0.8)
        let picture = XCUIScreen.main.screenshot().image
        try? FileManager.default.createDirectory(atPath: folder, withIntermediateDirectories: true)
        try? picture.jpegData(compressionQuality: 0.4)?.write(to: URL(fileURLWithPath: "\(folder)/\(name).jpg"))
    }

    private func row(_ name: String) -> XCUIElement {
        app.buttons.containing(NSPredicate(format: "label CONTAINS %@", name)).firstMatch
    }

    private func refreshUntil(_ element: XCUIElement) {
        for _ in 0..<10 where !element.waitForExistence(timeout: 2) {
            app.collectionViews.firstMatch.swipeDown()
        }
        XCTAssertTrue(element.exists)
    }

    func testAnArchiveOpensPreviewsAndUnpacks() {
        refreshUntil(row("Trip.zip"))
        shot("ios-home")
        row("Trip.zip").tap()
        XCTAssertTrue(row("Trip to Hampi").waitForExistence(timeout: 10))
        XCTAssertTrue(app.navigationBars["Trip.zip"].exists)
        row("Trip to Hampi").tap()
        XCTAssertTrue(row("Notes.txt").waitForExistence(timeout: 5))
        shot("ios-archive")
        app.buttons["Select"].tap()
        row("Notes.txt").tap()
        app.buttons["Unpack 1"].tap()
        XCTAssertTrue(app.staticTexts["Unpacked 1 file"].waitForExistence(timeout: 10))
        shot("ios-unpacked")
        app.navigationBars.buttons.firstMatch.tap()
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(row("Notes.txt").waitForExistence(timeout: 5), "it is in Fylz's own folder")
    }

    func testAPasswordIsAskedForAndChecked() {
        refreshUntil(row("Trip, locked.zip"))
        row("Trip, locked.zip").tap()
        XCTAssertTrue(row("Trip to Hampi").waitForExistence(timeout: 10))
        app.buttons["Unpack"].tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 10))
        app.secureTextFields["Password"].tap()
        app.secureTextFields["Password"].typeText("nope")
        app.alerts.buttons["Open"].tap()
        XCTAssertTrue(app.alerts["That password is not right"].waitForExistence(timeout: 10))
        shot("ios-password")
        app.secureTextFields["Password"].tap()
        app.secureTextFields["Password"].typeText("hampi")
        app.alerts.buttons["Open"].tap()
        XCTAssertTrue(app.staticTexts["Unpacked 2 files"].waitForExistence(timeout: 10))
    }
}
