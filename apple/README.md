# Fylz for iPhone and iPad

Opens, previews, unpacks and packs archives. SwiftUI over the Rust core.

- `FylzKit/`: the core's answers as Swift types and the words for its errors. `swift test` runs it.
- `FylzApp/`: the app. `Core.swift` is the only file that calls the core.
- `FylzUITests/`: goes through the app in a simulator, on samples a debug build makes.
- `Config/Bundle.xcconfig`: bundle identifier and version.
- `scripts/`: the core as an XCFramework, the simulator test, the unsigned device build.

To run it: `scripts/build-xcframework.sh`, then `xcodegen generate` here, then open `Fylz.xcodeproj`.
The project file is generated and not committed.

For the App Store: the Apple Developer Program, an app record for `com.asoc.fylz`, and your team in
Xcode. The app has no network code, no accounts and no analytics (`FylzApp/PrivacyInfo.xcprivacy`).
