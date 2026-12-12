import XCTest
@testable import BRUMCLASSICSMobile

final class CompanionSwitchTests: XCTestCase {
    func testOldLauncherOmitsSwitchCapability() throws {
        let json = """
        {"protocolVersion":10,"revision":1,"generatedAt":"","games":[],"collections":[],"activity":[]}
        """
        XCTAssertNil(try JSONDecoder().decode(LibrarySnapshot.self, from: Data(json.utf8)).launcher?.companionSwitchVersion)
    }

    func testCapableLauncherAdvertisesVersion() throws {
        let json = """
        {"protocolVersion":10,"revision":1,"generatedAt":"","games":[],"collections":[],"activity":[],"launcher":{"name":"BRUMCLASSICS","mode":"local-network","companionSwitchVersion":1}}
        """
        XCTAssertEqual(try JSONDecoder().decode(LibrarySnapshot.self, from: Data(json.utf8)).launcher?.companionSwitchVersion, 1)
    }

    func testConfirmationAndStatusDoNotRepeatPrepareOrStart() throws {
        let encoder = JSONEncoder()
        let confirmation = CompanionSwitchCommand(action: .start, operationId: "session-id", confirmed: true)
        let status = CompanionSwitchCommand(action: .status, operationId: "session-id")
        let startBody = try XCTUnwrap(JSONSerialization.jsonObject(with: encoder.encode(confirmation)) as? [String: Any])
        let statusBody = try XCTUnwrap(JSONSerialization.jsonObject(with: encoder.encode(status)) as? [String: Any])
        XCTAssertEqual(startBody["action"] as? String, "start")
        XCTAssertEqual(startBody["confirmed"] as? Bool, true)
        XCTAssertEqual(statusBody["action"] as? String, "status")
        XCTAssertNil(statusBody["confirmed"])
        XCTAssertNil(statusBody["gameId"])
    }

    func testOnlyObservedLaunchAndAlreadyRunningCountAsSuccess() throws {
        let cases: [(String, Bool, Bool)] = [
            ("confirmation_required", false, false), ("manual_close_required", false, false),
            ("closing", false, true), ("too_late", false, true), ("launch_unconfirmed", false, false),
            ("completed", true, false), ("already_running", true, false)
        ]
        for (state, launched, working) in cases {
            let json = try JSONSerialization.data(withJSONObject: ["state": state, "message": "fixture", "operationId": "session-id"])
            let result = try JSONDecoder().decode(CompanionSwitchResult.self, from: json)
            XCTAssertEqual(result.launched, launched, state)
            XCTAssertEqual(result.isWorking, working, state)
        }
    }
}
