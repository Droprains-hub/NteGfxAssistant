// Verified China 3.8.1 and 4.0.0 builds. Use the existing Wwise stream and its original lifetime.
// No music data is bundled. Custom audio is already converted before launch.
#include <android/log.h>
#include <atomic>
#include <link.h>
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>
#include "And64InlineHook.hpp"

namespace {
constexpr char kTag[] = "NteGfxMusic";
constexpr int kLength = 13;
constexpr int kCapacity = 512;
constexpr int kCustom = -1;
constexpr char16_t kCustomPath[] = u"../../../Client/Saved/NteLoginMusic.wem";
constexpr int kCustomCount = sizeof(kCustomPath) / sizeof(char16_t);
static_assert(kCustomCount <= kCapacity);

constexpr const char16_t *songFile(int id) {
    switch (id) {
        case 616565208: return u"616565208.wem";
        case 249599312: return u"249599312.wem";
        case 861217022: return u"861217022.wem";
        case 315337988: return u"315337988.wem";
        case 850473673: return u"850473673.wem";
        default: return nullptr;
    }
}

std::atomic<int> selectedId{0};

struct Path {
    const char16_t *data;
    int32_t num;
    int32_t max;
};

constexpr char16_t lower(char16_t c) {
    return c >= 'A' && c <= 'Z' ? c + ('a' - 'A') : c;
}

template<int N>
constexpr bool matches(const char16_t *text, const char16_t (&pattern)[N]) {
    for (int i = 0; i < N - 1; ++i) {
        char16_t c = text[i];
        if ((c == '\\' ? '/' : lower(c)) != pattern[i]) return false;
    }
    return true;
}

// Only the six music sources from play_login_bgm. Its separate silence cue must pass through.
constexpr int loginTrack(const Path &path) {
    if (!path.data || path.num <= kLength || path.num > kCapacity ||
        path.num > path.max || path.data[path.num - 1] != 0) return 0;
    const int length = path.num - 1;
    const char16_t *text = path.data;
    int i = length - kLength;
    if (i < 6 || (i > 6 && text[i - 7] != '/' && text[i - 7] != '\\') ||
        !matches(text + i - 6, u"media/")) return 0;
    const char16_t *name = text + i;
    if (matches(name, u"616565208.wem")) return 616565208;
    if (matches(name, u"249599312.wem")) return 249599312;
    if (matches(name, u"315337988.wem")) return 315337988;
    if (matches(name, u"545822058.wem")) return 545822058;
    if (matches(name, u"861217022.wem")) return 861217022;
    if (matches(name, u"850473673.wem")) return 850473673;
    return 0;
}

template<int N>
constexpr int test(const char16_t (&path)[N]) { return loginTrack({path, N, N}); }
static_assert(test(u"../../../Client/Content/WwiseAudio_Generated/Media/315337988.wem") == 315337988);
static_assert(test(u"Media/249599312.wem") == 249599312);
static_assert(test(u"Media\\545822058.WEM") == 545822058);
static_assert(test(u"/media/861217022.wem") == 861217022);
static_assert(test(u"Media/616565208.wem") == 616565208);
static_assert(matches(songFile(616565208), u"616565208.wem"));
static_assert(matches(songFile(249599312), u"249599312.wem"));
static_assert(matches(songFile(861217022), u"861217022.wem"));
static_assert(matches(songFile(315337988), u"315337988.wem"));
static_assert(songFile(545822058) == nullptr && songFile(0) == nullptr);
static_assert(test(u"Media/zh/315337988.wem") == 0);
static_assert(test(u"OtherMedia/315337988.wem") == 0);
static_assert(test(u"Media/315337988.bnk") == 0);
static_assert(test(u"Media/315337987.wem") == 0);
static_assert(test(u"") == 0);
static_assert(test(u"Media/315337988.wem.bak") == 0);
static_assert(test(u"Media/315337988.wem/extra") == 0);
static_assert(test(u"Media/850473673.wem") == 850473673);
static_assert(matches(songFile(850473673), u"850473673.wem"));
static_assert(test(u"Media/324921673.wem") == 0);
static_assert(test(u"Media/8412369.wem") == 0);
static_assert(test(u"Media/541521589.wem") == 0);
static_assert(loginTrack({nullptr, 20, 20}) == 0);
static_assert(loginTrack({u"Media/315337988.wem", 19, 20}) == 0);
static_assert(loginTrack({u"Media/315337988.wem", 20, 19}) == 0);
static_assert(loginTrack({u"", -1, 0}) == 0);
static_assert(loginTrack({u"", kCapacity + 1, kCapacity + 1}) == 0);

using CreateHandle = void (*)(void *, void **, const Path &, void *);
CreateHandle original = nullptr;

// CreateFileCacheHandle copies this const FString into the new handle synchronously.
void createMusicHandle(void *cache, void **out, const Path &path, void *completion) {
    const int track = loginTrack(path);
    if (!track) return original(cache, out, path, completion);
    const int target = selectedId.load();
    if (target == kCustom) {
        const Path custom{kCustomPath, kCustomCount, kCustomCount};
        __android_log_print(ANDROID_LOG_INFO, kTag, "Login Wwise stream %d -> custom", track);
        return original(cache, out, custom, completion);
    }
    const auto *song = songFile(target);
    if (!song || track == target) {
        if (song) __android_log_print(ANDROID_LOG_INFO, kTag, "Login Wwise stream %d retained", track);
        return original(cache, out, path, completion);
    }

    char16_t local[kCapacity];
    const int prefix = path.num - 1 - kLength;
    memcpy(local, path.data, prefix * sizeof(char16_t));
    memcpy(local + prefix, song, (kLength + 1) * sizeof(char16_t));
    const Path selected{local, path.num, path.num};
    __android_log_print(ANDROID_LOG_INFO, kTag, "Login Wwise stream %d -> %d", track, target);
    original(cache, out, selected, completion);
}

// The game and assistant have different Android library namespaces. Only accept
// a verified engine build and its matching Wwise CreateFileCacheHandle export.
int findAudioEngine(dl_phdr_info *lib, size_t, void *out) {
    if (!lib->dlpi_name) return 0;
    const char *filename = strrchr(lib->dlpi_name, '/');
    if (strcmp(filename ? filename + 1 : lib->dlpi_name, "libUE4.so")) return 0;
    struct Engine { uint8_t id[20]; uintptr_t create; };
    constexpr Engine engines[] = {
        {{0x17,0x3b,0x66,0xeb,0xe9,0x32,0x6c,0x1f,0xd2,0x89,
          0x6b,0xe9,0xb0,0xfe,0x99,0xa7,0xf8,0x72,0x97,0xe4}, 0xb8fb978},
        {{0xfa,0x1a,0x54,0xcd,0x6d,0x9f,0x25,0x77,0xfe,0x61,
          0x66,0xe9,0xfd,0x49,0xe4,0xc6,0xef,0x6d,0x07,0xba}, 0xc4c29c0}
    };
    uintptr_t createHandle = 0;
    for (int i = 0; i < lib->dlpi_phnum; ++i) {
        const auto &h = lib->dlpi_phdr[i];
        if (h.p_type != PT_NOTE || h.p_filesz != 16 + sizeof(Engine::id) ||
            h.p_memsz != h.p_filesz || !(h.p_flags & PF_R)) continue;
        auto note = reinterpret_cast<const uint8_t *>(lib->dlpi_addr + h.p_vaddr);
        ElfW(Nhdr) header;
        memcpy(&header, note, sizeof(header));
        if (header.n_namesz != 4 || header.n_descsz != sizeof(Engine::id) ||
            header.n_type != NT_GNU_BUILD_ID || memcmp(note + 12, "GNU", 4)) continue;
        for (const auto &engine : engines)
            if (!memcmp(note + 16, engine.id, sizeof(engine.id))) createHandle = engine.create;
    }
    if (!createHandle) return 1;
    for (int i = 0; i < lib->dlpi_phnum; ++i) {
        const auto &h = lib->dlpi_phdr[i];
        if (h.p_type == PT_LOAD && (h.p_flags & PF_X) && h.p_vaddr <= createHandle &&
            h.p_memsz >= createHandle - h.p_vaddr + 240) {
            *static_cast<void **>(out) = reinterpret_cast<void *>(lib->dlpi_addr + createHandle);
            break;
        }
    }
    return 1;
}

void *start(void *) {
    for (int i = 0; i < 450; ++i) {
        void *create = nullptr;
        if (!dl_iterate_phdr(findAudioEngine, &create)) {
            usleep(100000);
            continue;
        }
        if (create) {
            A64HookFunction(create, reinterpret_cast<void *>(createMusicHandle),
                            reinterpret_cast<void **>(&original));
        }
        __android_log_print(ANDROID_LOG_INFO, kTag, "%s",
                            original ? "Login music ready" : "Incompatible Wwise, keeping default");
        return nullptr;
    }
    __android_log_print(ANDROID_LOG_WARN, kTag, "Engine unavailable, keeping default");
    return nullptr;
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_wuwa_config_manager_hook_MainHook_selectLoginMusic(JNIEnv *, jclass, jint mediaId) {
    int unset = 0;
    if ((mediaId != kCustom && !songFile(mediaId)) ||
        !selectedId.compare_exchange_strong(unset, mediaId)) return;
    pthread_t thread;
    if (pthread_create(&thread, nullptr, start, nullptr) == 0) pthread_detach(thread);
    else {
        selectedId.store(0);
        __android_log_print(ANDROID_LOG_WARN, kTag, "Login music startup failed, keeping default");
    }
}
