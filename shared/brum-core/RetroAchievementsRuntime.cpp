#include "RetroAchievementsRuntime.hpp"

#include "rc_api_runtime.h"
#include "rc_consoles.h"
#include "rc_hash.h"

#include <chrono>
#include <cstdio>
#include <cstring>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#endif

namespace brum {
namespace {

thread_local RetroAchievementsCallbacks::CoreMemoryFn *tl_memoryInfoFn = nullptr;

std::string buildBadgeUrl(const rc_client_achievement_t *achievement) {
    if (!achievement) return {};
    if (achievement->badge_url && achievement->badge_url[0] != '\0') {
        return achievement->badge_url;
    }
    char buffer[256] = {};
    if (rc_client_achievement_get_image_url(achievement, RC_CLIENT_ACHIEVEMENT_STATE_UNLOCKED, buffer, sizeof(buffer)) == RC_OK) {
        return buffer;
    }
    return {};
}

bool containsQueryParam(const std::string &haystack, const char *needle) {
    return haystack.find(needle) != std::string::npos;
}

bool isTerminalAwardResponse(const rc_api_server_response_t &response) {
    rc_api_award_achievement_response_t parsed{};
    const int result = rc_api_process_award_achievement_server_response(&parsed, &response);
    // This matches the pinned official callback's success/permanent-error branches.
    // Retry policy comes from the vendor helper rather than a second status-code list.
    const bool terminal = (result == RC_OK && parsed.response.succeeded) ||
        (parsed.response.error_message && !brum_rc_client_response_is_retryable(&response));
    rc_api_destroy_award_achievement_response(&parsed);
    return terminal;
}

#ifdef _WIN32
void *RC_CCONV winOpenFile(const char *path_utf8) {
    if (!path_utf8 || !path_utf8[0]) return nullptr;
    int needed = MultiByteToWideChar(CP_UTF8, 0, path_utf8, -1, nullptr, 0);
    if (needed <= 0) return nullptr;
    std::wstring wide(static_cast<size_t>(needed), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, path_utf8, -1, &wide[0], needed);
    FILE *f = nullptr;
    if (_wfopen_s(&f, wide.c_str(), L"rb") != 0) return nullptr;
    return f;
}

void RC_CCONV winSeekFile(void *file_handle, int64_t offset, int origin) {
    if (file_handle) _fseeki64(static_cast<FILE *>(file_handle), offset, origin);
}

int64_t RC_CCONV winTellFile(void *file_handle) {
    return file_handle ? _ftelli64(static_cast<FILE *>(file_handle)) : 0;
}

size_t RC_CCONV winReadFile(void *file_handle, void *buffer, size_t requested_bytes) {
    return (file_handle && buffer) ? std::fread(buffer, 1, requested_bytes, static_cast<FILE *>(file_handle)) : 0;
}

void RC_CCONV winCloseFile(void *file_handle) {
    if (file_handle) std::fclose(static_cast<FILE *>(file_handle));
}
#endif

} // namespace

RetroAchievementsRuntime::Operation::Operation(std::shared_ptr<LifetimeGuard> life, RetroAchievementsRuntime *owner)
    : life_(std::move(life)), lock_(life_->mutex, std::defer_lock) {
#ifdef BRUM_RA_TESTING
    if (!lock_.try_lock()) {
        if (owner) owner->testPoint("gate_blocked");
        lock_.lock();
    }
#else
    (void)owner;
    lock_.lock();
#endif
    ++life_->depth;
}

RetroAchievementsRuntime::Operation::~Operation() noexcept {
    if (--life_->depth != 0 || life_->dispatching || !life_->alive) return;
    life_->dispatching = true;
    lock_.unlock();
    // Notifications own their data and callbacks, never this or vendor pointers. A callback
    // may reenter or destroy the runtime. Reentrant operations append to this same FIFO.
    try {
        for (;;) {
            std::function<void()> notification;
            {
                std::lock_guard<std::recursive_mutex> gate(life_->mutex);
                if (!life_->alive || life_->notifications.empty()) {
                    life_->dispatching = false;
                    return;
                }
                notification = std::move(life_->notifications.front());
                life_->notifications.pop_front();
            }
            // Host observers must never throw across a vendor C callback or a
            // destructor. Continue draining independent notifications if one fails.
            try { notification(); } catch (...) {}
        }
    } catch (...) {
        std::lock_guard<std::recursive_mutex> gate(life_->mutex);
        life_->dispatching = false;
        // Mutex/system failures must not propagate from an operation destructor.
    }
}

RetroAchievementsRuntime::RetroAchievementsRuntime(RetroAchievementsCallbacks callbacks)
    : callbacks_(std::move(callbacks)),
      lifetime_(std::make_shared<LifetimeGuard>()) {
    std::memset(&regions_, 0, sizeof(regions_));
    client_ = rc_client_create(readMemoryBridge, serverCallBridge);
    if (client_) {
        rc_client_set_userdata(client_, this);
        rc_client_set_hardcore_enabled(client_, 0); // Softcore default until validated & audited.
        rc_client_set_event_handler(client_, eventHandlerBridge);
        rc_client_set_get_time_millisecs_function(client_, timeMillisBridge);
        rc_client_enable_logging(client_, RC_CLIENT_LOG_LEVEL_WARN, logMessageBridge);
#ifdef _WIN32
        rc_hash_callbacks_t hashCallbacks;
        std::memset(&hashCallbacks, 0, sizeof(hashCallbacks));
        hashCallbacks.filereader.open = winOpenFile;
        hashCallbacks.filereader.seek = winSeekFile;
        hashCallbacks.filereader.tell = winTellFile;
        hashCallbacks.filereader.read = winReadFile;
        hashCallbacks.filereader.close = winCloseFile;
        rc_client_set_hash_callbacks(client_, &hashCallbacks);
#endif
    }
}

RetroAchievementsRuntime::~RetroAchievementsRuntime() {
    // Same outer gate as frames and completions; never wait on it while holding mutex_.
    Operation operation(lifetime_, this);
    lifetime_->alive = false;
    lifetime_->notifications.clear();
    rc_client_t *toDestroy = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        toDestroy = client_;
        client_ = nullptr;
        memoryReady_ = false;
        if (hasMemoryRegions_) {
            rc_libretro_memory_destroy(&regions_);
            hasMemoryRegions_ = false;
        }
    }
    if (toDestroy) {
        rc_client_set_userdata(toDestroy, nullptr);
        rc_client_unload_game(toDestroy);
        if (lifetime_->pendingRequests) {
            // Vendor request contexts can still reference the client. Keep only
            // that client alive (with no host userdata) until completions clean up.
            lifetime_->retiredClient = toDestroy;
        } else {
            rc_client_destroy(toDestroy);
        }
    }
}

