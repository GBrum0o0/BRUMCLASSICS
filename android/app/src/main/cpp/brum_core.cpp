#include "brum_libretro_api.h"
#include "CoreOptionReconciler.hpp"
#include "RetroAchievementsRuntime.hpp"
#include "PokedexCaptureSession.hpp"
#include "ra_http_dispatch.hpp"
#include "PokedexCaptureJson.hpp"
#include "brum_resolution_shaders.hpp"
#include "ScreenManager.hpp"
#include "VirtualControlProfile.hpp"
#include "N64Input.hpp"
#include "rc_hash.h"

#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <deque>
#include <fstream>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>

static constexpr unsigned kBrumEnvSetMessage = 6u;
static constexpr unsigned kBrumEnvSetSystemAvInfo = 32u;
static constexpr unsigned kBrumEnvSetGeometry = 37u;
static constexpr unsigned kBrumEnvSetCoreOptions = 53u;
static constexpr unsigned kBrumEnvSetCoreOptionsIntl = 54u;
static constexpr unsigned kBrumEnvGetPreferredHwRender = 56u;
static constexpr unsigned kBrumEnvGetMessageInterfaceVersion = 59u;
static constexpr unsigned kBrumEnvSetMessageExt = 60u;

struct BrumRetroMessage {
    const char *msg;
    unsigned frames;
};

struct BrumRetroMessageExt {
    const char *msg;
    unsigned duration;
    unsigned priority;
    unsigned level;
    unsigned target;
    unsigned type;
    int8_t progress;
};

struct BrumRetroCoreOptionValue {
    const char *value;
    const char *label;
};

struct BrumRetroCoreOptionDefinition {
    const char *key;
    const char *desc;
    const char *info;
    BrumRetroCoreOptionValue values[128];
    const char *default_value;
};

struct BrumRetroCoreOptionsIntl {
    const BrumRetroCoreOptionDefinition *us;
    const BrumRetroCoreOptionDefinition *local;
};

static JavaVM *g_jvm = nullptr;
static std::mutex g_httpMutex;
static std::atomic<jlong> g_nextHttpId{1};
static std::unordered_map<jlong, brum::RetroAchievementsCallbacks::HttpDoneFn> g_httpCallbacks;

// Remove before invoking: dispatch failures and a late Java response may race.
// Only the first completion owns the callback; never call it under g_httpMutex.
static void completeRaHttpRequest(jlong requestId, int status, const std::string &body) {
    brum::RetroAchievementsCallbacks::HttpDoneFn done;
    {
        std::lock_guard<std::mutex> lock(g_httpMutex);
        auto it = g_httpCallbacks.find(requestId);
        if (it == g_httpCallbacks.end()) return;
        done = std::move(it->second);
        g_httpCallbacks.erase(it);
    }
    if (done) done(status, body);
}

