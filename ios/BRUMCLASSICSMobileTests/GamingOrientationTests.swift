import XCTest
import UIKit
@testable import BRUMCLASSICSMobile

@MainActor final class GamingOrientationTests: XCTestCase {
    func testGameplayMasksPreserveDualScreenRotation() {
        XCTAssertEqual(GamingOrientation.gameplayMask(for: .nintendoDS), .allButUpsideDown)
        XCTAssertEqual(GamingOrientation.gameplayMask(for: .nintendo3DS), .allButUpsideDown)
        XCTAssertEqual(GamingOrientation.gameplayMask(for: .playStationPortable), .landscape)
        XCTAssertEqual(GamingOrientation.gameplayMask(for: .gameBoyAdvance), .landscape)
        XCTAssertEqual(GamingOrientation.gameplayMask(for: nil), .landscape)
    }

    func testDelegateRetainsRequestedMaskWithoutAWindowScene() {
        let previous = GamingOrientation.allowedOrientations
        defer { GamingOrientation.request(previous) }
        let delegate = BrumOrientationDelegate()
        let masks: [UIInterfaceOrientationMask] = [.landscape, .allButUpsideDown, .portrait]
        for mask in masks {
            GamingOrientation.request(mask)
            XCTAssertEqual(delegate.application(.shared, supportedInterfaceOrientationsFor: nil), mask)
        }
    }
}
