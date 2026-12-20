#import <XCTest/XCTest.h>
#import "../BRUMCLASSICSMobile/Libretro/BrumLibretroEngine.h"

@interface BrumLibretroViewController (RotationTestHooks)
- (BOOL)prepareDirectories:(NSError **)error;
- (void)updatePauseState;
- (void)finishMenuPause;
- (void)finishOrientationTransition;
- (void)presentPausedController:(UIViewController *)controller;
- (void)showBrumQuickMenu;
- (void)showStateMenu;
@end

// No core, ROM, audio queue or user save directory is opened by this probe.
// Only UIKit's rejected presentation is substituted; pause/lifecycle logic is real.
@interface BrumRotationProbe : BrumLibretroViewController
@end
@implementation BrumRotationProbe
- (BOOL)prepareDirectories:(NSError **)error { (void)error; return YES; }
- (void)loadView { self.view = [[UIView alloc] initWithFrame:CGRectMake(0, 0, 393, 852)]; }
- (void)viewDidAppear:(BOOL)animated { (void)animated; }
- (void)persistSaveRAM {}
- (void)presentViewController:(UIViewController *)controller animated:(BOOL)animated completion:(void (^)(void))completion {
    (void)controller; (void)animated; (void)completion;
    // UIKit can refuse without a completion; its presenting relationship stays nil.
}
@end

@interface BrumRealPresentationProbe : BrumLibretroViewController
@end
@implementation BrumRealPresentationProbe
- (BOOL)prepareDirectories:(NSError **)error { (void)error; return YES; }
- (void)loadView { self.view = [[UIView alloc] initWithFrame:CGRectMake(0, 0, 852, 393)]; }
- (void)viewDidAppear:(BOOL)animated { (void)animated; }
- (void)persistSaveRAM {}
@end

