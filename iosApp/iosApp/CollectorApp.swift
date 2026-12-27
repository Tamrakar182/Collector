import ComposeApp
import SwiftUI

@main
struct CollectorApp: App {
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea().onOpenURL { Platform_iosKt.openCollection(url: $0) }
        }
        .onChange(of: phase) { next in
            if next == .active { Platform_iosKt.appBecameActive() }
            if next == .background { Platform_iosKt.appWentAway() }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        Platform_iosKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
