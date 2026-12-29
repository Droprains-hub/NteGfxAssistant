#include <android/log.h>
#include <atomic>
#include <dlfcn.h>
#include <elf.h>
#include <jni.h>
#include <link.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <unistd.h>

namespace {
constexpr char kTag[] = "NteGfxLoginRoles";
constexpr char kLoadingImage[] = "246e00e1-1898-45f8-80c4-3ba6b98ac287";
constexpr char kImageDec23[] = "c125f0dc-21f9-42ed-8474-5c215e81741d";
constexpr char kImageDec24[] = "5ae5c7dd-96a0-4771-8b27-1cb31697cac4";
constexpr char kImage408[] = "859e9df0-1e25-493f-a5b5-26bde1118ced";
constexpr char kBundle[] = "NteLoginRoles.dll";
constexpr uint8_t kMonoBuild[] = {
    0x47, 0x64, 0x83, 0x4d, 0x2b, 0xa1, 0x56, 0xaa, 0x49, 0x1a,
    0x89, 0x2c, 0x7f, 0x08, 0x33, 0x6e, 0x6f, 0x9e, 0xed, 0xf2
};

constexpr uint8_t kMono400[] = {
    0xdb, 0x91, 0xb8, 0x85, 0x01, 0xac, 0xb2, 0x3c, 0xcc, 0xe6,
    0xd0, 0x56, 0xea, 0x0a, 0x7c, 0xb9, 0x9d, 0x0a, 0xf7, 0x36
};
// Zero for 3.8. A nonzero value also selects the 4.0 Mono and Aki.Game pair.
int displayLimit;
uintptr_t runtime400;

struct MonoProfiler;
struct MonoMethod;
struct MonoClass;
struct MonoImage;
struct MonoAssembly;
struct MonoObject;
struct MonoProfilerCallContext;
struct MonoProfilerHandle;
struct MonoAssemblyLoadStatus;

using Filter = int (*)(MonoProfiler *, MonoMethod *);
using Callback = void (*)(MonoProfiler *, MonoMethod *, MonoProfilerCallContext *);

struct Mono {
    MonoProfilerHandle *(*create)(MonoProfiler *);
    void (*setFilter)(MonoProfilerHandle *, Filter);
    void (*setEnter)(MonoProfilerHandle *, Callback);
    void (*setLeave)(MonoProfilerHandle *, Callback);
    MonoClass *(*methodClass)(MonoMethod *);
    const char *(*methodName)(MonoMethod *);
    MonoImage *(*classImage)(MonoClass *);
    const char *(*className)(MonoClass *);
    const char *(*imageGuid)(MonoImage *);
    MonoImage *(*openImage)(char *, uint32_t, int, MonoAssemblyLoadStatus *, int, const char *);
    MonoAssembly *(*loadAssembly)(MonoImage *, const char *, MonoAssemblyLoadStatus *, int);
    MonoImage *(*assemblyImage)(MonoAssembly *);
    MonoClass *(*findClass)(MonoImage *, const char *, const char *);
    MonoMethod *(*findMethod)(MonoClass *, const char *, int);
    MonoObject *(*invoke)(MonoMethod *, void *, void **, MonoObject **);
};

Mono mono{};
std::atomic<bool> starting{false};
char *bundle;
uint32_t bundleSize;

// Fixed addresses are safe only for the matching Mono binary. Other runtimes
// must expose the complete profiler API through the dynamic linker.
template<class T>
T at(uintptr_t base, uintptr_t offset) {
    return reinterpret_cast<T>(base + offset);
}

struct Runtime {
    uintptr_t base = 0;
    bool found = false;
};

int findRuntime(dl_phdr_info *library, size_t, void *data) {
    if (!library->dlpi_name) return 0;
    const char *slash = strrchr(library->dlpi_name, '/');
    if (strcmp(slash ? slash + 1 : library->dlpi_name, "libmonosgen-2.0.so")) return 0;
    auto &result = *static_cast<Runtime *>(data);
    result.found = true;
    for (int index = 0; index < library->dlpi_phnum; ++index) {
        const auto &segment = library->dlpi_phdr[index];
        if (segment.p_type != PT_NOTE || !(segment.p_flags & PF_R)) continue;
        const auto *current = reinterpret_cast<const uint8_t *>(library->dlpi_addr + segment.p_vaddr);
        size_t remaining = segment.p_filesz;
        while (remaining >= sizeof(ElfW(Nhdr))) {
            ElfW(Nhdr) note{};
            memcpy(&note, current, sizeof(note));
            const size_t nameLength = (static_cast<size_t>(note.n_namesz) + 3) & ~size_t(3);
            const size_t descLength = (static_cast<size_t>(note.n_descsz) + 3) & ~size_t(3);
            const size_t length = sizeof(note) + nameLength + descLength;
            if (length > remaining) break;
            if (note.n_type == NT_GNU_BUILD_ID && note.n_namesz == 4 &&
                note.n_descsz == sizeof(kMonoBuild) && !memcmp(current + sizeof(note), "GNU", 4) &&
                !memcmp(current + sizeof(note) + nameLength, displayLimit ? kMono400 : kMonoBuild, sizeof(kMonoBuild))) {
                result.base = library->dlpi_addr;
                return 1;
            }
            current += length;
            remaining -= length;
        }
    }
    return 1;
}

bool rolesEnabled, loadingEnabled, cameraEnabled, frameMenuEnabled, extrasEnabled;
enum class Event { None, Prepare, PoseChanged, Exit, Destroy, Resume, Loading, Tips, Camera, ReleaseCamera,
                   FrameInit, FrameMenu, FrameApplied, PlotStart, PlotReady, PlotEnd, ExtraRow, ExtraRefresh, ExtraClear,
                   Graphics, World, Hud, Follow, QualityApplied };

static_assert(static_cast<int>(Event::QualityApplied) == 23, "Update WuwaCompatibility event mask");
static std::atomic<MonoImage *> candidate{nullptr};
static int allowedEvents = -1;

bool sceneImage(MonoImage *image, Event event, MonoMethod *method) {
    if (!image) return false;
    if (displayLimit) {
        static std::atomic<MonoImage *> verified{nullptr};
        if (verified.load() == image) return true;
        const char *guid = mono.imageGuid(image);
        if (!guid || !*guid) return false;
        if (strcasecmp(guid, kImage408) && strcasecmp(guid, kImageDec23) && strcasecmp(guid, kImageDec24)) {
            // Only admit the settings assembly on the already verified 4.0 runtime.
            // Check method identity too: short class names alone can collide.
            if (candidate.load() != image) {
                auto *settings = mono.findClass(image, "", "GameSettingsManager");
                auto *function = mono.findClass(image, "", "EFunction");
                if (!settings || !function || mono.classImage(settings) != image ||
                    mono.classImage(function) != image) return false;
                MonoImage *empty = nullptr;
                if (!candidate.compare_exchange_strong(empty, image) && empty != image) return false;
            }
            auto *type = mono.methodClass(method);
            const char *ns = "";
            switch (event) {
                case Event::Hud: ns = "CSharpScript.Game.Module.UidShow"; break;
                case Event::QualityApplied: ns = "CSharpScript.Game.GameSettings"; break;
                case Event::Camera: ns = "CSharpScript.Game.Camera"; break;
                case Event::ReleaseCamera:
                    if (!strcmp(mono.className(type), "CameraModelInstance")) ns = "CSharpScript.Game.Camera";
                    break;
                case Event::ExtraRow: case Event::ExtraRefresh: case Event::ExtraClear:
                    ns = !strcmp(mono.className(type), "MenuView") ?
                        "CSharpScript.Game.Module.Menu" : "CSharpScript.Game.Module.Menu.Views";
                    break;
                default: break;
            }
            return mono.findClass(image, ns, mono.className(type)) == type &&
                   mono.findMethod(type, mono.methodName(method), -1) == method;
        }
        verified.store(image);
        return true;
    }
    if (event == Event::Loading || event == Event::Tips || event == Event::FrameInit ||
        event == Event::FrameMenu || event == Event::FrameApplied ||
        event == Event::ExtraRow || event == Event::ExtraRefresh || event == Event::ExtraClear) {
        const char *guid = mono.imageGuid(image);
        return guid && !strcasecmp(guid, kLoadingImage);
    }
    // Match the types actually used by the managed components, independently
    // of the assembly GUID, which changes when the game is rebuilt.
    static std::atomic<MonoImage *> cameraImage{nullptr}, loginImage{nullptr};
    const bool camera = event == Event::Camera || event == Event::ReleaseCamera;
    auto &cache = camera ? cameraImage : loginImage;
    if (cache.load() == image) return true;
    auto *anchor = camera ? mono.findClass(image, "CSharpScript.Game.Camera", "CameraController")
                          : mono.findClass(image, "", "UiLoginSceneManager");
    if (!anchor || mono.classImage(anchor) != image) return false;
    cache.store(image);
    return true;
}

Event eventFor(MonoMethod *method, bool filtering = false) {
    auto *type = mono.methodClass(method);
    const char *name = mono.methodName(method);
    const char *typeName = mono.className(type);
    Event event = Event::None;
    if (displayLimit && !strcmp(typeName, "GameSettingsManager") &&
        !strcmp(name, "Initialize")) {
        event = Event::Graphics;
    } else if (displayLimit && !strcmp(typeName, "GameSettingsUtils") && !strcmp(name, "ApplyImageQualityOnly")) {
        event = Event::QualityApplied;
    } else if (displayLimit && !strcmp(typeName, "LoadingController") && !strcmp(name, "OnWorldDone")) {
        event = Event::World;
    } else if (displayLimit && !strcmp(typeName, "UidView") && !strcmp(name, "OnStart")) {
        event = Event::Hud;
    } else if (displayLimit && !strcmp(typeName, "FightCameraLogicComponent") &&
               !strcmp(name, "UpdateCharacterDitherEffect")) {
        event = Event::Follow;
    } else if (extrasEnabled && !strcmp(typeName, "MenuView")) {
        if (!strcmp(name, "GetMenuScrollItemData")) event = Event::ExtraRow;
        if (!strcmp(name, "OnLateUpdate")) event = Event::ExtraRefresh;
        if (!strcmp(name, "OnBeforeDestroy")) event = Event::ExtraClear;
    } else if (extrasEnabled && !strcmp(typeName, "MenuScrollSettingContainerItem") &&
               (!strcmp(name, "RefreshItem") || !strcmp(name, "RefreshData") || !strcmp(name, "GetUsingItem"))) {
        event = Event::ExtraRefresh;
    } else if ((frameMenuEnabled || displayLimit) && !strcmp(typeName, "GameSettingsManager") &&
        !strcmp(name, "CacheInitDataFromLocalStorage")) {
        event = Event::FrameInit;
    } else if ((frameMenuEnabled || displayLimit) && !strcmp(typeName, "MenuModel") &&
               !strcmp(name, "CreateConfigByBaseConfig")) {
        event = Event::FrameMenu;
    } else if ((frameMenuEnabled || displayLimit) && !strcmp(typeName, "GameSettingsDeviceRender")) {
        if (!strcmp(name, "ApplyFrameRate")) event = Event::FrameApplied;
        if (displayLimit && !strcmp(name, "SetSequenceFrameRateLimit")) event = Event::PlotStart;
        if (displayLimit && !strcmp(name, "CancleSequenceFrameRateLimit")) event = Event::PlotEnd;
    } else if (cameraEnabled && !strcmp(typeName, "CameraCollision") && !strcmp(name, "CheckCollision")) {
        event = Event::Camera;
    } else if (cameraEnabled && ((!strcmp(typeName, "FightCameraLogicComponent") &&
               (!strcmp(name, "SetCharacter") || !strcmp(name, "EnterPhotoCamera") || !strcmp(name, "OnClear"))) ||
               (!strcmp(typeName, "CameraModelInstance") && !strcmp(name, "SetCameraMode")))) {
        event = Event::ReleaseCamera;
    } else if (loadingEnabled && !strcmp(typeName, "LoadingView")) {
        if (!strcmp(name, "OnStart")) event = Event::Loading;
        if (!strcmp(name, "UpdateShowTipsUi")) event = Event::Tips;
    } else if (!rolesEnabled) {
        return Event::None;
    } else if (!strcmp(typeName, "UiLoginSceneManager")) {
        if (!strcmp(name, "InitRoleObservers")) event = Event::Prepare;
        if (!strcmp(name, "PlayRoleMontage")) event = Event::PoseChanged;
        if (!strcmp(name, "DestroyCreateCharacterObservers")) event = Event::Destroy;
    } else if (!strcmp(typeName, "LoginController")) {
        if (!strcmp(name, "ExitLoginView")) event = Event::Exit;
        if (!strcmp(name, "EnterLoginView")) event = Event::Resume;
    } else if (!strcmp(typeName, "CreateCharacterView") && !strcmp(name, "OnStart")) {
        event = Event::Exit;
    }
    // Only instrumented methods can reach the enter/leave callbacks.
    if (!filtering || event == Event::None) return event;
    return sceneImage(mono.classImage(type), event, method) ? event : Event::None;
}

int filter(MonoProfiler *, MonoMethod *method) {
    constexpr int kEnter = 1 << 1;
    constexpr int kLeave = 1 << 3;
    switch (eventFor(method, true)) {
        case Event::Graphics:
        case Event::QualityApplied:
        case Event::World:
        case Event::Hud:
        case Event::Loading:
        case Event::Tips:
        case Event::Prepare:
        case Event::FrameMenu:
        case Event::FrameApplied:
        case Event::ExtraRow:
        case Event::ExtraRefresh:
        case Event::PoseChanged: return kLeave;
        // Select the plot rate before any nested ApplyFrameRate. At 24/30
        // the game skips that call, so also check the result on return.
        case Event::PlotStart: return kEnter | kLeave;
        // Stop before the game calls ApplyFrameRate to restore the normal rate.
        case Event::PlotEnd:
        case Event::Follow:
        case Event::ExtraClear:
        case Event::FrameInit:
        case Event::Exit:
        case Event::Destroy:
        case Event::Camera:
        case Event::ReleaseCamera:
        case Event::Resume: return kEnter;
        default: return 0;
    }
}

MonoClass *controller = nullptr;
bool attemptedLoad = false;

void runBridge(Event event) {
    if (event == Event::None) return;
    // Only the game thread reaches these scene callbacks.
    if ((event == Event::Prepare || event == Event::Loading || event == Event::Camera ||
         event == Event::FrameInit || event == Event::FrameMenu || event == Event::FrameApplied ||
         event == Event::PlotStart || event == Event::Graphics || event == Event::World || event == Event::Hud ||
         event == Event::Follow || event == Event::ExtraRow) && !attemptedLoad) {
        attemptedLoad = true;
        auto *image = mono.openImage(bundle, bundleSize, 1, nullptr, 0, kBundle);
        auto *assembly = image ? mono.loadAssembly(image, kBundle, nullptr, 0) : nullptr;
        free(bundle);
        bundle = nullptr;
        if (assembly) controller = mono.findClass(mono.assemblyImage(assembly), "NteGfx", "LoginRoles");
        if (controller && displayLimit) {
            if (auto *image = candidate.load()) {
                allowedEvents = 0;
                auto *probe = mono.findMethod(controller, "ProbeCompatibility", 1);
                int mask = 0;
                void *probeArgs[] = {&mask};
                MonoObject *failure = nullptr;
                if (probe) mono.invoke(probe, nullptr, probeArgs, &failure);
                if (failure || !mask) {
                    __android_log_print(ANDROID_LOG_WARN, kTag, "No compatible callbacks for %s", mono.imageGuid(image));
                    return;
                }
                allowedEvents = mask;
                __android_log_print(ANDROID_LOG_INFO, kTag, "Auto compatibility %s mask=%x", mono.imageGuid(image), mask);
            }
            auto *init = mono.findMethod(controller, "StartGraphics", 2);
            int pid = getpid();
            void *args[] = {&pid, &displayLimit};
            MonoObject *error = nullptr;
            if (init) mono.invoke(init, nullptr, args, &error);
            if (!init || error) {
                auto objectClass = at<MonoClass *(*)(MonoObject *)>(runtime400, 0x2c8dd4);
                __android_log_print(ANDROID_LOG_WARN, kTag, "Graphics setup failed: %s",
                                    error ? mono.className(objectClass(error)) : "method unavailable");
            }
        }
        __android_log_print(controller ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, kTag,
                            "%s", controller ? "Login role bridge loaded" : "Login role bridge unavailable");
    }
    if (!controller || !(allowedEvents & (1 << static_cast<int>(event)))) return;
    const char *name;
    switch (event) {
        case Event::Graphics: name = "ApplyGraphics"; break;
        case Event::QualityApplied: name = "ReportQuality"; break;
        case Event::World: name = "EnterWorld"; break;
        case Event::Hud: name = "UpdateWatermark"; break;
        case Event::Follow: name = "FollowCharacter"; break;
        case Event::FrameInit: name = "PrepareFrameMenu"; break;
        case Event::FrameMenu: name = "UpdateFrameMenu"; break;
        case Event::FrameApplied: name = displayLimit ? "UpdateFrameRate" : "ReportFrameRate"; break;
        case Event::PlotStart: name = "BeginPlotFrameRate"; break;
        case Event::PlotReady: name = "ApplyPlotFrameRate"; break;
        case Event::PlotEnd: name = "EndPlotFrameRate"; break;
        case Event::ExtraRow: name = "InsertFunRows"; break;
        case Event::ExtraRefresh: name = "PaintFunRows"; break;
        case Event::ExtraClear: name = "ClearFunRows"; break;
        case Event::Camera: name = "UpdateFirstPerson"; break;
        case Event::ReleaseCamera: name = "ReleaseFirstPerson"; break;
        case Event::Loading: name = "StyleLoading"; break;
        case Event::Tips: name = "RefreshTips"; break;
        case Event::Prepare: name = "Prepare"; break;
        case Event::PoseChanged: name = "PoseChanged"; break;
        case Event::Exit: name = "Exit"; break;
        case Event::Destroy: name = "Destroy"; break;
        case Event::Resume: name = "Resume"; break;
        default: return;
    }
    if (auto *method = mono.findMethod(controller, name, 0)) {
        MonoObject *exception = nullptr;
        mono.invoke(method, nullptr, nullptr, &exception);
        if (exception) __android_log_print(ANDROID_LOG_WARN, kTag, "Login role %s failed", name);
    }
}

void onEnter(MonoProfiler *, MonoMethod *method, MonoProfilerCallContext *) {
    runBridge(eventFor(method));
}

void onLeave(MonoProfiler *, MonoMethod *method, MonoProfilerCallContext *) {
    const auto event = eventFor(method);
    if (event == Event::PlotStart) return runBridge(Event::PlotReady);
    if (event == Event::Graphics || event == Event::QualityApplied || event == Event::World || event == Event::Hud ||
        event == Event::Prepare || event == Event::PoseChanged ||
        event == Event::Loading || event == Event::Tips || event == Event::FrameMenu ||
        event == Event::FrameApplied || event == Event::ExtraRow || event == Event::ExtraRefresh) runBridge(event);
}

bool bindRuntime(uintptr_t base) {
    if (!base) {
        if (displayLimit) return false;
        void *handle = dlopen("libmonosgen-2.0.so", RTLD_NOW | RTLD_NOLOAD);
        if (!handle) return false;
        Mono api{};
#define RESOLVE(field, symbol) do { \
    api.field = reinterpret_cast<decltype(api.field)>(dlsym(handle, symbol)); \
    if (!api.field) { dlclose(handle); return false; } \
} while (0)
        RESOLVE(create, "mono_profiler_create");
        RESOLVE(setFilter, "mono_profiler_set_call_instrumentation_filter_callback");
        RESOLVE(setEnter, "mono_profiler_set_method_enter_callback");
        RESOLVE(setLeave, "mono_profiler_set_method_leave_callback");
        RESOLVE(methodClass, "mono_method_get_class");
        RESOLVE(methodName, "mono_method_get_name");
        RESOLVE(classImage, "mono_class_get_image");
        RESOLVE(className, "mono_class_get_name");
        if (loadingEnabled || frameMenuEnabled || extrasEnabled) RESOLVE(imageGuid, "mono_image_get_guid");
        RESOLVE(openImage, "mono_image_open_from_data_with_name");
        RESOLVE(loadAssembly, "mono_assembly_load_from_full");
        RESOLVE(assemblyImage, "mono_assembly_get_image");
        RESOLVE(findClass, "mono_class_from_name");
        RESOLVE(findMethod, "mono_class_get_method_from_name");
        RESOLVE(invoke, "mono_runtime_invoke");
#undef RESOLVE
        mono = api;
        return true;
    }
    mono = {
        at<decltype(mono.create)>(base, displayLimit ? 0x2cb874 : 0x2cb524),
        at<decltype(mono.setFilter)>(base, displayLimit ? 0x2cc104 : 0x2cbdb4),
        at<decltype(mono.setEnter)>(base, displayLimit ? 0x2cd1d8 : 0x2cce88),
        at<decltype(mono.setLeave)>(base, displayLimit ? 0x2cd258 : 0x2ccf08),
        at<decltype(mono.methodClass)>(base, displayLimit ? 0x29ad34 : 0x29a9e4),
        at<decltype(mono.methodName)>(base, displayLimit ? 0x29ad2c : 0x29a9dc),
        at<decltype(mono.classImage)>(base, displayLimit ? 0x265da4 : 0x2659b4),
        at<decltype(mono.className)>(base, displayLimit ? 0x265f24 : 0x265b34),
        at<decltype(mono.imageGuid)>(base, displayLimit ? 0x296034 : 0x295ce4),
        at<decltype(mono.openImage)>(base, displayLimit ? 0x294610 : 0x2942c0),
        at<decltype(mono.loadAssembly)>(base, displayLimit ? 0x25c0b0 : 0x25bd60),
        at<decltype(mono.assemblyImage)>(base, displayLimit ? 0x25db38 : 0x25d748),
        at<decltype(mono.findClass)>(base, displayLimit ? 0x26435c : 0x263f6c),
        at<decltype(mono.findMethod)>(base, displayLimit ? 0x267064 : 0x266c74),
        at<decltype(mono.invoke)>(base, displayLimit ? 0x2c207c : 0x2c1d2c)
    };
    return true;
}