static JNIEnv *attachCurrentThread(bool &didAttach) {
    didAttach = false;
    if (!g_jvm) return nullptr;
    JNIEnv *env = nullptr;
    if (g_jvm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
    if (g_jvm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        didAttach = true;
        return env;
    }
    return nullptr;
}

struct JniGlobalRefDeleter {
    void operator()(jobject ref) const {
        if (!ref) return;
        bool didAttach = false;
        if (JNIEnv *env = attachCurrentThread(didAttach)) {
            env->DeleteGlobalRef(ref);
            if (didAttach && g_jvm) g_jvm->DetachCurrentThread();
        }
    }
};

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

using retro_api_version_fn = unsigned (*)(void);
using retro_init_fn = void (*)(void);
using retro_deinit_fn = void (*)(void);
using retro_set_environment_fn = void (*)(brum_retro_environment_t);
using retro_set_video_refresh_fn = void (*)(brum_retro_video_refresh_t);
using retro_set_audio_sample_fn = void (*)(brum_retro_audio_sample_t);
using retro_set_audio_sample_batch_fn = void (*)(brum_retro_audio_sample_batch_t);
using retro_set_input_poll_fn = void (*)(brum_retro_input_poll_t);
using retro_set_input_state_fn = void (*)(brum_retro_input_state_t);
using retro_get_system_info_fn = void (*)(brum_retro_system_info *);
using retro_get_system_av_info_fn = void (*)(brum_retro_system_av_info *);
using retro_load_game_fn = bool (*)(const brum_retro_game_info *);
using retro_unload_game_fn = void (*)(void);
using retro_run_fn = void (*)(void);
using retro_set_controller_port_device_fn = void (*)(unsigned, unsigned);
using retro_get_memory_data_fn = void *(*)(unsigned);
using retro_get_memory_size_fn = size_t (*)(unsigned);
using retro_serialize_size_fn = size_t (*)(void);
using retro_serialize_fn = bool (*)(void *, size_t);
using retro_unserialize_fn = bool (*)(const void *, size_t);

struct CoreFunctions {
    retro_api_version_fn apiVersion{}; retro_init_fn initialize{}; retro_deinit_fn deinitialize{};
    retro_set_environment_fn setEnvironment{}; retro_set_video_refresh_fn setVideo{};
    retro_set_audio_sample_fn setAudio{}; retro_set_audio_sample_batch_fn setAudioBatch{};
    retro_set_input_poll_fn setInputPoll{}; retro_set_input_state_fn setInputState{};
    retro_get_system_info_fn getSystemInfo{}; retro_get_system_av_info_fn getAVInfo{};
    retro_load_game_fn loadGame{}; retro_unload_game_fn unloadGame{}; retro_run_fn run{};
    retro_set_controller_port_device_fn setController{}; retro_get_memory_data_fn getMemoryData{};
    retro_get_memory_size_fn getMemorySize{};
    retro_serialize_size_fn serializeSize{}; retro_serialize_fn serialize{};
    retro_unserialize_fn unserialize{};
};

class CoreSession;
static CoreSession *activeSession = nullptr;

class HardwareContext {
public:
    bool configure(brum_retro_hw_render_callback *requested) {
        // PPSSPP requests GLES2 but also supports GLES3. EGL3 is backwards
        // compatible and keeps the existing Play! rendering path intact.
        if (!requested || (requested->context_type != BRUM_RETRO_HW_CONTEXT_OPENGLES2 &&
                           requested->context_type != BRUM_RETRO_HW_CONTEXT_OPENGLES3 &&
                           requested->context_type != BRUM_RETRO_HW_CONTEXT_OPENGLES_VERSION)) return false;
        if (requested->context_type == BRUM_RETRO_HW_CONTEXT_OPENGLES_VERSION && requested->version_major > 3) return false;
        callback = *requested;
        callback.get_current_framebuffer = currentFramebuffer;
        callback.get_proc_address = getProcAddress;
        requested->get_current_framebuffer = currentFramebuffer;
        requested->get_proc_address = getProcAddress;
        pending = true;
        return true;
    }

    void initialize() {
        if (!pending || initialized) return;
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (display == EGL_NO_DISPLAY || !eglInitialize(display, nullptr, nullptr)) fail("O contexto gráfico EGL não pôde ser iniciado.");
        if (!eglBindAPI(EGL_OPENGL_ES_API)) fail("O OpenGL ES não está disponível neste aparelho.");
        const EGLint attributes[] = {
            EGL_SURFACE_TYPE, EGL_PBUFFER_BIT | EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, callback.depth ? 24 : 0,
            EGL_STENCIL_SIZE, callback.stencil ? 8 : 0,
            EGL_NONE
        };
        EGLint count = 0;
        if (!eglChooseConfig(display, attributes, &config, 1, &count) || count != 1) fail("Este aparelho não oferece OpenGL ES 3 compatível com o núcleo.");
        const EGLint surfaceAttributes[] = { EGL_WIDTH, surfaceSize, EGL_HEIGHT, surfaceSize, EGL_NONE };
        surface = eglCreatePbufferSurface(display, config, surfaceAttributes);
        if (surface == EGL_NO_SURFACE) fail("Não foi possível criar a superfície gráfica do BRUM Core.");
        const EGLint contextAttributes[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, contextAttributes);
        if (context == EGL_NO_CONTEXT) fail("Não foi possível criar o contexto OpenGL ES 3.");
        initialized = true;
        makeCurrent();
        const char *version = reinterpret_cast<const char *>(glGetString(GL_VERSION));
        if (!version) fail("O driver gráfico não respondeu ao BRUM Core.");
        glGenFramebuffers(1, &hwFbo);
        glBindFramebuffer(GL_FRAMEBUFFER, hwFbo);
        glGenTextures(1, &hwColorTex);
        glBindTexture(GL_TEXTURE_2D, hwColorTex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, surfaceSize, surfaceSize, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, hwColorTex, 0);
        glGenRenderbuffers(1, &hwDepthStencil);
        glBindRenderbuffer(GL_RENDERBUFFER, hwDepthStencil);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, surfaceSize, surfaceSize);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, hwDepthStencil);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, hwDepthStencil);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            fail("A GPU recusou o framebuffer offscreen GLES3 do BRUM Core.");
        }
        hwFboWidth = surfaceSize;
        hwFboHeight = surfaceSize;
        glGetIntegerv(GL_MAX_RENDERBUFFER_SIZE, &maxRenderTargetSize);
        if (maxRenderTargetSize < surfaceSize) maxRenderTargetSize = surfaceSize;
        glViewport(0, 0, surfaceSize, surfaceSize);
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
        activeHardware = this;
    }

    void makeCurrent() {
        if (initialized && !eglMakeCurrent(display, surface, surface, context)) fail("O contexto gráfico do BRUM Core foi perdido.");
    }

    void releaseCurrent() {
        if (initialized) eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }

    void setDisplaySurface(JNIEnv *env, jobject androidSurface) {
        ANativeWindow *nextWindow = (env && androidSurface) ? ANativeWindow_fromSurface(env, androidSurface) : nullptr;
        ANativeWindow *toRelease = nullptr;
        {
            std::lock_guard<std::mutex> lock(presentMutex);
            toRelease = pendingWindow;
            pendingWindow = nextWindow;
            pendingWindowChanged = true;
        }
        if (toRelease) ANativeWindow_release(toRelease);
    }

    void ensureFramebufferCapacity(unsigned width, unsigned height) {
        if (!initialized || !hwFbo || width == 0 || height == 0) return;
        if (width <= static_cast<unsigned>(hwFboWidth) && height <= static_cast<unsigned>(hwFboHeight)) return;
        const EGLint limit = std::max(surfaceSize, std::min<EGLint>(maxRenderTargetSize, 4096));
        const EGLint nextW = std::min<EGLint>(limit, std::max<EGLint>(hwFboWidth, static_cast<EGLint>(width)));
        const EGLint nextH = std::min<EGLint>(limit, std::max<EGLint>(hwFboHeight, static_cast<EGLint>(height)));
        if (nextW == hwFboWidth && nextH == hwFboHeight) return;
        glBindTexture(GL_TEXTURE_2D, hwColorTex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, nextW, nextH, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
        glBindRenderbuffer(GL_RENDERBUFFER, hwDepthStencil);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, nextW, nextH);
        hwFboWidth = nextW;
        hwFboHeight = nextH;
    }

    bool presentDirect(unsigned width, unsigned height, bool fillDisplay, bool integerScaling, float contentAspectRatio) {
        if (!initialized || !hwFbo || !width || !height) return false;
        ensureFramebufferCapacity(width, height);
        if (width > static_cast<unsigned>(hwFboWidth) || height > static_cast<unsigned>(hwFboHeight)) {
            return false;
        }
        std::lock_guard<std::mutex> lock(presentMutex);
        syncPresentSurfaceLocked();
        if (presentSurface == EGL_NO_SURFACE) return false;

        EGLint surfaceW = 0;
        EGLint surfaceH = 0;
        eglQuerySurface(display, presentSurface, EGL_WIDTH, &surfaceW);
        eglQuerySurface(display, presentSurface, EGL_HEIGHT, &surfaceH);
        if ((surfaceW <= 0 || surfaceH <= 0) && activeWindow) {
            surfaceW = ANativeWindow_getWidth(activeWindow);
            surfaceH = ANativeWindow_getHeight(activeWindow);
        }
        if (surfaceW <= 0 || surfaceH <= 0) return false;

        if (!eglMakeCurrent(display, presentSurface, surface, context)) {
            const EGLint err = eglGetError();
            if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
                destroyPresentSurfaceLocked();
            }
            eglMakeCurrent(display, surface, surface, context);
            if (hwFbo) glBindFramebuffer(GL_FRAMEBUFFER, hwFbo);
            return false;
        }

        const float aspect = (contentAspectRatio > 0.01f && std::isfinite(contentAspectRatio))
            ? contentAspectRatio
            : (static_cast<float>(width) / static_cast<float>(height));
        int dstX0 = 0;
        int dstY0 = 0;
        int dstX1 = surfaceW;
        int dstY1 = surfaceH;
        if (!fillDisplay) {
            int targetW = surfaceW;
            int targetH = surfaceH;
            if (integerScaling && static_cast<int>(width) <= surfaceW && static_cast<int>(height) <= surfaceH) {
                const int factor = std::max(1, std::min(surfaceW / static_cast<int>(width), surfaceH / static_cast<int>(height)));
                targetW = static_cast<int>(width) * factor;
                targetH = static_cast<int>(height) * factor;
            } else {
                const float viewAspect = static_cast<float>(surfaceW) / static_cast<float>(surfaceH);
                if (viewAspect > aspect) {
                    targetW = std::max(1, std::min(surfaceW, static_cast<int>(std::lround(static_cast<float>(surfaceH) * aspect))));
                } else {
                    targetH = std::max(1, std::min(surfaceH, static_cast<int>(std::lround(static_cast<float>(surfaceW) / aspect))));
                }
            }
            dstX0 = (surfaceW - targetW) / 2;
            dstY0 = (surfaceH - targetH) / 2;
            dstX1 = dstX0 + targetW;
            dstY1 = dstY0 + targetH;
        }

        while (glGetError() != GL_NO_ERROR) {}
        GLint prevReadFbo = 0, prevDrawFbo = 0, prevReadBuffer = GL_COLOR_ATTACHMENT0;
        const GLboolean hadScissor = glIsEnabled(GL_SCISSOR_TEST);
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &prevReadFbo);
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &prevDrawFbo);
        glGetIntegerv(GL_READ_BUFFER, &prevReadBuffer);
        if (hadScissor) glDisable(GL_SCISSOR_TEST);

        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
        glViewport(0, 0, surfaceW, surfaceH);
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, hwFbo);
        glReadBuffer(GL_COLOR_ATTACHMENT0);
        const GLint srcY0 = callback.bottom_left_origin ? 0 : static_cast<GLint>(height);
        const GLint srcY1 = callback.bottom_left_origin ? static_cast<GLint>(height) : 0;
        const GLenum filter = integerScaling ? GL_NEAREST : GL_LINEAR;
        glBlitFramebuffer(0, srcY0, static_cast<GLint>(width), srcY1, dstX0, dstY0, dstX1, dstY1, GL_COLOR_BUFFER_BIT, filter);
        const GLenum glErr = glGetError();

        if (hadScissor) glEnable(GL_SCISSOR_TEST);
        glReadBuffer(static_cast<GLenum>(prevReadBuffer));
        glBindFramebuffer(GL_READ_FRAMEBUFFER, static_cast<GLuint>(prevReadFbo));
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, static_cast<GLuint>(prevDrawFbo));

        EGLBoolean swapped = EGL_FALSE;
        if (glErr == GL_NO_ERROR) {
            swapped = eglSwapBuffers(display, presentSurface);
            if (!swapped) {
                const EGLint eglErr = eglGetError();
                if (eglErr == EGL_BAD_SURFACE || eglErr == EGL_BAD_NATIVE_WINDOW) {
                    destroyPresentSurfaceLocked();
                }
            }
        }

        if (!eglMakeCurrent(display, surface, surface, context)) {
            fail("O contexto gráfico do BRUM Core foi perdido após apresentação direta.");
        }
        if (hwFbo) glBindFramebuffer(GL_FRAMEBUFFER, hwFbo);
        return glErr == GL_NO_ERROR && swapped == EGL_TRUE;
    }

    void capture(unsigned width, unsigned height, std::vector<uint32_t> &target, bool &hasNonBlackPixel, uint64_t &readbackErrors) {
        hasNonBlackPixel = false;
        if (!initialized || !hwFbo || !width || !height) {
            ++readbackErrors;
            return;
        }
        ensureFramebufferCapacity(width, height);
        if (width > static_cast<unsigned>(hwFboWidth) || height > static_cast<unsigned>(hwFboHeight)) {
            ++readbackErrors;
            return;
        }
        const size_t pixelCount = static_cast<size_t>(width) * height;
        if (pixelCount > 16u * 1024u * 1024u) return;
        rgba.resize(pixelCount * 4);
        while (glGetError() != GL_NO_ERROR) {}
        GLint prevReadFbo = 0, prevDrawFbo = 0, prevReadBuffer = GL_COLOR_ATTACHMENT0;
        GLint prevPackAlign = 4, prevPackRowLen = 0, prevPackSkipRows = 0, prevPackSkipPixels = 0, prevPackBuf = 0;
        const GLboolean hadScissor = glIsEnabled(GL_SCISSOR_TEST);
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &prevReadFbo);
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &prevDrawFbo);
        glGetIntegerv(GL_READ_BUFFER, &prevReadBuffer);
        glGetIntegerv(GL_PACK_ALIGNMENT, &prevPackAlign);
        glGetIntegerv(GL_PACK_ROW_LENGTH, &prevPackRowLen);
        glGetIntegerv(GL_PACK_SKIP_ROWS, &prevPackSkipRows);
        glGetIntegerv(GL_PACK_SKIP_PIXELS, &prevPackSkipPixels);
        glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING, &prevPackBuf);
        if (prevPackBuf != 0) glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        glPixelStorei(GL_PACK_SKIP_ROWS, 0);
        glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_PACK_ALIGNMENT, 1);
        if (hadScissor) glDisable(GL_SCISSOR_TEST);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, hwFbo);
        glReadBuffer(GL_COLOR_ATTACHMENT0);
        glReadPixels(0, 0, static_cast<GLsizei>(width), static_cast<GLsizei>(height), GL_RGBA, GL_UNSIGNED_BYTE, rgba.data());
        const GLenum err = glGetError();
        if (hadScissor) glEnable(GL_SCISSOR_TEST);
        glPixelStorei(GL_PACK_ALIGNMENT, prevPackAlign);
        glPixelStorei(GL_PACK_ROW_LENGTH, prevPackRowLen);
        glPixelStorei(GL_PACK_SKIP_ROWS, prevPackSkipRows);
        glPixelStorei(GL_PACK_SKIP_PIXELS, prevPackSkipPixels);
        if (prevPackBuf != 0) glBindBuffer(GL_PIXEL_PACK_BUFFER, static_cast<GLuint>(prevPackBuf));
        glReadBuffer(static_cast<GLenum>(prevReadBuffer));
        glBindFramebuffer(GL_READ_FRAMEBUFFER, static_cast<GLuint>(prevReadFbo));
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, static_cast<GLuint>(prevDrawFbo));
        if (err != GL_NO_ERROR) {
            ++readbackErrors;
            return;
        }
        target.resize(pixelCount);
        for (unsigned y = 0; y < height; y++) {
            const unsigned sourceY = callback.bottom_left_origin ? height - 1 - y : y;
            for (unsigned x = 0; x < width; x++) {
                size_t source = (static_cast<size_t>(sourceY) * width + x) * 4;
                const uint32_t px = 0xFF000000u |
                    (static_cast<uint32_t>(rgba[source]) << 16) |
                    (static_cast<uint32_t>(rgba[source + 1]) << 8) |
                    static_cast<uint32_t>(rgba[source + 2]);
                target[static_cast<size_t>(y) * width + x] = px;
                if ((px & 0x00FFFFFFu) != 0) hasNonBlackPixel = true;
            }
        }
    }

    void ensureResetOnEmulationThread() {
        if (!pending) return;
        if (!initialized) initialize();
        makeCurrent();
        if (!coreReset) {
            glBindFramebuffer(GL_FRAMEBUFFER, hwFbo);
            if (callback.context_reset) callback.context_reset();
            glBindFramebuffer(GL_FRAMEBUFFER, hwFbo);
            coreReset = true;
        }
    }

    void resetCore() {
        ensureResetOnEmulationThread();
        releaseCurrent();
    }

    void destroyCore() {
        if (!initialized) return;
        makeCurrent();
        if (coreReset && callback.context_destroy) callback.context_destroy();
        coreReset = false;
    }

    void shutdown() {
        {
            std::lock_guard<std::mutex> lock(presentMutex);
            destroyPresentSurfaceLocked();
            if (pendingWindow) {
                ANativeWindow_release(pendingWindow);
                pendingWindow = nullptr;
            }
            pendingWindowChanged = false;
        }
        if (!initialized) return;
        destroyCore();
        if (hwDepthStencil) glDeleteRenderbuffers(1, &hwDepthStencil);
        if (hwColorTex) glDeleteTextures(1, &hwColorTex);
        if (hwFbo) glDeleteFramebuffers(1, &hwFbo);
        hwDepthStencil = 0; hwColorTex = 0; hwFbo = 0; hwFboWidth = 0; hwFboHeight = 0;
        if (activeHardware == this) activeHardware = nullptr;
        releaseCurrent();
        eglDestroyContext(display, context);
        eglDestroySurface(display, surface);
        eglTerminate(display);
        display = EGL_NO_DISPLAY; context = EGL_NO_CONTEXT; surface = EGL_NO_SURFACE;
        initialized = false;
    }

    bool active() const { return initialized; }

private:
    static constexpr EGLint surfaceSize = 2048;
    inline static HardwareContext *activeHardware = nullptr;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    EGLConfig config{};
    GLuint hwFbo = 0;
    GLuint hwColorTex = 0;
    GLuint hwDepthStencil = 0;
    EGLint hwFboWidth = 0;
    EGLint hwFboHeight = 0;
    EGLint maxRenderTargetSize = surfaceSize;
    brum_retro_hw_render_callback callback{};
    bool pending = false;
    bool initialized = false;
    bool coreReset = false;
    std::vector<uint8_t> rgba;
    std::mutex presentMutex;
    ANativeWindow *pendingWindow = nullptr;
    ANativeWindow *activeWindow = nullptr;
    bool pendingWindowChanged = false;
    EGLSurface presentSurface = EGL_NO_SURFACE;

    void destroyPresentSurfaceLocked() {
        if (presentSurface != EGL_NO_SURFACE && display != EGL_NO_DISPLAY) {
            eglDestroySurface(display, presentSurface);
        }
        presentSurface = EGL_NO_SURFACE;
        if (activeWindow) {
            ANativeWindow_release(activeWindow);
            activeWindow = nullptr;
        }
    }

    void syncPresentSurfaceLocked() {
        if (!pendingWindowChanged) return;
        pendingWindowChanged = false;
        destroyPresentSurfaceLocked();
        activeWindow = pendingWindow;
        pendingWindow = nullptr;
        if (initialized && activeWindow && display != EGL_NO_DISPLAY) {
            presentSurface = eglCreateWindowSurface(display, config, activeWindow, nullptr);
            if (presentSurface == EGL_NO_SURFACE) {
                ANativeWindow_release(activeWindow);
                activeWindow = nullptr;
            }
        }
    }

    [[noreturn]] static void fail(const char *message) { throw std::runtime_error(message); }
    static uintptr_t currentFramebuffer() {
        return activeHardware ? static_cast<uintptr_t>(activeHardware->hwFbo) : 0;
    }
    static brum_retro_proc_address_t getProcAddress(const char *name) {
        void *symbol = name ? reinterpret_cast<void *>(eglGetProcAddress(name)) : nullptr;
        if (!symbol && name) symbol = dlsym(RTLD_DEFAULT, name);
        return reinterpret_cast<brum_retro_proc_address_t>(symbol);
    }
};