void RetroAchievementsRuntime::setHost(const std::string &hostname) {
    Operation operation(lifetime_, this);
    if (client_ && !hostname.empty()) {
        rc_client_set_host(client_, hostname.c_str());
    }
}

void RetroAchievementsRuntime::setHardcoreEnabled(bool enabled) {
    Operation operation(lifetime_, this);
    if (client_) {
        rc_client_set_hardcore_enabled(client_, enabled ? 1 : 0);
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        status_.hardcore = enabled;
    }
}

void RetroAchievementsRuntime::loginWithPassword(const std::string &username, const std::string &password) {
    Operation operation(lifetime_, this);
    RetroAchievementsStatus snapshot;
    rc_client_t *c = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        c = client_;
        if (!c || username.empty() || password.empty()) {
            status_.state = "error";
            status_.message = "Informe usuário e senha RetroAchievements.";
            snapshot = status_;
        } else {
            status_.state = "logging_in";
            status_.username = username;
            status_.message = "Autenticando no RetroAchievements...";
            snapshot = status_;
        }
    }
    notifyStatus(snapshot);
    if (c && !username.empty() && !password.empty()) {
        rc_client_begin_login_with_password(c, username.c_str(), password.c_str(), loginCallbackBridge, this);
    } else if (callbacks_.onLoginCompleted) {
        enqueueNotification([callback = callbacks_.onLoginCompleted, username] {
            callback(false, username, {}, "Informe usuário e senha RetroAchievements.");
        });
    }
}

