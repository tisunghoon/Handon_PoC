import XCTest

final class DeviceSmoke: XCTestCase {
    func testReactAccountScreenUsesServerIdentity() throws {
        let app = XCUIApplication()
        app.launch()
        let account = app.webViews.staticTexts.matching(NSPredicate(format:"label CONTAINS %@", "시험 계정 A")).firstMatch
        XCTAssertTrue(account.waitForExistence(timeout:20), "The trial account must be provisioned in the device keychain before this run.")
        XCTAssertTrue(app.webViews.buttons["새로고침"].exists)
        let evidence = XCTAttachment(screenshot: app.screenshot())
        evidence.name = "iPhone 시험 계정과 연결 상태"
        evidence.lifetime = .keepAlways
        add(evidence)
    }
}