class CoreSession {
public:
    CoreSession(const std::string &corePath, const std::string &romPath, const std::string &systemDirectory,
                const std::string &saveDirectory, const std::string &savePath,
                const std::unordered_map<std::string, std::string> &extraVars = {})
        : corePath(corePath), systemDirectory(systemDirectory), saveDirectory(saveDirectory), romPath(romPath), savePath(savePath) {
        try {
            const std::string lowerCore = toLowerAscii(corePath);
            is3dsCore = lowerCore.find("azahar") != std::string::npos || lowerCore.find("citra") != std::string::npos;
            isNdsCore = lowerCore.find("skyemu") != std::string::npos || lowerCore.find("melonds") != std::string::npos ||
                        lowerCore.find("desmume") != std::string::npos;
            isMupen64Plus = lowerCore.find("mupen64") != std::string::npos;

            variables["system_core_override"] = "Automatic";
            variables["system_gb_bios_enable"] = "ON";
            variables["system_gba_bios_enable"] = "ON";
            variables["system_nds_bios_enable"] = "ON";
            variables["ppsspp_cpu_core"] = "jit";
            variables["ppsspp_internal_resolution"] = "480x272";
            variables["ppsspp_rendering_mode"] = "buffered";
            variables["ppsspp_auto_frameskip"] = "disabled";
            variables["ppsspp_frameskip"] = "0";
            variables["ppsspp_audio_latency"] = "medium";
            variables["ppsspp_fast_memory"] = "enabled";
            variables["ppsspp_gpu_hardware_transform"] = "enabled";
            variables["ppsspp_block_transfer_gpu"] = "enabled";
            variables["ppsspp_lower_resolution_for_effects"] = "Safe";
            variables["citra_graphics_api"] = "OpenGLES";
            variables["citra_use_cpu_jit"] = "enabled";
            variables["citra_layout_option"] = "Top/Bottom";
            variables["citra_resolution_factor"] = "1";
            variables["citra_enable_touch_touchscreen"] = "enabled";
            variables["citra_enable_mouse_touchscreen"] = "disabled";
            // Mupen64Plus-Next (N64 ARM64 JIT + GLideN64 GLES3)
            variables["mupen64plus-cpucore"] = "dynamic_recompiler";
            variables["mupen64plus-rdp-plugin"] = "gliden64";
            variables["mupen64plus-rsp-plugin"] = "hle";
            variables["mupen64plus-EnableFBEmulation"] = "True";
            // Flycast (Dreamcast ARM64 JIT + GLES3)
            variables["flycast_enable_rttb"] = "disabled";
            variables["flycast_alpha_sorting"] = "per-triangle (normal)";
            variables["flycast_threaded_rendering"] = "enabled";
            // Dolphin (GameCube ARM64 JIT64 + Hardware GLES3)
            variables["dolphin_cpu_core"] = "JIT64";
            variables["dolphin_renderer"] = "Hardware";
            variables["dolphin_dsp_hle"] = "enabled";
            variables["dolphin_dsp_jit"] = "enabled";
            variables["dolphin_efb_scale"] = "1";
            // Beetle PSX / Beetle Saturn / Stella 2014 / BlastEm / MAME 2016
            variables["beetle_psx_renderer"] = "software";
            variables["beetle_psx_cpu_dynarec"] = "execute";
            variables["beetle_saturn_jit_scu"] = "enabled";
            variables["beetle_saturn_jit_scsp"] = "enabled";
            if (std::ifstream(systemDirectory + "/aes.zip").good()) variables["geolith_system_type"] = "aes";
            else if (std::ifstream(systemDirectory + "/neogeo.zip").good()) variables["geolith_system_type"] = "mvs";
            for (const auto &entry : extraVars) {
                if (!entry.first.empty() && !entry.second.empty()) {
                    variables[entry.first] = entry.second;
                }
            }
            coreHandle = dlopen(corePath.c_str(), RTLD_NOW | RTLD_LOCAL);
            if (!coreHandle) throw std::runtime_error("O núcleo integrado não pôde ser carregado.");
            loadSymbols();
            if (core.apiVersion() != BRUM_RETRO_API_VERSION) throw std::runtime_error("A versão Libretro do núcleo não é compatível.");
            activeSession = this;
            core.setEnvironment(environment);
            core.setVideo(video);
            core.setAudio(audioSample);
            core.setAudioBatch(audioBatch);
            core.setInputPoll(inputPoll);
            core.setInputState(inputState);
            core.initialize(); initialized = true;
            for (unsigned p = 0; p < 4; p++) core.setController(p, (is3dsCore && p == 0) ? 257u : BRUM_RETRO_DEVICE_JOYPAD);

            brum_retro_system_info info{}; core.getSystemInfo(&info);
            std::ifstream file(romPath, std::ios::binary);
            if (!file) throw std::runtime_error("A cópia protegida da ROM não pôde ser lida.");
            file.seekg(0, std::ios::end); auto length = file.tellg(); file.seekg(0, std::ios::beg);
            if (length <= 0) throw std::runtime_error("A ROM está vazia.");
            if (!info.need_fullpath) {
                rom.resize(static_cast<size_t>(length)); file.read(reinterpret_cast<char *>(rom.data()), static_cast<std::streamsize>(length));
                if (!file) throw std::runtime_error("A ROM não pôde ser carregada por completo.");
            }

            brum_retro_game_info game{}; game.path = this->romPath.c_str();
            if (!info.need_fullpath) { game.data = rom.data(); game.size = rom.size(); }
            if (!core.loadGame(&game)) throw std::runtime_error("O núcleo integrado recusou este arquivo.");
            // Defer hardware.resetCore() until the emulation thread (brum-core-loop) owns EGL,
            // so GL context creation, context_reset(), core.run(), and glReadPixels share one thread.
            gameLoaded = true; restoreSave();
            initPokedexCaptureSession();
            brum_retro_system_av_info av{}; core.getAVInfo(&av);
            updateAvInfo(av);
        } catch (...) {
            if (hardware.active()) hardware.makeCurrent();
            drainCooperativeStop();
            hardware.destroyCore();
            if (gameLoaded) core.unloadGame();
            if (initialized) core.deinitialize();
            hardware.shutdown();
            if (activeSession == this) activeSession = nullptr;
            if (coreHandle) dlclose(coreHandle);
            coreHandle = nullptr; initialized = false; gameLoaded = false;
            throw;
        }
    }

    ~CoreSession() {
        if (pokedexSession) {
            pokedexSession->onSessionFlushOrExit();
            pokedexSession.reset();
        }
        {
            std::lock_guard<std::mutex> lock(raMutex);
            raRuntime.reset();
            raCallbackGlobalRef.reset();
        }
        if (hardware.active()) hardware.makeCurrent();
        persist();
        drainCooperativeStop();
        hardware.destroyCore();
        if (gameLoaded) core.unloadGame();
        if (initialized) core.deinitialize();
        hardware.shutdown();
        if (activeSession == this) activeSession = nullptr;
        if (coreHandle) dlclose(coreHandle);
    }

    void runFrames(int count, uint32_t mask) {
        if (shutdownRequested) throw std::runtime_error("O núcleo encerrou a emulação. Verifique se a ROM e as BIOS exigidas são válidas.");
        inputMask = mask;
        hardware.ensureResetOnEmulationThread();
        if (hardware.active()) hardware.makeCurrent();
        for (int index = 0; index < count; index++) {
            suppressVideo = index + 1 < count;
            core.run();
            if (!pointerPressed.load(std::memory_order_relaxed)) {
                int latched = pointerLatchFrames.load(std::memory_order_relaxed);
                if (latched > 0) pointerLatchFrames.store(latched - 1, std::memory_order_relaxed);
            }
            ++framesRun;
            syncRetroAchievementsMemoryMapIfNeeded();
            std::shared_ptr<brum::RetroAchievementsRuntime> ra;
            {
                std::lock_guard<std::mutex> lock(raMutex);
                ra = raRuntime;
            }
            if (ra) ra->doFrame();
            if (pokedexSession) pokedexSession->doFrame();
        }
        suppressVideo = false;
        if (hardware.active()) hardware.releaseCurrent();
        if (shutdownRequested) throw std::runtime_error("O núcleo encerrou a emulação. Verifique se a ROM e as BIOS exigidas são válidas.");
    }

    void setPointer(int16_t x, int16_t y, bool pressed) {
        if (pressed && y == 0) y = 1;
        pointerX = x; pointerY = y; pointerPressed = pressed;
        if (pressed) pointerLatchFrames.store(4, std::memory_order_relaxed);
    }

    void setAnalog(unsigned port, unsigned stick, unsigned axis, int16_t value) {
        if (port < 4 && stick < 2 && axis < 2) {
            portAnalogAxes[port][stick * 2 + axis].store(value, std::memory_order_relaxed);
        }
    }

    void setPortMask(unsigned port, uint32_t mask) {
        if (port < 4) portMasks[port].store(mask, std::memory_order_relaxed);
    }

    void persist() {
        if (!gameLoaded) return;
        void *memory = core.getMemoryData(BRUM_RETRO_MEMORY_SAVE_RAM);
        size_t size = core.getMemorySize(BRUM_RETRO_MEMORY_SAVE_RAM);
        if (!memory || !size) return;
        std::string temporary = savePath + ".tmp";
        FILE *file = std::fopen(temporary.c_str(), "wb");
        if (!file) return;
        bool written = std::fwrite(memory, 1, size, file) == size;
        std::fflush(file); std::fclose(file);
        if (written) std::rename(temporary.c_str(), savePath.c_str()); else std::remove(temporary.c_str());
    }

    bool saveState(const std::string &path) {
        if (!gameLoaded || framesRun == 0) return false;
        size_t size = core.serializeSize();
        if (!size || size > 64 * 1024 * 1024) return false;
        std::vector<uint8_t> state(size);
        if (!core.serialize(state.data(), size)) return false;
        std::string temporary = path + ".tmp";
        FILE *file = std::fopen(temporary.c_str(), "wb");
        if (!file) return false;
        bool written = std::fwrite(state.data(), 1, size, file) == size;
        std::fflush(file); std::fclose(file);
        if (!written) { std::remove(temporary.c_str()); return false; }
        if (std::rename(temporary.c_str(), path.c_str()) != 0) { std::remove(temporary.c_str()); return false; }
        return true;
    }

