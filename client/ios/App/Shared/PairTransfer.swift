import Foundation
import WatchConnectivity
import WidgetKit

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
            try? HandSession(origin: url, token: token).save()
        }
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }
}