void RetroAchievementsRuntime::loginWithToken(const std::string &username, const std::string &token) {
    Operation operation(lifetime_, this);
    RetroAchievementsStatus snapshot;
    rc_client_t *c = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        c = client_;
        if (!c || username.empty() || token.empty()) {
            status_.state = "disabled";
            status_.message = "Conta RetroAchievements não configurada.";
            snapshot = status_;
        } else {
            status_.state = "logging_in";
            status_.username = username;
            status_.token = token;
            status_.message = "Validando sessão RetroAchievements...";
            snapshot = status_;
        }
    }
    notifyStatus(snapshot);
    if (c && !username.empty() && !token.empty()) {
        rc_client_begin_login_with_token(c, username.c_str(), token.c_str(), loginCallbackBridge, this);
    }
}

void RetroAchievementsRuntime::configureMemoryMap(const struct retro_memory_map *mmap, uint32_t consoleId) {
    Operation operation(lifetime_, this);
    std::lock_guard<std::recursive_mutex> lock(mutex_);
    if (hasMemoryRegions_) {
        rc_libretro_memory_destroy(&regions_);
        hasMemoryRegions_ = false;
    }
    memoryReady_ = false;
    status_.memoryReady = false;
    if (consoleId == RC_CONSOLE_UNKNOWN || consoleId == RC_CONSOLE_NINTENDO_3DS) {
        return;
    }
    const struct retro_memory_map *effectiveMap = (mmap && mmap->num_descriptors > 0 && mmap->descriptors) ? mmap : nullptr;
    tl_memoryInfoFn = callbacks_.getCoreMemory ? &callbacks_.getCoreMemory : nullptr;
    int valid = rc_libretro_memory_init(
        &regions_,
        effectiveMap,
        callbacks_.getCoreMemory ? memoryInfoTrampoline : nullptr,
        consoleId);
    tl_memoryInfoFn = nullptr;
    hasMemoryRegions_ = true;
    memoryReady_ = valid != 0;
    status_.memoryReady = memoryReady_;
}

void RetroAchievementsRuntime::startGame(uint32_t consoleId,
                                         const std::string &filePath,
                                         const uint8_t *romData,
                                         size_t romSize,
                                         const struct retro_memory_map *mmap,
                                         bool deferMemoryInit) {
    Operation operation(lifetime_, this);
    ++sessionEpoch_;
    RetroAchievementsStatus snapshot;
    rc_client_t *c = nullptr;
    bool unsupported = (consoleId == RC_CONSOLE_UNKNOWN || consoleId == RC_CONSOLE_NINTENDO_3DS);
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        c = client_;
        triggeredPending_.clear();
        awardedConfirmed_.clear();
        pendingConsoleId_ = consoleId;
        pendingFilePath_ = filePath;
        status_.consoleId = consoleId;
        status_.gameId = 0;
        status_.gameTitle.clear();
        status_.hash.clear();
        status_.richPresence.clear();
        status_.unlockedCount = 0;
        status_.totalAchievements = 0;
        status_.disconnected = false;

        if (unsupported) {
            memoryReady_ = false;
            status_.memoryReady = false;
            status_.state = "unsupported";
            status_.message = (consoleId == RC_CONSOLE_NINTENDO_3DS)
                ? "RetroAchievements não possui suporte oficial ativo para Nintendo 3DS neste runtime."
                : "Sistema sem identificação oficial RetroAchievements.";
            snapshot = status_;
        } else if (!c || status_.username.empty() || status_.token.empty()) {
            memoryReady_ = false;
            status_.memoryReady = false;
            status_.state = "disabled";
            status_.message = "Entre com usuário e senha RetroAchievements em Configurações → CLASSICS para ativar conquistas.";
            snapshot = status_;
            unsupported = true;
        } else {
            if (deferMemoryInit) {
                memoryReady_ = false;
                status_.memoryReady = false;
            } else {
                // Initialize below, outside the status lock (the operation gate stays held).
            }
            status_.state = "identifying";
            status_.message = "Identificando hash oficial da mídia no RetroAchievements...";
            snapshot = status_;
        }
    }
    if (!unsupported && !deferMemoryInit) {
        configureMemoryMap(mmap, consoleId);
        snapshot = status();
    }
    notifyStatus(snapshot);
    if (!unsupported && c) {
        rc_client_set_allow_background_memory_reads(c, deferMemoryInit ? 0 : 1);
        const char *pathArg = filePath.empty() ? nullptr : filePath.c_str();
        rc_client_begin_identify_and_load_game(c, consoleId, pathArg, romData, romSize, loadGameCallbackBridge, this);
    }
}