    bool loadState(const std::string &path) {
        if (!gameLoaded || framesRun == 0) return false;
        size_t expected = core.serializeSize();
        if (!expected || expected > 64 * 1024 * 1024) return false;
        std::ifstream file(path, std::ios::binary | std::ios::ate);
        if (!file || static_cast<size_t>(file.tellg()) != expected) return false;
        file.seekg(0, std::ios::beg); std::vector<uint8_t> state(expected);
        file.read(reinterpret_cast<char *>(state.data()), static_cast<std::streamsize>(expected));
        if (!file) return false;
        bool restored = core.unserialize(state.data(), expected);
        if (restored) {
            clearAudio();
            std::shared_ptr<brum::RetroAchievementsRuntime> ra;
            {
                std::lock_guard<std::mutex> lock(raMutex);
                ra = raRuntime;
            }
            if (ra) ra->reset();
            if (pokedexSession) pokedexSession->reset();
        }
        return restored;
    }

    void configureRetroAchievements(JNIEnv *env, uint32_t consoleId, const std::string &username,
                                      const std::string &token, const std::string &userAgent, jobject callbackObj) {
        {
            std::lock_guard<std::mutex> lock(raMutex);
            raRuntime.reset();
            raCallbackGlobalRef.reset();
            raConsoleId = consoleId;
        }
        if (consoleId == 0 || username.empty() || token.empty() || !callbackObj) return;
        jclass cls = env->GetObjectClass(callbackObj);
        if (!cls || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return;
        }
        jmethodID httpMid = env->GetMethodID(cls, "onNativeHttpRequest", "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
        if (env->ExceptionCheck()) env->ExceptionClear();
        jmethodID unlockMid = env->GetMethodID(cls, "onNativeAchievementConfirmed", "(Ljava/lang/String;IILjava/lang/String;Ljava/lang/String;ILjava/lang/String;)V");
        if (env->ExceptionCheck()) env->ExceptionClear();
        jmethodID statusMid = env->GetMethodID(cls, "onNativeRetroAchievementsStatus", "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;II)V");
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(cls);
        if (!httpMid || !unlockMid || !statusMid) return;

        jobject rawGlobal = env->NewGlobalRef(callbackObj);
        if (!rawGlobal || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return;
        }
        std::shared_ptr<_jobject> targetRef(rawGlobal, JniGlobalRefDeleter{});

        brum::RetroAchievementsCallbacks cb;
        cb.userAgent = userAgent.empty() ? std::string("BRUMCLASSICSAndroid/0.46.0") : userAgent;
        cb.httpPost = [targetRef, httpMid](const std::string &url, const std::string &postData, const std::string &contentType, brum::RetroAchievementsCallbacks::HttpDoneFn done) {
            const jlong reqId = g_nextHttpId.fetch_add(1);
            {
                std::lock_guard<std::mutex> lock(g_httpMutex);
                g_httpCallbacks[reqId] = std::move(done);
            }
            bool didAttach = false;
            JNIEnv *jenv = attachCurrentThread(didAttach);
            if (!jenv) {
                completeRaHttpRequest(reqId, -2, "");
                return;
            }
            const bool dispatched = brum::android::dispatchRaHttpRequest(jenv, targetRef.get(), httpMid,
                reqId, url, postData, contentType);
            if (didAttach && g_jvm) g_jvm->DetachCurrentThread();
            if (!dispatched) completeRaHttpRequest(reqId, -2, "");
        };
        cb.getCoreMemory = [this](uint32_t id, void **data, size_t *size) {
            if (!gameLoaded || !core.getMemoryData || !core.getMemorySize) {
                *data = nullptr; *size = 0; return;
            }
            *data = core.getMemoryData(id);
            *size = core.getMemorySize(id);
        };
        cb.onConfirmedUnlock = [targetRef, unlockMid](const brum::ConfirmedAchievementUnlock &u) {
            bool didAttach = false;
            JNIEnv *jenv = attachCurrentThread(didAttach);
            if (!jenv) return;
            if (jenv->ExceptionCheck()) jenv->ExceptionClear();
            jstring jEvt = nullptr, jTitle = nullptr, jDesc = nullptr, jBadge = nullptr;
            bool ok = true;
            auto makeStr = [&](const std::string &s) -> jstring {
                if (!ok) return nullptr;
                jstring res = jenv->NewStringUTF(s.c_str());
                if (!res || jenv->ExceptionCheck()) {
                    if (jenv->ExceptionCheck()) jenv->ExceptionClear();
                    if (res) { jenv->DeleteLocalRef(res); res = nullptr; }
                    ok = false;
                }
                return res;
            };
            jEvt = makeStr(u.eventId);
            jTitle = makeStr(u.title);
            jDesc = makeStr(u.description);
            jBadge = makeStr(u.badgeUrl);
            if (ok && targetRef) {
                jenv->CallVoidMethod(targetRef.get(), unlockMid, jEvt, static_cast<jint>(u.gameId), static_cast<jint>(u.achievementId), jTitle, jDesc, static_cast<jint>(u.points), jBadge);
                if (jenv->ExceptionCheck()) jenv->ExceptionClear();
            }
            if (jEvt) jenv->DeleteLocalRef(jEvt);
            if (jTitle) jenv->DeleteLocalRef(jTitle);
            if (jDesc) jenv->DeleteLocalRef(jDesc);
            if (jBadge) jenv->DeleteLocalRef(jBadge);
            if (didAttach && g_jvm) g_jvm->DetachCurrentThread();
        };
        cb.onStatusChanged = [targetRef, statusMid](const brum::RetroAchievementsStatus &st) {
            bool didAttach = false;
            JNIEnv *jenv = attachCurrentThread(didAttach);
            if (!jenv) return;
            if (jenv->ExceptionCheck()) jenv->ExceptionClear();
            jstring jState = nullptr, jMsg = nullptr, jTitle = nullptr, jHash = nullptr;
            bool ok = true;
            auto makeStr = [&](const std::string &s) -> jstring {
                if (!ok) return nullptr;
                jstring res = jenv->NewStringUTF(s.c_str());
                if (!res || jenv->ExceptionCheck()) {
                    if (jenv->ExceptionCheck()) jenv->ExceptionClear();
                    if (res) { jenv->DeleteLocalRef(res); res = nullptr; }
                    ok = false;
                }
                return res;
            };
            jState = makeStr(st.state);
            jMsg = makeStr(st.message);
            jTitle = makeStr(st.gameTitle);
            jHash = makeStr(st.hash);
            if (ok && targetRef) {
                jenv->CallVoidMethod(
                    targetRef.get(),
                    statusMid,
                    jState,
                    jMsg,
                    static_cast<jint>(st.gameId),
                    jTitle,
                    jHash,
                    static_cast<jint>(st.unlockedCount),
                    static_cast<jint>(st.totalAchievements));
                if (jenv->ExceptionCheck()) jenv->ExceptionClear();
            }
            if (jState) jenv->DeleteLocalRef(jState);
            if (jMsg) jenv->DeleteLocalRef(jMsg);
            if (jTitle) jenv->DeleteLocalRef(jTitle);
            if (jHash) jenv->DeleteLocalRef(jHash);
            if (didAttach && g_jvm) g_jvm->DetachCurrentThread();
        };

        auto runtime = std::make_shared<brum::RetroAchievementsRuntime>(std::move(cb));
        runtime->loginWithToken(username, token);
        std::vector<retro_memory_descriptor> mapped = copyRetroMemoryDescriptors();
        retro_memory_map map{mapped.empty() ? nullptr : mapped.data(), static_cast<unsigned>(mapped.size())};
        runtime->startGame(consoleId, romPath, rom.empty() ? nullptr : rom.data(), rom.size(), mapped.empty() ? nullptr : &map, true);

        {
            std::lock_guard<std::mutex> lock(raMutex);
            raCallbackGlobalRef = std::move(targetRef);
            raRuntime = std::move(runtime);
            raMemorySyncAttempts = 0;
            raNextMemorySyncFrame = framesRun;
            raMemoryMapDirty.store(!mapped.empty(), std::memory_order_release);
        }
    }

    void setVideoFilterMode(const std::string &mode) {
        const std::string lower = toLowerAscii(mode);
        VideoFilterMode next = VideoFilterMode::None;
        if (lower == "cas_sharpen" || lower == "cas") next = VideoFilterMode::CasSharpen;
        else if (lower == "edge_upscale_2x" || lower == "edge2x") next = VideoFilterMode::EdgeUpscale2x;
        else if (lower == "sharp_bilinear") next = VideoFilterMode::SharpBilinear;
        videoFilterMode.store(static_cast<int>(next), std::memory_order_release);
    }

    jlong copyFrame(JNIEnv *env, jintArray target) {
        if (!env || !target || directFramePresented.load(std::memory_order_acquire) || frame.empty() || frameWidth == 0 || frameHeight == 0) {
            return 0;
        }
        const VideoFilterMode mode = static_cast<VideoFilterMode>(videoFilterMode.load(std::memory_order_acquire));
        const std::vector<uint32_t> *src = &frame;
        int outW = static_cast<int>(frameWidth);
        int outH = static_cast<int>(frameHeight);
        if (mode == VideoFilterMode::CasSharpen) {
            filteredFrame = frame;
            brum_shaders::applyCasSharpen(filteredFrame.data(), outW, outH);
            src = &filteredFrame;
        } else if (mode == VideoFilterMode::EdgeUpscale2x) {
            brum_shaders::applyEdgeUpscale2x(frame.data(), outW, outH, filteredFrame, outW, outH);
            src = &filteredFrame;
        } else if (mode == VideoFilterMode::SharpBilinear) {
            brum_shaders::applySharpBilinearPrescale(frame.data(), outW, outH, filteredFrame, outW, outH);
            src = &filteredFrame;
        }
        if (src->empty() || outW <= 0 || outH <= 0) return 0;
        const jsize capacity = env->GetArrayLength(target);
        const jsize count = static_cast<jsize>(std::min<size_t>(src->size(), static_cast<size_t>(std::max<jsize>(0, capacity))));
        if (count > 0) {
            env->SetIntArrayRegion(target, 0, count, reinterpret_cast<const jint *>(src->data()));
        }
        return (static_cast<jlong>(static_cast<uint32_t>(outW)) << 32) | static_cast<jlong>(static_cast<uint32_t>(outH));
    }

    void setDisplaySurface(JNIEnv *env, jobject surfaceObj) {
        hardware.setDisplaySurface(env, surfaceObj);
    }

    void setDisplayOptions(bool fill, bool integerScale) {
        fillDisplay.store(fill, std::memory_order_release);
        integerScaling.store(integerScale, std::memory_order_release);
    }

    void setScreenConfig(const std::string &systemId, int layoutOrdinal, int quarterTurns, float scale) {
        std::lock_guard<std::mutex> lock(screenMutex);
        screenSystemId = toLowerAscii(systemId);
        const int clampedLayout = std::clamp(layoutOrdinal, 0, static_cast<int>(brum::Layout::secondaryOnly));
        screenLayout = static_cast<brum::Layout>(clampedLayout);
        screenQuarterTurns = ((quarterTurns % 4) + 4) % 4;
        screenScale = std::isfinite(scale) ? std::clamp(scale, 0.25f, 1.0f) : 1.0f;
    }

    std::vector<float> placeScreens(float viewWidth, float viewHeight) {
        std::vector<float> packed;
        if (viewWidth <= 0.0f || viewHeight <= 0.0f) return packed;
        std::lock_guard<std::mutex> lock(screenMutex);
        const brum::ScreenManager manager = buildScreenManagerLocked();
        const auto placements = manager.place({0.0, 0.0, static_cast<double>(viewWidth), static_cast<double>(viewHeight)});
        packed.reserve(placements.size() * 10u);
        for (const auto &p : placements) {
            packed.push_back(static_cast<float>(p.screen.crop.x));
            packed.push_back(static_cast<float>(p.screen.crop.y));
            packed.push_back(static_cast<float>(p.screen.crop.width));
            packed.push_back(static_cast<float>(p.screen.crop.height));
            packed.push_back(static_cast<float>(p.frame.x));
            packed.push_back(static_cast<float>(p.frame.y));
            packed.push_back(static_cast<float>(p.frame.width));
            packed.push_back(static_cast<float>(p.frame.height));
            packed.push_back(static_cast<float>(p.quarterTurns));
            packed.push_back(p.screen.touch ? 1.0f : 0.0f);
        }
        return packed;
    }

    std::array<float, 3> hitTestScreen(float x, float y, float viewWidth, float viewHeight) {
        if (viewWidth <= 0.0f || viewHeight <= 0.0f) return {0.0f, 0.0f, 0.0f};
        std::lock_guard<std::mutex> lock(screenMutex);
        const brum::ScreenManager manager = buildScreenManagerLocked();
        const auto placements = manager.place({0.0, 0.0, static_cast<double>(viewWidth), static_cast<double>(viewHeight)});
        const auto touch = brum::ScreenManager::hitTest({static_cast<double>(x), static_cast<double>(y)}, placements);
        if (!touch.pressed || touch.screenID != "secondary") return {0.0f, 0.0f, 0.0f};
        const float normX = std::clamp(static_cast<float>(touch.atlas.x * 2.0 - 1.0), -1.0f, 1.0f);
        const float normY = std::max(0.002f, std::clamp(static_cast<float>(touch.atlas.y * 2.0 - 1.0), -1.0f, 1.0f));
        return {1.0f, normX, normY};
    }

    void clearAudio() {
        std::lock_guard<std::mutex> guard(audioMutex);
        audio.clear();
    }

    int drainAudio(jshort *target, int capacity) {
        if (!target || capacity <= 0) return 0;
        std::lock_guard<std::mutex> guard(audioMutex);
        const int count = static_cast<int>(std::min<size_t>(audio.size(), static_cast<size_t>(capacity)));
        for (int index = 0; index < count; index++) {
            target[index] = audio.front();
            audio.pop_front();
        }
        return count;
    }

    enum class VideoFilterMode { None = 0, CasSharpen = 1, EdgeUpscale2x = 2, SharpBilinear = 3 };

    CoreFunctions core{};
    unsigned pixelFormat = BRUM_RETRO_PIXEL_FORMAT_0RGB1555;
    uint32_t inputMask = 0;
    bool suppressVideo = false;
    unsigned frameWidth = 0, frameHeight = 0;
    std::vector<uint32_t> frame;
    std::vector<uint32_t> filteredFrame;
    std::deque<int16_t> audio;
    std::mutex audioMutex;
    std::unordered_map<std::string, std::string> variables;
    std::string corePath, systemDirectory, saveDirectory;
    bool is3dsCore = false;
    bool isNdsCore = false;
    bool isMupen64Plus = false;
    int sampleRate = 48000;
    double frameRate = 60.0;
    std::atomic<float> contentAspectRatio{4.0f / 3.0f};
    std::atomic<int> videoFilterMode{static_cast<int>(VideoFilterMode::None)};
    std::atomic<bool> directFramePresented{false};
    std::atomic<bool> fillDisplay{false};
    std::atomic<bool> integerScaling{false};
    std::atomic<int16_t> pointerX{0}, pointerY{0};
    std::atomic<bool> pointerPressed{false};
    std::atomic<int> pointerLatchFrames{0};
    std::atomic<uint32_t> portMasks[4]{{0}, {0}, {0}, {0}};
    std::atomic<int16_t> portAnalogAxes[4][4]{};
    bool shutdownRequested = false;
    uint64_t framesRun = 0;
    uint64_t videoCallbackCount = 0;
    uint64_t videoNullCount = 0;
    uint64_t nonBlackFrameCount = 0;
    uint64_t directPresentCount = 0;
    uint64_t audioSampleCount = 0;
    uint64_t hwReadbackErrors = 0;
    std::string lastCoreLog;
    std::mutex logMutex;
    std::mutex memoryDescriptorsMutex;
    std::vector<brum_retro_memory_descriptor> memoryDescriptors;
    std::mutex raMutex;
    std::shared_ptr<brum::RetroAchievementsRuntime> raRuntime;
    std::atomic<bool> raMemoryMapDirty{false};
    int raMemorySyncAttempts = 0;
    uint64_t raNextMemorySyncFrame = 0;
    uint32_t raConsoleId = 0;
    std::unique_ptr<brum::pokedex::PokedexCaptureSession> pokedexSession;
    std::mutex pokedexMutex;
    std::vector<brum::pokedex::UniversalCaptureEvent> pendingPokedexCaptures;
    std::shared_ptr<_jobject> raCallbackGlobalRef;
    std::mutex screenMutex;
    std::string screenSystemId;
    brum::Layout screenLayout = brum::Layout::vertical;
    int screenQuarterTurns = 0;
    float screenScale = 1.0f;
    HardwareContext hardware;

    static std::string toLowerAscii(std::string value) {
        for (char &ch : value) {
            if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch - 'A' + 'a');
        }
        return value;
    }

