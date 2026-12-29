#include <jni.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
#include "And64InlineHook.hpp"

#define TAG "NteGfxEndfield"
#define STATIC_METHOD 0x0010u
#define TYPE_VOID 0x01
#define TYPE_BOOLEAN 0x02
#define TYPE_I4 0x08
#define TYPE_R4 0x0c
#define TYPE_VALUETYPE 0x11
#define TYPE_CLASS 0x12
#define TYPE_OBJECT 0x1c
#define TYPE_STRING 0x0e
#define TYPE_SZARRAY 0x1d

extern void *endfield_il2cpp_export(const char *name);

static void *(*domain_get)(void);
static void *(*thread_current)(void);
static void *(*thread_attach)(void *);
static const void *(*domain_assembly_open)(void *, const char *);
static const void *(*assembly_get_image)(const void *);
static void *(*class_from_name)(const void *, const char *, const char *);
static const void *(*class_get_methods)(void *, void **);
static void *(*class_get_nested_types)(void *, void **);
static const char *(*class_get_name)(void *);
static const void *(*class_enum_basetype)(void *);
static void *(*class_get_field_from_name)(void *, const char *);
static void *(*field_get_value_object)(void *, void *);
static void *(*class_get_fields)(void *, void **);
static const char *(*field_get_name)(void *);
static size_t (*field_get_offset)(void *);
static const void *(*field_get_type)(void *);
static const char *(*method_get_name)(const void *);
static uint32_t (*method_get_flags)(const void *, uint32_t *);
static uint32_t (*method_get_param_count)(const void *);
static const void *(*method_get_param)(const void *, uint32_t);
static const void *(*method_get_return_type)(const void *);
static int (*type_get_type)(const void *);
static char *(*type_get_name)(const void *);
static void (*runtime_free)(void *);
static void *(*runtime_invoke)(const void *, void *, void **, void **);
static void *(*object_unbox)(void *);
static void *(*class_get_type_fn)(void *);
static void *(*type_get_object_fn)(const void *);
static void *(*object_get_class_fn)(void *);
static const uint16_t *(*string_chars_fn)(void *);
static int32_t (*string_length_fn)(void *);
static uintptr_t (*array_length_fn)(void *);
static size_t (*image_get_class_count)(const void *);
static void *(*image_get_class)(const void *, size_t);
static void *(*string_new)(const char *);
static uint32_t (*gchandle_new)(void *, bool);
static void (*gchandle_free)(uint32_t);

static void *domain;
static const char *last_missing_symbol;

/* Native calls here come from the Unity player thread after a successful frame. */
static bool ready(void) {
    if (domain != NULL) return true;
#define LOAD(symbol) do { \
    const char *export_name = "il2cpp_" #symbol; \
    symbol = (void *)endfield_il2cpp_export(export_name); \
    if (symbol == NULL) { \
        if (last_missing_symbol != export_name) { \
            __android_log_print(ANDROID_LOG_INFO, TAG, "Visual runtime awaiting %s", export_name); \
            last_missing_symbol = export_name; \
        } \
        return false; \
    } \
} while (0)
    LOAD(domain_get);
    LOAD(thread_attach);
    LOAD(domain_assembly_open);
    LOAD(assembly_get_image);
    LOAD(class_from_name);
    LOAD(class_get_methods);
    LOAD(class_get_field_from_name);
    LOAD(method_get_name);
    LOAD(method_get_param_count);
    LOAD(method_get_param);
    LOAD(method_get_return_type);
    LOAD(runtime_invoke);
    LOAD(object_unbox);
#undef LOAD
    thread_current = endfield_il2cpp_export("il2cpp_thread_current");
    class_get_nested_types = endfield_il2cpp_export("il2cpp_class_get_nested_types");
    class_get_name = endfield_il2cpp_export("il2cpp_class_get_name");
    class_enum_basetype = endfield_il2cpp_export("il2cpp_class_enum_basetype");
    field_get_value_object = endfield_il2cpp_export("il2cpp_field_get_value_object");
    method_get_flags = endfield_il2cpp_export("il2cpp_method_get_flags");
    type_get_type = endfield_il2cpp_export("il2cpp_type_get_type");
    type_get_name = endfield_il2cpp_export("il2cpp_type_get_name");
    runtime_free = endfield_il2cpp_export("il2cpp_free");
    string_new = endfield_il2cpp_export("il2cpp_string_new");
    gchandle_new = endfield_il2cpp_export("il2cpp_gchandle_new");
    gchandle_free = endfield_il2cpp_export("il2cpp_gchandle_free");
    image_get_class_count = endfield_il2cpp_export("il2cpp_image_get_class_count");
    image_get_class = endfield_il2cpp_export("il2cpp_image_get_class");
    class_get_type_fn = endfield_il2cpp_export("il2cpp_class_get_type");
    type_get_object_fn = endfield_il2cpp_export("il2cpp_type_get_object");
    object_get_class_fn = endfield_il2cpp_export("il2cpp_object_get_class");
    string_chars_fn = endfield_il2cpp_export("il2cpp_string_chars");
    string_length_fn = endfield_il2cpp_export("il2cpp_string_length");
    array_length_fn = endfield_il2cpp_export("il2cpp_array_length");
    class_get_fields = endfield_il2cpp_export("il2cpp_class_get_fields");
    field_get_name = endfield_il2cpp_export("il2cpp_field_get_name");
    field_get_offset = endfield_il2cpp_export("il2cpp_field_get_offset");
    field_get_type = endfield_il2cpp_export("il2cpp_field_get_type");
    void *current = domain_get();
    if (current == NULL ||
        ((thread_current == NULL || thread_current() == NULL) && thread_attach(current) == NULL)) return false;
    domain = current;
    __android_log_print(ANDROID_LOG_INFO, TAG,
        "Visual runtime available typed=%d names=%d methodFlags=%d nestedTypes=%d fieldObjects=%d",
        type_get_type != NULL, type_get_name != NULL, method_get_flags != NULL,
        class_get_nested_types != NULL && class_get_name != NULL, field_get_value_object != NULL);
    return true;
}

static void *find_class(const char *assembly, const char *space, const char *name) {
    const void *loaded = domain_assembly_open(domain, assembly);
    if (loaded == NULL) {
        char name_with_suffix[96];
        int length = snprintf(name_with_suffix, sizeof(name_with_suffix), "%s.dll", assembly);
        if (length <= 0 || length >= (int)sizeof(name_with_suffix)) return NULL;
        loaded = domain_assembly_open(domain, name_with_suffix);
    }
    const void *image = loaded == NULL ? NULL : assembly_get_image(loaded);
    return image == NULL ? NULL : class_from_name(image, space, name);
}

static bool type_matches(const void *type, int expected) {
    if (expected == 0) return true;
    if (type == NULL) return false;
    if (type_get_type != NULL) return type_get_type(type) == expected;
    if (type_get_name == NULL || runtime_free == NULL) return false;
    char *name = type_get_name(type);
    if (name == NULL) return false;
    const char *wanted = expected == TYPE_VOID ? "System.Void" : expected == TYPE_BOOLEAN ? "System.Boolean" : expected == TYPE_I4 ? "System.Int32" :
        expected == TYPE_R4 ? "System.Single" : "Beyond.DeviceInfo.InputType";
    bool matches = strcmp(name, wanted) == 0 ||
        (expected == TYPE_VALUETYPE && strcmp(name, "Beyond.DeviceInfo/InputType") == 0);
    runtime_free(name);
    return matches;
}

static const void *find_method(void *klass, const char *name, bool is_static,
                               int result_type, uint32_t count, const int *parameter_types) {
    if (klass == NULL) return NULL;
    void *iterator = NULL;
    const void *method;
    while ((method = class_get_methods(klass, &iterator)) != NULL) {
        uint32_t implementation = 0;
        bool matches_flags = method_get_flags == NULL ||
            (((method_get_flags(method, &implementation) & STATIC_METHOD) != 0) == is_static);
        if (!matches_flags || method_get_param_count(method) != count ||
            strcmp(method_get_name(method), name) != 0 ||
            !type_matches(method_get_return_type(method), result_type)) continue;
        uint32_t index = 0;
        while (index < count && type_matches(method_get_param(method, index), parameter_types[index])) index++;
        if (index == count) return method;
    }
    return NULL;
}

static bool invoke(const void *method, void *receiver, void **args, void **result) {
    if (method == NULL) return false;
    void *exception = NULL;
    void *value = runtime_invoke(method, receiver, args, &exception);
    if (exception != NULL) return false;
    if (result != NULL) *result = value;
    return true;
}

static bool unbox_int(void *box, int32_t *value) {
    if (box == NULL) return false;
    const void *raw = object_unbox(box);
    if (raw == NULL) return false;
    memcpy(value, raw, sizeof(*value));
    return true;
}

static bool read_int(const void *method, void *receiver, int32_t *value) {
    void *result = NULL;
    return invoke(method, receiver, NULL, &result) && unbox_int(result, value);
}

static const void *display_main;
static const void *display_width;
static const void *display_height;
static const void *display_resize;
static int32_t original_width;
static int32_t original_height;
static int previous_display_contract = -1;
static const void *dpi_get;
static const void *dpi_set;
static float original_dpi;
static bool dpi_overridden;
static const void *hg_get_settings;
static const void *hg_get_height;
static const void *hg_get_back_buffer_height;
static const void *hg_set_height;
static const void *hg_update_limits;
static const void *screen_get_fullscreen;
static bool hg_settings_value_type;
static void *hg_settings_class;
static bool hg_overridden;
static int32_t original_hg_height;
static int32_t original_hg_back_buffer_height;

static bool resolve_display(void) {
    if (display_resize != NULL && display_main != NULL && display_width != NULL && display_height != NULL) return true;
    void *display = find_class("UnityEngine.CoreModule", "UnityEngine", "Display");
    const int dimensions[] = {TYPE_I4, TYPE_I4};
    display_main = find_method(display, "get_main", true, 0, 0, NULL);
    display_width = find_method(display, "get_renderingWidth", false, TYPE_I4, 0, NULL);
    display_height = find_method(display, "get_renderingHeight", false, TYPE_I4, 0, NULL);
    display_resize = find_method(display, "SetRenderingResolution", false, TYPE_VOID, 2, dimensions);
    int contracts = (display_main != NULL) | ((display_width != NULL) << 1) |
        ((display_height != NULL) << 2) | ((display_resize != NULL) << 3);
    if (contracts != previous_display_contract) {
        previous_display_contract = contracts;
        __android_log_print(ANDROID_LOG_INFO, TAG, "Display contract class=%d main=%d width=%d height=%d resize=%d",
                            display != NULL, display_main != NULL, display_width != NULL,
                            display_height != NULL, display_resize != NULL);
    }
    return display_resize != NULL && display_main != NULL && display_width != NULL && display_height != NULL;
}

