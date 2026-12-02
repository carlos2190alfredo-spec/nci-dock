// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "NCIDock",
    platforms: [.macOS(.v13)],
    targets: [
        .target(name: "DockCore", path: "Sources/DockCore"),
        .executableTarget(name: "NCIDockHelper", dependencies: ["DockCore"], path: "Sources/NCIDockHelper",
                          linkerSettings: [.linkedFramework("IOKit"), .linkedFramework("IOBluetooth"), .linkedFramework("LocalAuthentication"), .linkedFramework("ServiceManagement"), .linkedFramework("CoreImage")]),
        .executableTarget(name: "ncidock-hook", dependencies: ["DockCore"], path: "Sources/ncidock-hook"),
        .executableTarget(name: "dockcore-selftest", dependencies: ["DockCore"], path: "Sources/dockcore-selftest"),
    ],
    swiftLanguageVersions: [.v5]
)