void *installProfiler(void *) {
    Runtime runtime;
    for (int i = 0; i < 900 && !runtime.found; ++i) {
        dl_iterate_phdr(findRuntime, &runtime);
        if (!runtime.found) usleep(100000);
    }
    if (!runtime.found || !bindRuntime(runtime.base)) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "No compatible Mono runtime");
        free(bundle);
        bundle = nullptr;
        return nullptr;
    }

    if (displayLimit) runtime400 = runtime.base;
    auto *profiler = mono.create(nullptr);
    if (profiler) {
        mono.setEnter(profiler, onEnter);
        mono.setLeave(profiler, onLeave);
        mono.setFilter(profiler, filter);
        __android_log_print(ANDROID_LOG_INFO, kTag, "Login role profiler registered");
    }
    return nullptr;
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_wuwa_config_manager_hook_MainHook_startLoginRoleRuntime(JNIEnv *env, jclass, jbyteArray bytes,
                                                                jboolean roles, jboolean loading, jboolean camera,
                                                                jboolean frameMenu, jboolean extras, jint maxRefresh) {
    const jsize length = bytes ? env->GetArrayLength(bytes) : 0;
    if (length <= 0 || length > 256 * 1024 || starting.exchange(true)) return;
    bundle = static_cast<char *>(malloc(static_cast<size_t>(length)));
    if (!bundle) return;
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte *>(bundle));
    bundleSize = static_cast<uint32_t>(length);
    rolesEnabled = roles;
    loadingEnabled = loading;
    cameraEnabled = camera;
    frameMenuEnabled = frameMenu;
    extrasEnabled = extras;
    displayLimit = maxRefresh;
    pthread_t worker;
    if (!env->ExceptionCheck() && pthread_create(&worker, nullptr, installProfiler, nullptr) == 0) {
        pthread_detach(worker);
    } else {
        free(bundle);
        bundle = nullptr;
    }
}