static bool read_dpi(float *factor) {
    void *result = NULL;
    if (!invoke(dpi_get, NULL, NULL, &result) || result == NULL) return false;
    const void *raw = object_unbox(result);
    if (raw == NULL) return false;
    memcpy(factor, raw, sizeof(*factor));
    return *factor >= 0.1f && *factor <= 8.0f;
}

static bool resolve_render_pipeline(void) {
    if (hg_set_height != NULL) return true;
    void *pipeline = find_class("HG.RenderPipelines.Runtime", "HG.Rendering.Runtime", "HGRenderPipeline");
    if (pipeline == NULL || class_get_nested_types == NULL || class_get_name == NULL ||
        type_get_type == NULL || type_get_name == NULL || runtime_free == NULL) return false;
    void *iterator = NULL, *settings;
    while ((settings = class_get_nested_types(pipeline, &iterator)) != NULL) {
        if (strcmp(class_get_name(settings), "HGResolutionSettings") == 0) break;
    }
    if (settings == NULL) return false;
    hg_settings_class = settings;
    void *screen = find_class("UnityEngine.CoreModule", "UnityEngine", "Screen");
    const int parameters[] = {TYPE_I4, TYPE_VALUETYPE, TYPE_BOOLEAN};
    const int limits_parameters[] = {TYPE_I4, TYPE_I4, TYPE_VALUETYPE, TYPE_BOOLEAN};
    const void *setter = find_method(pipeline, "SetTAAUResolveResolutionHeight", true, TYPE_VOID, 3, parameters);
    hg_update_limits = find_method(settings, "UpdateMaxResolution", false, TYPE_VOID, 4, limits_parameters);
    hg_get_settings = find_method(pipeline, "get_resolutionSettings", true, 0, 0, NULL);
    hg_get_height = find_method(settings, "GetTAAUResolveResolutionHeight", false, TYPE_I4, 0, NULL);
    hg_get_back_buffer_height = find_method(settings, "GetBackBufferResolutionHeight", false, TYPE_I4, 0, NULL);
    screen_get_fullscreen = find_method(screen, "get_fullScreenMode", true, TYPE_VALUETYPE, 0, NULL);
    if (setter == NULL || hg_get_settings == NULL || hg_get_height == NULL || screen_get_fullscreen == NULL) return false;
    char *mode_type = type_get_name(method_get_param(setter, 1));
    if (mode_type == NULL) return false;
    bool expected_mode = strcmp(mode_type, "UnityEngine.FullScreenMode") == 0;
    runtime_free(mode_type);
    if (!expected_mode) return false;
    const int settings_kind = type_get_type(method_get_return_type(hg_get_settings));
    if (settings_kind != TYPE_VALUETYPE && settings_kind != TYPE_CLASS) return false;
    hg_settings_value_type = settings_kind == TYPE_VALUETYPE;
    if (hg_update_limits != NULL) {
        char *limit_mode = type_get_name(method_get_param(hg_update_limits, 2));
        if (limit_mode == NULL || strcmp(limit_mode, "UnityEngine.FullScreenMode") != 0) hg_update_limits = NULL;
        if (limit_mode != NULL) runtime_free(limit_mode);
    }
    hg_set_height = setter;
    return true;
}

static bool read_render_pipeline(const void *method, int32_t *value) {
    void *settings = NULL;
    if (!invoke(hg_get_settings, NULL, NULL, &settings) || settings == NULL) return false;
    void *receiver = hg_settings_value_type ? object_unbox(settings) : settings;
    return receiver != NULL && read_int(method, receiver, value);
}

/* Write the four HG resolution fields directly: the pipeline's own setters clamp,
 * but the fields themselves are plain ints. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_forceResolutionFields(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width <= 0 || height <= 0) return -1;
    if (!ready() || !resolve_render_pipeline() || hg_settings_class == NULL ||
        class_get_field_from_name == NULL || field_get_offset == NULL) return 0;
    void *boxed = NULL;
    if (!invoke(hg_get_settings, NULL, NULL, &boxed) || boxed == NULL) return 0;
    void *receiver = hg_settings_value_type ? object_unbox(boxed) : boxed;
    if (receiver == NULL) return 0;
    static const char *names[] = {
        "m_taauResolveResolutionWidth", "m_taauResolveResolutionHeight",
        "m_backBufferResolutionWidth", "m_backBufferResolutionHeight",
    };
    int32_t before[4] = {0, 0, 0, 0};
    int result = 1;
    for (int i = 0; i < 4; i++) {
        void *field = class_get_field_from_name(hg_settings_class, names[i]);
        if (field == NULL) { result = 0; continue; }
        size_t offset = field_get_offset(field);
        if (offset + 4 > 0x800) { result = 0; continue; }
        memcpy(&before[i], (char *) receiver + offset, 4);
        int32_t value = (i == 0 || i == 2) ? width : height;
        memcpy((char *) receiver + offset, &value, 4);
    }
    int32_t after[4] = {0, 0, 0, 0};
    for (int i = 0; i < 4; i++) {
        void *field = class_get_field_from_name(hg_settings_class, names[i]);
        if (field == NULL) continue;
        size_t offset = field_get_offset(field);
        if (offset + 4 > 0x800) continue;
        memcpy(&after[i], (char *) receiver + offset, 4);
    }
    __android_log_print(ANDROID_LOG_INFO, TAG,
                        "HG fields %dx%d: before=%d,%d,%d,%d after=%d,%d,%d,%d",
                        width, height, before[0], before[1], before[2], before[3],
                        after[0], after[1], after[2], after[3]);
    return result;
}

/* Reflect every scalar field of HGResolutionSettings so the clamp inputs are visible. */
JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_dumpResolutionSettings(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready() || !resolve_render_pipeline() || hg_settings_class == NULL ||
        class_get_fields == NULL || field_get_name == NULL || field_get_offset == NULL) return;
    void *boxed = NULL;
    if (!invoke(hg_get_settings, NULL, NULL, &boxed) || boxed == NULL) return;
    void *receiver = hg_settings_value_type ? object_unbox(boxed) : boxed;
    if (receiver == NULL) return;
    void *iterator = NULL, *field;
    char line[400];
    int used = 0;
    while ((field = class_get_fields(hg_settings_class, &iterator)) != NULL) {
        const char *name = field_get_name(field);
        size_t offset = field_get_offset(field);
        int kind = field_get_type != NULL ? type_get_type(field_get_type(field)) : 0;
        if (name == NULL || offset + 4 > 0x800) continue;
        if (kind == TYPE_I4) {
            int32_t value;
            memcpy(&value, (char *) receiver + offset, 4);
            used += snprintf(line + used, sizeof(line) - used, " %s=%d", name, value);
        } else if (kind == TYPE_R4) {
            float value;
            memcpy(&value, (char *) receiver + offset, 4);
            used += snprintf(line + used, sizeof(line) - used, " %s=%.4g", name, value);
        } else if (kind == TYPE_BOOLEAN) {
            used += snprintf(line + used, sizeof(line) - used, " %s=%d", name,
                             ((unsigned char *) receiver)[offset]);
        }
        if (used > (int) sizeof(line) - 80) {
            __android_log_print(ANDROID_LOG_INFO, TAG, "HG settings:%s", line);
            used = 0;
            line[0] = '\0';
        }
    }
    if (used > 0) __android_log_print(ANDROID_LOG_INFO, TAG, "HG settings:%s", line);
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestPipelineResolution(
        JNIEnv *env, jobject self, jint height) {
    (void) env;
    (void) self;
    if (height == 0 && !hg_overridden) return 1;
    if (!ready() || !resolve_render_pipeline()) return 0;

    int32_t current_height = 0, mode = 0;
    if (!read_render_pipeline(hg_get_height, &current_height) || current_height <= 0 ||
        !read_int(screen_get_fullscreen, NULL, &mode)) return 0;
    int32_t target = height == 0 ? original_hg_height : height;
    if (target <= 0 || target > 8192) return -1;
    bool use_game_preferences = false;
    int32_t current_back_buffer = 0;
    bool applied_limits = false;
    if (hg_update_limits != NULL && !hg_settings_value_type &&
        read_render_pipeline(hg_get_back_buffer_height, &current_back_buffer) && current_back_buffer > 0) {
        int32_t back_buffer = height == 0 ? original_hg_back_buffer_height : height;
        void *settings = NULL;
        if (back_buffer > 0 && invoke(hg_get_settings, NULL, NULL, &settings) && settings != NULL) {
            void *args[] = {&target, &back_buffer, &mode, &use_game_preferences};
            applied_limits = invoke(hg_update_limits, settings, args, NULL);
        }
    }
    if (!applied_limits) {
        void *args[] = {&target, &mode, &use_game_preferences};
        if (!invoke(hg_set_height, NULL, args, NULL)) return -1;
    }
    if (!hg_overridden) {
        original_hg_height = current_height;
        original_hg_back_buffer_height = current_back_buffer;
    }
    hg_overridden = height != 0;
    int32_t taau_height = 0, back_buffer_height = 0;
    read_render_pipeline(hg_get_height, &taau_height);
    read_render_pipeline(hg_get_back_buffer_height, &back_buffer_height);
    __android_log_print(ANDROID_LOG_INFO, TAG, "Render pipeline height requested=%d internal=%d backBuffer=%d limits=%d",
                        target, taau_height, back_buffer_height, applied_limits);
    return 1;
}

