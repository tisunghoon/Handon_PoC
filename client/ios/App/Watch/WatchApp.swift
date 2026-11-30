import SwiftUI

@main struct HandWatch: App {
    init() { PairTransfer.shared.start() }
    var body: some Scene { WindowGroup { WatchStatus() } }
}

struct WatchStatus: View {
    @State private var state = "iPhone 연결 대기"
    var body: some View {
        VStack {
            Text(state).accessibilityIdentifier("watch-hand-state")
            Button("새로고침") { Task { await refresh() } }
            Text("스마트 스택에서 손을 내밀거나 잡을 수 있어요.").font(.footnote)
        }.task { await refresh() }
        .onReceive(NotificationCenter.default.publisher(for:Notification.Name("HandSessionChanged"))) { _ in
            Task { await refresh() }
        }
    }
    @MainActor private func refresh() async {
        guard let session = try? HandSession.load() else { state = "iPhone 연결 대기"; return }
        do {
            let hand = try await session.view()
            let labels = ["IDLE":"손 내밀기","OFFERED":"내민 손","RECEIVED":"받은 손","HELD":"맞잡은 손"]
            state = labels[hand.state] ?? "상태 확인 필요"
        } catch { state = "서버 연결 확인" }
    }
}