void RetroAchievementsRuntime::doFrame() {
    Operation operation(lifetime_, this);
    rc_client_t *c = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        if (!client_ || !memoryReady_ || (status_.state != "active" && status_.state != "identifying")) return;
        c = client_;
    }
    rc_client_do_frame(c);
}

void RetroAchievementsRuntime::idle() {
    Operation operation(lifetime_, this);
    rc_client_t *c = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        if (!client_ || !memoryReady_ || (status_.state != "active" && status_.state != "identifying")) return;
        c = client_;
    }
    rc_client_idle(c);
}

void RetroAchievementsRuntime::reset() {
    Operation operation(lifetime_, this);
    rc_client_t *c = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        c = client_;
    }
    if (c) rc_client_reset(c);
}

void RetroAchievementsRuntime::unloadGame() {
    Operation operation(lifetime_, this);
    ++sessionEpoch_;
    rc_client_t *c = nullptr;
    RetroAchievementsStatus snapshot;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        c = client_;
        triggeredPending_.clear();
        awardedConfirmed_.clear();
        memoryReady_ = false;
        status_.memoryReady = false;
        if (hasMemoryRegions_) {
            rc_libretro_memory_destroy(&regions_);
            hasMemoryRegions_ = false;
        }
        status_.state = "disabled";
        status_.gameId = 0;
        status_.gameTitle.clear();
        status_.richPresence.clear();
        snapshot = status_;
    }
    if (c) rc_client_unload_game(c);
    notifyStatus(snapshot);
}

bool RetroAchievementsRuntime::isMemoryReady() const {
    std::lock_guard<std::recursive_mutex> lock(mutex_);
    return memoryReady_;
}

RetroAchievementsStatus RetroAchievementsRuntime::status() const {
    std::lock_guard<std::recursive_mutex> lock(mutex_);
    return status_;
}

bool RetroAchievementsRuntime::markExternalEventSeen(const std::string &eventId,
                                                     uint32_t gameId,
                                                     const std::string &achievementId,
                                                     const std::string &title) {
    return deduplicator_.markIfNew(eventId, gameId, achievementId, title);
}

bool RetroAchievementsRuntime::isAwardResponseConfirmed(int httpStatus,
                                                          const std::string &responseBody,
                                                          uint32_t *outAchievementId) {
    if (httpStatus != 200 || responseBody.empty()) {
        return false;
    }
    rc_api_server_response_t serverResponse{};
    serverResponse.body = responseBody.data();
    serverResponse.body_length = responseBody.size();
    serverResponse.http_status_code = httpStatus;

    rc_api_award_achievement_response_t parsed{};
    const int rc = rc_api_process_award_achievement_server_response(&parsed, &serverResponse);
    const bool ok = (rc == RC_OK && parsed.response.succeeded != 0 && parsed.awarded_achievement_id != 0);
    if (ok && outAchievementId) {
        *outAchievementId = parsed.awarded_achievement_id;
    }
    rc_api_destroy_award_achievement_response(&parsed);
    return ok;
}

