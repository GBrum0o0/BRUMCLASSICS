import XCTest

final class TuchoNavigationTests: XCTestCase {
    func testTuchoOpensAssistantAndNavigatesToExistingLibrary() {
        let app = XCUIApplication()
        app.launchArguments += ["-brum_tucho_presence", "visible"]
        app.launch()

        let access = app.buttons["tucho-home-access"]
        XCTAssertTrue(access.waitForExistence(timeout: 15))
        access.tap()
        XCTAssertTrue(app.textFields["tucho-search"].waitForExistence(timeout: 5))
        let companion = app.buttons["tucho-open-companion"]
        if !companion.exists {
            app.swipeUp()
        }
        XCTAssertTrue(companion.exists)

        let library = app.buttons["tucho-open-library"]
        if !library.isHittable {
            app.swipeDown()
        }
        XCTAssertTrue(library.isHittable)
        library.tap()
        XCTAssertTrue(app.staticTexts["Todos os jogos"].waitForExistence(timeout: 5))

        app.buttons["gaming-mode-tab"].tap()
        XCTAssertTrue(app.buttons["gaming-mode-library"].waitForExistence(timeout: 5))
        XCTAssertFalse(access.exists)
    }

    func testTuchoSearchReportsMissingTitleFromLocalSources() {
        let app = XCUIApplication()
        app.launchArguments += ["-brum_tucho_presence", "visible", "-brum_tucho_muted", "YES"]
        app.launch()

        let access = app.buttons["tucho-home-access"]
        XCTAssertTrue(access.waitForExistence(timeout: 15))
        access.tap()
        let search = app.textFields["tucho-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("TuchoNoMatch37956")
        XCTAssertTrue(app.staticTexts["Nenhum jogo encontrado na biblioteca disponível."].waitForExistence(timeout: 5))
    }

    func testTuchoCanBeHiddenOrDisabledAndSettingsRemainAvailable() {
        for mode in ["hidden", "disabled"] {
            let app = XCUIApplication()
            app.launchArguments += ["-brum_tucho_presence", mode]
            app.launch()

            let settings = app.buttons["home-settings"]
            XCTAssertTrue(settings.waitForExistence(timeout: 15))
            XCTAssertFalse(app.buttons["tucho-home-access"].exists)
            settings.tap()

            let preferences = app.staticTexts["Tucho"]
            for _ in 0..<5 where !preferences.isHittable {
                app.swipeUp()
            }
            XCTAssertTrue(preferences.exists)
            let hiddenAccess = app.descendants(matching: .any).matching(identifier: "tucho-hidden-access").firstMatch
            if mode == "hidden" {
                for _ in 0..<3 where !hiddenAccess.isHittable {
                    app.swipeUp()
                }
                XCTAssertTrue(hiddenAccess.isHittable)
                hiddenAccess.tap()
                XCTAssertTrue(app.textFields["tucho-search"].waitForExistence(timeout: 5))
            } else {
                XCTAssertFalse(hiddenAccess.exists)
            }
            app.terminate()
        }
    }
}
