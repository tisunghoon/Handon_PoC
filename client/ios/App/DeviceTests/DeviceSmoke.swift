import XCTest

final class DeviceSmoke: XCTestCase {
    func testReactAccountScreenUsesServerIdentity() throws {
        let app = XCUIApplication()
        app.launch()
        let account = app.webViews.staticTexts.matching(NSPredicate(format:"label CONTAINS %@", "시험 계정 A")).firstMatch
        XCTAssertTrue(account.waitForExistence(timeout:20), "The trial account must be provisioned in the device keychain before this run.")
        XCTAssertTrue(app.webViews.buttons["새로고침"].exists)
        app.webViews.descendants(matching: .any).matching(NSPredicate(format:"label == %@", "기기 준비 상태")).firstMatch.tap()
        let equipment = app.webViews.staticTexts.allElementsBoundByIndex.map { $0.label }
            .filter { $0.contains("워치") || $0.contains("iPhone 위젯") }
        print("Equipment observed:", equipment)
        XCTAssertTrue(equipment.contains(where: { $0.contains("iPhone 위젯") }))
        let evidence = XCTAttachment(screenshot: app.screenshot())
        evidence.name = "iPhone 시험 계정과 연결 상태"
        evidence.lifetime = .keepAlways
        add(evidence)
    }
}

// A live, stateful run: a peer has to send a fresh hand to this account first.
final class PeerRun: XCTestCase {
    func testGraspIncomingHandOnDevice() throws {
        let app = XCUIApplication()
        app.launch()
        let retry = app.webViews.buttons["새로고침"]
        XCTAssertTrue(retry.waitForExistence(timeout:15))
        retry.tap()
        let grasp = app.webViews.buttons["잡아주기"]
        try XCTSkipUnless(grasp.waitForExistence(timeout:8),"This run requires an active offer from the remote peer.")
        let before = XCTAttachment(screenshot:app.screenshot())
        before.name="iPhone 받은 손"
        before.lifetime = .keepAlways
        add(before)
        grasp.tap()
        let held = app.webViews.buttons["손을 맞잡았어요"]
        XCTAssertTrue(held.waitForExistence(timeout:12))
        XCTAssertFalse(held.isEnabled)
        let after = XCTAttachment(screenshot:app.screenshot())
        after.name="iPhone 잡기 확인"
        after.lifetime = .keepAlways
        add(after)
    }
}

// Run after a peer has grasped a hand and the home widget has refreshed.
final class HomeWidgetRun: XCTestCase {
    func testObserveHeldWidget() throws {
        let app = XCUIApplication()
        app.launch()
        let held = app.webViews.buttons["손을 맞잡았어요"]
        try XCTSkipUnless(held.waitForExistence(timeout:10),"This observation needs an active held hand.")
        XCUIDevice.shared.press(.home)
        let home = XCUIApplication(bundleIdentifier:"com.apple.springboard")
        let match = home.descendants(matching:.any).matching(NSPredicate(format:"label CONTAINS %@", "맞잡은 손")).firstMatch
        var turns = 0
        defer { for _ in 0..<turns { home.swipeRight() } }
        while !(match.exists && match.isHittable) && turns < 4 {
            home.swipeLeft()
            turns += 1
        }
        try XCTSkipUnless(match.exists && match.isHittable,"The held widget was not observed on the inspected home pages.")
        print("Home widget observed:", match.label)
        let evidence = XCTAttachment(screenshot:match.screenshot())
        evidence.name = "홈 위젯 맞잡은 상태"
        evidence.lifetime = .keepAlways
        add(evidence)
    }
}