uint32_t RC_CCONV RetroAchievementsRuntime::readMemoryBridge(uint32_t address, uint8_t *buffer, uint32_t numBytes, rc_client_t *client) {
    auto *self = static_cast<RetroAchievementsRuntime *>(rc_client_get_userdata(client));
    if (!self || !buffer || numBytes == 0) return 0;
#ifdef BRUM_RA_TESTING
    self->testPoint("read_before_runtime");
#endif
    std::lock_guard<std::recursive_mutex> lock(self->mutex_);
    if (!self->hasMemoryRegions_ || !self->memoryReady_) return 0;
    return rc_libretro_memory_read(&self->regions_, address, buffer, numBytes);
}

void RC_CCONV RetroAchievementsRuntime::serverCallBridge(const rc_api_request_t *request,
                                                         rc_client_server_callback_t callback,
                                                         void *callbackData,
                                                         rc_client_t *client) {
    auto *self = static_cast<RetroAchievementsRuntime *>(rc_client_get_userdata(client));
    if (!self || !request || !callback || !self->callbacks_.httpPost) {
        if (callback) {
            rc_api_server_response_t errResp{"", 0, RC_API_SERVER_RESPONSE_CLIENT_ERROR};
            callback(&errResp, callbackData);
        }
        return;
    }

    const std::string url = request->url ? request->url : "";
    const std::string postData = request->post_data ? request->post_data : "";
    const std::string contentType = request->content_type ? request->content_type : "application/x-www-form-urlencoded";
    const bool isAwardRequest = containsQueryParam(url, "r=awardachievement") || containsQueryParam(postData, "r=awardachievement");
    std::shared_ptr<LifetimeGuard> life = self->lifetime_;
    // callbackData identifies one logical vendor award across immediate and scheduled
    // retries. Keep its original epoch until the official callback frees that request.
    const uint64_t epoch = isAwardRequest
        ? self->awardRequestEpochs_.emplace(callbackData, self->sessionEpoch_).first->second
        : self->sessionEpoch_;
    const auto completed = std::make_shared<bool>(false); // protected by life->mutex
    ++life->pendingRequests;

    const RetroAchievementsCallbacks::HttpDoneFn completion = [self, life, epoch, completed, isAwardRequest, callback, callbackData](int httpStatus, const std::string &body) {
        Operation operation(life);
        if (*completed) return;
        *completed = true;
        if (!life->alive) {
            // This is a local cancellation, never a successful unlock. It lets the
            // official callback release its request data without retries or host access.
            static const char cancelled[] = "{\"Success\":false,\"Error\":\"Session ended\"}";
            rc_api_server_response_t response{cancelled, sizeof(cancelled) - 1, 400};
            callback(&response, callbackData);
            if (--life->pendingRequests == 0 && life->retiredClient) {
                rc_client_t *retired = life->retiredClient;
                life->retiredClient = nullptr;
                rc_client_destroy(retired);
            }
            return;
        }

        uint32_t awardedId = 0;
        const bool confirmed = isAwardRequest && isAwardResponseConfirmed(httpStatus, body, &awardedId);

        rc_api_server_response_t serverResponse{};
        serverResponse.body = body.data();
        serverResponse.body_length = body.size();
        serverResponse.http_status_code = (httpStatus > 0 || httpStatus == RC_API_SERVER_RESPONSE_CLIENT_ERROR || httpStatus == RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR)
            ? httpStatus
            : RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR;

        const bool terminalAward = isAwardRequest && isTerminalAwardResponse(serverResponse);
        struct RestoreEpoch {
            std::optional<uint64_t> &target;
            std::optional<uint64_t> previous;
            ~RestoreEpoch() { target = previous; }
        } restoreEpoch{self->awardResponseEpoch_, self->awardResponseEpoch_};
        if (isAwardRequest) self->awardResponseEpoch_ = epoch;
        callback(&serverResponse, callbackData);
        if (terminalAward) self->awardRequestEpochs_.erase(callbackData);
        --life->pendingRequests;

#ifdef BRUM_RA_TESTING
        self->testPoint("award_before_runtime");
#endif
        if (confirmed && awardedId != 0 && epoch == self->sessionEpoch_) {
            self->handleAwardConfirmed(awardedId);
        }
    };
    try {
        self->callbacks_.httpPost(url, postData, contentType, completion);
    } catch (...) {
        // A transport failure is not a confirmed unlock. Let the official client
        // apply its retry/error policy and release this request exactly once.
        completion(RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR, "");
    }
}

