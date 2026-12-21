import XCTest

final class AssistantTuchoNavigationTests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }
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

            XCTAssertTrue(app.navigationBars["Configurações"].waitForExistence(timeout: 5))
            let preferences = app.descendants(matching: .any).matching(identifier: "tucho-mute").firstMatch
            for _ in 0..<3 where !preferences.isHittable {
                app.swipeUp()
            }
            XCTAssertTrue(preferences.exists, "Preferências indisponíveis em " + mode)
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

    func testTuchoPresencePersistsAcrossRelaunches() {
        let app = XCUIApplication()
        // No preference launch arguments: exercise the persisted choice made in Settings.
        app.launch()
        openPresenceSettings(app)
        selectPresence("Desativado", in: app)
        assertMutePreference(enabled: false, in: app)
        app.navigationBars["Configurações"].buttons["Fechar"].tap()
        XCTAssertTrue(app.buttons["home-settings"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["tucho-home-access"].exists)

        app.terminate()
        app.launch()
        XCTAssertTrue(app.buttons["home-settings"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["tucho-home-access"].exists)
        openPresenceSettings(app)
        assertMutePreference(enabled: false, in: app)
        XCTAssertFalse(app.descendants(matching: .any).matching(identifier: "tucho-hidden-access").firstMatch.exists)

        // Settings is a sheet: dragging down may close the entire sheet.
        // The picker is directly above the mute switch in the same section.
        selectPresence("Visível no Início", in: app)
        assertMutePreference(enabled: true, in: app)
        app.navigationBars["Configurações"].buttons["Fechar"].tap()
        XCTAssertTrue(app.buttons["tucho-home-access"].waitForExistence(timeout: 5))

        app.terminate()
        app.launch()
        XCTAssertTrue(app.buttons["tucho-home-access"].waitForExistence(timeout: 15))
        app.terminate()
    }

    private func openPresenceSettings(_ app: XCUIApplication) {
        let settings = app.buttons["home-settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        XCTAssertTrue(app.navigationBars["Configurações"].waitForExistence(timeout: 5))
    }

    private func selectPresence(_ label: String, in app: XCUIApplication) {
        XCTAssertTrue(app.navigationBars["Configurações"].exists)
        let picker = app.descendants(matching: .any).matching(identifier: "tucho-presence").firstMatch
        for _ in 0..<4 where !picker.isHittable { app.swipeUp() }
        XCTAssertTrue(picker.isHittable)
        picker.tap()

        let option = app.buttons[label].firstMatch
        if option.waitForExistence(timeout: 3), option.isHittable {
            option.tap()
        } else {
            let text = app.staticTexts[label].firstMatch
            XCTAssertTrue(text.waitForExistence(timeout: 5))
            XCTAssertTrue(text.isHittable)
            text.tap()
        }
        if app.navigationBars["Presença no Início"].exists {
            app.navigationBars["Presença no Início"].buttons.firstMatch.tap()
        }
        XCTAssertTrue(app.navigationBars["Configurações"].waitForExistence(timeout: 5))
    }

    private func assertMutePreference(enabled: Bool, in app: XCUIApplication) {
        let mute = app.switches["tucho-mute"]
        for _ in 0..<4 where !mute.exists { app.swipeUp() }
        XCTAssertTrue(mute.waitForExistence(timeout: 5))
        XCTAssertEqual(mute.isEnabled, enabled)
    }
}