    std::vector<retro_memory_descriptor> copyRetroMemoryDescriptors() {
        std::lock_guard<std::mutex> lock(memoryDescriptorsMutex);
        std::vector<retro_memory_descriptor> mapped;
        mapped.reserve(memoryDescriptors.size());
        for (const auto &d : memoryDescriptors) {
            retro_memory_descriptor item{};
            item.flags = d.flags;
            item.ptr = d.ptr;
            item.offset = d.offset;
            item.start = d.start;
            item.select = d.select;
            item.disconnect = d.disconnect;
            item.len = d.len;
            item.addrspace = d.addrspace;
            mapped.push_back(item);
        }
        return mapped;
    }

    void syncRetroAchievementsMemoryMapIfNeeded() {
        std::shared_ptr<brum::RetroAchievementsRuntime> ra;
        uint32_t consoleId = 0;
        {
            std::lock_guard<std::mutex> lock(raMutex);
            ra = raRuntime;
            consoleId = raConsoleId;
        }
        if (!ra || !gameLoaded || consoleId == 0) return;
        const bool dirty = raMemoryMapDirty.exchange(false, std::memory_order_acq_rel);
        if (dirty) {
            raMemorySyncAttempts = 0;
        } else if (ra->isMemoryReady() || raMemorySyncAttempts >= 5 || framesRun < raNextMemorySyncFrame) {
            return;
        }
        const auto mapped = copyRetroMemoryDescriptors();
        retro_memory_map map{mapped.empty() ? nullptr : const_cast<retro_memory_descriptor *>(mapped.data()), static_cast<unsigned>(mapped.size())};
        ra->configureMemoryMap(mapped.empty() ? nullptr : &map, consoleId);
        ++raMemorySyncAttempts;
        raNextMemorySyncFrame = framesRun + 30u;
    }

    void drainCooperativeStop() {
        if (!coreHandle) return;
        using stop_step_fn = bool (*)(void);
        auto stepFn = reinterpret_cast<stop_step_fn>(dlsym(coreHandle, "brum_retro_stop_step"));
        if (!stepFn) return;
        for (int attempt = 0; attempt < 200; ++attempt) {
            if (stepFn()) break;
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
    }

    void updateGeometry(const brum_retro_game_geometry &geom) {
        if (geom.aspect_ratio > 0.01f && std::isfinite(geom.aspect_ratio)) {
            contentAspectRatio.store(geom.aspect_ratio, std::memory_order_release);
        } else if (geom.base_width > 0 && geom.base_height > 0) {
            contentAspectRatio.store(static_cast<float>(geom.base_width) / static_cast<float>(geom.base_height), std::memory_order_release);
        }
    }

    void updateAvInfo(const brum_retro_system_av_info &av) {
        const double reportedSampleRate = av.timing.sample_rate;
        sampleRate = std::isfinite(reportedSampleRate) && reportedSampleRate >= 8000.0 && reportedSampleRate <= 192000.0
            ? static_cast<int>(std::lround(reportedSampleRate)) : 48000;
        frameRate = std::isfinite(av.timing.fps) && av.timing.fps >= 1.0 && av.timing.fps <= 1000.0
            ? av.timing.fps : 60.0;
        updateGeometry(av.geometry);
    }

    bool hasCustomSplitLayoutLocked(unsigned srcW, unsigned srcH) const {
        if (screenQuarterTurns != 0 || screenScale < 0.99f) return true;
        const bool nds = isNdsCore || screenSystemId == "nds";
        const bool threeDs = is3dsCore || screenSystemId == "3ds";
        if (nds && srcW >= 256u && srcH >= 384u && (srcH * 2u == srcW * 3u)) {
            return true;
        }
        if (threeDs && srcW >= 400u && srcH >= 480u && (srcW * 6u == srcH * 5u)) {
            return screenLayout != brum::Layout::vertical;
        }
        return false;
    }

    bool hasCustomSplitLayout() {
        std::lock_guard<std::mutex> lock(screenMutex);
        return hasCustomSplitLayoutLocked(frameWidth, frameHeight);
    }

    brum::ScreenManager buildScreenManagerLocked() const {
        brum::ScreenManager manager;
        manager.layout = screenLayout;
        manager.quarterTurns = screenQuarterTurns;
        manager.scale = static_cast<double>(screenScale);
        const bool nds = isNdsCore || screenSystemId == "nds";
        const bool threeDs = is3dsCore || screenSystemId == "3ds";
        const unsigned w = frameWidth > 0 ? frameWidth : (nds ? 256u : (threeDs ? 400u : 320u));
        const unsigned h = frameHeight > 0 ? frameHeight : (nds ? 384u : (threeDs ? 480u : 240u));
        if (nds && w >= 256u && h >= 384u && (h * 2u == w * 3u)) {
            manager.screens = {
                {"primary", "video", {0.0, 0.0, 1.0, 0.5}, 256.0, 192.0, false},
                {"secondary", "video", {0.0, 0.5, 1.0, 0.5}, 256.0, 192.0, true}
            };
        } else if (threeDs && w >= 400u && h >= 480u && (w * 6u == h * 5u)) {
            manager.screens = {
                {"primary", "video", {0.0, 0.0, 1.0, 0.5}, 400.0, 240.0, false},
                {"secondary", "video", {0.1, 0.5, 0.8, 0.5}, 320.0, 240.0, true}
            };
        } else {
            manager.screens = {
                {"primary", "video", {0.0, 0.0, 1.0, 1.0}, static_cast<double>(w), static_cast<double>(h), false}
            };
        }
        if (manager.screens.size() <= 1 || (!hasCustomSplitLayoutLocked(w, h) && threeDs)) {
            manager.gap = 0.0;
        }
        return manager;
    }

    static std::string inferPokedexSystemId(const std::string &path) {
        const auto dot = path.rfind('.');
        if (dot == std::string::npos) return {};
        std::string ext = path.substr(dot);
        for (char &ch : ext) {
            if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch - 'A' + 'a');
        }
        if (ext == ".gb") return "gb";
        if (ext == ".gbc" || ext == ".cgb" || ext == ".sgb") return "gbc";
        if (ext == ".gba" || ext == ".agb") return "gba";
        if (ext == ".nds" || ext == ".dsi" || ext == ".ids") return "nds";
        if (ext == ".3ds" || ext == ".cci" || ext == ".cxi") return "3ds";
        return {};
    }

