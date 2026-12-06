#include "ra_http_dispatch.hpp"
#include <cstdarg>
#include <cstdio>
#include <stdexcept>

namespace {
struct State {
    int allocation = 0;
    int failAllocation = 0;
    int deleted = 0;
    int dispatched = 0;
    bool pendingException = false;
    bool throwOnDispatch = false;
} state;

jstring JNICALL newString(JNIEnv *, const char *) {
    ++state.allocation;
    if (state.allocation == state.failAllocation) {
        state.pendingException = true;
        return nullptr;
    }
    return reinterpret_cast<jstring>(static_cast<uintptr_t>(state.allocation + 1));
}
void JNICALL deleteRef(JNIEnv *, jobject ref) { if (ref) ++state.deleted; }
jboolean JNICALL exceptionCheck(JNIEnv *) { return state.pendingException ? JNI_TRUE : JNI_FALSE; }
void JNICALL exceptionClear(JNIEnv *) { state.pendingException = false; }
void JNICALL callVoidMethod(JNIEnv *, jobject, jmethodID, va_list) {
    ++state.dispatched;
    if (state.throwOnDispatch) state.pendingException = true;
}
int checks = 0;
void check(bool value, const char *message) {
    ++checks;
    if (!value) throw std::runtime_error(message);
}
bool dispatch(JNIEnv *env, jobject target = reinterpret_cast<jobject>(1),
              jmethodID method = reinterpret_cast<jmethodID>(1)) {
    return brum::android::dispatchRaHttpRequest(env, target, method, 7,
        "https://retroachievements.org/dorequest.php", "r=fixture", "application/x-www-form-urlencoded");
}
}

int main() {
    JNINativeInterface table{};
    table.NewStringUTF = newString;
    table.DeleteLocalRef = deleteRef;
    table.ExceptionCheck = exceptionCheck;
    table.ExceptionClear = exceptionClear;
    table.CallVoidMethodV = callVoidMethod;
    JNIEnv env{&table};
    try {
        state = {};
        check(dispatch(&env), "successful dispatch accepted");
        check(state.dispatched == 1 && state.deleted == 3, "successful refs cleaned");
        state = {}; state.throwOnDispatch = true;
        check(!dispatch(&env), "Java dispatch exception must fail request");
        check(!state.pendingException && state.deleted == 3, "dispatch exception cleared after cleanup");
        for (int failed = 1; failed <= 3; ++failed) {
            state = {}; state.failAllocation = failed;
            check(!dispatch(&env), "JNI string allocation must fail request");
            check(state.dispatched == 0, "never call Java with failed allocation");
            check(!state.pendingException && state.deleted == failed - 1, "allocation refs cleaned");
        }
        state = {}; state.pendingException = true;
        check(!dispatch(&env), "preexisting exception must fail dispatch");
        check(state.allocation == 0 && !state.pendingException, "do not allocate while exception pending");
        state = {};
        check(!dispatch(nullptr), "unavailable env fails");
        check(!dispatch(&env, nullptr), "unavailable target fails");
        check(!dispatch(&env, reinterpret_cast<jobject>(1), nullptr), "unavailable method fails");
        std::printf("ra_http_dispatch_tests PASS checks=%d\n", checks);
        return 0;
    } catch (const std::exception &error) {
        std::fprintf(stderr, "FAIL check=%d %s\n", checks, error.what());
        return 1;
    }
}
