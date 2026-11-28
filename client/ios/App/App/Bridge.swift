import Capacitor
import WidgetKit
import UserNotifications

@objc(HandSessionPlugin)
class HandSessionPlugin: CAPPlugin, CAPBridgedPlugin {
    let identifier = "HandSessionPlugin"
    let jsName = "HandSession"
    let pluginMethods = ["save","load","clear","authorize","pendingInvite"].compactMap { CAPPluginMethod(name: $0,returnType: CAPPluginReturnPromise) }
    @objc func pendingInvite(_ call: CAPPluginCall) {
        let defaults = UserDefaults.standard
        call.resolve(["invite":defaults.string(forKey:"handInvite") ?? "", "notice":defaults.string(forKey:"handNotice") ?? ""])
        defaults.removeObject(forKey:"handInvite")
        defaults.removeObject(forKey:"handNotice")
    }
    @objc func authorize(_ call: CAPPluginCall) {
        Task { @MainActor in
            do {
                let allowed = try await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound])
                if allowed { UIApplication.shared.registerForRemoteNotifications() }
                call.resolve(["allowed":allowed])
            } catch { call.reject(error.localizedDescription) }
        }
    }
    @objc func save(_ call: CAPPluginCall) {
        guard let raw = call.getString("origin"), let url = URL(string: raw), url.scheme == "https",
              let token = call.getString("token"), !token.isEmpty else { call.reject("HTTPS 서버와 시험 계정 키를 입력하세요."); return }
        do {
            try HandSession(origin: url, token: token).save()
            PairTransfer.shared.sync()
            WidgetCenter.shared.reloadAllTimelines()
            call.resolve()
        } catch { call.reject(error.localizedDescription) }
    }
    @objc func load(_ call: CAPPluginCall) {
        guard let s = try? HandSession.load() else { call.resolve(); return }
        call.resolve(["origin":s.origin.absoluteString,"token":s.token])
    }
    @objc func clear(_ call: CAPPluginCall) {
        do {
            try HandSession.clear()
            PairTransfer.shared.sync()
            WidgetCenter.shared.reloadAllTimelines()
            call.resolve()
        } catch { call.reject(error.localizedDescription) }
    }
}
class HandController: CAPBridgeViewController {
    override func capacitorDidLoad() {
        #if DEBUG
        let env = ProcessInfo.processInfo.environment
        if let token = env["HANDON_TRIAL_TOKEN"], let raw = env["HANDON_TRIAL_ORIGIN"],
           let origin = URL(string:raw), origin.scheme == "https" {
            do { try HandSession(origin:origin,token:token).save() }
            catch { NSLog("Handon trial keychain write failed") }
        }
        #endif
        bridge?.registerPluginInstance(HandSessionPlugin())
        PairTransfer.shared.start()
    }
}