    void initPokedexCaptureSession() {
        pokedexSession.reset();
        const std::string sysId = inferPokedexSystemId(romPath);
        if (sysId.empty()) return;

        brum::pokedex::PokedexHostContext ctx;
        ctx.systemId = sysId;
        if (!rom.empty()) {
            const size_t headerLen = std::min<size_t>(rom.size(), 0x5000u);
            ctx.romHeader.assign(rom.data(), rom.data() + headerLen);
        } else if (!romPath.empty()) {
            std::ifstream f(romPath, std::ios::binary);
            if (f) {
                std::vector<uint8_t> buf(0x5000u);
                f.read(reinterpret_cast<char *>(buf.data()), static_cast<std::streamsize>(buf.size()));
                const auto got = static_cast<size_t>(f.gcount());
                if (got > 0) {
                    buf.resize(got);
                    ctx.romHeader = std::move(buf);
                }
            }
        }
        if (ctx.romHeader.size() < 0xC0u) return;
        ctx.saveDirectory = saveDirectory;
        ctx.scanIntervalFrames = 30u;

        ctx.readMemoryMap = [this](uint32_t gbaAddress, uint8_t *outBuffer, size_t length) -> bool {
            if (!gameLoaded || !outBuffer || length == 0) return false;
            {
                std::lock_guard<std::mutex> lock(memoryDescriptorsMutex);
                for (const auto &desc : memoryDescriptors) {
                    if (!desc.ptr || desc.len == 0) continue;
                    const size_t addr = static_cast<size_t>(gbaAddress);
                    if (addr >= desc.start && addr <= desc.start + desc.len && length <= (desc.start + desc.len - addr)) {
                        std::memcpy(outBuffer, static_cast<const uint8_t *>(desc.ptr) + desc.offset + (addr - desc.start), length);
                        return true;
                    }
                }
            }
            if (core.getMemoryData && core.getMemorySize) {
                const void *sysRam = core.getMemoryData(BRUM_RETRO_MEMORY_SYSTEM_RAM);
                const size_t sysSize = core.getMemorySize(BRUM_RETRO_MEMORY_SYSTEM_RAM);
                if (sysRam && sysSize >= 0x40000u && gbaAddress >= 0x02000000u && gbaAddress < 0x02040000u &&
                    length <= static_cast<size_t>(0x02040000u - gbaAddress)) {
                    std::memcpy(outBuffer, static_cast<const uint8_t *>(sysRam) + (gbaAddress - 0x02000000u), length);
                    return true;
                }
                if (sysRam && sysSize >= 0x48000u && gbaAddress >= 0x03000000u && gbaAddress < 0x03008000u &&
                    length <= static_cast<size_t>(0x03008000u - gbaAddress)) {
                    std::memcpy(outBuffer, static_cast<const uint8_t *>(sysRam) + 0x40000u + (gbaAddress - 0x03000000u), length);
                    return true;
                }
            }
            return false;
        };
        ctx.getSystemRam = [this]() -> brum::pokedex::PokedexMemoryView {
            if (!gameLoaded || !core.getMemoryData || !core.getMemorySize) return {};
            const auto *ptr = static_cast<const uint8_t *>(core.getMemoryData(BRUM_RETRO_MEMORY_SYSTEM_RAM));
            const size_t sz = core.getMemorySize(BRUM_RETRO_MEMORY_SYSTEM_RAM);
            if (!ptr || sz == 0) return {};
            return {ptr, sz};
        };
        ctx.getSaveRam = [this]() -> brum::pokedex::PokedexMemoryView {
            if (!gameLoaded || !core.getMemoryData || !core.getMemorySize) return {};
            const auto *ptr = static_cast<const uint8_t *>(core.getMemoryData(BRUM_RETRO_MEMORY_SAVE_RAM));
            const size_t sz = core.getMemorySize(BRUM_RETRO_MEMORY_SAVE_RAM);
            if (!ptr || sz == 0) return {};
            return {ptr, sz};
        };

        auto onCapture = [this](const brum::pokedex::UniversalCaptureEvent &ev) {
            std::lock_guard<std::mutex> lock(pokedexMutex);
            if (pendingPokedexCaptures.size() < 256u) {
                pendingPokedexCaptures.push_back(ev);
            }
        };

        pokedexSession = brum::pokedex::PokedexCaptureSession::createSession(std::move(ctx), onCapture);
        if (pokedexSession) {
            pokedexSession->seedFromCurrentSave();
        }
    }

    std::vector<brum::pokedex::UniversalCaptureEvent> drainPokedexCaptures() {
        std::lock_guard<std::mutex> lock(pokedexMutex);
        std::vector<brum::pokedex::UniversalCaptureEvent> out;
        out.swap(pendingPokedexCaptures);
        return out;
    }

    std::vector<brum::pokedex::UniversalCaptureEvent> flushAndDrainPokedexCaptures() {
        if (pokedexSession) {
            pokedexSession->onSessionFlushOrExit();
        }
        return drainPokedexCaptures();
    }

    std::string diagnosticsJson() {
        std::string lastLog;
        {
            std::lock_guard<std::mutex> guard(logMutex);
            lastLog = lastCoreLog;
        }
        std::string escaped;
        escaped.reserve(lastLog.size());
        for (char ch : lastLog) {
            if (ch == '"' || ch == '\\') { escaped.push_back('\\'); escaped.push_back(ch); }
            else if (ch == '\n' || ch == '\r') { escaped.push_back(' '); }
            else if (static_cast<unsigned char>(ch) >= 0x20) { escaped.push_back(ch); }
        }
        return std::string("{\"framesRun\":") + std::to_string(framesRun) +
               ",\"videoCallbacks\":" + std::to_string(videoCallbackCount) +
               ",\"videoNullFrames\":" + std::to_string(videoNullCount) +
               ",\"nonBlackFrames\":" + std::to_string(nonBlackFrameCount) +
               ",\"directPresents\":" + std::to_string(directPresentCount) +
               ",\"audioSamples\":" + std::to_string(audioSampleCount) +
               ",\"hwReadbackErrors\":" + std::to_string(hwReadbackErrors) +
               ",\"hwActive\":" + (hardware.active() ? "true" : "false") +
               ",\"frameWidth\":" + std::to_string(frameWidth) +
               ",\"frameHeight\":" + std::to_string(frameHeight) +
               ",\"lastCoreLog\":\"" + escaped + "\"}";
    }

private:
    void *coreHandle{}; bool initialized = false, gameLoaded = false;
    std::string romPath, savePath; std::vector<uint8_t> rom;

    template<typename T> T symbol(const char *name) {
        void *value = dlsym(coreHandle, name);
        if (!value) throw std::runtime_error(std::string("Núcleo inválido: falta ") + name + ".");
        return reinterpret_cast<T>(value);
    }

    void loadSymbols() {
        core.apiVersion = symbol<retro_api_version_fn>("retro_api_version");
        core.initialize = symbol<retro_init_fn>("retro_init"); core.deinitialize = symbol<retro_deinit_fn>("retro_deinit");
        core.setEnvironment = symbol<retro_set_environment_fn>("retro_set_environment"); core.setVideo = symbol<retro_set_video_refresh_fn>("retro_set_video_refresh");
        core.setAudio = symbol<retro_set_audio_sample_fn>("retro_set_audio_sample"); core.setAudioBatch = symbol<retro_set_audio_sample_batch_fn>("retro_set_audio_sample_batch");
        core.setInputPoll = symbol<retro_set_input_poll_fn>("retro_set_input_poll"); core.setInputState = symbol<retro_set_input_state_fn>("retro_set_input_state");
        core.getSystemInfo = symbol<retro_get_system_info_fn>("retro_get_system_info"); core.getAVInfo = symbol<retro_get_system_av_info_fn>("retro_get_system_av_info");
        core.loadGame = symbol<retro_load_game_fn>("retro_load_game"); core.unloadGame = symbol<retro_unload_game_fn>("retro_unload_game"); core.run = symbol<retro_run_fn>("retro_run");
        core.setController = symbol<retro_set_controller_port_device_fn>("retro_set_controller_port_device");
        core.getMemoryData = symbol<retro_get_memory_data_fn>("retro_get_memory_data"); core.getMemorySize = symbol<retro_get_memory_size_fn>("retro_get_memory_size");
        core.serializeSize = symbol<retro_serialize_size_fn>("retro_serialize_size");
        core.serialize = symbol<retro_serialize_fn>("retro_serialize"); core.unserialize = symbol<retro_unserialize_fn>("retro_unserialize");
    }

    void restoreSave() {
        void *memory = core.getMemoryData(BRUM_RETRO_MEMORY_SAVE_RAM); size_t size = core.getMemorySize(BRUM_RETRO_MEMORY_SAVE_RAM);
        if (!memory || !size) return;
        std::ifstream file(savePath, std::ios::binary | std::ios::ate);
        if (!file || static_cast<size_t>(file.tellg()) != size) return;
        file.seekg(0, std::ios::beg); file.read(reinterpret_cast<char *>(memory), static_cast<std::streamsize>(size));
    }

    static bool isLoggedGraphicsOptionKey(const char *key) {
        if (!key) return false;
        return std::strcmp(key, "dolphin_efb_scale") == 0 ||
               std::strcmp(key, "dolphin_efb_scaled_copy") == 0 ||
               std::strcmp(key, "dolphin_disable_copy_filter") == 0 ||
               std::strcmp(key, "citra_resolution_factor") == 0 ||
               std::strcmp(key, "citra2018_resolution_factor") == 0 ||
               std::strcmp(key, "ppsspp_internal_resolution") == 0;
    }

    template <typename OptionDef>
    static std::vector<brum::core::OptionChoice> collectCoreOptionChoices(const OptionDef &def) {
        std::vector<brum::core::OptionChoice> choices;
        for (size_t i = 0; i < 128 && def.values[i].value; ++i) {
            choices.push_back(brum::core::OptionChoice{
                def.values[i].value,
                def.values[i].label ? def.values[i].label : ""
            });
        }
        return choices;
    }

    void registerOrReconcileCoreOption(const char *key,
                                       const char *defaultValue,
                                       const std::vector<brum::core::OptionChoice> &choices) {
        if (!key || !*key) return;
        auto it = variables.find(key);
        if (it != variables.end()) {
            const std::string requested = it->second;
            const auto res = brum::core::reconcileCoreOptionValue(key, requested, choices);
            if (res.changed) {
                it->second = res.applied;
            }
            if (res.changed || isLoggedGraphicsOptionKey(key)) {
                __android_log_print(
                    ANDROID_LOG_INFO,
                    "BrumCore",
                    "core option %s: requested='%s' applied='%s' matched=%s changed=%s",
                    key,
                    requested.c_str(),
                    res.applied.c_str(),
                    res.matchedCatalog ? "true" : "false",
                    res.changed ? "true" : "false");
            }
            return;
        }
        if (defaultValue) {
            variables[key] = defaultValue;
        } else if (!choices.empty()) {
            variables[key] = choices[0].value;
        }
    }

