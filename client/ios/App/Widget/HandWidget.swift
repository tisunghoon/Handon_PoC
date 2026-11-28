import AppIntents
import SwiftUI
import WidgetKit

struct HandIntent: AppIntent {
    static var title: LocalizedStringResource = "손 내밀기 또는 잡기"
    static var authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    static var openAppWhenRun = false
    @Parameter(title: "동작") var action: String
    @Parameter(title: "화면 버전") var revision: Int
    @Parameter(title: "손") var hand: String?
    @Parameter(title: "입력") var input: String
    init() {}
    init(_ view: HandView, input: UUID) {
        self.action = view.state == "RECEIVED" ? "grasp" : "offer"
        self.revision = view.revision
        self.hand = view.handId?.uuidString
        self.input = input.uuidString
    }
    func perform() async throws -> some IntentResult {
        guard let key = UUID(uuidString: input) else { throw HandError.invalidResponse }
        defer { WidgetCenter.shared.reloadAllTimelines() }
        try await HandSession.load().submit(action: action, revision: revision, hand: hand, key: key)
        return .result()
    }
}
struct Entry: TimelineEntry {
    let date: Date
    let view: HandView?
    let input = UUID()
}
struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: .now, view: nil) }
    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        Task { completion(Entry(date: .now, view: try? await HandSession.load().view())) }
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        Task {
            let entry = Entry(date: .now, view: try? await HandSession.load().view())
            let deadline = entry.view?.deadline.flatMap { ISO8601DateFormatter().date(from: $0) }
            let refresh = min(Date.now.addingTimeInterval(900), deadline ?? .distantFuture)
            completion(Timeline(entries: [entry], policy: .after(refresh)))
        }
    }
}
struct Face: View {
    let entry: Entry
    @Environment(\.widgetFamily) var family
    var body: some View {
        Group {
            if let hand = entry.view {
                switch hand.state {
                case "IDLE","RECEIVED":
                    Button(intent: HandIntent(hand,input:entry.input)) {
                        Label(hand.state == "IDLE" ? "손 내밀기" : "잡아주기",systemImage: "hand.raised")
                    }.buttonStyle(.plain)
                case "HELD": Label { Text("맞잡은 손") } icon: { Text("🤝").accessibilityHidden(true) }
                default: Label("내민 손",systemImage: "hand.raised.fill")
                }
            } else { Label("연결 확인",systemImage: "link") }
        }
        
        .privacySensitive()
        .containerBackground(.fill.tertiary, for: .widget)
    }
}
@main struct HandWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "HandWidget", provider: Provider()) { Face(entry: $0) }
            .configurationDisplayName("손 내밀기")
            .description("상대에게 손을 내밀거나 잡아주세요.")
            #if os(iOS)
            .supportedFamilies([.systemSmall,.accessoryCircular,.accessoryRectangular])
            #else
            .supportedFamilies([.accessoryCircular,.accessoryRectangular])
            #endif
    }
}
