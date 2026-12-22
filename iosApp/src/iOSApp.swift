import SwiftUI
import KotlinModules

/// One shell for the whole app, so a second window or a rebuilt view never starts a second set of probes.
private let shell = PingyShell()

@main
struct iOSApp: App {
    var body: some Scene {
        WindowGroup {
            // Compose handles the safe areas. Without this line iOS paints white bands around the app.
            MainScreen().ignoresSafeArea(.all)
        }
    }
}

struct MainScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        shell.viewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
