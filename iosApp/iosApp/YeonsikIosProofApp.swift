import SwiftUI

@main
@MainActor
struct YeonsikIosProofApp: App {
    @StateObject private var store = WorkoutStore()

    @State private var showLogin = SomaDevelopment.project != nil

    var body: some Scene {
        WindowGroup {
            if showLogin, let account = TeronAccountContainer.account {
                TeronAccountContainer(account: account, close: { showLogin = false })
            } else {
                ContentView()
                    .environmentObject(store)
            }
        }
    }
}
