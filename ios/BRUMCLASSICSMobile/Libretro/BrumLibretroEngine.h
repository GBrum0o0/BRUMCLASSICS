#import <UIKit/UIKit.h>
#import "BrumBackend.h"

NS_ASSUME_NONNULL_BEGIN

extern NSString *const BrumRetroAchievementsGameIdentifiedNotification;
extern NSString *const BrumRetroAchievementsUnlockedNotification;

@interface BrumRetroAchievementsHashBridge : NSObject

+ (uint32_t)consoleIDForSystemID:(NSString *)systemID
    NS_SWIFT_NAME(consoleID(forSystemID:));
+ (nullable NSString *)computeHashForFileAtPath:(NSString *)filePath
                                      systemID:(NSString *)systemID
                                  errorMessage:(NSString * _Nullable * _Nullable)errorMessage
    NS_SWIFT_NAME(computeHash(forFileAtPath:systemID:errorMessage:));
+ (nullable NSString *)computeHashForData:(NSData *)data
                                 filename:(NSString *)filename
                                 systemID:(NSString *)systemID
                             errorMessage:(NSString * _Nullable * _Nullable)errorMessage
    NS_SWIFT_NAME(computeHash(for:filename:systemID:errorMessage:));

@end

typedef void (^BrumEmulatorExitHandler)(void);
typedef void (^BrumEmulatorReadyHandler)(void);

@interface BrumLibretroViewController : UIViewController <BrumBackendSession>

- (instancetype)initWithROMURL:(NSURL *)romURL
                         title:(NSString *)title
               canonicalGameID:(NSString *)canonicalGameID
                      systemID:(NSString *)systemID
                 contentSHA256:(NSString *)contentSHA256
                        coreID:(NSString *)coreID
                    coreVersion:(NSString *)coreVersion
                coreDisplayName:(NSString *)coreDisplayName
                coreLibraryName:(NSString *)coreLibraryName
        retroAchievementsGameID:(NSInteger)retroAchievementsGameID
                saveIdentifier:(NSString *)saveIdentifier
            legacySaveBasename:(NSString *)legacySaveBasename
                       onReady:(BrumEmulatorReadyHandler)onReady
                        onExit:(BrumEmulatorExitHandler)onExit NS_DESIGNATED_INITIALIZER;

@property(nonatomic, readonly) NSString *diagnosticsReport;
@property(nonatomic) NSInteger virtualPadPort;
@property(nonatomic, copy, nullable) NSDictionary<NSString *, NSString *> *initialCoreVariables;
@property(nonatomic) BOOL integerScalingEnabled;
@property(nonatomic, copy) NSString *videoFilterMode;

// PSP's cooperative extension drains rendering on its original thread, then
// flushes local saves off main. Older cores retain synchronous safe teardown.
// Completion returns on main after teardown; duplicate callers join that stop.
- (void)stopCoreWithCompletion:(nullable dispatch_block_t)completion;

- (instancetype)initWithNibName:(nullable NSString *)nibNameOrNil
                          bundle:(nullable NSBundle *)nibBundleOrNil NS_UNAVAILABLE;
- (instancetype)initWithCoder:(NSCoder *)coder NS_UNAVAILABLE;

@end

NS_ASSUME_NONNULL_END