/* Fixed-DPI Android builds multiply the target DPI by this runtime quality factor. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestDpiResolution(
        JNIEnv *env, jobject self, jint width) {
    (void) env;
    (void) self;
    if (width == 0 && !dpi_overridden) return 1;
    if (!ready() || original_width <= 0) return 0;
    if (dpi_get == NULL || dpi_set == NULL) {
        void *quality = find_class("UnityEngine.CoreModule", "UnityEngine", "QualitySettings");
        const int parameter[] = {TYPE_R4};
        dpi_get = find_method(quality, "get_resolutionScalingFixedDPIFactor", true, TYPE_R4, 0, NULL);
        dpi_set = find_method(quality, "set_resolutionScalingFixedDPIFactor", true, TYPE_VOID, 1, parameter);
        if (dpi_get == NULL || dpi_set == NULL) return 0;
    }
    if (!dpi_overridden && !read_dpi(&original_dpi)) return 0;
    float factor = width == 0 ? original_dpi : original_dpi * (float)width / (float)original_width;
    if (!(factor >= 0.1f && factor <= 4.0f)) return -1;
    void *args[] = {&factor};
    if (!invoke(dpi_set, NULL, args, NULL)) return -1;
    dpi_overridden = width != 0;
    float readback = 0;
    read_dpi(&readback);
    __android_log_print(ANDROID_LOG_INFO, TAG, "Resolution DPI factor requested=%.3f readback=%.3f",
                        factor, readback);
    return 1;
}

/* Screen.SetResolution: the only Unity path that changes the player's own screen size,
 * which the HG pipeline derives its original resolution from. */
static const void *screen_get_width;
static const void *screen_get_height;
static const void *screen_set_resolution;
static const void *display_system_width;
static const void *display_system_height;
static int32_t screen_original_width;
static int32_t screen_original_height;
static bool screen_overridden;
static int32_t logged_screen_width = -1;
static int32_t logged_screen_height = -1;

/* Forced screen size: applied inside the Screen.SetResolution hook so the game's own
 * startup call is rewritten before Unity sizes the player surface. */
static atomic_int forced_screen_width;
static atomic_int forced_screen_height;
static atomic_int screen_hook_state; /* 0 idle, 1 installed, -1 failed */
static void (*original_screen_set_resolution)(void *, int32_t, int32_t, int32_t);
static int32_t last_rewrite_width = -1;
static int32_t last_rewrite_height = -1;

static void hooked_screen_set_resolution(void *method, int32_t width, int32_t height, int32_t mode) {
    int32_t forced_width = atomic_load_explicit(&forced_screen_width, memory_order_relaxed);
    int32_t forced_height = atomic_load_explicit(&forced_screen_height, memory_order_relaxed);
    /* The game passes (shortEdge, longEdge) here; Unity's Android player expects the
     * swapped pair for this build, so feed the landscape sizes in reverse. */
    if (forced_width > 0 && forced_height > 0 && (width != forced_width || height != forced_height)) {
        if (width != last_rewrite_width || height != last_rewrite_height) {
            last_rewrite_width = width;
            last_rewrite_height = height;
            __android_log_print(ANDROID_LOG_INFO, TAG,
                                "Screen.SetResolution rewrite %dx%d -> %dx%d mode=%d",
                                width, height, forced_width, forced_height, mode);
        }
        width = forced_width;
        height = forced_height;
    }
    if (original_screen_set_resolution != NULL) original_screen_set_resolution(method, width, height, mode);
    /* Log the real effect of every call: which argument each axis follows. */
    int32_t screen_width = 0, screen_height = 0;
    if (screen_get_width != NULL && screen_get_height != NULL &&
        read_int(screen_get_width, NULL, &screen_width) &&
        read_int(screen_get_height, NULL, &screen_height)) {
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "Screen.SetResolution(%d,%d,mode=%d) -> screen=%dx%d",
                            width, height, mode, screen_width, screen_height);
    }
}

static bool resolve_screen(void) {
    if (screen_set_resolution != NULL && screen_get_width != NULL && screen_get_height != NULL) return true;
    void *screen = find_class("UnityEngine.CoreModule", "UnityEngine", "Screen");
    if (screen == NULL) return false;
    const int with_mode[] = {TYPE_I4, TYPE_I4, TYPE_VALUETYPE};
    screen_get_width = find_method(screen, "get_width", true, TYPE_I4, 0, NULL);
    screen_get_height = find_method(screen, "get_height", true, TYPE_I4, 0, NULL);
    screen_set_resolution = find_method(screen, "SetResolution", true, TYPE_VOID, 3, with_mode);
    return screen_set_resolution != NULL && screen_get_width != NULL && screen_get_height != NULL;
}

/* Inline hook the il2cpp entry. MethodInfo begins with the native entry on this Unity build. */
static bool install_screen_hook(void) {
    int state = atomic_load_explicit(&screen_hook_state, memory_order_relaxed);
    if (state != 0) return state > 0;
    if (!ready() || !resolve_screen()) return false;
    void *entry = NULL;
    memcpy(&entry, screen_set_resolution, sizeof(entry));
    Dl_info library;
    if (entry == NULL || dladdr(entry, &library) == 0 || library.dli_fname == NULL ||
        strstr(library.dli_fname, "/libil2cpp.so") == NULL) {
        atomic_store_explicit(&screen_hook_state, -1, memory_order_relaxed);
        __android_log_print(ANDROID_LOG_INFO, TAG, "Screen hook unavailable entry=%p", entry);
        return false;
    }
    A64HookFunction(entry, (void *)&hooked_screen_set_resolution, (void **)&original_screen_set_resolution);
    if (original_screen_set_resolution == NULL) {
        atomic_store_explicit(&screen_hook_state, -1, memory_order_relaxed);
        return false;
    }
    atomic_store_explicit(&screen_hook_state, 1, memory_order_relaxed);
    uintptr_t base = (uintptr_t) library.dli_fbase;
    __android_log_print(ANDROID_LOG_INFO, TAG, "Screen hook installed entry=%p base=%p rva=0x%lx",
                        entry, library.dli_fbase, (unsigned long)((uintptr_t) entry - base));
    return true;
}

static bool read_screen_size(int32_t *width, int32_t *height) {
    return read_int(screen_get_width, NULL, width) && read_int(screen_get_height, NULL, height);
}

/* Five-second diagnostics: what Unity itself believes the screen size is. */
JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_logScreenState(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready() || !resolve_screen()) return;
    /* Installed in pass-through mode: rewriting only happens while armed. */
    install_screen_hook();
    int32_t width = 0, height = 0;
    if (!read_screen_size(&width, &height)) return;
    int32_t system_width = 0, system_height = 0;
    void *display = NULL;
    if (resolve_display() && invoke(display_main, NULL, NULL, &display) && display != NULL) {
        if (display_system_width == NULL) {
            void *klass = find_class("UnityEngine.CoreModule", "UnityEngine", "Display");
            display_system_width = find_method(klass, "get_systemWidth", false, TYPE_I4, 0, NULL);
            display_system_height = find_method(klass, "get_systemHeight", false, TYPE_I4, 0, NULL);
        }
        if (display_system_width != NULL) read_int(display_system_width, display, &system_width);
        if (display_system_height != NULL) read_int(display_system_height, display, &system_height);
    }
    if (width == logged_screen_width && height == logged_screen_height) return;
    logged_screen_width = width;
    logged_screen_height = height;
    __android_log_print(ANDROID_LOG_INFO, TAG, "Screen state screen=%dx%d system=%dx%d",
                        width, height, system_width, system_height);
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestScreenResolution(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width == 0) {
        atomic_store_explicit(&forced_screen_width, 0, memory_order_relaxed);
        atomic_store_explicit(&forced_screen_height, 0, memory_order_relaxed);
        return 1;
    }
    if (!ready() || !resolve_screen()) return 0;
    install_screen_hook();
    atomic_store_explicit(&forced_screen_width, width, memory_order_relaxed);
    atomic_store_explicit(&forced_screen_height, height, memory_order_relaxed);
    int32_t current_width = 0, current_height = 0;
    if (!read_screen_size(&current_width, &current_height)) return 0;
    if (!screen_overridden) {
        screen_original_width = current_width;
        screen_original_height = current_height;
    }
    if (width <= 0 || height <= 0 || width > 8192 || height > 8192) return -1;
    screen_overridden = true;
    /* Armed only: the game's own SetResolution calls are rewritten inside the hook.
     * Direct invocation changed nothing on this build and disturbed the call ABI. */
    __android_log_print(ANDROID_LOG_INFO, TAG,
                        "Screen resolution armed=%dx%d screen=%dx%d", width, height,
                        current_width, current_height);
    return 1;
}

/* Cheap per-tick update: arms the rewrite target without touching il2cpp. */
JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setForcedScreenResolution(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    atomic_store_explicit(&forced_screen_width, width, memory_order_relaxed);
    atomic_store_explicit(&forced_screen_height, height, memory_order_relaxed);
}

/* Install the hook as early as possible: the game sets its resolution on the second
 * frame batch, before the 4s resolution window opens. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installScreenHook(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    return install_screen_hook() ? 1 : 0;
}

/* Screen.SetResolution ultimately stores its four arguments into the main display
 * object: +0x08 width, +0x0C height, +0x10 mode, +0x14 refresh (verified by disasm
 * of libunity+0x72c3fc). The object pointer lives at libunity+0x1d6dfa0 (bss). */
static uintptr_t unity_image_base(void);

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_forceDisplayFields(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width <= 0 || height <= 0) return -1;
    uintptr_t base = unity_image_base();
    if (base == 0) return 0;
    void **slot = (void **) (base + 0x1d6dfa0);
    void *object = *slot;
    if (object == NULL) return -1;
    int32_t *fields = (int32_t *) object;
    int32_t before_width = fields[2], before_height = fields[3];
    fields[2] = width;
    fields[3] = height;
    __android_log_print(ANDROID_LOG_INFO, TAG,
                        "Display fields %d,%d -> %d,%d object=%p",
                        before_width, before_height, fields[2], fields[3], object);
    return 1;
}