    static bool environment(unsigned command, void *data) {
        CoreSession *session = activeSession; if (!session) return false;
        switch (command) {
            case BRUM_RETRO_ENVIRONMENT_GET_CAN_DUPE: *static_cast<bool *>(data) = true; return true;
            case BRUM_RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
                unsigned format = *static_cast<unsigned *>(data); if (format > BRUM_RETRO_PIXEL_FORMAT_RGB565) return false;
                session->pixelFormat = format; return true;
            }
            case BRUM_RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: *static_cast<const char **>(data) = session->systemDirectory.c_str(); return true;
            case BRUM_RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            case BRUM_RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: *static_cast<const char **>(data) = session->saveDirectory.c_str(); return true;
            case BRUM_RETRO_ENVIRONMENT_GET_LANGUAGE: *static_cast<unsigned *>(data) = 9; return true;
            case BRUM_RETRO_ENVIRONMENT_SET_VARIABLES: {
                auto *variable = static_cast<brum_retro_variable *>(data);
                while (variable && variable->key) {
                    const std::string definition = variable->value ? variable->value : "";
                    const auto choices = brum::core::parseLegacyChoices(definition);
                    session->registerOrReconcileCoreOption(variable->key, nullptr, choices);
                    variable++;
                }
                return true;
            }
            case BRUM_RETRO_ENVIRONMENT_GET_VARIABLE: {
                auto *variable = static_cast<brum_retro_variable *>(data); if (!variable || !variable->key) return false;
                auto found = session->variables.find(variable->key); if (found == session->variables.end()) { variable->value = nullptr; return false; }
                variable->value = found->second.c_str(); return true;
            }
            case BRUM_RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *static_cast<bool *>(data) = false; return true;
            case BRUM_RETRO_ENVIRONMENT_GET_LOG_INTERFACE: {
                auto *callback = static_cast<brum_retro_log_callback *>(data); if (!callback) return false;
                callback->log = coreLog; return true;
            }
            case BRUM_RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE: *static_cast<int *>(data) = 3; return true;
            case BRUM_RETRO_ENVIRONMENT_SHUTDOWN:
                session->shutdownRequested = true;
                return true;
            case BRUM_RETRO_ENVIRONMENT_SET_HW_RENDER:
                return session->hardware.configure(static_cast<brum_retro_hw_render_callback *>(data));
            case BRUM_RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:
                return false;
            case BRUM_RETRO_ENVIRONMENT_GET_JIT_CAPABLE:
                if (data) *static_cast<bool *>(data) = true;
                return true;
            case BRUM_RETRO_ENVIRONMENT_SET_MEMORY_MAPS: {
                const auto *map = static_cast<const brum_retro_memory_map *>(data);
                {
                    std::lock_guard<std::mutex> lock(session->memoryDescriptorsMutex);
                    session->memoryDescriptors.clear();
                    if (map && map->descriptors && map->num_descriptors > 0 && map->num_descriptors <= 4096) {
                        session->memoryDescriptors.assign(map->descriptors, map->descriptors + map->num_descriptors);
                    }
                }
                session->raMemoryMapDirty.store(true, std::memory_order_release);
                return true;
            }
            case kBrumEnvSetGeometry: {
                if (!data) return false;
                session->updateGeometry(*static_cast<const brum_retro_game_geometry *>(data));
                return true;
            }
            case kBrumEnvSetSystemAvInfo: {
                if (!data) return false;
                session->updateAvInfo(*static_cast<const brum_retro_system_av_info *>(data));
                return true;
            }
            case kBrumEnvGetPreferredHwRender: {
                if (!data) return false;
                *static_cast<unsigned *>(data) = BRUM_RETRO_HW_CONTEXT_OPENGLES3;
                return true;
            }
            case kBrumEnvGetMessageInterfaceVersion: {
                if (data) *static_cast<unsigned *>(data) = 1u;
                return true;
            }
            case kBrumEnvSetMessage: {
                const auto *msg = static_cast<const BrumRetroMessage *>(data);
                if (msg && msg->msg) coreLog(1, "%s", msg->msg);
                return true;
            }
            case kBrumEnvSetMessageExt: {
                const auto *msg = static_cast<const BrumRetroMessageExt *>(data);
                if (msg && msg->msg) coreLog(static_cast<int>(msg->level), "%s", msg->msg);
                return true;
            }
            case kBrumEnvSetCoreOptions:
            case kBrumEnvSetCoreOptionsIntl: {
                if (!data) return false;
                const BrumRetroCoreOptionDefinition *defs = nullptr;
                if (command == kBrumEnvSetCoreOptionsIntl) {
                    const auto *intl = static_cast<const BrumRetroCoreOptionsIntl *>(data);
                    defs = (intl->local && intl->local->key) ? intl->local : intl->us;
                } else {
                    defs = static_cast<const BrumRetroCoreOptionDefinition *>(data);
                }
                if (defs) {
                    for (const auto *def = defs; def->key; ++def) {
                        session->registerOrReconcileCoreOption(
                            def->key, def->default_value, collectCoreOptionChoices(*def));
                    }
                }
                return true;
            }
            case BRUM_RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2:
            case BRUM_RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL: {
                if (!data) return false;
                const brum_retro_core_options_v2 *opts = nullptr;
                if (command == BRUM_RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL) {
                    const auto *intl = static_cast<const brum_retro_core_options_v2_intl *>(data);
                    opts = intl->local && intl->local->definitions ? intl->local : intl->us;
                } else {
                    opts = static_cast<const brum_retro_core_options_v2 *>(data);
                }
                if (opts && opts->definitions) {
                    for (const auto *def = opts->definitions; def->key; ++def) {
                        session->registerOrReconcileCoreOption(
                            def->key, def->default_value, collectCoreOptionChoices(*def));
                    }
                }
                return true;
            }
            case BRUM_RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
            case BRUM_RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
            case BRUM_RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME: return true;
            default: return false;
        }
    }

    static void video(const void *data, unsigned width, unsigned height, size_t pitch) {
        CoreSession *session = activeSession; if (!session || session->suppressVideo) return;
        ++session->videoCallbackCount;
        if (!data || !width || !height) {
            ++session->videoNullCount;
            return;
        }
        if (data == BRUM_RETRO_HW_FRAME_BUFFER_VALID) {
            session->frameWidth = width; session->frameHeight = height;
            const bool noFilter = session->videoFilterMode.load(std::memory_order_acquire) == static_cast<int>(VideoFilterMode::None);
            if (session->hardware.active() && noFilter && !session->hasCustomSplitLayout() &&
                session->hardware.presentDirect(
                    width,
                    height,
                    session->fillDisplay.load(std::memory_order_acquire),
                    session->integerScaling.load(std::memory_order_acquire),
                    session->contentAspectRatio.load(std::memory_order_acquire))) {
                session->directFramePresented.store(true, std::memory_order_release);
                ++session->nonBlackFrameCount;
                ++session->directPresentCount;
                return;
            }
            session->directFramePresented.store(false, std::memory_order_release);
            bool hasNonBlack = false;
            session->hardware.capture(width, height, session->frame, hasNonBlack, session->hwReadbackErrors);
            if (hasNonBlack) ++session->nonBlackFrameCount;
            return;
        }
        session->directFramePresented.store(false, std::memory_order_release);
        session->frameWidth = width; session->frameHeight = height; session->frame.resize(static_cast<size_t>(width) * height);
        bool hasNonBlack = false;
        for (unsigned y = 0; y < height; y++) {
            if (session->pixelFormat == BRUM_RETRO_PIXEL_FORMAT_XRGB8888) {
                auto *source = reinterpret_cast<const uint32_t *>(static_cast<const uint8_t *>(data) + y * pitch);
                for (unsigned x = 0; x < width; x++) {
                    const uint32_t px = 0xFF000000u | (source[x] & 0x00FFFFFFu);
                    session->frame[static_cast<size_t>(y) * width + x] = px;
                    if ((px & 0x00FFFFFFu) != 0) hasNonBlack = true;
                }
            } else {
                auto *source = reinterpret_cast<const uint16_t *>(static_cast<const uint8_t *>(data) + y * pitch);
                for (unsigned x = 0; x < width; x++) {
                    uint16_t value = source[x]; unsigned red, green, blue;
                    if (session->pixelFormat == BRUM_RETRO_PIXEL_FORMAT_RGB565) { red = ((value >> 11) & 31) * 255 / 31; green = ((value >> 5) & 63) * 255 / 63; blue = (value & 31) * 255 / 31; }
                    else { red = ((value >> 10) & 31) * 255 / 31; green = ((value >> 5) & 31) * 255 / 31; blue = (value & 31) * 255 / 31; }
                    const uint32_t px = 0xFF000000u | (red << 16) | (green << 8) | blue;
                    session->frame[static_cast<size_t>(y) * width + x] = px;
                    if ((px & 0x00FFFFFFu) != 0) hasNonBlack = true;
                }
            }
        }
        if (hasNonBlack) ++session->nonBlackFrameCount;
    }

    static void pushAudio(const int16_t *samples, size_t count) {
        CoreSession *session = activeSession; if (!session || !samples) return;
        constexpr size_t capacity = 262144;
        std::lock_guard<std::mutex> guard(session->audioMutex);
        session->audioSampleCount += count;
        for (size_t index = 0; index < count; index++) { if (session->audio.size() >= capacity) session->audio.pop_front(); session->audio.push_back(samples[index]); }
    }
    static void audioSample(int16_t left, int16_t right) { int16_t pair[] = {left, right}; pushAudio(pair, 2); }
    static size_t audioBatch(const int16_t *data, size_t frames) { pushAudio(data, frames * 2); return frames; }
    static void inputPoll() {}
    static int16_t inputState(unsigned port, unsigned device, unsigned index, unsigned id) {
        CoreSession *session = activeSession; if (!session || port >= 4) return 0;
        if (device == BRUM_RETRO_DEVICE_ANALOG && index < 2 && id < 2) {
            if (session->isMupen64Plus && index == 1) {
                uint32_t mask = session->portMasks[port].load(std::memory_order_relaxed);
                if (port == 0) mask |= session->inputMask;
                uint8_t cMask = static_cast<uint8_t>((mask >> 16) & 0x0Fu);
                if (cMask == 0) {
                    const int16_t rx = session->portAnalogAxes[port][2].load(std::memory_order_relaxed);
                    const int16_t ry = session->portAnalogAxes[port][3].load(std::memory_order_relaxed);
                    constexpr int16_t kCButtonThreshold = 11468;
                    if (rx < -kCButtonThreshold) cMask |= brum::N64CButton::cLeft;
                    if (rx > kCButtonThreshold) cMask |= brum::N64CButton::cRight;
                    if (ry < -kCButtonThreshold) cMask |= brum::N64CButton::cUp;
                    if (ry > kCButtonThreshold) cMask |= brum::N64CButton::cDown;
                }
                const brum::StickPosition pos = brum::n64CButtons(cMask);
                const double axisVal = (id == 0) ? pos.x : pos.y;
                return static_cast<int16_t>(std::lround(std::clamp(axisVal, -1.0, 1.0) * 32767.0));
            }
            return session->portAnalogAxes[port][index * 2 + id].load(std::memory_order_relaxed);
        }
        if (index != 0) return 0;
        if (device == BRUM_RETRO_DEVICE_JOYPAD && id <= 15) {
            uint32_t mask = session->portMasks[port].load(std::memory_order_relaxed);
            if (port == 0) mask |= session->inputMask;
            return (mask & (1u << id)) ? 1 : 0;
        }
        if (device == BRUM_RETRO_DEVICE_POINTER && port == 0) {
            if (id == BRUM_RETRO_DEVICE_ID_POINTER_X) return session->pointerX.load(std::memory_order_relaxed);
            if (id == BRUM_RETRO_DEVICE_ID_POINTER_Y) return session->pointerY.load(std::memory_order_relaxed);
            if (id == BRUM_RETRO_DEVICE_ID_POINTER_PRESSED || id == BRUM_RETRO_DEVICE_ID_POINTER_COUNT) {
                return (session->pointerPressed.load(std::memory_order_relaxed)
                        || session->pointerLatchFrames.load(std::memory_order_relaxed) > 0) ? 1 : 0;
            }
        }
        return 0;
    }

    static void coreLog(int level, const char *format, ...) {
        int priority = level >= 3 ? ANDROID_LOG_ERROR : (level == 2 ? ANDROID_LOG_WARN : ANDROID_LOG_INFO);
        char buffer[1024];
        va_list arguments; va_start(arguments, format);
        vsnprintf(buffer, sizeof(buffer), format ? format : "", arguments);
        va_end(arguments);
        __android_log_print(priority, "BRUMCore", "%s", buffer);
        CoreSession *session = activeSession;
        if (session && level >= 2) {
            std::lock_guard<std::mutex> guard(session->logMutex);
            session->lastCoreLog = buffer;
        }
    }
};

