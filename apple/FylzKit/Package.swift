// swift-tools-version:5.9
// FylzKit: what the core's answers mean, in Swift, and the words for them. No UIKit, no SwiftUI
// and no C import, so `swift test` runs it anywhere.
import PackageDescription

let package = Package(
    name: "FylzKit",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "FylzKit", targets: ["FylzKit"])],
    targets: [
        .target(name: "FylzKit"),
        .testTarget(name: "FylzKitTests", dependencies: ["FylzKit"]),
    ]
)