/* Log entry RVA of a named Screen/Display member so its body can be disassembled locally. */
static void log_method_rva(const char *owner, const char *name, bool is_static,
                           int result_type, uint32_t count, const int *params) {
    void *klass = find_class("UnityEngine.CoreModule", "UnityEngine", owner);
    if (klass == NULL) return;
    const void *method = find_method(klass, name, is_static, result_type, count, params);
    if (method == NULL) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "probe %s.%s missing", owner, name);
        return;
    }
    void *entry = NULL;
    memcpy(&entry, method, sizeof(entry));
    Dl_info info;
    if (entry == NULL || dladdr(entry, &info) == 0 || info.dli_fbase == NULL) return;
    __android_log_print(ANDROID_LOG_INFO, TAG, "probe %s.%s entry=%p base=%p rva=0x%lx",
                        owner, name, entry, info.dli_fbase,
                        (unsigned long)((uintptr_t) entry - (uintptr_t) info.dli_fbase));
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_probeScreenMethods(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready()) return;
    log_method_rva("Screen", "get_width", true, TYPE_I4, 0, NULL);
    log_method_rva("Screen", "get_height", true, TYPE_I4, 0, NULL);
    log_method_rva("Screen", "get_dpi", true, TYPE_R4, 0, NULL);
    log_method_rva("Screen", "SetResolution", true, TYPE_VOID, 3, (const int[]) {TYPE_I4, TYPE_I4, TYPE_VALUETYPE});
    log_method_rva("Display", "get_renderingWidth", false, TYPE_I4, 0, NULL);
    log_method_rva("Display", "get_renderingHeight", false, TYPE_I4, 0, NULL);
    log_method_rva("Display", "get_systemWidth", false, TYPE_I4, 0, NULL);
}

/* Screen.width/height are exactly displayObject[+0xF0]/[+0xF4] (the vtable slot
 * +0xC0/+0xC8 point at `ldr w0,[x0,#0xf0]; ret`). Write the real instance. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_forceDisplaySize(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width <= 0 || height <= 0) return -1;
    uintptr_t base = unity_image_base();
    if (base == 0) return 0;
    void *object = *(void **) (base + 0x1d6dfa0);
    if (object == NULL) return -1;
    int32_t *fields = (int32_t *) object;
    int32_t before_width = fields[0xF0 / 4], before_height = fields[0xF4 / 4];
    fields[0xF0 / 4] = width;
    fields[0xF4 / 4] = height;
    __android_log_print(ANDROID_LOG_INFO, TAG, "Display size %d,%d -> %d,%d object=%p",
                        before_width, before_height, fields[0xF0 / 4], fields[0xF4 / 4], object);
    return 1;
}

/* Resolution keeper: the engine re-derives ScreenManager width every so often, so the
 * value has to be asserted continuously instead of written once. Two fields only:
 * +0xF0 width, +0xF4 height (backing Screen.width/height). */
static atomic_int keeper_width;
static atomic_int keeper_height;
static atomic_int keeper_running;
static pthread_t keeper_thread;

static uintptr_t unity_image_base(void) {
    FILE *maps = fopen("/proc/self/maps", "r");
    if (maps == NULL) return 0;
    char line[512];
    uintptr_t candidates[8];
    int count = 0;
    uintptr_t best = 0;
    uintptr_t highest = 0;
    while (fgets(line, sizeof line, maps) != NULL) {
        if (strstr(line, "libunity.so") == NULL) continue;
        unsigned long long start, offset;
        char perms[8];
        if (sscanf(line, "%llx-%*llx %7s %llx", &start, perms, &offset) < 3) continue;
        if (perms[0] == 'r' && offset == 0 && count < 8) {
            candidates[count++] = (uintptr_t) start;
            if ((uintptr_t) start > highest) highest = (uintptr_t) start;
        }
    }
    fclose(maps);
    /* The real load base is the one whose bss slot falls inside a mapping; the linker's
     * whole-file prefetch mapping sits lower and ends before the slot. */
    maps = fopen("/proc/self/maps", "r");
    if (maps == NULL) return highest;
    while (fgets(line, sizeof line, maps) != NULL) {
        unsigned long long start, end;
        if (sscanf(line, "%llx-%llx", &start, &end) < 2) continue;
        for (int i = 0; i < count; i++) {
            uintptr_t slot = candidates[i] + 0x1d6dfa0;
            if (slot >= start && slot < end && candidates[i] > best) best = candidates[i];
        }
    }
    fclose(maps);
    /* Fallback: when the slot page is not in the map table yet, the highest offset-0
     * mapping is still the real load base (the prefetch copy sits lower). */
    return best != 0 ? best : highest;
}

static void *keeper_main(void *arg) {
    (void) arg;
    uintptr_t base = 0;
    while (atomic_load_explicit(&keeper_running, memory_order_relaxed)) {
        int32_t width = atomic_load_explicit(&keeper_width, memory_order_relaxed);
        int32_t height = atomic_load_explicit(&keeper_height, memory_order_relaxed);
        /* Re-resolve while unusable: the guard page can be absent on the first ticks. */
        if (base == 0 || *(void **) (base + 0x1d6dfa0) == NULL) {
            uintptr_t resolved = unity_image_base();
            if (resolved != 0 && *(void **) (resolved + 0x1d6dfa0) != NULL) {
                base = resolved;
                __android_log_print(ANDROID_LOG_INFO, TAG, "Resolution keeper base=%p",
                                    (void *) base);
            }
        }
        if (base != 0 && width > 0 && height > 0) {
            void *object = *(void **) (base + 0x1d6dfa0);
            if (object != NULL) {
                volatile int32_t *fields = (volatile int32_t *) object;
                /* Requested pair (+0x08/+0x0C) drives the apply loop; the reported pair
                 * (+0xF0/+0xF4) backs Screen.width/height and is re-derived from it. */
                fields[2] = width;
                fields[3] = height;
                fields[0xF0 / 4] = width;
                fields[0xF4 / 4] = height;
            }
        }
        usleep(4000);
    }
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_startResolutionKeeper(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width <= 0 || height <= 0) return -1;
    atomic_store_explicit(&keeper_width, width, memory_order_relaxed);
    atomic_store_explicit(&keeper_height, height, memory_order_relaxed);
    int expected = 0;
    if (!atomic_compare_exchange_strong(&keeper_running, &expected, 1)) return 1;
    if (pthread_create(&keeper_thread, NULL, keeper_main, NULL) != 0) {
        atomic_store_explicit(&keeper_running, 0, memory_order_relaxed);
        return 0;
    }
    return 1;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_stopResolutionKeeper(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (atomic_exchange(&keeper_running, 0)) pthread_join(keeper_thread, NULL);
}

/* ---- Vulkan swapchain interception -------------------------------------------------
 * The BLAST buffer stays 1920x1200 because Unity caches the swapchain extent at
 * creation. Hooking vkCreateSwapchainKHR lets us push the extent to the panel size,
 * but only if VkSurfaceCapabilitiesKHR allows it - so both calls are logged first. */
typedef VkResult (*caps_fn)(VkPhysicalDevice, VkSurfaceKHR, VkSurfaceCapabilitiesKHR *);
typedef VkResult (*create_swapchain_fn)(VkDevice, const VkSwapchainCreateInfoKHR *,
                                        const VkAllocationCallbacks *, VkSwapchainKHR *);
static caps_fn original_surface_caps;
static create_swapchain_fn original_create_swapchain;
static atomic_int vulkan_hook_state;
static atomic_int swapchain_force_width;
static atomic_int swapchain_force_height;
static int logged_caps;

static VkResult hooked_surface_caps(VkPhysicalDevice device, VkSurfaceKHR surface,
                                    VkSurfaceCapabilitiesKHR *caps) {
    VkResult result = original_surface_caps(device, surface, caps);
    if (result == VK_SUCCESS && caps != NULL && logged_caps < 4) {
        logged_caps++;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "SurfaceCaps min=%dx%d max=%dx%d current=%dx%d images=%u",
                            caps->minImageExtent.width, caps->minImageExtent.height,
                            caps->maxImageExtent.width, caps->maxImageExtent.height,
                            caps->currentExtent.width, caps->currentExtent.height,
                            caps->minImageCount);
    }
    return result;
}

