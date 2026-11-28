import UIKit
import Capacitor
import UserNotifications
import WidgetKit

@UIApplicationMain
class AppDelegate: UIResponder, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    var window: UIWindow?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey:Any]?) -> Bool {
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        let action = UNNotificationAction(identifier: "GRASP",title: "잡아주기",options: [.authenticationRequired])
        center.setNotificationCategories([UNNotificationCategory(identifier: "HAND_OFFER",actions: [action],intentIdentifiers: [],options: [])])
        return true
    }
    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken token: Data) {
        let hex = token.map { String(format:"%02x",$0) }.joined()
        Task {
            do {
                let body = try JSONEncoder().encode(["token":hex])
                _ = try await HandSession.load().request("api/device",method:"PUT",data:body)
                NSLog("Handon APNs registration accepted")
            } catch { NSLog("Handon APNs registration incomplete") }
        }
    }
    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        NSLog("Handon APNs registration failed: %@",error.localizedDescription)
    }
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner,.list]
    }
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard response.actionIdentifier == "GRASP",
              let hand = response.notification.request.content.userInfo["handId"] as? String else { return }
        do {
            let session = try HandSession.load()
            let current = try await session.view()
            guard current.state == "RECEIVED",current.handId == UUID(uuidString: hand) else {
                UserDefaults.standard.set("이미 종료된 손이에요.",forKey:"handNotice")
                WidgetCenter.shared.reloadAllTimelines()
                return
            }
            try await session.submit(action:"grasp",revision:current.revision,hand:hand,key:UUID())
            WidgetCenter.shared.reloadAllTimelines()
        } catch { NSLog("Handon notification action incomplete") }
    }
    func application(_ app: UIApplication, open url: URL, options: [UIApplication.OpenURLOptionsKey:Any] = [:]) -> Bool {
        if url.scheme == "handon", url.host == "invite", UUID(uuidString:url.lastPathComponent) != nil {
            UserDefaults.standard.set(url.lastPathComponent,forKey:"handInvite")
            NotificationCenter.default.post(name: Notification.Name("HandInvite"),object:nil)
            return true
        }
        return ApplicationDelegateProxy.shared.application(app,open:url,options:options)
    }
}

class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = HandController()
        self.window = window
        (UIApplication.shared.delegate as? AppDelegate)?.window = window
        window.makeKeyAndVisible()
        forward(options.urlContexts)
    }
    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) {
        forward(contexts)
    }
    private func forward(_ contexts: Set<UIOpenURLContext>) {
        guard let delegate = UIApplication.shared.delegate as? AppDelegate else { return }
        for context in contexts { _ = delegate.application(UIApplication.shared,open: context.url) }
    }
}
