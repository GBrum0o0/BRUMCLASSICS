import SwiftUI

enum IntegratedEmulatorSupport {
    static func supports(_ rom: ROMFolderGame, includeExperimental: Bool = CoreRegistry.experimentalBuild, frameworksDirectory: URL? = nil) -> Bool {
        core(for: rom, includeExperimental: includeExperimental, frameworksDirectory: frameworksDirectory) != nil
    }

    static func core(for rom: ROMFolderGame, includeExperimental: Bool = CoreRegistry.experimentalBuild, frameworksDirectory: URL? = nil) -> CoreDescriptor? {
        system(for: rom).flatMap { CoreRegistry.installedCore(for: $0, includeExperimental: includeExperimental, frameworksDirectory: frameworksDirectory) }
    }

    static func availabilityReason(for rom: ROMFolderGame) -> String {
        guard let system = system(for: rom) else { return "O formato deste arquivo não identifica um sistema integrado. Para discos e arquivos de arcade, organize a ROM na pasta do console correspondente." }
        return CoreRegistry.installation(for: system).reason
    }

    static func system(for rom: ROMFolderGame) -> EmulatedSystemID? {
        let ext = (rom.filename as NSString).pathExtension.lowercased()
        switch ext {
        case "gb": return .gameBoy
        case "gbc": return .gameBoyColor
        case "gba": return .gameBoyAdvance
        case "nds": return .nintendoDS
        case "neo": return .neoGeo
        case "sms": return .masterSystem
        case "gg": return .gameGear
        case "nes": return .nintendoEntertainmentSystem
        case "pce": return .pcEngine
        case "sfc", "smc": return .superNintendo
        case "ws": return .wonderSwan
        case "wsc": return .wonderSwanColor
        case "n64", "z64", "v64": return .nintendo64
        case "md", "gen", "smd": return .megaDrive
        case "32x": return .sega32X
        case "a26": return .atari2600
        case "gdi": return .dreamcast
        case "cso": return .playStationPortable
        case "3ds", "3dsx", "z3dsx", "cci", "zcci", "cxi", "zcxi": return .nintendo3DS
        case "rvz", "gcz": return .gameCube
        default: break
        }
        if let detected = rom.detectedSystem { return detected }
        let folders = rom.relativePath.lowercased().replacingOccurrences(of: "\\", with: "/")
            .split(separator: "/").dropLast()
        // Nearest recognized directory wins, but only for a supported format.
        for folder in folders.reversed() {
            switch folder {
            case "ps1", "psx":
                if ["cue", "chd", "pbp", "m3u", "bin", "iso"].contains(ext) { return .playStation }
            case "ps2":
                if ["iso", "bin", "chd", "m3u"].contains(ext) { return .playStation2 }
            case "saturn":
                if ["cue", "chd", "m3u"].contains(ext) { return .saturn }
            case "sega cd", "segacd", "mega cd", "megacd":
                if ["cue", "chd", "iso"].contains(ext) { return .segaCD }
            case "arcade", "fbneo", "mame":
                if ["zip", "7z"].contains(ext) { return .arcade }
            case "psp", "playstation portable", "sony psp":
                if ["iso", "cso", "pbp", "prx"].contains(ext) { return .playStationPortable }
            case "dreamcast":
                if ["chd", "cdi", "m3u"].contains(ext) { return .dreamcast }
            case "3ds":
                if ["app", "elf", "axf"].contains(ext) { return .nintendo3DS }
            case "gamecube":
                if ["iso", "ciso", "gcm"].contains(ext) { return .gameCube }
            default: continue
            }
        }
        return nil
    }

    static func routeLabel(_ rom: ROMFolderGame, includeExperimental: Bool = CoreRegistry.experimentalBuild, frameworksDirectory: URL? = nil) -> String {
        guard let core = core(for: rom, includeExperimental: includeExperimental, frameworksDirectory: frameworksDirectory) else {
            let detected = system(for: rom)
            return detected == .nintendo3DS || detected == .playStationPortable ? "INDISPONÍVEL · BRUM CORE" : "JOGAR · RETROARCH"
        }
        return CoreRegistry.experimental.contains(core) ? "TESTAR · BRUM CORE" : "JOGAR · BRUM CORE"
    }
}

struct IntegratedEmulatorView: View {
    @EnvironmentObject private var pocket: PocketClassicsStore
    @EnvironmentObject private var launcher: AppStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let rom: ROMFolderGame
    let returnsToPortrait: Bool
    let virtualPadPort: Int
    @State private var launch: EmulationLaunchDescriptor?
    @State private var failure = ""
    @State private var finishing = false
    @State private var choosingROMFolder = false
    @State private var startingSession: Task<Void, Never>?

    init(rom: ROMFolderGame, returnsToPortrait: Bool = true, virtualPadPort: Int = 0) {
        self.rom = rom
        self.returnsToPortrait = returnsToPortrait
        self.virtualPadPort = virtualPadPort
    }