static VkResult hooked_create_swapchain(VkDevice device, const VkSwapchainCreateInfoKHR *info,
                                        const VkAllocationCallbacks *allocator,
                                        VkSwapchainKHR *swapchain) {
    VkSwapchainCreateInfoKHR copy = *info;
    int32_t width = atomic_load_explicit(&swapchain_force_width, memory_order_relaxed);
    int32_t height = atomic_load_explicit(&swapchain_force_height, memory_order_relaxed);
    if (width > 0 && height > 0) {
        /* Unity requests extents in the rotated (portrait) space, e.g. 1800x2880 for
         * 2880x1800 and 1200x1920 for the game's 2/3 scale. Keep the requested
         * orientation and apply the target as short/long edge. */
        uint32_t short_edge = (uint32_t) (width < height ? width : height);
        uint32_t long_edge = (uint32_t) (width < height ? height : width);
        if (info->imageExtent.width <= info->imageExtent.height) {
            copy.imageExtent.width = short_edge;
            copy.imageExtent.height = long_edge;
        } else {
            copy.imageExtent.width = long_edge;
            copy.imageExtent.height = short_edge;
        }
    }
    VkResult result = original_create_swapchain(device, &copy, allocator, swapchain);
    static int logged;
    if (logged < 8) {
        logged++;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "CreateSwapchain requested=%ux%u applied=%ux%u result=%d",
                            info->imageExtent.width, info->imageExtent.height,
                            copy.imageExtent.width, copy.imageExtent.height, result);
    }
    return result;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installVulkanHooks(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    int expected = 0;
    if (!atomic_compare_exchange_strong(&vulkan_hook_state, &expected, 1)) {
        if (width > 0 && height > 0) {
            atomic_store_explicit(&swapchain_force_width, width, memory_order_relaxed);
            atomic_store_explicit(&swapchain_force_height, height, memory_order_relaxed);
        }
        return 1;
    }
    void *library = dlopen("libvulkan.so", RTLD_NOW);
    if (library == NULL) {
        atomic_store_explicit(&vulkan_hook_state, -1, memory_order_relaxed);
        __android_log_print(ANDROID_LOG_INFO, TAG, "vulkan hook: dlopen failed %s", dlerror());
        return 0;
    }
    void *caps = dlsym(library, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
    void *create = dlsym(library, "vkCreateSwapchainKHR");
    if (caps == NULL || create == NULL) {
        atomic_store_explicit(&vulkan_hook_state, -1, memory_order_relaxed);
        __android_log_print(ANDROID_LOG_INFO, TAG, "vulkan hook: symbols missing");
        return 0;
    }
    A64HookFunction(caps, (void *) &hooked_surface_caps, (void **) &original_surface_caps);
    A64HookFunction(create, (void *) &hooked_create_swapchain, (void **) &original_create_swapchain);
    int ok = original_surface_caps != NULL && original_create_swapchain != NULL;
    if (!ok) atomic_store_explicit(&vulkan_hook_state, -1, memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO, TAG, "vulkan hook installed=%d caps=%p create=%p",
                        ok, caps, create);
    if (width > 0 && height > 0) {
        atomic_store_explicit(&swapchain_force_width, width, memory_order_relaxed);
        atomic_store_explicit(&swapchain_force_height, height, memory_order_relaxed);
    }
    return ok ? 1 : 0;
}

/* 1 = Screen matches the requested pair, 0 = mismatch, -1 = unavailable. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_isScreenSize(JNIEnv *env, jobject self, jint width,
                                                         jint height) {
    (void) env;
    (void) self;
    if (!ready() || !resolve_screen()) return -1;
    int32_t screen_width = 0, screen_height = 0;
    if (!read_int(screen_get_width, NULL, &screen_width) ||
        !read_int(screen_get_height, NULL, &screen_height)) {
        return -1;
    }
    return (screen_width == width && screen_height == height) ? 1 : 0;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setSwapchainForce(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    atomic_store_explicit(&swapchain_force_width, width, memory_order_relaxed);
    atomic_store_explicit(&swapchain_force_height, height, memory_order_relaxed);
}

/* libunity imports ANativeWindow_setBuffersGeometry directly; the 1K path works through
 * it, so rewriting this call is the lever that actually reaches the swapchain. */
typedef int32_t (*set_buffers_geometry_fn)(ANativeWindow *, int32_t, int32_t, int32_t);
static set_buffers_geometry_fn original_set_buffers_geometry;

static int32_t hooked_set_buffers_geometry(ANativeWindow *window, int32_t width, int32_t height,
                                           int32_t format) {
    int32_t force_width = atomic_load_explicit(&swapchain_force_width, memory_order_relaxed);
    int32_t force_height = atomic_load_explicit(&swapchain_force_height, memory_order_relaxed);
    static int logged;
    if (logged < 24) {
        logged++;
        __android_log_print(ANDROID_LOG_INFO, TAG, "setBuffersGeometry %dx%d format=%d force=%dx%d",
                            width, height, format, force_width, force_height);
    }
    if (force_width > 0 && force_height > 0 && width > 0 && height > 0 &&
        (width != force_width || height != force_height)) {
        width = force_width;
        height = force_height;
    }
    int32_t result = original_set_buffers_geometry(window, width, height, format);
    int32_t after_width = ANativeWindow_getWidth(window);
    int32_t after_height = ANativeWindow_getHeight(window);
    static int logged_after;
    if (logged_after < 12) {
        logged_after++;
        __android_log_print(ANDROID_LOG_INFO, TAG, "setBuffersGeometry done rc=%d window=%dx%d",
                            result, after_width, after_height);
    }
    return result;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installWindowHooks(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    static int state;
    if (state == 0) {
        void *library = dlopen("libandroid.so", RTLD_NOW);
        void *symbol = library == NULL ? NULL : dlsym(library, "ANativeWindow_setBuffersGeometry");
        if (symbol == NULL) {
            state = -1;
            __android_log_print(ANDROID_LOG_INFO, TAG, "window hook: symbol missing");
            return 0;
        }
        A64HookFunction(symbol, (void *) &hooked_set_buffers_geometry,
                        (void **) &original_set_buffers_geometry);
        state = original_set_buffers_geometry != NULL ? 1 : -1;
        __android_log_print(ANDROID_LOG_INFO, TAG, "window hook installed=%d symbol=%p",
                            state > 0, symbol);
    }
    if (state < 0) return 0;
    if (width > 0 && height > 0) {
        atomic_store_explicit(&swapchain_force_width, width, memory_order_relaxed);
        atomic_store_explicit(&swapchain_force_height, height, memory_order_relaxed);
    }
    return 1;
}

/* Unity resolves Vulkan entry points through vkGetInstanceProcAddr, and the loader
 * hands back dispatch stubs, so hooking the exported vkCreateSwapchainKHR is useless.
 * Intercept the resolver instead - installed before the player creates its instance. */
static PFN_vkGetInstanceProcAddr original_get_instance_proc_addr;
static atomic_int early_hook_state;

static PFN_vkVoidFunction hooked_get_instance_proc_addr(VkInstance instance, const char *name) {
    PFN_vkVoidFunction resolved = original_get_instance_proc_addr(instance, name);
    if (name == NULL) return resolved;
    if (strcmp(name, "vkCreateSwapchainKHR") == 0) {
        if (resolved != NULL) original_create_swapchain = (create_swapchain_fn) resolved;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "gipa vkCreateSwapchainKHR -> hooked (real=%p)", resolved);
        return (PFN_vkVoidFunction) &hooked_create_swapchain;
    }
    if (strcmp(name, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR") == 0) {
        if (resolved != NULL) original_surface_caps = (caps_fn) resolved;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "gipa vkGetPhysicalDeviceSurfaceCapabilitiesKHR -> hooked (real=%p)",
                            resolved);
        return (PFN_vkVoidFunction) &hooked_surface_caps;
    }
    return resolved;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installEarlyHooks(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    int expected = 0;
    if (!atomic_compare_exchange_strong(&early_hook_state, &expected, 1)) return 1;
    void *library = dlopen("libvulkan.so", RTLD_NOW);
    void *symbol = library == NULL ? NULL : dlsym(library, "vkGetInstanceProcAddr");
    if (symbol == NULL) {
        atomic_store_explicit(&early_hook_state, -1, memory_order_relaxed);
        __android_log_print(ANDROID_LOG_INFO, TAG, "early hook: vkGetInstanceProcAddr missing");
        return 0;
    }
    A64HookFunction(symbol, (void *) &hooked_get_instance_proc_addr,
                    (void **) &original_get_instance_proc_addr);
    int ok = original_get_instance_proc_addr != NULL;
    __android_log_print(ANDROID_LOG_INFO, TAG, "early hook installed=%d symbol=%p", ok, symbol);
    return ok ? 1 : 0;
}

/* HGRenderPipeline.SetSwapchainResolution(width, height): the pipeline's own entry that
 * resizes the swapchain AND its internal viewport/upscale chain together. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestSwapchainResolution(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    if (width <= 0 || height <= 0) return -1;
    if (!ready()) return 0;
    const void *pipeline = find_class("HG.RenderPipelines.Runtime", "HG.Rendering.Runtime",
                                      "HGRenderPipeline");
    if (pipeline == NULL) return 0;
    const int two_ints[] = {TYPE_I4, TYPE_I4};
    const void *method = find_method((void *) pipeline, "SetSwapchainResolution", true, TYPE_VOID,
                                     2, two_ints);
    if (method == NULL) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "SetSwapchainResolution missing");
        return 0;
    }
    int32_t w = width, h = height;
    void *args[] = {&w, &h};
    void *exception = NULL;
    runtime_invoke(method, NULL, args, &exception);
    static int32_t last_w, last_h;
    static bool logged_once;
    if (!logged_once || w != last_w || h != last_h) {
        logged_once = true;
        last_w = w;
        last_h = h;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "SetSwapchainResolution(%d,%d) exception=%p", width, height, exception);
    }
    return exception == NULL ? 1 : -1;
}

/* Enumerate HGRenderPipeline members so the camera-rect entry can be identified. */
JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_dumpPipelineMethods(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready()) return;
    const void *pipeline = find_class("HG.RenderPipelines.Runtime", "HG.Rendering.Runtime", "HGRenderPipeline");
    if (pipeline == NULL) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "pipeline methods: class missing");
        return;
    }
    void *iterator = NULL;
    const void *method;
    char line[380];
    int used = 0;
    line[0] = '\0';
    while ((method = class_get_methods((void *) pipeline, &iterator)) != NULL) {
        const char *name = method_get_name(method);
        uint32_t implementation = 0;
        uint32_t flags = method_get_flags != NULL ? method_get_flags(method, &implementation) : 0;
        int ret_code = -1;
        if (type_get_type != NULL) ret_code = type_get_type(method_get_return_type(method));
        uint32_t param_count = method_get_param_count(method);
        char params[64];
        int used_params = 0;
        params[0] = '\0';
        for (uint32_t p = 0; p < param_count && p < 8; p++) {
            int code = type_get_type != NULL ? type_get_type(method_get_param(method, p)) : -1;
            used_params += snprintf(params + used_params, sizeof(params) - used_params, "%s%02x",
                                   p == 0 ? "" : ",", code);
        }
        used += snprintf(line + used, sizeof(line) - used, " %s%c(%s)->%02x", name,
                         (flags & STATIC_METHOD) ? 's' : 'i', params, ret_code);
        if (used > (int) sizeof(line) - 60) {
            __android_log_print(ANDROID_LOG_INFO, TAG, "pipeline methods:%s", line);
            used = 0;
            line[0] = '\0';
        }
    }
    if (used > 0) __android_log_print(ANDROID_LOG_INFO, TAG, "pipeline methods:%s", line);
}

/* ---- 固定 UID 水印 ------------------------------------------------------------
 * The watermark is a TMP text on four named GameObjects. Instead of hiding the object the
 * text is replaced with a custom caption while the switch is on, then restored on turn-off.
 * A scan runs every two seconds because the panel is rebuilt on scene changes. */
static const char *const uid_object_names[] = {
    "UIDPanelPanel", "WaterMarkGridPanel", "WaterMarkCell", "BottomNodeWatermarkUI",
};
#define UID_NAME_COUNT ((int) (sizeof(uid_object_names) / sizeof(uid_object_names[0])))
#define UID_MAX_OBJECTS 64

#define UID_CAPTION "已隐藏"
#define UID_UTF16_(v) u##v
#define UID_UTF16(v) UID_UTF16_(v)

static const uint16_t uid_caption16[] = UID_UTF16(UID_CAPTION);

struct uid_text_entry {
    void *component;
    void *original_text;
    const void *setter;
    uint32_t component_handle;
    uint32_t text_handle;
};

static struct uid_text_entry uid_entries[UID_MAX_OBJECTS];
static int uid_entry_count;
static atomic_int uid_hide_enabled;
static atomic_llong uid_next_scan; /* uptime milliseconds */