void RC_CCONV RetroAchievementsRuntime::eventHandlerBridge(const rc_client_event_t *event, rc_client_t *client) {
    auto *self = static_cast<RetroAchievementsRuntime *>(rc_client_get_userdata(client));
    if (self && event) self->handleEvent(event);
}

rc_clock_t RC_CCONV RetroAchievementsRuntime::timeMillisBridge(const rc_client_t *) {
    return static_cast<rc_clock_t>(
        std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now().time_since_epoch())
            .count());
}

void RC_CCONV RetroAchievementsRuntime::logMessageBridge(const char *, const rc_client_t *) {}

void RC_CCONV RetroAchievementsRuntime::loginCallbackBridge(int result, const char *errorMessage, rc_client_t *client, void *) {
    auto *self = static_cast<RetroAchievementsRuntime *>(rc_client_get_userdata(client));
    if (self) self->handleLoginResult(result, errorMessage);
}

void RC_CCONV RetroAchievementsRuntime::loadGameCallbackBridge(int result, const char *errorMessage, rc_client_t *client, void *) {
    auto *self = static_cast<RetroAchievementsRuntime *>(rc_client_get_userdata(client));
    if (self) self->handleLoadGameResult(result, errorMessage);
}

void RC_CCONV RetroAchievementsRuntime::memoryInfoTrampoline(uint32_t id, rc_libretro_core_memory_info_t *info) {
    if (!info) return;
    info->data = nullptr;
    info->size = 0;
    if (tl_memoryInfoFn && *tl_memoryInfoFn) {
        void *data = nullptr;
        size_t size = 0;
        (*tl_memoryInfoFn)(id, &data, &size);
        info->data = static_cast<uint8_t *>(data);
        info->size = size;
    }
}

void RetroAchievementsRuntime::handleLoginResult(int result, const char *errorMessage) {
    RetroAchievementsStatus snapshot;
    std::string loggedUser, loggedToken, errText;
    const bool ok = (result == RC_OK);
    // Gate is held by the official callback's outer operation.
    const rc_client_user_t *user = (ok && client_) ? rc_client_get_user_info(client_) : nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        if (ok && client_) {
            if (user) {
                loggedUser = user->username ? user->username : status_.username;
                loggedToken = user->token ? user->token : status_.token;
                status_.username = loggedUser;
                status_.token = loggedToken;
            }
            if (status_.state == "logging_in") {
                status_.state = "disabled";
                status_.message = "Sessão RetroAchievements autenticada.";
            }
        } else {
            errText = (errorMessage && errorMessage[0]) ? errorMessage : rc_error_str(result);
            status_.state = "error";
            status_.message = "Falha no login RetroAchievements: " + errText;
        }
        snapshot = status_;
    }
    notifyStatus(snapshot);
    if (callbacks_.onLoginCompleted) {
        enqueueNotification([callback = callbacks_.onLoginCompleted, ok, loggedUser, loggedToken, errText] {
            callback(ok, loggedUser, loggedToken, errText);
        });
    }
}

