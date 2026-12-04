import SwiftUI
import Shared

@main
struct ProGeoToolboxApp: App {
    init() {
        #if DEBUG
        let debug = true
        #else
        let debug = false
        #endif
        IosApp.shared.start(crypto: CryptoKitBridgeImpl(), debug: debug)
    }

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.all)
        }
    }
}

/// The whole app is Compose (Kotlin, :shared); SwiftUI only hosts it.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosAppKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