static std::string jstringValue(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *raw = env->GetStringUTFChars(value, nullptr); std::string result = raw ? raw : "";
    if (raw) env->ReleaseStringUTFChars(value, raw); return result;
}

static void throwJava(JNIEnv *env, const std::exception &error) {
    jclass type = env->FindClass("java/lang/IllegalStateException"); if (type) env->ThrowNew(type, error.what());
}

static std::unordered_map<std::string, std::string> parseCoreVarPairs(JNIEnv *env, jobjectArray pairs) {
    std::unordered_map<std::string, std::string> result;
    if (!pairs) return result;
    const jsize count = env->GetArrayLength(pairs);
    for (jsize i = 0; i + 1 < count; i += 2) {
        auto jKey = reinterpret_cast<jstring>(env->GetObjectArrayElement(pairs, i));
        auto jVal = reinterpret_cast<jstring>(env->GetObjectArrayElement(pairs, i + 1));
        std::string key = jstringValue(env, jKey);
        std::string val = jstringValue(env, jVal);
        if (jKey) env->DeleteLocalRef(jKey);
        if (jVal) env->DeleteLocalRef(jVal);
        if (!key.empty() && !val.empty()) result[key] = val;
    }
    return result;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeCreate(JNIEnv *env, jclass, jstring corePath, jstring romPath,
                                                                   jstring systemDirectory, jstring saveDirectory, jstring savePath) {
    try { return reinterpret_cast<jlong>(new CoreSession(jstringValue(env, corePath), jstringValue(env, romPath), jstringValue(env, systemDirectory), jstringValue(env, saveDirectory), jstringValue(env, savePath))); }
    catch (const std::exception &error) { throwJava(env, error); return 0; }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeCreateWithOptions(JNIEnv *env, jclass, jstring corePath, jstring romPath,
                                                                              jstring systemDirectory, jstring saveDirectory, jstring savePath,
                                                                              jobjectArray coreVarPairs) {
    try {
        auto extra = parseCoreVarPairs(env, coreVarPairs);
        return reinterpret_cast<jlong>(new CoreSession(jstringValue(env, corePath), jstringValue(env, romPath), jstringValue(env, systemDirectory), jstringValue(env, saveDirectory), jstringValue(env, savePath), extra));
    } catch (const std::exception &error) { throwJava(env, error); return 0; }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeDiagnostics(JNIEnv *env, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (!session) return env->NewStringUTF("{}");
    std::string json = session->diagnosticsJson();
    return env->NewStringUTF(json.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeRunFrames(JNIEnv *env, jclass, jlong handle, jint count, jint inputMask) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (!session) return;
    try { session->runFrames(count, static_cast<uint32_t>(inputMask)); }
    catch (const std::exception &error) { throwJava(env, error); }
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetPointer(JNIEnv *, jclass, jlong handle, jint x, jint y, jboolean pressed) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session) session->setPointer(static_cast<int16_t>(std::clamp(x, -32767, 32767)), static_cast<int16_t>(std::clamp(y, -32767, 32767)), pressed == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetAnalog(JNIEnv *, jclass, jlong handle, jint port, jint stick, jint axis, jint value) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session && port >= 0 && stick >= 0 && axis >= 0) {
        session->setAnalog(static_cast<unsigned>(port), static_cast<unsigned>(stick), static_cast<unsigned>(axis),
                           static_cast<int16_t>(std::clamp(value, -32767, 32767)));
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetPortMask(JNIEnv *, jclass, jlong handle, jint port, jint mask) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session && port >= 0) {
        session->setPortMask(static_cast<unsigned>(port), static_cast<uint32_t>(mask));
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeCopyFrame(JNIEnv *env, jclass, jlong handle, jintArray target) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    return session ? session->copyFrame(env, target) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetVideoFilterMode(JNIEnv *env, jclass, jlong handle, jstring mode) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session) session->setVideoFilterMode(jstringValue(env, mode));
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetDisplaySurface(JNIEnv *env, jclass, jlong handle, jobject surface) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session) session->setDisplaySurface(env, surface);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetDisplayOptions(JNIEnv *, jclass, jlong handle, jboolean fillDisplay, jboolean integerScaling) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session) session->setDisplayOptions(fillDisplay == JNI_TRUE, integerScaling == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSetScreenConfig(JNIEnv *env, jclass, jlong handle,
                                                                              jstring systemId, jint layoutOrdinal,
                                                                              jint quarterTurns, jfloat scale) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session) session->setScreenConfig(jstringValue(env, systemId), static_cast<int>(layoutOrdinal), static_cast<int>(quarterTurns), static_cast<float>(scale));
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativePlaceScreens(JNIEnv *env, jclass, jlong handle,
                                                                           jfloat viewWidth, jfloat viewHeight) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (!session) return nullptr;
    const std::vector<float> packed = session->placeScreens(static_cast<float>(viewWidth), static_cast<float>(viewHeight));
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    if (out && !packed.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return out;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeHitTestScreen(JNIEnv *env, jclass, jlong handle,
                                                                            jfloat x, jfloat y,
                                                                            jfloat viewWidth, jfloat viewHeight) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    const std::array<float, 3> hit = session
        ? session->hitTestScreen(static_cast<float>(x), static_cast<float>(y), static_cast<float>(viewWidth), static_cast<float>(viewHeight))
        : std::array<float, 3>{0.0f, 0.0f, 0.0f};
    jfloatArray out = env->NewFloatArray(3);
    if (out) env->SetFloatArrayRegion(out, 0, 3, hit.data());
    return out;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeVirtualControlProfile(JNIEnv *env, jclass, jstring systemId) {
    std::string normalized = jstringValue(env, systemId);
    for (char &ch : normalized) {
        if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch - 'A' + 'a');
    }
    const auto profile = brum::virtualControlProfile(normalized);
    jint values[7] = {0, 0, 0, 0, 0, 0, 0};
    if (profile.has_value()) {
        values[0] = 1;
        values[1] = static_cast<jint>(profile->face);
        values[2] = profile->leftStick ? 1 : 0;
        values[3] = profile->rightStick ? 1 : 0;
        values[4] = profile->select ? 1 : 0;
        values[5] = profile->shoulders ? 1 : 0;
        values[6] = profile->triggers ? 1 : 0;
    }
    jintArray out = env->NewIntArray(7);
    if (out) env->SetIntArrayRegion(out, 0, 7, values);
    return out;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeDrainAudio(JNIEnv *env, jclass, jlong handle, jshortArray target) {
    auto *session = reinterpret_cast<CoreSession *>(handle); if (!session || !target) return 0;
    jsize capacity = env->GetArrayLength(target);
    std::vector<jshort> values(static_cast<size_t>(capacity));
    jsize count = static_cast<jsize>(session->drainAudio(values.data(), capacity));
    if (!count) return 0;
    env->SetShortArrayRegion(target, 0, count, values.data()); return count;
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeClearAudio(JNIEnv *, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle); if (session) session->clearAudio();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSampleRate(JNIEnv *, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle); return session ? session->sampleRate : 48000;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeFrameRate(JNIEnv *, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle); return session ? session->frameRate : 60.0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativePersist(JNIEnv *, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle); if (session) session->persist();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeSaveState(JNIEnv *env, jclass, jlong handle, jstring path) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    return session && session->saveState(jstringValue(env, path)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeLoadState(JNIEnv *env, jclass, jlong handle, jstring path) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    return session && session->loadState(jstringValue(env, path)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeHashRomForRetroAchievements(JNIEnv *env, jclass, jstring romPath, jint consoleId) {
    const std::string path = jstringValue(env, romPath);
    if (path.empty() || consoleId <= 0) return env->NewStringUTF("");
    rc_hash_iterator_t iterator;
    rc_hash_initialize_iterator(&iterator, path.c_str(), nullptr, 0);
    char hash[33] = {};
    const int generated = rc_hash_generate(hash, static_cast<uint32_t>(consoleId), &iterator);
    rc_hash_destroy_iterator(&iterator);
    if (!generated || hash[0] == '\0') return env->NewStringUTF("");
    std::string lower(hash);
    for (char &ch : lower) {
        if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch - 'A' + 'a');
    }
    return env->NewStringUTF(lower.size() == 32 ? lower.c_str() : "");
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeConfigureRetroAchievements(JNIEnv *env, jclass, jlong handle, jint consoleId,
                                                                                       jstring username, jstring token, jstring userAgent, jobject callbackObj) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (session && consoleId > 0) {
        session->configureRetroAchievements(env, static_cast<uint32_t>(consoleId), jstringValue(env, username), jstringValue(env, token), jstringValue(env, userAgent), callbackObj);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeCompleteHttp(JNIEnv *env, jclass, jlong requestId, jint httpStatus, jstring responseBody) {
    completeRaHttpRequest(requestId, static_cast<int>(httpStatus), jstringValue(env, responseBody));
}

static jobjectArray serializePokedexEvents(JNIEnv *env, const std::vector<brum::pokedex::UniversalCaptureEvent> &events) {
    jclass stringClass = env->FindClass("java/lang/String");
    if (!stringClass) return nullptr;
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(events.size()), stringClass, nullptr);
    env->DeleteLocalRef(stringClass);
    if (!arr) return nullptr;
    for (std::size_t i = 0; i < events.size(); ++i) {
        const auto &ev = events[i];
        std::string serialized = brum::pokedexCaptureJson(ev, ev.gameTitle.empty() ? std::string("Pokémon") : ev.gameTitle);
        jstring jstr = env->NewStringUTF(serialized.c_str());
        if (jstr) {
            env->SetObjectArrayElement(arr, static_cast<jsize>(i), jstr);
            env->DeleteLocalRef(jstr);
        }
    }
    return arr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeDrainPokedexCaptures(JNIEnv *env, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (!session) return nullptr;
    return serializePokedexEvents(env, session->drainPokedexCaptures());
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeFlushAndDrainPokedexCaptures(JNIEnv *env, jclass, jlong handle) {
    auto *session = reinterpret_cast<CoreSession *>(handle);
    if (!session) return nullptr;
    return serializePokedexEvents(env, session->flushAndDrainPokedexCaptures());
}

extern "C" JNIEXPORT void JNICALL
Java_com_brumclassics_mobile_emulation_BrumCoreBridge_nativeDestroy(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<CoreSession *>(handle);
}
