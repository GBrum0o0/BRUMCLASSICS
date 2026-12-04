#include "RetroAchievementsRuntime.hpp"
#include "rc_consoles.h"

#include <chrono>
#include <condition_variable>
#include <cstring>
#include <iostream>
#include <stdexcept>
#include <thread>
#include <vector>

namespace brum {
struct RetroAchievementsRuntimeTestAccess {
    static void hook(RetroAchievementsRuntime &runtime, std::function<void(const char *)> fn) {
        runtime.testHook_ = std::move(fn);
    }
#ifndef BRUM_RA_BASELINE
    static void setClock(RetroAchievementsRuntime &runtime, rc_get_time_millisecs_func_t fn) {
        rc_client_set_get_time_millisecs_function(runtime.client_, fn);
    }
    static std::function<bool()> retiredClientProbe(RetroAchievementsRuntime &runtime) {
        auto life = runtime.lifetime_;
        return [life] { std::lock_guard<std::recursive_mutex> lock(life->mutex); return life->retiredClient != nullptr; };
    }
#endif
};
}

namespace {
using namespace std::chrono_literals;
void check(bool value, const char *message) {
    if (!value) throw std::runtime_error(message);
}

struct Signal {
    std::mutex mutex;
    std::condition_variable cv;
    bool value = false;
    void set() { std::lock_guard<std::mutex> lock(mutex); value = true; cv.notify_all(); }
    void wait() {
        std::unique_lock<std::mutex> lock(mutex);
        if (!cv.wait_for(lock, 5s, [&] { return value; })) {
            std::cerr << "FAIL: synchronization deadline\n" << std::flush;
            std::quick_exit(2);
        }
    }
};

std::string param(const std::string &body, const std::string &key) {
    const auto pos = body.find(key + "=");
    if (pos == std::string::npos) return {};
    const auto start = pos + key.size() + 1;
    return body.substr(start, body.find('&', start) - start);
}

struct Fixture {
    std::vector<uint8_t> rom = std::vector<uint8_t>(32768, 0);
    std::vector<uint8_t> ram = std::vector<uint8_t>(65536, 0);
    retro_memory_descriptor descriptor{};
    retro_memory_map map{};
    brum::RetroAchievementsCallbacks callbacks;
    brum::RetroAchievementsCallbacks::HttpDoneFn award;
    std::vector<brum::RetroAchievementsCallbacks::HttpDoneFn> queuedAwards;
    bool allowConcurrentAwards = false;
    std::vector<brum::ConfirmedAchievementUnlock> unlocks;
    Fixture() {
        std::memcpy(rom.data() + 0x134, "BRUM RA TEST", 12);
        descriptor.flags = RETRO_MEMDESC_SYSTEM_RAM;
        descriptor.ptr = ram.data(); descriptor.start = 0xC000; descriptor.len = 0x4000;
        map = {&descriptor, 1};
        callbacks.onConfirmedUnlock = [&](const auto &unlock) { unlocks.push_back(unlock); };
        callbacks.httpPost = [&](const std::string &url, const std::string &body, const std::string &, auto done) {
            const auto request = param(body.empty() ? url : body, "r");
            if (request == "login2") {
                done(200, R"({"Success":true,"User":"fixture","Token":"synthetic-token"})");
            } else if (request == "gameid") {
                done(200, R"({"Success":true,"GameID":777})");
            } else if (request == "achievementsets") {
                done(200, R"({"Success":true,"GameId":777,"Title":"Concurrency Fixture","ConsoleId":4,"ImageIconUrl":"https://example.invalid/icon.png","RichPresenceGameId":777,"RichPresencePatch":"Playing","Sets":[{"AchievementSetId":1,"GameId":777,"Title":"Fixture","Type":"core","ImageIconUrl":"https://example.invalid/icon.png","Achievements":[{"ID":501,"NumAwarded":1,"NumAwardedHardcore":1,"Title":"First Step","Description":"RAM condition","Points":10,"Author":"fixture","Modified":1700000000,"Created":1700000000,"BadgeName":"00501","Flags":3,"MemAddr":"0xHC010=7","Rarity":50.0,"RarityHardcore":25.0,"Type":"progression"}],"Leaderboards":[]}]})");
            } else if (request == "awardachievement") {
                if (award && allowConcurrentAwards) { queuedAwards.push_back(std::move(done)); return; }
                check(!award, "Only one award request may be outstanding");
                award = std::move(done);
            } else {
                done(200, R"({"Success":true,"HardcoreUnlocks":[],"Unlocks":[],"ServerNow":1700000000})");
            }
        };
    }
    void start(brum::RetroAchievementsRuntime &runtime) {
        runtime.loginWithToken("fixture", "synthetic-token");
        runtime.startGame(RC_CONSOLE_GAMEBOY, "", rom.data(), rom.size(), &map);
        check(runtime.status().state == "active", "Fixture must load real rcheevos game");
        runtime.doFrame();
        ram[0x10] = 7;
        runtime.doFrame();
        check(bool(award) && unlocks.empty(), "Trigger must wait for server confirmation");
    }
    void confirm() {
        auto done = std::move(award);
        check(bool(done), "Expected pending award completion");
        done(200, R"({"Success":true,"AchievementID":501,"Score":100,"SoftcoreScore":60,"AchievementsRemaining":0})");
    }
};

void concurrentAward() {
    Fixture fixture;
    brum::RetroAchievementsRuntime runtime(fixture.callbacks);
    fixture.start(runtime);
    Signal awardPaused, allowAward, readPaused, allowRead, collision, summary;
    bool gateBlocked = false;
    brum::RetroAchievementsRuntimeTestAccess::hook(runtime, [&](const char *point) {
        if (!std::strcmp(point, "award_before_runtime")) { awardPaused.set(); allowAward.wait(); }
        if (!std::strcmp(point, "read_before_runtime")) { readPaused.set(); collision.set(); allowRead.wait(); }
        if (!std::strcmp(point, "gate_blocked")) { gateBlocked = true; collision.set(); }
        if (!std::strcmp(point, "summary_before_client")) summary.set();
    });
    std::thread completion([&] { fixture.confirm(); });
    awardPaused.wait(); // official HTTP callback finished; BRUM credit has not acquired R yet
    std::thread frame([&] { runtime.doFrame(); });
    collision.wait();
    if (gateBlocked) {
        std::cout << "PHASE gate serialized frame behind HTTP completion\n" << std::flush;
        allowAward.set();
        readPaused.wait();
        allowRead.set();
    } else {
        std::cout << "PHASE frame holds actual rcheevos S; HTTP proceeding to summary\n" << std::flush;
        allowAward.set();
        summary.wait();
        std::cout << "PHASE HTTP holds runtime R before actual rcheevos summary; releasing frame (ABBA)\n" << std::flush;
        allowRead.set();
    }
    completion.join(); frame.join();
    brum::RetroAchievementsRuntimeTestAccess::hook(runtime, {});
    check(fixture.unlocks.size() == 1, "Exactly one confirmed unlock");
    check(fixture.unlocks[0].eventId == "ra:777:501" && fixture.unlocks[0].points == 10, "Confirmed identity/points");
    check(runtime.status().unlockedCount == 1, "Summary reflects award");
    runtime.doFrame();
    std::cout << "PASS concurrent-award\n";
}

void lateCompletion(bool destroy) {
    Fixture fixture;
    auto runtime = std::make_unique<brum::RetroAchievementsRuntime>(fixture.callbacks);
    fixture.start(*runtime);
#ifndef BRUM_RA_BASELINE
    auto retired = brum::RetroAchievementsRuntimeTestAccess::retiredClientProbe(*runtime);
#endif
    if (destroy) runtime.reset(); else runtime->unloadGame();
#ifndef BRUM_RA_BASELINE
    if (destroy) check(retired(), "Pending transport must retain the vendor client without host userdata");
#endif
    fixture.confirm();
#ifndef BRUM_RA_BASELINE
    if (destroy) check(!retired(), "Final completion must release the retired vendor client");
#endif
    check(fixture.unlocks.empty(), "Completion after unload/destroy must not credit");
    if (runtime) check(runtime->status().state == "disabled" && !runtime->isMemoryReady(), "Unloaded state preserved");
    std::cout << "PASS " << (destroy ? "late-destroy" : "late-unload") << "\n";
}

void inFlightStop(bool destroy) {
    Fixture fixture;
    auto runtime = std::make_unique<brum::RetroAchievementsRuntime>(fixture.callbacks);
    fixture.start(*runtime);
    Signal entered, release, attempted;
    brum::RetroAchievementsRuntimeTestAccess::hook(*runtime, [&](const char *point) {
        if (!std::strcmp(point, "award_before_runtime")) { entered.set(); release.wait(); }
        if (!std::strcmp(point, "gate_blocked")) attempted.set();
    });
    std::thread completion([&] { fixture.confirm(); });
    entered.wait();
    std::thread stop([&] {
        if (destroy) runtime.reset(); else runtime->unloadGame();
    });
    attempted.wait();
    release.set();
    completion.join(); stop.join();
    // Credit linearizes before stop because the completion already entered the operation gate.
    check(fixture.unlocks.size() <= 1, "Stop must never duplicate credit");
    if (runtime) check(runtime->status().state == "disabled", "Concurrent unload completes");
    std::cout << "PASS " << (destroy ? "inflight-destroy" : "inflight-unload") << "\n";
}

#ifndef BRUM_RA_BASELINE
void observerLifecycle(bool destroy) {
    Fixture fixture;
    std::unique_ptr<brum::RetroAchievementsRuntime> runtime;
    fixture.callbacks.onStatusChanged = [&](const auto &) { if (runtime) (void)runtime->status(); };
    fixture.callbacks.onConfirmedUnlock = [&](const auto &unlock) {
        fixture.unlocks.push_back(unlock);
        if (destroy) runtime.reset();
        else { (void)runtime->status(); runtime->reset(); throw std::runtime_error("observer failure"); }
    };
    runtime = std::make_unique<brum::RetroAchievementsRuntime>(fixture.callbacks);
    fixture.start(*runtime); fixture.confirm();
    check(fixture.unlocks.size() == 1, "Observer receives exactly one real confirmed unlock");
    if (destroy) check(!runtime, "Observer may destroy runtime outside vendor call stack");
    else { runtime->doFrame(); runtime->unloadGame(); }
    std::cout << "PASS " << (destroy ? "observer-destroy" : "observer-throw-reenter") << "\n";
}

void repeatedCompletion() {
    Fixture fixture;
    brum::RetroAchievementsRuntime runtime(fixture.callbacks); fixture.start(runtime);
    auto done = fixture.award;
    fixture.confirm();
    done(200, R"({"Success":true,"AchievementID":501,"Score":100,"SoftcoreScore":60,"AchievementsRemaining":0})");
    check(fixture.unlocks.size() == 1, "Repeated transport completion must not duplicate or reuse vendor request data");
    runtime.doFrame();
    std::cout << "PASS repeated-completion\n";
}

void transportException() {
    brum::RetroAchievementsCallbacks callbacks;
    callbacks.httpPost = [](const auto &, const auto &, const auto &, auto) { throw std::runtime_error("transport failure"); };
    brum::RetroAchievementsRuntime runtime(callbacks);
    runtime.loginWithToken("fixture", "synthetic-token");
    check(runtime.status().state == "error", "Transport exception must become an ordinary failed request, not escape C ABI");
    std::cout << "PASS transport-exception\n";
}

rc_clock_t fixtureNow = 1000;
rc_clock_t RC_CCONV fixtureClock(const rc_client_t *) { return fixtureNow; }

void oldSessionResponse(bool retry) {
    Fixture fixture;
    brum::RetroAchievementsRuntime runtime(fixture.callbacks);
    brum::RetroAchievementsRuntimeTestAccess::setClock(runtime, fixtureClock);
    fixture.start(runtime);
    auto previous = std::move(fixture.award);
    runtime.unloadGame();
    fixture.ram[0x10] = 0;
    fixture.start(runtime);
    fixture.allowConcurrentAwards = true;
    if (!retry) {
        previous(401, R"({"Success":false,"Error":"Old session rejected"})");
    } else {
        previous(503, "");
        check(fixture.queuedAwards.size() == 1, "Old request must retry immediately through real vendor");
        auto immediate = std::move(fixture.queuedAwards.back()); fixture.queuedAwards.pop_back();
        immediate(503, "");
        check(fixture.queuedAwards.empty(), "Second retry must be scheduled, not immediate");
        fixtureNow = 3000; runtime.idle();
        check(fixture.queuedAwards.size() == 1, "Scheduled retry must execute through the real client clock");
        auto scheduled = std::move(fixture.queuedAwards.back()); fixture.queuedAwards.pop_back();
        scheduled(200, R"({"Success":true,"AchievementID":501,"Score":100,"SoftcoreScore":60,"AchievementsRemaining":0})");
    }
    check(fixture.unlocks.empty(), "An old reply must not confirm the new session trigger");
    fixture.confirm();
    check(fixture.unlocks.size() == 1 && fixture.unlocks[0].achievementId == 501,
          "The new session confirmation must still deliver exactly one unlock");
    runtime.doFrame(); runtime.unloadGame();
    std::cout << "PASS " << (retry ? "old-session-retry" : "old-session-error") << "\n";
}
#endif
}

int main(int argc, char **argv) {
    try {
        const std::string mode = argc > 1 ? argv[1] : "award";
        if (mode == "award") concurrentAward();
        else if (mode == "late-destroy") lateCompletion(true);
        else if (mode == "late-unload") lateCompletion(false);
        else if (mode == "inflight-destroy") inFlightStop(true);
        else if (mode == "inflight-unload") inFlightStop(false);
#ifndef BRUM_RA_BASELINE
        else if (mode == "observer-destroy") observerLifecycle(true);
        else if (mode == "observer-throw") observerLifecycle(false);
        else if (mode == "repeated") repeatedCompletion();
        else if (mode == "transport-throw") transportException();
        else if (mode == "old-error") oldSessionResponse(false);
        else if (mode == "old-retry") oldSessionResponse(true);
#endif
        else throw std::runtime_error("Unknown test mode");
        return 0;
    } catch (const std::exception &error) {
        std::cerr << "FAIL: " << error.what() << "\n";
        return 1;
    }
}