@interface BrumRotationLifecycleTests : XCTestCase
@property(nonatomic, strong) BrumRotationProbe *probe;
@end
@implementation BrumRotationLifecycleTests
- (void)setUp {
    [super setUp];
    XCTAssertTrue(NSThread.isMainThread);
    self.probe = [[BrumRotationProbe alloc]
        initWithROMURL:[NSURL fileURLWithPath:@"/unused-rotation.brumtest"]
        title:@"rotation" canonicalGameID:@"rotation" systemID:@"nds"
        contentSHA256:@"rotation" coreID:@"rotation" coreVersion:@"1"
        coreDisplayName:@"rotation" coreLibraryName:@"unused"
        retroAchievementsGameID:0 saveIdentifier:@"rotation"
        legacySaveBasename:@"rotation" onReady:^{} onExit:^{}];
    [self.probe setValue:@YES forKey:@"gameLoaded"];
}
- (void)tearDown {
    // No fake loaded core may reach real core teardown.
    [self.probe setValue:@NO forKey:@"gameLoaded"];
    [self.probe stopCore];
    self.probe = nil;
    [super tearDown];
}
- (void)testOrientationMasksPreserveOnlyDualScreenPortrait {
    for (NSString *system in @[@"nds", @"3ds", @"psp", @"gba", @"ps1"]) {
        [self.probe setValue:system forKey:@"emulatedSystemID"];
        UIInterfaceOrientationMask expected = ([system isEqualToString:@"nds"] || [system isEqualToString:@"3ds"])
            ? UIInterfaceOrientationMaskAllButUpsideDown : UIInterfaceOrientationMaskLandscape;
        XCTAssertEqual(self.probe.supportedInterfaceOrientations, expected);
    }
}
- (void)testEveryPauseReasonSurvivesRemovalOfTemporaryReasons {
    NSArray<NSString *> *keys = @[@"explicitlyPaused", @"backgrounded", @"audioInterrupted", @"menuPaused", @"orientationTransitionCount"];
    for (NSUInteger mask = 0; mask < 32; ++mask) {
        for (NSUInteger i = 0; i < keys.count; ++i) [self.probe setValue:@((mask & (1 << i)) != 0) forKey:keys[i]];
        [self.probe updatePauseState];
        XCTAssertEqual(self.probe.isPaused, mask != 0);
        [self.probe finishMenuPause];
        [self.probe finishOrientationTransition];
        XCTAssertEqual(self.probe.isPaused, (mask & 7) != 0);
        XCTAssertEqual([[self.probe valueForKey:@"explicitlyPaused"] boolValue], (mask & 1) != 0);
    }
}
- (void)testNestedTransitionCompletionDoesNotResumeBeforeLastCompletion {
    [self.probe setValue:@2 forKey:@"orientationTransitionCount"];
    [self.probe updatePauseState];
    [self.probe finishOrientationTransition];
    XCTAssertTrue(self.probe.isPaused);
    [self.probe finishOrientationTransition];
    XCTAssertFalse(self.probe.isPaused);
}
- (void)testRejectedMenuWithoutWindowRestoresOnlyItsOwnPause {
    [self.probe setValue:@YES forKey:@"menuPaused"];
    [self.probe pause];
    [self.probe presentPausedController:[UIViewController new]];
    XCTAssertFalse([[self.probe valueForKey:@"menuPaused"] boolValue]);
    XCTAssertTrue(self.probe.isPaused);
    [self.probe resume];
    XCTAssertFalse(self.probe.isPaused);
}
- (void)testUIKitRefusalWithoutCompletionCannotStrandPause {
    UIWindow *window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
    window.rootViewController = self.probe;
    window.hidden = NO;
    [self.probe loadViewIfNeeded];
    XCTAssertNotNil(self.probe.view.window);
    [self.probe presentPausedController:[UIViewController new]];
    XCTAssertTrue([[self.probe valueForKey:@"menuPaused"] boolValue]);
    XCTAssertTrue(self.probe.isPaused);
    XCTestExpectation *recovered = [self expectationWithDescription:@"refused presentation releases menu pause"];
    dispatch_async(dispatch_get_main_queue(), ^{
        XCTAssertFalse(self.probe.isPaused);
        XCTAssertFalse([[self.probe valueForKey:@"explicitlyPaused"] boolValue]);
        window.hidden = YES;
        [recovered fulfill];
    });
    [self waitForExpectations:@[recovered] timeout:2];
}
- (void)testUnavailableStateSubmenuDoesNotStrandPause {
    [self.probe setValue:@YES forKey:@"menuPaused"];
    [self.probe setValue:@NO forKey:@"gameLoaded"];
    [self.probe showStateMenu];
    XCTAssertFalse([[self.probe valueForKey:@"menuPaused"] boolValue]);
}
- (void)testQuickMenuDoesNotProbeSerializeSizeBeforePause {
    UIWindow *window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
    window.rootViewController = self.probe;
    window.hidden = NO;
    [self.probe loadViewIfNeeded];
    [self.probe setValue:@10 forKey:@"sessionFrames"];
    XCTAssertFalse([[self.probe valueForKey:@"hasCachedSerializeSize"] boolValue]);
    [self.probe showBrumQuickMenu];
    XCTAssertFalse([[self.probe valueForKey:@"hasCachedSerializeSize"] boolValue]);
    XCTAssertTrue([[self.probe valueForKey:@"menuPaused"] boolValue]);
    XCTestExpectation *done = [self expectationWithDescription:@"quick menu probe settles cleanly"];
    dispatch_async(dispatch_get_main_queue(), ^{
        window.hidden = YES;
        [done fulfill];
    });
    [self waitForExpectations:@[done] timeout:2];
}
- (void)testPresentPausedControllerRemainsPausedWhenPresentedByParentContainer {
    BrumRealPresentationProbe *child = [[BrumRealPresentationProbe alloc]
        initWithROMURL:[NSURL fileURLWithPath:@"/unused-rotation-parent.brumtest"]
        title:@"rotation" canonicalGameID:@"rotation" systemID:@"nds"
        contentSHA256:@"rotation" coreID:@"rotation" coreVersion:@"1"
        coreDisplayName:@"rotation" coreLibraryName:@"unused"
        retroAchievementsGameID:0 saveIdentifier:@"rotation"
        legacySaveBasename:@"rotation" onReady:^{} onExit:^{}];
    [child setValue:@YES forKey:@"gameLoaded"];
    UIViewController *container = [UIViewController new];
    container.definesPresentationContext = YES;
    UIWindow *window = [[UIWindow alloc] initWithFrame:CGRectMake(0, 0, 852, 393)];
    window.rootViewController = container;
    window.hidden = NO;
    [container addChildViewController:child];
    child.view.frame = container.view.bounds;
    [container.view addSubview:child.view];
    [child didMoveToParentViewController:container];
    [container.view layoutIfNeeded];

    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:@"Quick Menu"
                                                                   message:nil
                                                            preferredStyle:UIAlertControllerStyleActionSheet];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Voltar" style:UIAlertActionStyleCancel handler:nil]];
    [child presentPausedController:sheet];

    XCTAssertNotEqual(sheet.presentationController.delegate, (id<UIAdaptivePresentationControllerDelegate>)child);
    XCTAssertTrue([[child valueForKey:@"menuPaused"] boolValue]);
    XCTAssertTrue(child.isPaused);

    XCTestExpectation *settled = [self expectationWithDescription:@"parent container keeps menu pause"];
    dispatch_async(dispatch_get_main_queue(), ^{
        XCTAssertEqual(sheet.presentingViewController, container);
        XCTAssertTrue([[child valueForKey:@"menuPaused"] boolValue]);
        XCTAssertTrue(child.isPaused);
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(0.6 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
            XCTAssertTrue([[child valueForKey:@"menuPaused"] boolValue]);
            XCTAssertTrue(child.isPaused);
            [child setValue:@NO forKey:@"gameLoaded"];
            [child stopCore];
            [container dismissViewControllerAnimated:NO completion:nil];
            window.hidden = YES;
            window.rootViewController = nil;
            [settled fulfill];
        });
    });
    [self waitForExpectations:@[settled] timeout:5];
}
@end
