import Foundation
import WatchConnectivity
import WidgetKit
#if os(watchOS)
import WatchKit
#endif

final class PairTransfer: NSObject, WCSessionDelegate {
    static let shared = PairTransfer()
    func start() {
        guard WCSession.isSupported() else { return }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }
    func sync() {
        #if os(iOS)
        let link = WCSession.default
        guard link.activationState == .activated, link.isPaired, link.isWatchAppInstalled else { return }
        let session = try? HandSession.load()
        try? link.updateApplicationContext(["origin":session?.origin.absoluteString ?? "", "token":session?.token ?? ""])
        #endif
    }
    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        #if os(watchOS)
        apply(session.receivedApplicationContext)
        #else
        sync()
        #endif
    }
    #if os(iOS)
    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { session.activate() }
    func sessionWatchStateDidChange(_ session: WCSession) { sync() }
    #endif
    func session(_ session: WCSession, didReceiveApplicationContext context: [String: Any]) { apply(context) }
    private func apply(_ context: [String: Any]) {
        #if os(watchOS)
        guard let token = context["token"] as? String else { return }
        if token.isEmpty { try? HandSession.clear() }
        else if let raw = context["origin"] as? String, let url = URL(string: raw) {
            let session = HandSession(origin: url, token: token)
            do {
                try session.save()
                Task {
                    var report: [String:Any] = ["observedAt":ISO8601DateFormatter().string(from:.now),
                        "watchOS":WKInterfaceDevice.current().systemVersion,"origin":url.absoluteString]
                    do {
                        let view = try await session.view()
                        report["state"] = view.state
                        report["revision"] = view.revision
                    } catch { report["state"] = "조회 실패" }
                    try? WCSession.default.updateApplicationContext(report)
                }
            } catch { return }
        }
        WidgetCenter.shared.reloadAllTimelines()
        NotificationCenter.default.post(name:Notification.Name("HandSessionChanged"),object:nil)
        #endif
    }
}
