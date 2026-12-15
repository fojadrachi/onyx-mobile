// JNI-Bruecke zum Discord Social SDK fuer die Rich Presence (siehe DiscordPresence.kt).
// Alle Funktionen werden vom selben Java-Thread aufgerufen, der auch RunCallbacks() ausfuehrt;
// darum laufen auch alle SDK-Callbacks (und die Rueckrufe nach Kotlin) auf diesem Thread.
//
// Zwei Wege zur Presence:
//  1. Ohne Anmeldung (SDK 1.10+, Android 7+): UpdateRichPresence ohne Connect geht ueber RPC an die
//     installierte, angemeldete Discord-App.
//  2. Fallback mit Kontoverknuepfung: OAuth2 mit PKCE (oeffentlicher Client, kein Secret), Scopes
//     "openid sdk.social_layer_presence"; danach UpdateToken + Connect, die Presence geht ueber
//     Discords Server. Der Refresh-Token wird in Kotlin gespeichert.

#include <jni.h>
#include <android/log.h>

#include <memory>
#include <optional>
#include <string>

#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {

constexpr const char* kTag = "DiscordPresence";

std::unique_ptr<discordpp::Client> gClient;
uint64_t gAppId = 0;
JavaVM* gVm = nullptr;
jclass gBridge = nullptr;  // de.fojadrachi.onyx.discord.DiscordPresence (globale Referenz)

// Zuletzt gesendete Presence, damit sie nach dem Verbinden (Weg 2) erneut gesetzt werden kann.
struct Plan {
    std::string details, state, artwork;
    bool hasArtwork = false;
    int64_t startMs = 0, endMs = 0;
};
std::optional<Plan> gLast;

std::string toString(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

// Discord verlangt fuer Details/State mindestens 2 Zeichen.
std::optional<std::string> textOrNone(std::string value) {
    if (value.size() < 2) return std::nullopt;
    return value;
}

JNIEnv* env() {
    JNIEnv* e = nullptr;
    if (gVm == nullptr || gVm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_6) != JNI_OK) return nullptr;
    return e;
}

// Ruft eine statische Kotlin-Methode (String) -> Unit auf.
void callBridge(const char* method, const std::string& arg) {
    JNIEnv* e = env();
    if (e == nullptr || gBridge == nullptr) return;
    jmethodID id = e->GetStaticMethodID(gBridge, method, "(Ljava/lang/String;)V");
    if (id == nullptr) { e->ExceptionClear(); return; }
    jstring s = e->NewStringUTF(arg.c_str());
    e->CallStaticVoidMethod(gBridge, id, s);
    e->DeleteLocalRef(s);
    if (e->ExceptionCheck()) e->ExceptionClear();
}

void sendPlan(const Plan& plan) {
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Listening);
    // Ohne Namen zeigt Discord auf dem Handy "Hört Game zu" (Standard: Name des "Spiels").
    activity.SetName("Playtube Onyx Mobile");
    // Statuszeile "Hoert <Titel> zu" statt des Namens der Discord-Anwendung.
    activity.SetStatusDisplayType(discordpp::StatusDisplayTypes::Details);
    activity.SetDetails(textOrNone(plan.details));
    activity.SetState(textOrNone(plan.state));
    if (plan.hasArtwork) {
        discordpp::ActivityAssets assets;
        assets.SetLargeImage(plan.artwork);
        activity.SetAssets(assets);
    }
    if (plan.startMs > 0) {
        discordpp::ActivityTimestamps timestamps;
        timestamps.SetStart(static_cast<uint64_t>(plan.startMs));
        if (plan.endMs > 0) timestamps.SetEnd(static_cast<uint64_t>(plan.endMs));
        activity.SetTimestamps(timestamps);
    }
    gClient->UpdateRichPresence(std::move(activity), [](discordpp::ClientResult result) {
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_WARN, kTag, "UpdateRichPresence: %s", result.Error().c_str());
        }
    });
}

