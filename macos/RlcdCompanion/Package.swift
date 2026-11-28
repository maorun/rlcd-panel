// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "RlcdCompanion",
    platforms: [.macOS(.v14)],
    products: [
        .library(name: "RlcdProtocol", targets: ["RlcdProtocol"]),
        .executable(name: "RlcdCompanion", targets: ["RlcdCompanion"]),
    ],
    targets: [
        .target(name: "RlcdProtocol"),
        .executableTarget(name: "RlcdCompanion", dependencies: ["RlcdProtocol"]),
        // WidgetKit extension. `scripts/build-app.sh` packs the binary as an app extension; the entry point
        // `_NSExtensionMain` replaces `main`, so the extension runs under the extension host.
        .executableTarget(
            name: "RlcdWidget",
            dependencies: ["RlcdProtocol"],
            linkerSettings: [.unsafeFlags(["-Xlinker", "-e", "-Xlinker", "_NSExtensionMain"])]
        ),
        .testTarget(
            name: "RlcdProtocolTests",
            dependencies: ["RlcdProtocol"]
        ),
    ]
)