    private var viewStateKey: String {
        if launch != nil { return "running" }
        if !failure.isEmpty { return "error" }
        return "loading"
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let launch {
                BrumLibretroController(launch: launch, virtualPadPort: virtualPadPort, onReady: beginPlay, onExit: finish)
                    .ignoresSafeArea()
                    .transition(.opacity)
            } else if !failure.isEmpty {
                VStack(spacing: 18) {
                    Image(systemName: "exclamationmark.triangle.fill").font(.largeTitle).foregroundStyle(.orange)
                    Text("NÃO FOI POSSÍVEL INICIAR").font(.headline.bold()).foregroundStyle(.white)
                    Text(failure).font(.subheadline).multilineTextAlignment(.center).foregroundStyle(.white.opacity(0.7)).frame(maxWidth: 520)
                    Button("VOLTAR") { dismiss() }.buttonStyle(PrimaryButtonStyle()).frame(maxWidth: 240)
                    Button("REAUTORIZAR PASTA") { choosingROMFolder = true }
                        .font(.caption.bold()).foregroundStyle(BrumTheme.primary)
                }
                .padding(30)
                .transition(.opacity)
            } else {
                VStack(spacing: 14) {
                    ProgressView().tint(BrumTheme.primary).scaleEffect(1.25)
                    Text(pocket.pspSaveTransferActive ? "SINCRONIZANDO SAVE" : "INICIANDO JOGO").font(.caption.bold()).tracking(2).foregroundStyle(BrumTheme.primary)
                    Text(pocket.pspSaveTransferActive ? "Comparando a partida deste aparelho com o computador…" : "Carregando os arquivos do jogo neste aparelho…")
                        .font(.caption).multilineTextAlignment(.center).foregroundStyle(.white.opacity(0.62)).frame(maxWidth: 440)
                }
                .transition(.opacity)
            }
        }
        .animation(reduceMotion ? .easeOut(duration: 0.12) : .easeInOut(duration: 0.24), value: viewStateKey)
        .onAppear {
            launcher.suspendForGameplay()
            GamingOrientation.request(GamingOrientation.gameplayMask(for: IntegratedEmulatorSupport.system(for: rom)))
        }
        .onDisappear {
            launcher.resumeAfterGameplay()
            GamingOrientation.request(returnsToPortrait ? .portrait : .landscape)
        }
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .task { await prepare() }
        .fileImporter(isPresented: $choosingROMFolder, allowedContentTypes: [.folder]) { result in
            switch result {
            case .success(let folder):
                Task {
                    await pocket.configureROMFolder(folder)
                    await prepare()
                }
            case .failure(let error): failure = error.localizedDescription
            }
        }
    }

    private func prepare() async {
        failure = ""
        launch = nil
        do { launch = try await pocket.prepareIntegratedROM(rom, launcher: launcher) }
        catch { failure = error.localizedDescription }
    }

    private func finish() {
        guard !finishing else { return }
        finishing = true
        // Native onExit is delivered only after the core has stopped and its
        // saves are flushed. Network work belongs to the queue, not this view.
        launcher.resumeAfterGameplay()
        dismiss()
        Task {
            if let startingSession {
                await startingSession.value
            }
            await pocket.finishIntegratedPlay(launcher: launcher)
        }
    }

    private func beginPlay() {
        guard !finishing, startingSession == nil else { return }
        startingSession = Task { await pocket.beginIntegratedPlay(rom, launcher: launcher) }
    }
}

private struct BrumLibretroController: UIViewControllerRepresentable {
    let launch: EmulationLaunchDescriptor
    let virtualPadPort: Int
    let onReady: () -> Void
    let onExit: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let controller = BrumLibretroViewController(
            romurl: launch.romURL,
            title: launch.title,
            canonicalGameID: launch.identity.canonicalGameID,
            systemID: launch.identity.systemID.rawValue,
            contentSHA256: launch.identity.contentSHA256,
            coreID: launch.core.id,
            coreVersion: launch.core.version,
            coreDisplayName: launch.core.displayName,
            coreLibraryName: launch.core.libraryName,
            retroAchievementsGameID: launch.retroAchievementsGameID,
            saveIdentifier: launch.saveIdentifier,
            legacySaveBasename: launch.legacySaveBasename,
            onReady: onReady,
            onExit: onExit
        )
        let pspIdentity = launch.identity.systemID == .playStationPortable
            ? PspDiscIdentityReader.inspect(romURL: launch.romURL)
            : nil
        let pspPackActive = pspIdentity.map { PspTexturePackManager.shared.hasActivePack(discID: $0.discID) } ?? false
        let graphics = GraphicsResolutionPack.shared.resolve(
            systemID: launch.identity.systemID.rawValue,
            pspTexturePackActive: pspPackActive
        )
        controller.initialCoreVariables = graphics.coreVariables
        controller.integerScalingEnabled = graphics.integerScalingEnabled
        controller.videoFilterMode = graphics.videoFilterMode
        controller.virtualPadPort = virtualPadPort
        return controller
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}

    static func dismantleUIViewController(_ uiViewController: UIViewController, coordinator: ()) {
        // SwiftUI removal is a real session exit. Rotation/layout never dismantles
        // this representable, and a sharing sheet only changes visibility.
        (uiViewController as? BrumLibretroViewController)?.stopCore()
    }
}
