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

    func testNoteTabReadsWritesCountsAndPreviewsDeterministically() {
        var notes = Game.Notes.empty
        XCTAssertEqual(CompanionNoteTab.filledCount(in: notes), 0)
        XCTAssertNil(CompanionNoteTab.firstFilledTab(in: notes))
        XCTAssertNil(CompanionNoteTab.firstPreview(in: notes))

        CompanionNoteTab.objectives.setValue("  Derrotar o chefe norte\nSegunda linha  ", in: &notes)
        CompanionNoteTab.commands.setValue("L1+R1 para defesa", in: &notes)

        XCTAssertEqual(CompanionNoteTab.filledCount(in: notes), 2)
        XCTAssertEqual(CompanionNoteTab.firstFilledTab(in: notes), .objectives)
        XCTAssertEqual(CompanionNoteTab.firstPreview(in: notes), "Objetivos: Derrotar o chefe norte")
        XCTAssertEqual(CompanionNoteTab.commands.value(in: notes), "L1+R1 para defesa")
        XCTAssertFalse(CompanionNoteTab.whereStopped.hasContent(in: notes))

        let oversized = String(repeating: "A", count: 6500)
        CompanionNoteTab.tips.setValue(oversized, in: &notes)
        XCTAssertEqual(notes.tips.count, 6000)
    }

    func testCompanionSwitchScopeFiltersInstalledPCAndClassicsGames() throws {
        func makeGame(id: String, title: String, category: String, installed: Bool) throws -> Game {
            let json = """
            {"id":"\(id)","title":"\(title)","description":"","category":"\(category)","platform":"pc","store":"steam","genre":"Ação","collectionId":"","sizeBytes":1,"playtimeMinutes":10,"playtimeAvailable":true,"achievementsCollected":0,"achievementsTotal":0,"achievementsAvailable":false,"achievements":[],"storyCompleted":false,"favorite":false,"wantToPlay":false,"libraryStateRevision":1,"notes":{"whereStopped":"","objectives":"","tips":"","commands":"","revision":0,"updatedAt":""},"installed":\(installed),"integrityStatus":"verified","lastPlayedAt":"","artworkPath":""}
            """
            return try JSONDecoder().decode(Game.self, from: Data(json.utf8))
        }

        let games = try [
            makeGame(id: "pc1", title: "EA SPORTS FC", category: "modern", installed: true),
            makeGame(id: "cl1", title: "Castlevania: Aria of Sorrow", category: "classic", installed: true),
            makeGame(id: "pc2", title: "Uninstalled PC", category: "modern", installed: false)
        ]

        XCTAssertEqual(CompanionSwitchScope.filter(games: games, query: "", scope: .all).map(\.id), ["cl1", "pc1"])
        XCTAssertEqual(CompanionSwitchScope.filter(games: games, query: "", scope: .pc).map(\.id), ["pc1"])
        XCTAssertEqual(CompanionSwitchScope.filter(games: games, query: "", scope: .classics).map(\.id), ["cl1"])
        XCTAssertEqual(CompanionSwitchScope.filter(games: games, query: "cast", scope: .all).map(\.id), ["cl1"])
        XCTAssertEqual(CompanionSwitchScope.filter(games: games, query: "cast", scope: .pc), [])
    }

    func testCompanionNoteStampAppendsFormattingAndClampsAtSixThousandChars() {
        let fixedDate = Date(timeIntervalSince1970: 1_766_300_400) // deterministic HH:MM formatting
        let checklist = CompanionNoteStamp.append(.checklist, to: "", now: fixedDate)
        XCTAssertEqual(checklist, "[ ] ")

        let checkpoint = CompanionNoteStamp.append(.checkpoint, to: "Derrotar o chefe", now: fixedDate)
        XCTAssertEqual(checkpoint, "Derrotar o chefe\n• ")

        let timed = CompanionNoteStamp.append(.timestamp, to: "Entrada norte\n", now: fixedDate)
        XCTAssertTrue(timed.hasPrefix("Entrada norte\n["))
        XCTAssertTrue(timed.hasSuffix("] "))

        let maxFilled = String(repeating: "B", count: 6000)
        XCTAssertEqual(CompanionNoteStamp.append(.checklist, to: maxFilled, now: fixedDate).count, 6000)
        XCTAssertEqual(CompanionNoteStamp.append(.checklist, to: maxFilled, now: fixedDate), maxFilled)
    }
}
