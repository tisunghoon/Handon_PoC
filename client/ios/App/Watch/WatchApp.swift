import SwiftUI
@main struct HandWatch: App {
    init() { PairTransfer.shared.start() }
    var body: some Scene {
        WindowGroup { Label("스마트 스택에 손 내밀기를 추가하세요.", systemImage: "hand.raised") }
    }
}