void RetroAchievementsRuntime::handleLoadGameResult(int result, const char *errorMessage) {
    RetroAchievementsStatus snapshot;
    const rc_client_game_t *game = (result == RC_OK && client_) ? rc_client_get_game_info(client_) : nullptr;
    const SummarySnapshot summary = game ? captureSummary() : SummarySnapshot{};
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        if (result == RC_OK && client_) {
            if (game && game->id != 0) {
                status_.gameId = game->id;
                status_.gameTitle = game->title ? game->title : "";
                status_.hash = game->hash ? game->hash : "";
                status_.consoleId = game->console_id;
                status_.memoryReady = memoryReady_;
                applySummaryLocked(summary);
                status_.state = "active";
                status_.message = "Conectado · " + std::to_string(status_.unlockedCount) + "/" + std::to_string(status_.totalAchievements) + " conquistas";
            } else {
                status_.state = "unsupported";
                status_.gameId = 0;
                status_.message = "Jogo não reconhecido pelo RetroAchievements para este hash.";
            }
        } else {
            const std::string detail = (errorMessage && errorMessage[0]) ? errorMessage : rc_error_str(result);
            status_.state = "error";
            status_.gameId = 0;
            status_.message = "RetroAchievements: " + detail;
        }
        snapshot = status_;
    }
    notifyStatus(snapshot);
}

void RetroAchievementsRuntime::handleEvent(const rc_client_event_t *event) {
    if (!event) return;
    switch (event->type) {
        case RC_CLIENT_EVENT_ACHIEVEMENT_TRIGGERED: {
            if (!event->achievement) break;
            const uint32_t achId = event->achievement->id;
            const rc_client_game_t *game = client_ ? rc_client_get_game_info(client_) : nullptr;
            const std::string badgeUrl = buildBadgeUrl(event->achievement);
            {
                std::lock_guard<std::recursive_mutex> lock(mutex_);
                ConfirmedAchievementUnlock unlock;
                unlock.gameId = game ? game->id : status_.gameId;
                unlock.achievementId = achId;
                unlock.eventId = "ra:" + std::to_string(unlock.gameId) + ":" + std::to_string(achId);
                unlock.title = event->achievement->title ? event->achievement->title : "";
                unlock.description = event->achievement->description ? event->achievement->description : "";
                unlock.badgeUrl = badgeUrl;
                unlock.gameTitle = (game && game->title) ? game->title : status_.gameTitle;
                unlock.consoleName = rc_console_name(status_.consoleId) ? rc_console_name(status_.consoleId) : "";
                unlock.hash = (game && game->hash) ? game->hash : status_.hash;
                unlock.points = event->achievement->points;
                unlock.hardcore = status_.hardcore;
                triggeredPending_[achId] = std::move(unlock);
            }
            maybeEmitConfirmed(achId);
            break;
        }
        case RC_CLIENT_EVENT_DISCONNECTED: {
            RetroAchievementsStatus snapshot;
            {
                std::lock_guard<std::recursive_mutex> lock(mutex_);
                status_.disconnected = true;
                status_.message = "Envio pendente ao RetroAchievements (sem conexão; tentando reconectar)...";
                snapshot = status_;
            }
            notifyStatus(snapshot);
            break;
        }
        case RC_CLIENT_EVENT_RECONNECTED: {
            RetroAchievementsStatus snapshot;
            const SummarySnapshot summary = captureSummary();
            {
                std::lock_guard<std::recursive_mutex> lock(mutex_);
                status_.disconnected = false;
                applySummaryLocked(summary);
                status_.message = "Reconectado · " + std::to_string(status_.unlockedCount) + "/" + std::to_string(status_.totalAchievements) + " conquistas";
                snapshot = status_;
            }
            notifyStatus(snapshot);
            break;
        }
        case RC_CLIENT_EVENT_SERVER_ERROR: {
            const bool awardError = event->server_error && event->server_error->api &&
                (std::strcmp(event->server_error->api, "award_achievement") == 0 ||
                 std::strcmp(event->server_error->api, "awardachievement") == 0);
            if (awardError && awardResponseEpoch_ && *awardResponseEpoch_ != sessionEpoch_) break;
            RetroAchievementsStatus snapshot;
            {
                std::lock_guard<std::recursive_mutex> lock(mutex_);
                if (event->server_error && event->server_error->api &&
                    (std::strcmp(event->server_error->api, "award_achievement") == 0 ||
                     std::strcmp(event->server_error->api, "awardachievement") == 0) &&
                    event->server_error->related_id != 0) {
                    triggeredPending_.erase(event->server_error->related_id);
                    awardedConfirmed_.erase(event->server_error->related_id);
                }
                const char *err = (event->server_error && event->server_error->error_message) ? event->server_error->error_message : "Erro do servidor";
                status_.message = std::string("Erro RetroAchievements: ") + err;
                snapshot = status_;
            }
            notifyStatus(snapshot);
            break;
        }
        default:
            break;
    }
}