static const void *game_object_class;
static const void *game_object_find;
static const void *game_object_set_active;
static const void *tmp_text_class;
static const void *component_get_text_in_children;
static const void *object_find_objects_of_type;
static const void *get_all_components_in_children;
static void *component_type_object;
static const void *ugui_text_class;
static const void *ugui_get_text;
static const void *ugui_set_text;
static const void *tmp_get_text;
static const void *tmp_set_text;

static bool resolve_game_object(void) {
    if (game_object_class != NULL && tmp_text_class != NULL) return true;
    if (game_object_class == NULL) {
        void *klass = find_class("UnityEngine.CoreModule", "UnityEngine", "GameObject");
        if (klass == NULL) return false;
        const int find_params[] = {TYPE_STRING};
        const void *find = find_method(klass, "Find", true, TYPE_CLASS, 1, find_params);
        const int active_params[] = {TYPE_BOOLEAN};
        const void *set_active = find_method(klass, "SetActive", false, TYPE_VOID, 1, active_params);
        if (find == NULL || set_active == NULL) return false;
        game_object_class = klass;
        game_object_find = find;
        game_object_set_active = set_active;
    }
    if (tmp_text_class == NULL) {
        const void *text_class = find_class("Unity.TextMeshPro", "TMPro", "TMP_Text");
        if (text_class == NULL) text_class = find_class("Unity.TextMeshPro", "TMPro", "TextMeshProUGUI");
        if (text_class != NULL) {
            const int type_param[] = {TYPE_CLASS};
            const int string_param[] = {TYPE_STRING};
            const void *getter = find_method((void *) text_class, "get_text", false, TYPE_STRING, 0, NULL);
            const void *setter = find_method((void *) text_class, "set_text", false, TYPE_VOID, 1, string_param);
            const void *in_children = find_method((void *) game_object_class, "GetComponentInChildren", false,
                                                 TYPE_CLASS, 1, type_param);
            void *component_class = find_class("UnityEngine.CoreModule", "UnityEngine", "Component");
            if (component_class != NULL && class_get_type_fn != NULL && type_get_object_fn != NULL) {
                component_type_object = type_get_object_fn(class_get_type_fn(component_class));
            }
            const int array_param[] = {TYPE_CLASS};
            const void *get_all = find_method((void *) game_object_class, "GetComponentsInChildren",
                                              false, TYPE_SZARRAY, 1, array_param);
            if (get_all != NULL) get_all_components_in_children = get_all;
            void *unity_object = find_class("UnityEngine.CoreModule", "UnityEngine", "Object");
            const int array_type[] = {TYPE_CLASS};
            const void *find_all = unity_object == NULL ? NULL :
                find_method(unity_object, "FindObjectsOfType", true, TYPE_SZARRAY, 1, array_type);
            if (find_all != NULL) object_find_objects_of_type = find_all;
            if (getter != NULL && setter != NULL && in_children != NULL) {
                tmp_text_class = text_class;
                tmp_get_text = getter;
                tmp_set_text = setter;
                component_get_text_in_children = in_children;
            }
        }
    }
    if (ugui_text_class == NULL) {
        const void *text_class = find_class("UnityEngine.UI", "UnityEngine.UI", "Text");
        if (text_class != NULL) {
            const int string_param[] = {TYPE_STRING};
            const void *getter = find_method((void *) text_class, "get_text", false, TYPE_STRING, 0, NULL);
            const void *setter = find_method((void *) text_class, "set_text", false, TYPE_VOID, 1, string_param);
            if (getter != NULL && setter != NULL) {
                ugui_text_class = text_class;
                ugui_get_text = getter;
                ugui_set_text = setter;
            }
        }
    }
    static int logged;
    if (!logged) {
        logged = 1;
        __android_log_print(ANDROID_LOG_INFO, TAG,
            "Custom UID resolve: tmp=%p get=%p set=%p inChildren=%p findAll=%p chars=%p len=%p arr=%p",
            tmp_text_class, tmp_get_text, tmp_set_text, component_get_text_in_children,
            object_find_objects_of_type, string_chars_fn, string_length_fn, array_length_fn);
    }
    return tmp_text_class != NULL;
}

static int64_t uptime_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t) ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

// Return 1 for an original ID, 2 for our own caption, 0 for unrelated text.
// Bare numbers are accepted only within a known watermark object.
static int format_uid(const uint16_t *chars, int count, bool allow_bare, char out[1024]) {
    if (!chars || count <= 0 || count > 256) return 0;
    const int n = (int)(sizeof(uid_caption16)/sizeof(uint16_t)) - 1;
    int start = 0;
    for (int i = 0; i + 2 < count; ++i) {
        if (chars[i]=='U' && chars[i+1]=='I' && chars[i+2]=='D') {
            start = i + 3;
            break;
        }
    }
    if (!start && !allow_bare) return 0;
    while (start < count && (chars[start]==' ' || chars[start]==0xa0 || chars[start]==0x3000 ||
           chars[start]==':' || chars[start]==0xff1a)) ++start;
    if (start+n <= count && !memcmp(chars+start,uid_caption16,n*sizeof(uint16_t))) return 2;
    int end = start;
    while (end<count && chars[end]>='0' && chars[end]<='9') ++end;
    if (end-start<6 || end-start>20) return 0;
    // il2cpp_string_new takes UTF-8. Preserve punctuation, spacing and rich-text suffixes.
    int pos=0;
    for (int i=0; i<count; ++i) {
        if (i==start) {
            memcpy(out+pos, UID_CAPTION, sizeof(UID_CAPTION)-1);
            pos+=sizeof(UID_CAPTION)-1;
            i=end-1;
            continue;
        }
        uint32_t c=chars[i];
        if (!c) return 0;
        if (c>=0xd800 && c<=0xdbff) {
            if (++i>=count || chars[i]<0xdc00 || chars[i]>0xdfff) return 0;
            c=0x10000+((c-0xd800)<<10)+(chars[i]-0xdc00);
        } else if (c>=0xdc00 && c<=0xdfff) return 0;
        if (c<128) { out[pos++]=(char)c; continue; }
        if (c>=0x10000) {
            out[pos++]=0xf0|(c>>18);
            out[pos++]=0x80|((c>>12)&63);
        } else if (c>=0x800) out[pos++]=0xe0|(c>>12);
        else out[pos++]=0xc0|(c>>6);
        if (c>=0x800) out[pos++]=0x80|((c>>6)&63);
        out[pos++]=0x80|(c&63);
    }
    out[pos]=0;
    return 1;
}

static bool apply_custom_uid_text(void *object) {
    if (!class_get_type_fn || !type_get_object_fn || !component_get_text_in_children ||
        !string_chars_fn || !string_length_fn) return false;
    void *type = type_get_object_fn(class_get_type_fn((void *) tmp_text_class));
    if (!type) return false;
    void *args[1] = {type};
    void *component = NULL, *original = NULL;
    if (!invoke(component_get_text_in_children, object, args, &component) || !component ||
        !invoke(tmp_get_text, component, NULL, &original) || !original) return false;
    char caption[1024];
    int state = format_uid(string_chars_fn(original), string_length_fn(original), true, caption);
    if (state != 1) return state == 2;
    struct uid_text_entry *entry = NULL;
    for (int i = 0; i < uid_entry_count; i++) {
        if (uid_entries[i].component == component) { entry = &uid_entries[i]; break; }
    }
    if (entry == NULL && uid_entry_count < UID_MAX_OBJECTS) {
        entry = &uid_entries[uid_entry_count++];
        entry->component = component;
        entry->component_handle = gchandle_new(component, false);
        entry->original_text = original;
        entry->text_handle = gchandle_new(original, false);
    }
    if (entry == NULL || entry->original_text == NULL) return false;
    void *custom = string_new(caption);
    if (custom == NULL) return false;
    void *set_args[1] = {custom};
    return invoke(tmp_set_text, component, set_args, NULL);
}

/* Enumerate active TMP and UGUI text components; replace only the one carrying "UID". */
static int scan_uid_text_components(void) {
    if (object_find_objects_of_type == NULL || string_chars_fn == NULL ||
        string_length_fn == NULL || array_length_fn == NULL || class_get_type_fn == NULL ||
        type_get_object_fn == NULL) return 0;
    const void *classes[2] = {tmp_text_class, ugui_text_class};
    const void *getters[2] = {tmp_get_text, ugui_get_text};
    const void *setters[2] = {tmp_set_text, ugui_set_text};
    int replaced = 0;
    for (int type_index = 0; type_index < 2; type_index++) {
        if (classes[type_index] == NULL || getters[type_index] == NULL || setters[type_index] == NULL) continue;
        void *type = type_get_object_fn(class_get_type_fn((void *) classes[type_index]));
        if (type == NULL) continue;
        void *args[1] = {type};
        void *array = NULL;
        if (!invoke(object_find_objects_of_type, NULL, args, &array) || array == NULL) continue;
        uintptr_t length = array_length_fn(array);
        if (length > 4096) length = 4096;
        void **items = (void **) ((char *) array + 0x20);
        static int logged_len;
        if (!logged_len) {
            logged_len = 1;
            __android_log_print(ANDROID_LOG_INFO, TAG, "Custom UID text scan: type=%d components=%lu",
                                type_index, (unsigned long) length);
        }
        for (uintptr_t i = 0; i < length; i++) {
            void *component = items[i];
            if (component == NULL) continue;
            void *text = NULL;
            if (!invoke(getters[type_index], component, NULL, &text) || text == NULL) continue;
            int32_t count = string_length_fn(text);
            const uint16_t *chars = string_chars_fn(text);
            char caption[1024];
            int state = format_uid(chars, count, false, caption);
            if (state == 2) { replaced++; continue; }
            if (state != 1) continue;
            struct uid_text_entry *entry = NULL;
            for (int k = 0; k < uid_entry_count; k++) {
                if (uid_entries[k].component == component) { entry = &uid_entries[k]; break; }
            }
            if (entry == NULL && uid_entry_count < UID_MAX_OBJECTS) {
                entry = &uid_entries[uid_entry_count++];
                entry->component = component;
                entry->component_handle = gchandle_new(component, false);
                entry->original_text = text;
                entry->text_handle = gchandle_new(text, false);
            }
            if (entry == NULL) continue;
            entry->setter = setters[type_index];
            void *custom = string_new(caption);
            if (custom == NULL) continue;
            void *set_args[1] = {custom};
            if (invoke(setters[type_index], component, set_args, NULL)) replaced++;
        }
    }
    return replaced;
}

