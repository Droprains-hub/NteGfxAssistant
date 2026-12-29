// Silver Palace CN arm64. The embedded menu is the only script accepted by this bridge.
#include <android/log.h>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <ctime>
#include <jni.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include "And64InlineHook.hpp"
#include "silver_menu.h"
#include "silver_lua_layout.h"

namespace {
constexpr char tag[] = "NteGfxSilver";
constexpr int registry = -1001000; // LUA_REGISTRYINDEX in the Lua 5.4 ABI.
constexpr int functionType = 6;
constexpr int waiting = -1;
constexpr int unavailable = -2;

using State = void*;
using Continuation = int (*)(State, int, intptr_t);
using ProtectedCall = int (*)(State, int, int, int, intptr_t, Continuation);
struct Lua {
    int (*checkStack)(State, int);
    int (*getTop)(State);
    void (*setTop)(State, int);
    int (*loadBuffer)(State, const char*, size_t, const char*, const char*);
    int (*getPointer)(State, int, const void*);
    void (*setPointer)(State, int, const void*);
    void (*pushInteger)(State, int64_t);
    int64_t (*toInteger)(State, int, int*);
} lua{};
ProtectedCall original;
silver::Layout engine{};
char closureKey;
std::atomic<bool> started{false};
std::atomic<int> preferences{0}, observed{waiting};
std::atomic<int64_t> profile{waiting};

int64_t milliseconds() {
    timespec t{};
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

bool step(State vm, int64_t input) {
    // Use a private lightuserdata key in this VM's registry. No global names, VM pointers
    // or widget references survive destruction of the game's Lua state.
    if (lua.getPointer(vm, registry, &closureKey) != functionType) {
        lua.setTop(vm, -2);
        if (lua.loadBuffer(vm, silverMenu, sizeof(silverMenu) - 1, "=silver.graphics", "t") ||
            original(vm, 0, 1, 0, 0, nullptr)) return false;
        lua.setPointer(vm, registry, &closureKey);
        if (lua.getPointer(vm, registry, &closureKey) != functionType) return false;
    }
    lua.pushInteger(vm, preferences.load());
    lua.pushInteger(vm, input);
    if (original(vm, 2, 1, 0, 0, nullptr)) return false;
    int valid = 0;
    const auto value = lua.toInteger(vm, -1, &valid);
    if (!valid || value < waiting || value >= (1 << 18)) return false;
    if (value != waiting) {
        preferences.store(static_cast<int>(value));
        observed.store(static_cast<int>(value));
    }
    return true;
}

int afterCall(State vm, int args, int count, int handler, intptr_t context, Continuation k) {
    const int status = original(vm, args, count, handler, context, k);
    if (status || k || !vm || reinterpret_cast<uintptr_t>(__builtin_return_address(0)) != engine.returnAddress)
        return status;
    static thread_local int64_t next = 0;
    const auto now = milliseconds();
    if (now < next) return status;
    next = now + 250;
    char thread[16]{};
    if (pthread_getname_np(pthread_self(), thread, sizeof(thread)) || strcmp(thread, "GameThread"))
        return status;
    static thread_local bool paused = true;
    const auto input = profile.load();
    if (input < 0 && paused) return status;
    paused = input < 0;
    if (!lua.checkStack(vm, 8)) return status;
    next = INT64_MAX; // Guard against nested UnLua delegates while updating the menu.
    const int top = lua.getTop(vm);
    const bool ok = step(vm, input);
    lua.setTop(vm, top);
    static thread_local unsigned failures = 0;
    if (!ok) {
        if (++failures == 1) __android_log_write(ANDROID_LOG_WARN, tag, "Graphics menu callback unavailable");
        if (failures >= 4) {
            observed.store(unavailable);
            return status;
        }
    } else failures = 0;
    next = now + (ok ? 250 : 2000);
    return status;
}

struct TextSegment {
    const uint32_t* code;
    size_t words;
};

int findEngine(dl_phdr_info* image, size_t, void* output) {
    if (!image->dlpi_name) return 0;
    const auto slash = strrchr(image->dlpi_name, '/');
    if (strcmp(slash ? slash + 1 : image->dlpi_name, "libUnreal.so")) return 0;
    auto& text = *static_cast<TextSegment*>(output);
    for (unsigned i = 0; i < image->dlpi_phnum; ++i) {
        const auto& segment = image->dlpi_phdr[i];
        if (segment.p_type != PT_LOAD || (segment.p_flags & (PF_R | PF_X)) != (PF_R | PF_X) ||
            segment.p_filesz > segment.p_memsz || segment.p_vaddr % 4 != 0) continue;
        if (segment.p_filesz / 4 > text.words)
            text = {reinterpret_cast<const uint32_t*>(image->dlpi_addr + segment.p_vaddr), segment.p_filesz / 4};
    }
    return 1;
}

void* connect(void*) {
    TextSegment text{};
    for (int attempt = 0; attempt < 600; ++attempt) {
        if (dl_iterate_phdr(findEngine, &text)) break;
        usleep(50000);
    }
    // Resolve outside the dynamic linker's lock. An unknown ABI leaves the console path intact.
    engine = silver::locate(text.code, text.words);
    if (engine.api) {
        lua.checkStack = reinterpret_cast<decltype(lua.checkStack)>(engine.api + silver::checkStack);
        lua.getTop = reinterpret_cast<decltype(lua.getTop)>(engine.api + silver::getTop);
        lua.setTop = reinterpret_cast<decltype(lua.setTop)>(engine.api + silver::setTop);
        lua.loadBuffer = reinterpret_cast<decltype(lua.loadBuffer)>(engine.api + silver::loadBuffer);
        lua.getPointer = reinterpret_cast<decltype(lua.getPointer)>(engine.api + silver::getPointer);
        lua.setPointer = reinterpret_cast<decltype(lua.setPointer)>(engine.api + silver::setPointer);
        lua.pushInteger = reinterpret_cast<decltype(lua.pushInteger)>(engine.api + silver::pushInteger);
        lua.toInteger = reinterpret_cast<decltype(lua.toInteger)>(engine.api + silver::toInteger);
        auto* address = reinterpret_cast<void*>(engine.api + silver::protectedCall);
        A64HookFunction(address, reinterpret_cast<void*>(&afterCall), reinterpret_cast<void**>(&original));
        mprotect(reinterpret_cast<void*>(reinterpret_cast<uintptr_t>(address) & ~uintptr_t(4095)),
                 4096, PROT_READ | PROT_EXEC);
    }
    if (!original) {
        observed.store(unavailable);
        __android_log_write(ANDROID_LOG_INFO, tag, "Graphics menu skipped for incompatible engine");
    }
    return nullptr;
}
} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_xposed_SilverSettingsNative_start(JNIEnv*, jobject, jint saved, jlong input) {
    if (getpagesize() != 4096 || started.exchange(true)) return JNI_FALSE;
    preferences.store(saved);
    profile.store(input);
    pthread_t thread;
    if (pthread_create(&thread, nullptr, connect, nullptr)) return JNI_FALSE;
    pthread_detach(thread);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_SilverSettingsNative_configure(JNIEnv*, jobject, jlong input) {
    profile.store(input);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_SilverSettingsNative_read(JNIEnv*, jobject) {
    return observed.load();
}