void RetroAchievementsRuntime::handleAwardConfirmed(uint32_t achievementId) {
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        awardedConfirmed_.insert(achievementId);
    }
    maybeEmitConfirmed(achievementId);
}

void RetroAchievementsRuntime::maybeEmitConfirmed(uint32_t achievementId) {
    ConfirmedAchievementUnlock toEmit;
    RetroAchievementsStatus statusSnapshot;
    bool shouldEmit = false;
    {
        std::lock_guard<std::recursive_mutex> lock(mutex_);
        if (awardedConfirmed_.find(achievementId) == awardedConfirmed_.end()) {
            return;
        }
        auto it = triggeredPending_.find(achievementId);
        if (it == triggeredPending_.end()) {
            return;
        }
        toEmit = std::move(it->second);
        triggeredPending_.erase(it);
        awardedConfirmed_.erase(achievementId);
        shouldEmit = deduplicator_.markIfNew(toEmit.eventId, toEmit.gameId, std::to_string(toEmit.achievementId), toEmit.title);
    }
    if (shouldEmit) {
        const SummarySnapshot summary = captureSummary();
        {
            std::lock_guard<std::recursive_mutex> lock(mutex_);
            applySummaryLocked(summary);
            status_.disconnected = false;
            status_.message = "Conectado · " + std::to_string(status_.unlockedCount) + "/" + std::to_string(status_.totalAchievements) + " conquistas";
            statusSnapshot = status_;
        }
        notifyStatus(statusSnapshot);
        if (callbacks_.onConfirmedUnlock) {
            enqueueNotification([callback = callbacks_.onConfirmedUnlock, toEmit] { callback(toEmit); });
        }
    }
}

RetroAchievementsRuntime::SummarySnapshot RetroAchievementsRuntime::captureSummary() {
#ifdef BRUM_RA_TESTING
    testPoint("summary_before_client");
#endif
    SummarySnapshot snapshot;
    if (!client_) return snapshot;
    rc_client_user_game_summary_t summary{};
    rc_client_get_user_game_summary(client_, &summary);
    snapshot.unlocked = summary.num_unlocked_achievements;
    snapshot.total = summary.num_core_achievements;
    char rp[256] = {};
    rc_client_get_rich_presence_message(client_, rp, sizeof(rp));
    snapshot.richPresence = rp;
    return snapshot;
}

void RetroAchievementsRuntime::applySummaryLocked(const SummarySnapshot &summary) {
    status_.unlockedCount = summary.unlocked;
    status_.totalAchievements = summary.total;
    status_.richPresence = summary.richPresence;
}

void RetroAchievementsRuntime::enqueueNotification(std::function<void()> notification) {
    lifetime_->notifications.push_back(std::move(notification));
}

void RetroAchievementsRuntime::notifyStatus(const RetroAchievementsStatus &snapshot) {
    if (callbacks_.onStatusChanged) {
        enqueueNotification([callback = callbacks_.onStatusChanged, snapshot] { callback(snapshot); });
    }
}

} // namespace brum
