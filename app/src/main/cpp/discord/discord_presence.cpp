// Rich Presence through Discord's official Social SDK, for SocialSdkPresence.kt.
//
// Unauthenticated RPC: the SDK binds to the installed Discord app over its own
// AIDL service and sets the presence there, with nothing but our application
// id. No account token, no Connect(). Only built when the SDK's AAR is in
// app/libs (see CMakeLists.txt); every call comes from one Kotlin thread.

#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>

#include <android/log.h>
#include <jni.h>

#include <memory>
#include <optional>
#include <string>

namespace {

constexpr const char* kTag = "LayaDiscordSdk";
constexpr const char* kActivityName = "Laya";

std::shared_ptr<discordpp::Client> client;

std::optional<std::string> optString(JNIEnv* env, jstring value) {
    if (value == nullptr) return std::nullopt;
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    if (out.empty()) return std::nullopt;
    return out;
}

discordpp::Client& clientFor(jlong applicationId) {
    if (!client) {
        client = std::make_shared<discordpp::Client>();
        client->AddLogCallback(
            [](std::string message, discordpp::LoggingSeverity severity) {
                __android_log_print(
                    severity >= discordpp::LoggingSeverity::Warning ? ANDROID_LOG_WARN
                                                                    : ANDROID_LOG_DEBUG,
                    kTag, "sdk: %s", message.c_str());
            },
            discordpp::LoggingSeverity::Verbose);
        client->SetApplicationId(static_cast<uint64_t>(applicationId));
    }
    return *client;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_music_laya_data_discord_SocialSdkPresence_nativeUpdate(
    JNIEnv* env, jclass, jlong applicationId, jint type, jint statusDisplay,
    jstring details, jstring detailsUrl, jstring state, jstring largeImage,
    jstring largeText, jlong startMs, jlong endMs, jobjectArray buttonLabels,
    jobjectArray buttonUrls) {
    discordpp::Activity activity;
    // Without it Discord's mobile client heads the card "Listening to Game"
    // instead of reading the application's name.
    activity.SetName(kActivityName);
    activity.SetType(static_cast<discordpp::ActivityTypes>(type));
    activity.SetStatusDisplayType(static_cast<discordpp::StatusDisplayTypes>(statusDisplay));
    activity.SetDetails(optString(env, details));
    activity.SetDetailsUrl(optString(env, detailsUrl));
    activity.SetState(optString(env, state));

    discordpp::ActivityAssets assets;
    assets.SetLargeImage(optString(env, largeImage));
    assets.SetLargeText(optString(env, largeText));
    activity.SetAssets(assets);

    if (startMs > 0 && endMs > startMs) {
        discordpp::ActivityTimestamps timestamps;
        timestamps.SetStart(static_cast<uint64_t>(startMs));
        timestamps.SetEnd(static_cast<uint64_t>(endMs));
        activity.SetTimestamps(timestamps);
    }

    const jsize buttons = env->GetArrayLength(buttonLabels);
    for (jsize i = 0; i < buttons; ++i) {
        auto label = optString(env, static_cast<jstring>(env->GetObjectArrayElement(buttonLabels, i)));
        auto url = optString(env, static_cast<jstring>(env->GetObjectArrayElement(buttonUrls, i)));
        if (!label || !url) continue;
        discordpp::ActivityButton button;
        button.SetLabel(*label);
        button.SetUrl(*url);
        activity.AddButton(button);
    }

    clientFor(applicationId).UpdateRichPresence(
        std::move(activity), [](const discordpp::ClientResult& result) {
            if (result.Successful()) {
                __android_log_print(ANDROID_LOG_DEBUG, kTag, "presence updated");
            } else {
                __android_log_print(ANDROID_LOG_WARN, kTag, "presence failed: %s",
                                    result.Error().c_str());
            }
        });
}

extern "C" JNIEXPORT void JNICALL
Java_com_music_laya_data_discord_SocialSdkPresence_nativeClear(JNIEnv*, jclass) {
    if (client) client->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
Java_com_music_laya_data_discord_SocialSdkPresence_nativeRunCallbacks(JNIEnv*, jclass) {
    discordpp::RunCallbacks();
}
