#import <XCTest/XCTest.h>
#import <OpenGLES/EAGL.h>
#import "../BRUMCLASSICSMobile/Libretro/BrumLibretroEngine.h"
#include <atomic>

@interface BrumLibretroViewController (NativeStopTestHooks)
- (BOOL)prepareDirectories:(NSError **)error;
- (void)finishCoreTeardown;
- (void)destroyHardware;
- (void)closeEmulator;
- (BOOL)stepPspCoreStop;
@end

@interface BrumNativeContextStopProbe : BrumLibretroViewController
@property(nonatomic, weak) EAGLContext *expectedContext;
@property(nonatomic) BOOL contextSurvivedSurfaceDestruction;
@end

@implementation BrumNativeContextStopProbe
- (BOOL)prepareDirectories:(NSError **)error { (void)error; return YES; }
- (void)destroyHardware {
    @autoreleasepool { [super destroyHardware]; }
    self.contextSurvivedSurfaceDestruction = self.expectedContext != nil;
}
@end

// Exercises the real stop dispatcher/completion path with a gated native drain.
// No ROM/core is loaded, and no application save directory is accessed.
@interface BrumNativeStopProbe : BrumLibretroViewController {
@public
    std::atomic<unsigned> nativeCalls;
    std::atomic<bool> nativeFinished;
    std::atomic<bool> teardownOnMain;
    unsigned stopSteps;
}
@property(nonatomic, strong) dispatch_semaphore_t teardownGate;
@end

@implementation BrumNativeStopProbe
- (BOOL)prepareDirectories:(NSError **)error { (void)error; return YES; }
- (BOOL)stepPspCoreStop {
    NSAssert(NSThread.isMainThread, @"Render queue must drain on main");
    return ++stopSteps >= 3;
}
- (void)finishCoreTeardown {
    nativeCalls.fetch_add(1);
    teardownOnMain.store(NSThread.isMainThread);
    dispatch_semaphore_wait(self.teardownGate, dispatch_time(DISPATCH_TIME_NOW, 5 * NSEC_PER_SEC));
    [super finishCoreTeardown];
    nativeFinished.store(true);
}
@end

@interface BrumNativeStopTests : XCTestCase
@end

@implementation BrumNativeStopTests
- (void)testEAGLRemainsRetainedAfterFrontendSurfacesAreDestroyed {
    XCTAssertTrue(NSThread.isMainThread);
    XCTestExpectation *finished = [self expectationWithDescription:@"context teardown finished"];
    BrumNativeContextStopProbe *probe = [[BrumNativeContextStopProbe alloc]
        initWithROMURL:[NSURL fileURLWithPath:@"/unused-context-stop-probe.brumtest"]
        title:@"context-stop-probe" canonicalGameID:@"context-stop-probe" systemID:@"psp"
        contentSHA256:@"context-stop-probe" coreID:@"context-stop-probe" coreVersion:@"1"
        coreDisplayName:@"context-stop-probe" coreLibraryName:@"unused"
        retroAchievementsGameID:0 saveIdentifier:@"context-stop-probe"
        legacySaveBasename:@"context-stop-probe" onReady:^{} onExit:^{}];
    @autoreleasepool {
        EAGLContext *context = [[EAGLContext alloc] initWithAPI:kEAGLRenderingAPIOpenGLES3];
        XCTAssertNotNil(context);
        probe.expectedContext = context;
        // Populate the native context without loading a ROM, core or view.
        [probe setValue:context forKey:@"hardwareContext"];
    }
    [probe stopCoreWithCompletion:^{
        XCTAssertTrue(probe.contextSurvivedSurfaceDestruction);
        XCTAssertNil(EAGLContext.currentContext);
        [finished fulfill];
    }];
    [self waitForExpectations:@[finished] timeout:10];
}

- (void)testPSPExitRetainsSessionAndWaitsForNativeDrainWithoutBlockingMain {
    XCTAssertTrue(NSThread.isMainThread);
    XCTestExpectation *responsive = [self expectationWithDescription:@"main queue remains responsive"];
    XCTestExpectation *exited = [self expectationWithDescription:@"exit after local teardown"];
    XCTestExpectation *joined = [self expectationWithDescription:@"second stop joins teardown"];
    dispatch_semaphore_t gate = dispatch_semaphore_create(0);
    __block unsigned exitCount = 0;
    __block __weak BrumNativeStopProbe *weakProbe = nil;
    BrumNativeStopProbe *probe = [[BrumNativeStopProbe alloc]
        initWithROMURL:[NSURL fileURLWithPath:@"/unused-native-stop-probe.brumtest"]
        title:@"stop-probe" canonicalGameID:@"native-stop-probe" systemID:@"psp"
        contentSHA256:@"native-stop-probe" coreID:@"native-stop-probe" coreVersion:@"1"
        coreDisplayName:@"native-stop-probe" coreLibraryName:@"unused"
        retroAchievementsGameID:0 saveIdentifier:@"native-stop-probe"
        legacySaveBasename:@"native-stop-probe" onReady:^{} onExit:^{
            BrumNativeStopProbe *strongProbe = weakProbe;
            XCTAssertTrue(NSThread.isMainThread);
            XCTAssertNotNil(strongProbe);
            if (strongProbe) {
                XCTAssertTrue(strongProbe->nativeFinished.load());
                XCTAssertFalse(strongProbe->teardownOnMain.load());
            }
            ++exitCount;
            [exited fulfill];
        }];
    probe.teardownGate = gate;
    weakProbe = probe;
    [probe closeEmulator];
    [probe closeEmulator];
    [probe stopCoreWithCompletion:^{
        BrumNativeStopProbe *strongProbe = weakProbe;
        XCTAssertTrue(NSThread.isMainThread);
        XCTAssertNotNil(strongProbe);
        if (strongProbe) XCTAssertEqual(strongProbe->nativeCalls.load(), 1u);
        XCTAssertEqual(exitCount, 1u);
        [joined fulfill];
    }];
    probe = nil;
    dispatch_async(dispatch_get_main_queue(), ^{
        XCTAssertNotNil(weakProbe);
        XCTAssertEqual(exitCount, 0u);
        [responsive fulfill];
        dispatch_semaphore_signal(gate);
    });
    [self waitForExpectations:@[responsive, exited, joined] timeout:10];
    XCTAssertEqual(exitCount, 1u);
}
@end
