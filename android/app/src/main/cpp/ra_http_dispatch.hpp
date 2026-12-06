#ifndef BRUM_ANDROID_RA_HTTP_DISPATCH_HPP
#define BRUM_ANDROID_RA_HTTP_DISPATCH_HPP

#include <jni.h>
#include <string>

namespace brum { namespace android {

// Returns whether Java accepted this dispatch. The caller owns request completion.
inline bool dispatchRaHttpRequest(JNIEnv *env, jobject target, jmethodID method, jlong requestId,
                                 const std::string &url, const std::string &post,
                                 const std::string &contentType) {
    if (!env) return false;
    if (!target || !method || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    jstring jUrl = env->NewStringUTF(url.c_str());
    jstring jPost = nullptr;
    jstring jType = nullptr;
    if (jUrl && !env->ExceptionCheck()) jPost = env->NewStringUTF(post.c_str());
    if (jPost && !env->ExceptionCheck()) jType = env->NewStringUTF(contentType.c_str());
    bool accepted = false;
    if (jType && !env->ExceptionCheck()) {
        env->CallVoidMethod(target, method, requestId, jUrl, jPost, jType);
        accepted = !env->ExceptionCheck();
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (jUrl) env->DeleteLocalRef(jUrl);
    if (jPost) env->DeleteLocalRef(jPost);
    if (jType) env->DeleteLocalRef(jType);
    return accepted;
}

}}
#endif
