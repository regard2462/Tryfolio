import SwiftUI
import UIKit
import TryfolioKit

// Screen from Compose Multiplatform (MainViewController.kt in the ios/ module).
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

// Compose adapts to notch, home bar and keyboard by itself.
struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
    }
}