/* Enumerate every component under the watermark GameObject and replace text on any
 * component that exposes get_text/set_text (TMP, UGUI or HG's own text widget). */
static int apply_custom_uid_to_components(void *object) {
    if (get_all_components_in_children == NULL || component_type_object == NULL ||
        object_get_class_fn == NULL || array_length_fn == NULL || string_chars_fn == NULL ||
        string_length_fn == NULL) return 0;
    void *args[1] = {component_type_object};
    void *array = NULL;
    if (!invoke(get_all_components_in_children, object, args, &array) || array == NULL) return 0;
    uintptr_t length = array_length_fn(array);
    if (length > 512) length = 512;
    void **items = (void **) ((char *) array + 0x20);
    int replaced = 0;
    for (uintptr_t i = 0; i < length; i++) {
        void *component = items[i];
        if (component == NULL) continue;
        void *klass = object_get_class_fn(component);
        if (klass == NULL) continue;
        const void *getter = NULL, *setter = NULL;
        void *iterator = NULL;
        const void *method;
        while ((method = class_get_methods(klass, &iterator)) != NULL) {
            const char *name = method_get_name(method);
            if (strcmp(name, "get_text") == 0 && method_get_param_count(method) == 0 &&
                type_matches(method_get_return_type(method), TYPE_STRING)) {
                getter = method;
            } else if (strcmp(name, "set_text") == 0 && method_get_param_count(method) == 1 &&
                       type_matches(method_get_param(method, 0), TYPE_STRING)) {
                setter = method;
            }
            if (getter != NULL && setter != NULL) break;
        }
        if (getter == NULL || setter == NULL) continue;
        void *text = NULL;
        if (!invoke(getter, component, NULL, &text) || text == NULL) continue;
        int32_t count = string_length_fn(text);
        const uint16_t *chars = string_chars_fn(text);
        char caption[1024];
        int state = format_uid(chars, count, true, caption);
        if (state == 2) { replaced++; continue; }
        if (state != 1) continue;
        struct uid_text_entry *entry = NULL;
        for (int k = 0; k < uid_entry_count; k++) {
            if (uid_entries[k].component == component) { entry = &uid_entries[k]; break; }
        }
        if (entry == NULL && uid_entry_count < UID_MAX_OBJECTS) {
            entry = &uid_entries[uid_entry_count++];
            entry->component = component;
            entry->component_handle = gchandle_new(component, false);
            entry->original_text = text;
            entry->text_handle = gchandle_new(text, false);
            entry->setter = setter;
        }
        if (entry == NULL) continue;
        void *custom = string_new(caption);
        if (custom == NULL) continue;
        void *set_args[1] = {custom};
        if (invoke(entry->setter, component, set_args, NULL)) replaced++;
    }
    return replaced;
}

static void hide_uid_scan(void) {
    if (string_new == NULL || gchandle_new == NULL) return;
    if (scan_uid_text_components() > 0) return;
    for (int i = 0; i < UID_NAME_COUNT; i++) {
        void *name = string_new(uid_object_names[i]);
        if (name == NULL) continue;
        void *args[1] = {name};
        void *object = NULL;
        if (!invoke(game_object_find, NULL, args, &object) || object == NULL) continue;
        if (!apply_custom_uid_text(object)) apply_custom_uid_to_components(object);
    }
}

static void hide_uid_restore(void) {
    for (int i = 0; i < uid_entry_count; i++) {
        if (uid_entries[i].component != NULL && uid_entries[i].original_text != NULL) {
            void *args[1] = {uid_entries[i].original_text};
            const void *setter = uid_entries[i].setter != NULL ? uid_entries[i].setter : tmp_set_text;
            invoke(setter, uid_entries[i].component, args, NULL);
        }
        if (uid_entries[i].text_handle != 0 && gchandle_free != NULL) gchandle_free(uid_entries[i].text_handle);
        if (uid_entries[i].component_handle != 0 && gchandle_free != NULL) gchandle_free(uid_entries[i].component_handle);
        uid_entries[i] = (struct uid_text_entry) {0};
    }
    uid_entry_count = 0;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setHideUid(JNIEnv *env, jobject self, jboolean enabled) {
    (void) env;
    (void) self;
    const bool want = enabled == JNI_TRUE;
    const bool was = atomic_exchange(&uid_hide_enabled, want ? 1 : 0) != 0;
    if (!want && was) {
        if (ready()) hide_uid_restore();
        __android_log_print(ANDROID_LOG_INFO, TAG, "Custom UID disabled, watermark restored");
    }
    atomic_store(&uid_next_scan, 0);
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_pumpHideUid(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready()) return;
    if (!resolve_game_object()) {
        static int warned;
        if (!warned) {
            warned = 1;
            __android_log_print(ANDROID_LOG_INFO, TAG, "Custom UID: GameObject/TMP unresolved");
        }
        return;
    }
    if (!atomic_load(&uid_hide_enabled)) return;
    int64_t now = uptime_ms();
    if (now < atomic_load(&uid_next_scan)) return;
    atomic_store(&uid_next_scan, now + 2000);
    hide_uid_scan();
}

/* After forcing a native TAAU height, HG's camera pixel rect must be rebuilt, otherwise
 * the 3D viewport stays at the old size and the scene collapses into a corner. */
static const void *hg_camera_update_rect;

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_syncCameraPixelRect(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ready() || !resolve_render_pipeline()) return 0;
    if (object_find_objects_of_type == NULL) {
        void *unity_object = find_class("UnityEngine.CoreModule", "UnityEngine", "Object");
        const int one_class[] = {TYPE_CLASS};
        if (unity_object != NULL) {
            object_find_objects_of_type = find_method(unity_object, "FindObjectsOfType", true,
                                                     TYPE_SZARRAY, 1, one_class);
        }
    }
    if (hg_camera_update_rect == NULL) {
        const int one_class[] = {TYPE_CLASS};
        hg_camera_update_rect = find_method((void *) hg_settings_class, "UpdateHGCameraPixelRect",
                                            false, TYPE_VOID, 1, one_class);
    }
    if (hg_camera_update_rect == NULL || object_find_objects_of_type == NULL ||
        class_get_type_fn == NULL || type_get_object_fn == NULL ||
        array_length_fn == NULL) return 0;
    void *camera_class = find_class("HG.RenderPipelines.Runtime", "HG.Rendering.Runtime", "HGCamera");
    if (camera_class == NULL) return 0;
    void *type = type_get_object_fn(class_get_type_fn(camera_class));
    if (type == NULL) return 0;
    void *type_args[1] = {type};
    void *array = NULL;
    if (!invoke(object_find_objects_of_type, NULL, type_args, &array) || array == NULL) return 0;
    void *settings = NULL;
    if (!invoke(hg_get_settings, NULL, NULL, &settings) || settings == NULL) return 0;
    uintptr_t length = array_length_fn(array);
    if (length > 64) length = 64;
    void **items = (void **) ((char *) array + 0x20);
    int calls = 0;
    for (uintptr_t i = 0; i < length; i++) {
        void *camera = items[i];
        if (camera == NULL) continue;
        void *args[1] = {camera};
        if (invoke(hg_camera_update_rect, settings, args, NULL)) calls++;
    }
    static int last_calls = -1;
    if (calls != last_calls) {
        last_calls = calls;
        __android_log_print(ANDROID_LOG_INFO, TAG, "HGCameraPixelRect updated for %d camera(s)", calls);
    }
    return calls;
}

/* Probe / force the Unity quality DPI factor: it scales the internal render target. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestFixedDpiFactor(
        JNIEnv *env, jobject self, jfloat factor) {
    (void) env;
    (void) self;
    if (!ready()) return 0;
    if (dpi_get == NULL || dpi_set == NULL) {
        void *quality = find_class("UnityEngine.CoreModule", "UnityEngine", "QualitySettings");
        const int parameter[] = {TYPE_R4};
        dpi_get = find_method(quality, "get_resolutionScalingFixedDPIFactor", true, TYPE_R4, 0, NULL);
        dpi_set = find_method(quality, "set_resolutionScalingFixedDPIFactor", true, TYPE_VOID, 1, parameter);
    }
    if (dpi_get == NULL || dpi_set == NULL) return 0;
    float before = 0;
    read_dpi(&before);
    float value = factor;
    void *args[] = {&value};
    bool ok = invoke(dpi_set, NULL, args, NULL);
    float after = 0;
    read_dpi(&after);
    static float last_before = -1;
    if (before != last_before) {
        last_before = before;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "FixedDPI factor before=%.4f requested=%.4f after=%.4f ok=%d",
                            before, value, after, ok);
    }
    return ok ? 1 : -1;
}


/* ---- diagnostics / probes (restored) ------------------------------------------------ */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestBufferScale(
        JNIEnv *env, jobject self, jfloat width_scale, jfloat height_scale) {
    (void) env;
    (void) self;
    if (!ready()) return 0;
    void *klass = find_class("UnityEngine.CoreModule", "UnityEngine", "ScalableBufferManager");
    if (klass == NULL) return 0;
    const int two_floats[] = {TYPE_R4, TYPE_R4};
    const void *method = find_method(klass, "ResizeBuffers", true, TYPE_VOID, 2, two_floats);
    if (method == NULL) return 0;
    float w = width_scale, h = height_scale;
    void *args[] = {&w, &h};
    bool ok = invoke(method, NULL, args, NULL);
    static float last_w, last_h;
    static bool logged;
    if (!logged || w != last_w || h != last_h) {
        logged = true;
        last_w = w;
        last_h = h;
        __android_log_print(ANDROID_LOG_INFO, TAG,
                            "ScalableBufferManager.ResizeBuffers(%.3f,%.3f) ok=%d", w, h, ok);
    }
    return ok ? 1 : -1;
}