// Neue Tokens: Refresh-Token an Kotlin zum Speichern, Access-Token ans SDK, dann verbinden.
void useTokens(discordpp::ClientResult result, std::string accessToken, std::string refreshToken) {
    if (!gClient) return;
    if (!result.Successful()) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "Token: %s", result.Error().c_str());
        callBridge("onLinkFailed", result.Error());
        return;
    }
    callBridge("onRefreshToken", refreshToken);
    gClient->UpdateToken(discordpp::AuthorizationTokenType::Bearer, std::move(accessToken),
                         [](discordpp::ClientResult r) {
                             if (r.Successful() && gClient) gClient->Connect();
                             else __android_log_print(ANDROID_LOG_WARN, kTag, "UpdateToken: %s", r.Error().c_str());
                         });
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    gVm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeInit(JNIEnv* e, jobject self, jlong applicationId,
                                                      jstring refreshToken) {
    if (gClient) return;
    if (gBridge == nullptr) {
        jclass cls = e->GetObjectClass(self);
        gBridge = static_cast<jclass>(e->NewGlobalRef(cls));
        e->DeleteLocalRef(cls);
    }
    gAppId = static_cast<uint64_t>(applicationId);
    gClient = std::make_unique<discordpp::Client>();
    gClient->SetApplicationId(gAppId);
    gClient->SetStatusChangedCallback(
      [](discordpp::Client::Status status, discordpp::Client::Error, int32_t) {
          __android_log_print(ANDROID_LOG_INFO, kTag, "Status: %s", discordpp::Client::StatusToString(status).c_str());
          // Nach dem Verbinden (Weg 2) die letzte Presence erneut setzen.
          if (status == discordpp::Client::Status::Ready && gLast) sendPlan(*gLast);
      });
    __android_log_print(ANDROID_LOG_INFO, kTag, "Client bereit (SDK %d.%d.%d)",
                        discordpp::Client::GetVersionMajor(), discordpp::Client::GetVersionMinor(),
                        discordpp::Client::GetVersionPatch());

    std::string token = toString(e, refreshToken);
    if (!token.empty()) {
        gClient->RefreshToken(gAppId, token,
                              [](discordpp::ClientResult result, std::string access, std::string refresh,
                                 discordpp::AuthorizationTokenType, int32_t, std::string) {
                                  // Abgelaufene/widerrufene Verknuepfung: vergessen, Weg 1 bleibt.
                                  if (!result.Successful()) callBridge("onRefreshToken", "");
                                  useTokens(result, std::move(access), std::move(refresh));
                              });
    }
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeLink(JNIEnv*, jobject) {
    if (!gClient) return;
    // PKCE ist auf Mobilgeraeten Pflicht; ohne eigenes Backend (oeffentlicher Client) kein Secret.
    auto verifier = std::make_shared<discordpp::AuthorizationCodeVerifier>(gClient->CreateAuthorizationCodeVerifier());
    discordpp::AuthorizationArgs args;
    args.SetClientId(gAppId);
    args.SetScopes(discordpp::Client::GetDefaultPresenceScopes());
    args.SetCodeChallenge(verifier->Challenge());
    gClient->Authorize(args, [verifier](discordpp::ClientResult result, std::string code, std::string redirectUri) {
        if (!gClient) return;
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_WARN, kTag, "Authorize: %s", result.Error().c_str());
            callBridge("onLinkFailed", result.Error());
            return;
        }
        gClient->GetToken(gAppId, code, verifier->Verifier(), redirectUri,
                          [](discordpp::ClientResult r, std::string access, std::string refresh,
                             discordpp::AuthorizationTokenType, int32_t, std::string) {
                              useTokens(r, std::move(access), std::move(refresh));
                          });
    });
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeUnlink(JNIEnv* e, jobject, jstring refreshToken) {
    if (!gClient) return;
    gClient->Disconnect();
    std::string token = toString(e, refreshToken);
    if (!token.empty()) {
        gClient->RevokeToken(gAppId, token, [](discordpp::ClientResult r) {
            if (!r.Successful()) __android_log_print(ANDROID_LOG_WARN, kTag, "RevokeToken: %s", r.Error().c_str());
        });
    }
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeUpdate(JNIEnv* env, jobject, jstring details,
                                                        jstring state, jstring artworkUrl,
                                                        jlong startMs, jlong endMs) {
    if (!gClient) return;
    Plan plan;
    plan.details = toString(env, details);
    plan.state = toString(env, state);
    plan.hasArtwork = artworkUrl != nullptr;
    plan.artwork = toString(env, artworkUrl);
    plan.startMs = startMs;
    plan.endMs = endMs;
    gLast = plan;
    sendPlan(plan);
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeClear(JNIEnv*, jobject) {
    gLast.reset();
    if (gClient) gClient->ClearRichPresence();
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeRunCallbacks(JNIEnv*, jobject) {
    discordpp::RunCallbacks();
}

JNIEXPORT void JNICALL
Java_de_fojadrachi_onyx_discord_DiscordPresence_nativeShutdown(JNIEnv*, jobject) {
    gLast.reset();
    if (gClient) gClient->ClearRichPresence();
    discordpp::RunCallbacks();
    gClient.reset();
}

}  // extern "C"