static const void *scan_image(const char *assembly_name) {
    const void *assembly = domain_assembly_open(domain, assembly_name);
    return assembly != NULL ? assembly_get_image(assembly) : NULL;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_scanMembers(JNIEnv *env, jobject self, jstring needle) {
    (void) env;
    (void) self;
    if (!ready() || image_get_class_count == NULL || image_get_class == NULL || needle == NULL) return;
    const char *text = (*env)->GetStringUTFChars(env, needle, NULL);
    if (text == NULL) return;
    const char *assemblies[] = {"HG.RenderPipelines.Runtime", "UnityEngine.CoreModule", "Unity.TextMeshPro"};
    for (int a = 0; a < 3; a++) {
        const void *image = scan_image(assemblies[a]);
        if (image == NULL) continue;
        size_t class_count = image_get_class_count(image);
        for (size_t i = 0; i < class_count; i++) {
            void *klass = image_get_class(image, i);
            if (klass == NULL) continue;
            void *iterator = NULL;
            const void *method;
            while ((method = class_get_methods(klass, &iterator)) != NULL) {
                const char *name = method_get_name(method);
                if (strstr(name, text) == NULL) continue;
                uint32_t implementation = 0;
                uint32_t flags = method_get_flags != NULL ? method_get_flags(method, &implementation) : 0;
                __android_log_print(ANDROID_LOG_INFO, TAG,
                    "scan hit: %s[%s]::%s params=%u static=%d ret=0x%02x",
                    class_get_name(klass), assemblies[a], name, method_get_param_count(method),
                    (flags & STATIC_METHOD) != 0,
                    type_get_type != NULL ? type_get_type(method_get_return_type(method)) : 0);
            }
        }
    }
    (*env)->ReleaseStringUTFChars(env, needle, text);
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_scanClassMembers(JNIEnv *env, jobject self,
                                                             jstring class_name, jstring needle) {
    (void) env;
    (void) self;
    if (!ready() || image_get_class_count == NULL || class_name == NULL || needle == NULL) return;
    const char *target_class = (*env)->GetStringUTFChars(env, class_name, NULL);
    const char *text = (*env)->GetStringUTFChars(env, needle, NULL);
    if (target_class == NULL || text == NULL) {
        if (target_class != NULL) (*env)->ReleaseStringUTFChars(env, class_name, target_class);
        if (text != NULL) (*env)->ReleaseStringUTFChars(env, needle, text);
        return;
    }
    const char *assemblies[] = {"HG.RenderPipelines.Runtime", "UnityEngine.CoreModule", "Unity.TextMeshPro"};
    for (int a = 0; a < 3; a++) {
        const void *image = scan_image(assemblies[a]);
        if (image == NULL) continue;
        size_t class_count = image_get_class_count(image);
        for (size_t i = 0; i < class_count; i++) {
            void *klass = image_get_class(image, i);
            if (klass == NULL || strcmp(class_get_name(klass), target_class) != 0) continue;
            void *iterator = NULL;
            const void *method;
            while ((method = class_get_methods(klass, &iterator)) != NULL) {
                const char *name = method_get_name(method);
                if (strstr(name, text) == NULL) continue;
                uint32_t implementation = 0;
                uint32_t flags = method_get_flags != NULL ? method_get_flags(method, &implementation) : 0;
                char params[64];
                int used_params = 0;
                params[0] = '\0';
                for (uint32_t q = 0; q < method_get_param_count(method) && q < 4; q++) {
                    int code = type_get_type != NULL ? type_get_type(method_get_param(method, q)) : -1;
                    used_params += snprintf(params + used_params, sizeof(params) - used_params,
                                            "%s%02x", q == 0 ? "" : ",", code >= 0 ? code : 0);
                }
                int ret_code = type_get_type != NULL ? type_get_type(method_get_return_type(method)) : -1;
                __android_log_print(ANDROID_LOG_INFO, TAG, "%s[%s]::%s(%s)->%02x static=%d",
                    target_class, assemblies[a], name, params, ret_code >= 0 ? ret_code : 0,
                    (flags & STATIC_METHOD) != 0);
            }
        }
    }
    (*env)->ReleaseStringUTFChars(env, class_name, target_class);
    (*env)->ReleaseStringUTFChars(env, needle, text);
}

/* Probe: raise the ANativeWindow buffer geometry, which bounds the Vulkan surface caps. */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setSurfaceGeometry(
        JNIEnv *env, jobject self, jobject surface, jint width, jint height) {
    (void) self;
    if (surface == NULL || width <= 0 || height <= 0) return -1;
    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (window == NULL) return -2;
    int32_t before_width = ANativeWindow_getWidth(window);
    int32_t before_height = ANativeWindow_getHeight(window);
    int format = ANativeWindow_getFormat(window);
    int result = ANativeWindow_setBuffersGeometry(window, width, height, format);
    int32_t after_width = ANativeWindow_getWidth(window);
    int32_t after_height = ANativeWindow_getHeight(window);
    __android_log_print(ANDROID_LOG_INFO, TAG,
                        "Surface geometry %dx%d -> %dx%d rc=%d format=%d",
                        before_width, before_height, after_width, after_height, result, format);
    ANativeWindow_release(window);
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_renderResolution(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    void *display = NULL;
    int32_t width = 0, height = 0;
    if (!ready() || !resolve_display() || !invoke(display_main, NULL, NULL, &display) || display == NULL ||
        !read_int(display_width, display, &width) || !read_int(display_height, display, &height) ||
        width <= 0 || height <= 0) return 0;
    return ((jlong)(uint32_t)width << 32) | (uint32_t)height;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_requestRenderResolution(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    void *display = NULL;
    if (!ready() || !resolve_display()) return 0;
    if (!invoke(display_main, NULL, NULL, &display) || display == NULL) return 0;
    if (width == 0 && original_width == 0) return 1;
    if (width == 0) {
        width = original_width;
        height = original_height;
    } else if (original_width == 0) {
        int32_t current_width = 0, current_height = 0;
        if (!read_int(display_width, display, &current_width) || !read_int(display_height, display, &current_height) ||
            current_width <= 0 || current_height <= 0) return 0;
        original_width = current_width;
        original_height = current_height;
    }
    if (width <= 0 || height <= 0 || width > 8192 || height > 8192) return -1;
    void *args[] = {&width, &height};
    return invoke(display_resize, display, args, NULL) ? 1 : -1;
}

static const void *input_get;
static const void *input_change;
static int32_t keyboard_input;
static int32_t original_input;
static bool input_overridden;

static bool resolve_input(void) {
    if (input_change != NULL) return true;
    void *device = find_class("Common.Beyond", "Beyond", "DeviceInfo");
    if (device == NULL || class_get_nested_types == NULL || class_get_name == NULL ||
        field_get_value_object == NULL) return false;
    void *iter = NULL, *nested;
    while ((nested = class_get_nested_types(device, &iter)) != NULL) {
        if (strcmp(class_get_name(nested), "InputType") == 0) break;
    }
    if (nested == NULL) return false;
    if (class_enum_basetype != NULL && !type_matches(class_enum_basetype(nested), TYPE_I4)) return false;
    void *field = class_get_field_from_name(nested, "Keyboard");
    if (field == NULL || !unbox_int(field_get_value_object(field, NULL), &keyboard_input)) return false;
    const int param[] = {TYPE_VALUETYPE};
    input_get = find_method(device, "get_inputType", true, TYPE_VALUETYPE, 0, NULL);
    if (input_get == NULL) return false;
    input_change = find_method(device, "ChangeInputType", true, TYPE_VOID, 1, param);
    return input_change != NULL;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_updateDesktopUi(JNIEnv *env, jobject self, jboolean enabled) {
    (void) env;
    (void) self;
    if (!enabled && !input_overridden) return 1;
    if (!ready() || !resolve_input()) return 0;
    int32_t current;
    if (!read_int(input_get, NULL, &current)) return 0;
    if (!enabled && current != keyboard_input) {
        input_overridden = false;
        return 1;
    }
    int32_t target = enabled ? keyboard_input : original_input;
    if (current != target) {
        int32_t prior = current;
        void *args[] = {&target};
        if (!invoke(input_change, NULL, args, NULL) ||
            !read_int(input_get, NULL, &current) || current != target) return -1;
        if (enabled) {
            original_input = prior;
            input_overridden = true;
        }
        __android_log_print(ANDROID_LOG_INFO, TAG, "PC layout readback=%d target=%d enabled=%d",
                            current, target, enabled);
    }
    if (!enabled) input_overridden = false;
    return 1;
}

static const void *clear_dither;
typedef void (*camera_update_fn)(void *, const void *);
static camera_update_fn original_camera_dither;
static atomic_bool clear_dither_enabled;
static bool dither_install_failed;
static bool dither_observed;

static void update_camera_dither(void *camera, const void *method) {
    if (original_camera_dither != NULL) original_camera_dither(camera, method);
    if (camera != NULL && atomic_load_explicit(&clear_dither_enabled, memory_order_relaxed) &&
        invoke(clear_dither, camera, NULL, NULL) && !dither_observed) {
        dither_observed = true;
        __android_log_print(ANDROID_LOG_INFO, TAG, "Anti-dither camera update reached");
    }
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setCameraDither(
        JNIEnv *env, jobject self, jboolean enabled) {
    (void) env;
    (void) self;
    if (!enabled) {
        atomic_store_explicit(&clear_dither_enabled, false, memory_order_relaxed);
        return 1;
    }
    if (dither_install_failed) return -1;
    if (original_camera_dither == NULL) {
        if (!ready()) return 0;
        void *mono = find_class("Gameplay.Beyond", "Beyond.Gameplay.View", "CameraMono");
        const void *update = find_method(mono, "_ProcessDitherByPitch", false, TYPE_VOID, 0, NULL);
        clear_dither = find_method(mono, "ForceClearDither", false, TYPE_VOID, 0, NULL);
        if (update == NULL || clear_dither == NULL) return 0;
        // MethodInfo starts with the native entry on this verified Unity build.
        void *entry = NULL;
        memcpy(&entry, update, sizeof(entry));
        Dl_info library;
        if (entry == NULL || dladdr(entry, &library) == 0 || library.dli_fname == NULL ||
            strstr(library.dli_fname, "/libil2cpp.so") == NULL) {
            dither_install_failed = true;
            return -1;
        }
        A64HookFunction(entry, (void *)&update_camera_dither, (void **)&original_camera_dither);
        if (original_camera_dither == NULL) {
            dither_install_failed = true;
            return -1;
        }
    }
    atomic_store_explicit(&clear_dither_enabled, true, memory_order_relaxed);
    return 1;
}
