#include <jni.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <signal.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <ucontext.h>
#include <vulkan/vulkan.h>

static const uint8_t unity_build_id[] = {0x7b, 0xeb, 0xa8, 0x5c, 0x77, 0x6b, 0x93, 0x01};
static const uintptr_t fps_getter = 0x4fcdc0;
static const uintptr_t fps_setter = 0x4fcdc4;
static const uintptr_t width_getter = 0x50f964;
static const uintptr_t height_getter = 0x50f97c;
static const uintptr_t fullscreen_getter = 0x50fad4;
static const uintptr_t resolution_setter = 0x50fbb0;
static const uintptr_t screen_manager_slot = 0x1d6dfa0;

/*
 * libunity imports these from libandroid but has no PLT call site: the slots
 * are resolved lazily, so an unresolved slot still points at the stub inside
 * .plt while a resolved one points into libandroid.so. Reading them tells us
 * whether Unity really drives the window geometry itself.
 */
static const uintptr_t got_set_buffers_geometry = 0x1ce8340;
static const uintptr_t got_from_surface = 0x1ce7fc8;
static const uintptr_t got_get_width = 0x1ce7f08;
static const uintptr_t got_get_height = 0x1ce7f10;
static const uintptr_t plt_stub_set_buffers_geometry = 0x1c999b0;

/*
 * Resolution authority sits with the swapchain geometry, and libunity reaches
 * ANativeWindow_setBuffersGeometry through this GOT slot. The slot lives in a
 * writable data segment, so repointing it needs no code patching and affects
 * only Unity's own calls.
 */
typedef struct ANativeWindow ANativeWindow;
typedef int (*set_geometry_fn)(ANativeWindow *, int32_t, int32_t, int32_t);

static set_geometry_fn original_set_buffers_geometry = NULL;
static volatile int32_t target_width = 0;
static volatile int32_t target_height = 0;
static volatile int32_t geometry_calls = 0;
static volatile int32_t geometry_rewrites = 0;
static volatile int32_t geometry_last_width = 0;
static volatile int32_t geometry_last_height = 0;

static int geometry_hook(ANativeWindow *window, int32_t width, int32_t height, int32_t format) {
    int32_t w = width;
    int32_t h = height;
    if (target_width > 0 && target_height > 0 && width > 0 && height > 0) {
        w = target_width;
        h = target_height;
        if (w != width || h != height) geometry_rewrites++;
    }
    geometry_last_width = width;
    geometry_last_height = height;
    geometry_calls++;
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield",
        "setBuffersGeometry asked=%dx%d format=%d applied=%dx%d", width, height, format, w, h);
    return original_set_buffers_geometry(window, w, h, format);
}

/*
 * Unity never calls setBuffersGeometry; its swapchain comes from whatever
 * ANativeWindow_getWidth/getHeight report. Reporting the target size here makes
 * the frame pacing layer build a swapchain at that size, and makes it notice a
 * size change afterwards so it rebuilds.
 */
typedef int (*get_dimension_fn)(ANativeWindow *);

static get_dimension_fn original_get_width = NULL;
static get_dimension_fn original_get_height = NULL;
static volatile int32_t dimension_calls = 0;

static int hooked_get_width(ANativeWindow *window) {
    int32_t real = original_get_width(window);
    if (dimension_calls < 400) {
        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield",
            "getWidth real=%d reported=%d", real, target_width > 0 ? target_width : real);
    }
    dimension_calls++;
    return target_width > 0 ? target_width : real;
}

static int hooked_get_height(ANativeWindow *window) {
    int32_t real = original_get_height(window);
    if (dimension_calls < 400) {
        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield",
            "getHeight real=%d reported=%d", real, target_height > 0 ? target_height : real);
    }
    dimension_calls++;
    return target_height > 0 ? target_height : real;
}

static int find_unity(struct dl_phdr_info *image, size_t ignored, void *data) {
    (void) ignored;
    const char *name = strrchr(image->dlpi_name, '/');
    if (name == NULL || strcmp(name + 1, "libunity.so") != 0) return 0;

    for (size_t index = 0; index < image->dlpi_phnum; ++index) {
        const ElfW(Phdr) *segment = &image->dlpi_phdr[index];
        if (segment->p_type != PT_NOTE) continue;
        const uint8_t *cursor = (const uint8_t *)(image->dlpi_addr + segment->p_vaddr);
        size_t remaining = segment->p_filesz;
        while (remaining >= sizeof(ElfW(Nhdr))) {
            ElfW(Nhdr) note;
            memcpy(&note, cursor, sizeof(note));
            cursor += sizeof(note);
            remaining -= sizeof(note);
            size_t namesz = ((size_t)note.n_namesz + 3u) & ~(size_t)3u;
            size_t descsz = ((size_t)note.n_descsz + 3u) & ~(size_t)3u;
            if (namesz > remaining || descsz > remaining - namesz) break;
            if (note.n_type == NT_GNU_BUILD_ID && note.n_namesz == 4 &&
                memcmp(cursor, "GNU", 4) == 0 &&
                note.n_descsz == sizeof(unity_build_id) &&
                memcmp(cursor + namesz, unity_build_id, sizeof(unity_build_id)) == 0) {
                *(uintptr_t *)data = image->dlpi_addr;
                return 1;
            }
            cursor += namesz + descsz;
            remaining -= namesz + descsz;
        }
    }
    return 0;
}

typedef int (*int_getter)(void);
typedef void (*fps_setter_fn)(int);
typedef void (*resolution_setter_fn)(int, int, int, int);

JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_unityBase(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    uintptr_t base = 0;
    dl_iterate_phdr(find_unity, &base);
    return (jlong)base;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_targetFps(JNIEnv *env, jobject self, jlong base) {
    (void) env;
    (void) self;
    return ((int_getter)(base + fps_getter))();
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setTargetFps(
        JNIEnv *env, jobject self, jlong base, jint fps) {
    (void) env;
    (void) self;
    ((fps_setter_fn)(base + fps_setter))(fps);
}

/*
 * ScreenManager keeps two different size pairs:
 *   +0x08/+0x0C  requested size, written by SetResolution (never read back)
 *   +0xF0/+0xF4  effective size, what GetWidth/GetHeight return
 * Writing the requested pair is inert; the effective pair is the one the
 * renderer consumes.
 */
static uintptr_t screen_manager(jlong base) {
    if (base == 0) return 0;
    return *(volatile uintptr_t *)(uintptr_t)(base + screen_manager_slot);
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setEffectiveSize(
        JNIEnv *env, jobject self, jlong base, jint width, jint height) {
    (void) env;
    (void) self;
    uintptr_t manager = screen_manager(base);
    if (manager == 0) return;
    *(volatile int *)(manager + 0xf0) = width;
    *(volatile int *)(manager + 0xf4) = height;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installGeometryHook(
        JNIEnv *env, jobject self, jlong base) {
    (void) env;
    (void) self;
    if (base == 0 || original_set_buffers_geometry != NULL) return;
    uintptr_t *slot = (uintptr_t *)(uintptr_t)(base + got_set_buffers_geometry);
    set_geometry_fn current = (set_geometry_fn)(*slot);
    if (current != NULL) {
        original_set_buffers_geometry = current;
        *slot = (uintptr_t)&geometry_hook;
    }

    uintptr_t *width_slot = (uintptr_t *)(uintptr_t)(base + got_get_width);
    uintptr_t *height_slot = (uintptr_t *)(uintptr_t)(base + got_get_height);
    get_dimension_fn width_fn = (get_dimension_fn)(*width_slot);
    get_dimension_fn height_fn = (get_dimension_fn)(*height_slot);
    if (width_fn != NULL && height_fn != NULL) {
        original_get_width = width_fn;
        original_get_height = height_fn;
        *width_slot = (uintptr_t)&hooked_get_width;
        *height_slot = (uintptr_t)&hooked_get_height;
    }
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setTargetSize(
        JNIEnv *env, jobject self, jint width, jint height) {
    (void) env;
    (void) self;
    target_width = width;
    target_height = height;
}

JNIEXPORT jlongArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_geometryStats(JNIEnv *env, jobject self) {
    (void) self;
    jlong out[4];
    out[0] = geometry_calls;
    out[1] = geometry_rewrites;
    out[2] = geometry_last_width;
    out[3] = geometry_last_height;
    jlongArray result = (*env)->NewLongArray(env, 4);
    if (result != NULL) {
        (*env)->SetLongArrayRegion(env, result, 0, 4, out);
    }
    return result;
}

/*
 * Unity sets the swapchain geometry once, very early, before the module can
 * intercept it. Re-applying the geometry on demand is therefore what actually
 * lifts the render resolution; the GOT hook stays in place for later changes.
 * format 0 keeps the window's current format.
 */
JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_applyGeometry(
        JNIEnv *env, jobject self, jobject surface, jint width, jint height) {
    (void) self;
    if (surface == NULL || width <= 0 || height <= 0) return -1;

    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (window == NULL) return -2;
    int32_t applied = ANativeWindow_setBuffersGeometry(window, width, height, 0);
    int32_t actual_width = ANativeWindow_getWidth(window);
    int32_t actual_height = ANativeWindow_getHeight(window);
    ANativeWindow_release(window);

    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield",
        "applyGeometry %dx%d result=%d window=%dx%d",
        width, height, applied, actual_width, actual_height);
    return applied;
}

/*
 * QualitySettings::m_ResolutionScalingFixedDPIFactor is what makes the runtime
 * render at two thirds of the window. The icall table is not statically
 * reachable, so locate the field by its value: 2/3 as a float is 0x3F2AAAAB.
 */
struct scan_state {
    uint32_t target_bits;
    int found;
    uintptr_t base_hint;
    uintptr_t hits[16];
};

static int scan_writable_segments(struct dl_phdr_info *info, size_t size, void *data) {
    (void) size;
    struct scan_state *state = (struct scan_state *)data;
    const char *name = strrchr(info->dlpi_name, '/');
    if (name == NULL || strcmp(name + 1, "libunity.so") != 0) return 0;

    for (size_t index = 0; index < info->dlpi_phnum && state->found < 16; ++index) {
        const ElfW(Phdr) *segment = &info->dlpi_phdr[index];
        if (segment->p_type != PT_LOAD) continue;
        if ((segment->p_flags & PF_W) == 0) continue;

        uintptr_t start = info->dlpi_addr + segment->p_vaddr;
        uintptr_t end = start + segment->p_memsz;
        for (uintptr_t cursor = start; cursor + 4 <= end && state->found < 16; cursor += 4) {
            if (*(volatile uint32_t *)cursor == state->target_bits) {
                state->hits[state->found++] = cursor - state->base_hint;
            }
        }
    }
    return 1;
}

JNIEXPORT jlongArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_findScalingFactor(JNIEnv *env, jobject self, jlong base) {
    (void) self;
    struct scan_state state;
    memset(&state, 0, sizeof(state));
    state.target_bits = 0x3F2AAAABu; /* 0.6666667f */
    state.base_hint = (uintptr_t)base;
    if (base != 0) {
        dl_iterate_phdr(scan_writable_segments, &state);
    }

    jlong out[17];
    out[0] = state.found;
    for (int i = 0; i < 16; i++) out[i + 1] = (jlong)state.hits[i];
    jlongArray result = (*env)->NewLongArray(env, 17);
    if (result != NULL) {
        (*env)->SetLongArrayRegion(env, result, 0, 17, out);
    }
    return result;
}

/*
 * The render resolution is scaled by QualitySettings rather than by
 * Screen.SetResolution, and libil2cpp exports the icall resolver. Reaching the
 * property through the engine's own entry points avoids both memory scanning
 * and any code patching.
 */
typedef void *(*il2cpp_domain_get_fn)(void);
typedef void *(*il2cpp_thread_attach_fn)(void *);
typedef void *(*il2cpp_resolve_icall_fn)(const char *);
typedef float (*icall_float_get_fn)(void);
typedef void (*icall_float_set_fn)(float);

static char loaded_library_path[512];
static uintptr_t il2cpp_base = 0;
static const ElfW(Phdr) *il2cpp_phdr = NULL;
static size_t il2cpp_phnum = 0;

static int remember_library_path(struct dl_phdr_info *info, size_t size, void *data) {
    (void) size;
    const char *want = (const char *)data;
    const char *name = strrchr(info->dlpi_name, '/');
    if (name == NULL || info->dlpi_name[0] == '\0' || strcmp(name + 1, want) != 0) return 0;

    size_t length = strlen(info->dlpi_name);
    if (length < sizeof(loaded_library_path)) {
        memcpy(loaded_library_path, info->dlpi_name, length + 1);
    }
    il2cpp_base = (uintptr_t)info->dlpi_addr;
    il2cpp_phdr = info->dlpi_phdr;
    il2cpp_phnum = info->dlpi_phnum;
    return 1;
}

/*
 * Dynamic entries carry absolute addresses after relocation, but keep the
 * vaddr form working in case a loader leaves them relative.
 */
static void *dynamic_pointer(ElfW(Addr) value) {
    if (value == 0) return NULL;
    if (value < il2cpp_base) return (void *)(il2cpp_base + value);
    return (void *)value;
}

static size_t gnu_hash_symbol_count(const uint32_t *header) {
    const uint32_t buckets = header[0];
    const uint32_t symoffset = header[1];
    const uint32_t bloom_size = header[2];
    const uint32_t *bucket_array = header + 4 + bloom_size * 2;
    const uint32_t *chain = bucket_array + buckets;

    uint32_t last = 0;
    for (uint32_t i = 0; i < buckets; i++) {
        if (bucket_array[i] > last) last = bucket_array[i];
    }
    if (last < symoffset) return symoffset;
    while ((chain[last - symoffset] & 1u) == 0) last++;
    return (size_t)last + 1;
}

/*
 * dlopen/dlsym cannot reach libil2cpp: Android keeps app libraries in a linker
 * namespace the module does not share. Walking its own dynamic symbol table
 * sidesteps the namespace entirely.
 */
static void *il2cpp_symbol(const char *name) {
    if (il2cpp_base == 0) {
        dl_iterate_phdr(remember_library_path, "libil2cpp.so");
        if (il2cpp_base == 0) return NULL;
    }
    if (il2cpp_phdr == NULL) return NULL;

    const ElfW(Dyn) *dynamic = NULL;
    for (size_t i = 0; i < il2cpp_phnum; i++) {
        if (il2cpp_phdr[i].p_type == PT_DYNAMIC) {
            dynamic = (const ElfW(Dyn) *)(il2cpp_base + il2cpp_phdr[i].p_vaddr);
            break;
        }
    }
    if (dynamic == NULL) return NULL;

    const ElfW(Sym) *symbols = NULL;
    const char *strings = NULL;
    uintptr_t hash_table = 0;
    uintptr_t gnu_hash = 0;
    for (const ElfW(Dyn) *entry = dynamic; entry->d_tag != DT_NULL; entry++) {
        switch (entry->d_tag) {
            case DT_SYMTAB:
                symbols = (const ElfW(Sym) *)dynamic_pointer(entry->d_un.d_ptr);
                break;
            case DT_STRTAB:
                strings = (const char *)dynamic_pointer(entry->d_un.d_ptr);
                break;
            case DT_HASH:
                hash_table = (uintptr_t)dynamic_pointer(entry->d_un.d_ptr);
                break;
            case DT_GNU_HASH:
                gnu_hash = (uintptr_t)dynamic_pointer(entry->d_un.d_ptr);
                break;
            default:
                break;
        }
    }
    if (symbols == NULL || strings == NULL) return NULL;

    size_t count = 0;
    if (hash_table != 0) {
        count = ((const uint32_t *)hash_table)[1];
    } else if (gnu_hash != 0) {
        count = gnu_hash_symbol_count((const uint32_t *)gnu_hash);
    }
    if (count == 0) return NULL;

    for (size_t i = 1; i < count; i++) {
        if (symbols[i].st_name == 0) continue;
        if (strcmp(strings + symbols[i].st_name, name) == 0) {
            return (void *)(il2cpp_base + symbols[i].st_value);
        }
    }
    return NULL;
}

void *endfield_il2cpp_export(const char *name) {
    return il2cpp_symbol(name);
}

static int il2cpp_ready = 0;
static il2cpp_resolve_icall_fn resolve_icall_cached = NULL;

static int ensure_il2cpp(void) {
    if (il2cpp_ready) return resolve_icall_cached != NULL;
    il2cpp_ready = 1;

    il2cpp_domain_get_fn domain_get =
        (il2cpp_domain_get_fn)il2cpp_symbol("il2cpp_domain_get");
    il2cpp_thread_attach_fn thread_attach =
        (il2cpp_thread_attach_fn)il2cpp_symbol("il2cpp_thread_attach");
    il2cpp_resolve_icall_fn resolve_icall =
        (il2cpp_resolve_icall_fn)il2cpp_symbol("il2cpp_resolve_icall");

    if (domain_get == NULL || thread_attach == NULL || resolve_icall == NULL) {
        __android_log_print(
            ANDROID_LOG_WARN, "NteGfxEndfield",
            "il2cpp lookup failed base=0x%lx domain=%p attach=%p resolve=%p",
            (unsigned long)il2cpp_base, (void *)domain_get, (void *)thread_attach,
            (void *)resolve_icall);
        return 0;
    }

    void *domain = domain_get();
    if (domain != NULL) thread_attach(domain);

    resolve_icall_cached = resolve_icall;
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield", "il2cpp symbols located base=0x%lx",
        (unsigned long)il2cpp_base);
    return 1;
}

typedef void (*resize_buffers_fn)(float, float);

/*
 * If the runtime is running a dynamic resolution scale below 1.0, this is what
 * shrinks the swapchain: the window is full size but the render target is not.
 * Report the factors and try to push them back to native.
 */
JNIEXPORT jfloatArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_fixDynamicResolution(
        JNIEnv *env, jobject self) {
    (void) self;
    jfloat out[6];
    memset(out, 0, sizeof(out));
    out[0] = -1.0f;

    if (!ensure_il2cpp()) {
        jfloatArray fail = (*env)->NewFloatArray(env, 6);
        if (fail != NULL) (*env)->SetFloatArrayRegion(env, fail, 0, 6, out);
        return fail;
    }

    icall_float_get_fn get_width_scale = (icall_float_get_fn)resolve_icall_cached(
        "UnityEngine.ScalableBufferManager::get_widthScaleFactor");
    icall_float_get_fn get_height_scale = (icall_float_get_fn)resolve_icall_cached(
        "UnityEngine.ScalableBufferManager::get_heightScaleFactor");
    resize_buffers_fn resize = (resize_buffers_fn)resolve_icall_cached(
        "UnityEngine.ScalableBufferManager::ResizeBuffers");

    if (get_width_scale == NULL || get_height_scale == NULL) {
        __android_log_print(
            ANDROID_LOG_WARN, "NteGfxEndfield",
            "ScalableBufferManager icalls unavailable (w=%p h=%p)",
            (void *)get_width_scale, (void *)get_height_scale);
        out[0] = -2.0f;
        jfloatArray fail = (*env)->NewFloatArray(env, 6);
        if (fail != NULL) (*env)->SetFloatArrayRegion(env, fail, 0, 6, out);
        return fail;
    }

    float before_width = get_width_scale();
    float before_height = get_height_scale();
    out[0] = 0.0f;
    out[1] = before_width;
    out[2] = before_height;

    if (resize != NULL && before_width > 0.0f &&
        (before_width < 0.999f || before_height < 0.999f)) {
        resize(1.0f, 1.0f);
        out[3] = get_width_scale();
        out[4] = get_height_scale();
    } else if (resize == NULL) {
        out[5] = 1.0f;
    }

    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield",
        "dynamicResolution width=%.4f height=%.4f -> %.4f/%.4f (resize=%p)",
        before_width, before_height, out[3], out[4], (void *)resize);

    jfloatArray result = (*env)->NewFloatArray(env, 6);
    if (result != NULL) (*env)->SetFloatArrayRegion(env, result, 0, 6, out);
    return result;
}

typedef int (*icall_int_get_fn)(void);

/*
 * What the engine believes the screen is. If Screen differs from the physical
 * display while ScreenManager reports the swapchain size, the reduction is
 * coming from the engine's own window bookkeeping.
 */
typedef void *(*il2cpp_object_get_class_fn)(void *);
typedef void *(*il2cpp_class_get_field_from_name_fn)(void *, const char *);
typedef void (*il2cpp_field_mem_fn)(void *, void *, void *);

/*
 * Screen reports 2880x1800 while the render target is 1920x1200, which is the
 * signature of a scaled render pipeline: the swapchain keeps the window size,
 * the offscreen target is smaller. The scriptable render pipeline asset owns
 * that factor.
 */
JNIEXPORT jfloat JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_fixRenderScale(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (!ensure_il2cpp()) return -1.0f;

    typedef void *(*get_pipeline_fn)(void);
    const char *pipeline_icalls[] = {
        "UnityEngine.Rendering.GraphicsSettings::get_INTERNAL_currentRenderPipeline",
        "UnityEngine.Rendering.GraphicsSettings::get_currentRenderPipeline",
        "UnityEngine.QualitySettings::get_renderPipeline",
    };
    get_pipeline_fn get_pipeline = NULL;
    for (size_t i = 0; i < sizeof(pipeline_icalls) / sizeof(pipeline_icalls[0]); i++) {
        get_pipeline = (get_pipeline_fn)resolve_icall_cached(pipeline_icalls[i]);
        if (get_pipeline != NULL) {
            __android_log_print(
                ANDROID_LOG_INFO, "NteGfxEndfield", "render pipeline via %s", pipeline_icalls[i]);
            break;
        }
    }
    if (get_pipeline == NULL) {
        __android_log_print(ANDROID_LOG_WARN, "NteGfxEndfield", "render pipeline icall missing");
        return -2.0f;
    }

    void *pipeline = get_pipeline();
    if (pipeline == NULL) {
        __android_log_print(ANDROID_LOG_INFO, "NteGfxEndfield", "no scriptable render pipeline");
        return -3.0f;
    }

    il2cpp_object_get_class_fn get_class =
        (il2cpp_object_get_class_fn)il2cpp_symbol("il2cpp_object_get_class");
    il2cpp_class_get_field_from_name_fn get_field =
        (il2cpp_class_get_field_from_name_fn)il2cpp_symbol("il2cpp_class_get_field_from_name");
    il2cpp_field_mem_fn get_value = (il2cpp_field_mem_fn)il2cpp_symbol("il2cpp_field_get_value");
    il2cpp_field_mem_fn set_value = (il2cpp_field_mem_fn)il2cpp_symbol("il2cpp_field_set_value");

    if (get_class == NULL || get_field == NULL || get_value == NULL) {
        __android_log_print(
            ANDROID_LOG_WARN, "NteGfxEndfield", "reflection helpers missing (class=%p field=%p)",
            (void *)get_class, (void *)get_field);
        return -4.0f;
    }

    void *klass = get_class(pipeline);
    const char *candidates[] = {"m_RenderScale", "renderScale", "m_ResolutionScale"};
    void *field = NULL;
    const char *used = NULL;
    for (size_t i = 0; i < sizeof(candidates) / sizeof(candidates[0]); i++) {
        field = get_field(klass, candidates[i]);
        if (field != NULL) {
            used = candidates[i];
            break;
        }
    }
    if (field == NULL) {
        __android_log_print(ANDROID_LOG_WARN, "NteGfxEndfield", "render scale field not found");
        return -5.0f;
    }

    float scale = 0.0f;
    get_value(pipeline, field, &scale);
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield", "renderScale %s = %.4f", used, scale);

    if (scale > 0.0f && scale < 0.999f && set_value != NULL) {
        float native_scale = 1.0f;
        set_value(pipeline, field, &native_scale);
        float after = 0.0f;
        get_value(pipeline, field, &after);
        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield", "renderScale forced to %.4f", after);
    }
    return scale;
}

/*
 * Unity resolves Vulkan entry points with dlsym, and dlsym's slot sits in
 * libunity's writable GOT. Intercepting the lookup lets us see the exact
 * swapchain extent without touching any system library code page.
 */
static const uintptr_t got_dlsym = 0x1ce7d40;

typedef void *(*dlsym_fn)(void *handle, const char *symbol);
typedef VkResult (*vk_create_swapchain_fn)(VkDevice, const VkSwapchainCreateInfoKHR *,
                                           const VkAllocationCallbacks *, VkSwapchainKHR *);

static dlsym_fn original_dlsym = NULL;
static vk_create_swapchain_fn original_create_swapchain = NULL;
static volatile int swapchain_calls = 0;
static volatile int vk_symbol_calls = 0;

static VkResult hooked_create_swapchain(VkDevice device,
                                        const VkSwapchainCreateInfoKHR *create_info,
                                        const VkAllocationCallbacks *allocator,
                                        VkSwapchainKHR *swapchain) {
    swapchain_calls++;
    if (create_info != NULL && swapchain_calls <= 8) {
        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield",
            "vkCreateSwapchainKHR extent=%ux%u minCount=%u surface=%p old=%p",
            create_info->imageExtent.width, create_info->imageExtent.height,
            create_info->minImageCount, (void *)create_info->surface,
            (void *)create_info->oldSwapchain);
    }
    if (original_create_swapchain == NULL) return VK_ERROR_INITIALIZATION_FAILED;
    return original_create_swapchain(device, create_info, allocator, swapchain);
}

static void *hooked_dlsym(void *handle, const char *symbol) {
    if (original_dlsym == NULL) return NULL;
    void *result = original_dlsym(handle, symbol);
    if (symbol == NULL) return result;

    if (strcmp(symbol, "vkCreateSwapchainKHR") == 0 && result != NULL) {
        if (original_create_swapchain == NULL) {
            original_create_swapchain = (vk_create_swapchain_fn)result;
            __android_log_print(
                ANDROID_LOG_INFO, "NteGfxEndfield",
                "dlsym captured vkCreateSwapchainKHR=%p", result);
        }
        return (void *)&hooked_create_swapchain;
    }

    if (strncmp(symbol, "vk", 2) == 0 && vk_symbol_calls < 40) {
        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield", "dlsym %s -> %p", symbol, result);
    }
    vk_symbol_calls++;
    return result;
}

static void make_page_writable(void *address) {
    long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) page_size = 4096;
    uintptr_t start = (uintptr_t)address & ~((uintptr_t)page_size - 1);
    mprotect((void *)start, (size_t)page_size, PROT_READ | PROT_WRITE);
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_installSwapchainProbe(
        JNIEnv *env, jobject self, jlong base) {
    (void) env;
    (void) self;
    if (base == 0) return -2;
    if (original_dlsym != NULL) return 0;

    uintptr_t *slot = (uintptr_t *)(uintptr_t)(base + got_dlsym);
    dlsym_fn current = (dlsym_fn)(*slot);
    if (current == NULL) return -1;

    original_dlsym = current;
    make_page_writable(slot);
    *slot = (uintptr_t)&hooked_dlsym;

    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield", "dlsym GOT hooked, original=%p slot=0x%lx",
        (void *)current, (unsigned long)(uintptr_t)slot);
    return 1;
}

struct lib_lookup {
    const char *library;
    uintptr_t base;
    const ElfW(Phdr) *phdr;
    size_t phnum;
    int found;
};

static int locate_library_cb(struct dl_phdr_info *info, size_t size, void *data) {
    (void) size;
    struct lib_lookup *state = (struct lib_lookup *)data;
    const char *name = strrchr(info->dlpi_name, '/');
    if (name == NULL || info->dlpi_name[0] == '\0' || strcmp(name + 1, state->library) != 0) {
        return 0;
    }
    state->base = (uintptr_t)info->dlpi_addr;
    state->phdr = info->dlpi_phdr;
    state->phnum = info->dlpi_phnum;
    state->found = 1;
    return 1;
}

/* Resolves a symbol in any loaded library, without dlopen. */
static void *library_symbol(const char *library, const char *symbol) {
    struct lib_lookup state;
    memset(&state, 0, sizeof(state));
    state.library = library;
    dl_iterate_phdr(locate_library_cb, &state);
    if (!state.found || state.phdr == NULL) return NULL;

    const ElfW(Dyn) *dynamic = NULL;
    for (size_t i = 0; i < state.phnum; i++) {
        if (state.phdr[i].p_type == PT_DYNAMIC) {
            dynamic = (const ElfW(Dyn) *)(state.base + state.phdr[i].p_vaddr);
            break;
        }
    }
    if (dynamic == NULL) return NULL;

    const ElfW(Sym) *symbols = NULL;
    const char *strings = NULL;
    uintptr_t hash_table = 0;
    uintptr_t gnu_hash = 0;
    for (const ElfW(Dyn) *entry = dynamic; entry->d_tag != DT_NULL; entry++) {
        ElfW(Addr) raw = entry->d_un.d_ptr;
        int relative = raw != 0 && raw < state.base;
        void *resolved = relative ? (void *)(state.base + raw) : (void *)raw;
        switch (entry->d_tag) {
            case DT_SYMTAB:
                symbols = (const ElfW(Sym) *)resolved;
                break;
            case DT_STRTAB:
                strings = (const char *)resolved;
                break;
            case DT_HASH:
                hash_table = (uintptr_t)resolved;
                break;
            case DT_GNU_HASH:
                gnu_hash = (uintptr_t)resolved;
                break;
            default:
                break;
        }
    }
    if (symbols == NULL || strings == NULL) return NULL;

    size_t count = 0;
    if (hash_table != 0) {
        count = ((const uint32_t *)hash_table)[1];
    } else if (gnu_hash != 0) {
        count = gnu_hash_symbol_count((const uint32_t *)gnu_hash);
    }
    if (count == 0) return NULL;

    for (size_t i = 1; i < count; i++) {
        if (symbols[i].st_name == 0) continue;
        if (strcmp(strings + symbols[i].st_name, symbol) == 0) {
            return (void *)(state.base + symbols[i].st_value);
        }
    }
    return NULL;
}

struct pointer_patch {
    uintptr_t wanted;
    void *replacement;
    void *original;
    int patched;
    int segments;
};

/*
 * Unity caches the resolved entry point, so patching dlsym alone is too late.
 * The cached pointer lives in libunity's own data, which is ours to modify.
 */
static int patch_cached_pointer(struct dl_phdr_info *info, size_t size, void *data) {
    (void) size;
    struct pointer_patch *state = (struct pointer_patch *)data;
    const char *name = strrchr(info->dlpi_name, '/');
    if (name == NULL || info->dlpi_name[0] == '\0' || strcmp(name + 1, "libunity.so") != 0) {
        return 0;
    }

    for (size_t index = 0; index < info->dlpi_phnum; index++) {
        const ElfW(Phdr) *segment = &info->dlpi_phdr[index];
        if (segment->p_type != PT_LOAD) continue;
        /* only the file-backed part is guaranteed readable */
        if (segment->p_filesz < sizeof(uintptr_t)) continue;

        state->segments++;
        uintptr_t start = info->dlpi_addr + segment->p_vaddr;
        uintptr_t end = start + segment->p_filesz;

        for (uintptr_t slot = start; slot + sizeof(uintptr_t) <= end; slot += sizeof(uintptr_t)) {
            if (*(volatile uintptr_t *)slot != state->wanted) continue;
            if ((segment->p_flags & PF_W) == 0) {
                make_page_writable((void *)slot);
            }
            state->original = (void *)state->wanted;
            *(volatile uintptr_t *)slot = (uintptr_t)state->replacement;
            state->patched++;
            if (state->patched <= 6) {
                __android_log_print(
                    ANDROID_LOG_INFO, "NteGfxEndfield", "patched cached swapchain ptr at 0x%lx",
                    (unsigned long)slot);
            }
        }
    }
    return 1;
}

JNIEXPORT jintArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_patchCachedSwapchain(
        JNIEnv *env, jobject self) {
    (void) self;
    jint out[4];
    memset(out, 0, sizeof(out));

    /*
     * vkGetDeviceProcAddr returns the driver's entry point, not the loader
     * trampoline, so try both libraries.
     */
    static const char *candidates[] = {
        "vulkan.adreno.so",
        "libvulkan.so",
        "libVkLayer_mfrc.so",
        "libframeestimationVK.so",
    };

    for (size_t i = 0; i < sizeof(candidates) / sizeof(candidates[0]); i++) {
        void *target = library_symbol(candidates[i], "vkCreateSwapchainKHR");
        if (target == NULL) {
            __android_log_print(
                ANDROID_LOG_INFO, "NteGfxEndfield", "%s: vkCreateSwapchainKHR not exported",
                candidates[i]);
            continue;
        }

        struct pointer_patch state;
        memset(&state, 0, sizeof(state));
        state.wanted = (uintptr_t)target;
        state.replacement = (void *)&hooked_create_swapchain;
        dl_iterate_phdr(patch_cached_pointer, &state);

        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield",
            "%s: vkCreateSwapchainKHR=%p patched=%d segs=%d", candidates[i], target,
            state.patched, state.segments);

        if (state.patched > 0) {
            if (original_create_swapchain == NULL) {
                original_create_swapchain = (vk_create_swapchain_fn)target;
            }
            out[0] = 1;
            out[1] = state.patched;
            out[2] = state.segments;
            out[3] = original_create_swapchain != NULL ? 1 : 0;
            jintArray result = (*env)->NewIntArray(env, 4);
            if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 4, out);
            return result;
        }
    }

    jintArray result = (*env)->NewIntArray(env, 4);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 4, out);
    return result;
}

JNIEXPORT jintArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_swapchainStats(JNIEnv *env, jobject self) {
    (void) self;
    jint out[3];
    out[0] = swapchain_calls;
    out[1] = vk_symbol_calls;
    out[2] = original_create_swapchain != NULL ? 1 : 0;
    jintArray result = (*env)->NewIntArray(env, 3);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 3, out);
    return result;
}

/*
 * Writing +0xF0 is what drops the render size from 2880x1800 to 1920x1200, but
 * the store instruction is not findable by pattern (the field is written as
 * part of larger struct copies). Making the page read-only turns that write
 * into a SIGSEGV, whose context holds the faulting PC. That PC identifies the
 * function responsible without ptrace or any code patching.
 */
static volatile uintptr_t watch_field = 0;
static volatile uintptr_t watch_pc = 0;
static volatile int watch_hits = 0;
static volatile int watch_armed = 0;
static volatile uintptr_t watch_other = 0;
static struct sigaction previous_segv;

static void watch_handler(int sig, siginfo_t *info, void *context) {
    if (watch_armed && info != NULL) {
        long page_size = sysconf(_SC_PAGESIZE);
        if (page_size <= 0) page_size = 4096;
        uintptr_t page_start = watch_field & ~((uintptr_t)page_size - 1);
        uintptr_t fault = (uintptr_t)info->si_addr;

        /* The whole page is protected, so any field in it can fault. Let the
         * write through, but only record the PC for the field we care about. */
        if (fault >= page_start && fault < page_start + (uintptr_t)page_size) {
            ucontext_t *uc = (ucontext_t *)context;
            mprotect((void *)page_start, (size_t)page_size, PROT_READ | PROT_WRITE);
            watch_armed = 0;
            if (fault == watch_field) {
                watch_pc = (uintptr_t)uc->uc_mcontext.pc;
                watch_hits++;
                __android_log_print(
                    ANDROID_LOG_INFO, "NteGfxEndfield", "write watch hit pc=0x%lx",
                    (unsigned long)watch_pc);
            } else {
                watch_other = fault;
                __android_log_print(
                    ANDROID_LOG_INFO, "NteGfxEndfield", "write watch saw other field 0x%lx",
                    (unsigned long)fault);
            }
            return;
        }
    }

    if ((previous_segv.sa_flags & SA_SIGINFO) != 0 && previous_segv.sa_sigaction != NULL) {
        previous_segv.sa_sigaction(sig, info, context);
        return;
    }
    if (previous_segv.sa_handler != SIG_DFL && previous_segv.sa_handler != SIG_IGN &&
        previous_segv.sa_handler != NULL) {
        previous_segv.sa_handler(sig);
        return;
    }
    signal(SIGSEGV, SIG_DFL);
    raise(SIGSEGV);
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_armWriteWatch(
        JNIEnv *env, jobject self, jlong base) {
    (void) env;
    (void) self;
    if (base == 0) return -1;

    uintptr_t manager = screen_manager(base);
    if (manager == 0) return -2;
    if (watch_armed) return 0;

    watch_field = manager + 0xf0;

    struct sigaction action;
    memset(&action, 0, sizeof(action));
    action.sa_sigaction = watch_handler;
    action.sa_flags = SA_SIGINFO | SA_NODEFER;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSEGV, &action, &previous_segv) != 0) return -3;

    long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) page_size = 4096;
    uintptr_t start = watch_field & ~((uintptr_t)page_size - 1);
    if (mprotect((void *)start, (size_t)page_size, PROT_READ) != 0) {
        sigaction(SIGSEGV, &previous_segv, NULL);
        return -4;
    }

    watch_armed = 1;
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield", "write watch armed at 0x%lx",
        (unsigned long)watch_field);
    return 1;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_rearmWriteWatch(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    if (watch_hits > 0 || watch_field == 0) return 0;

    long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) page_size = 4096;
    uintptr_t page_start = watch_field & ~((uintptr_t)page_size - 1);
    if (mprotect((void *)page_start, (size_t)page_size, PROT_READ) != 0) return -1;
    watch_armed = 1;
    return 1;
}

JNIEXPORT jlongArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_writeWatchStats(JNIEnv *env, jobject self) {
    (void) self;
    jlong out[3];
    out[0] = (jlong)watch_pc;
    out[1] = watch_hits;
    out[2] = watch_armed;
    jlongArray result = (*env)->NewLongArray(env, 3);
    if (result != NULL) (*env)->SetLongArrayRegion(env, result, 0, 3, out);
    return result;
}

JNIEXPORT jintArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_screenFacts(JNIEnv *env, jobject self) {
    (void) self;
    jint out[6];
    memset(out, 0, sizeof(out));

    if (ensure_il2cpp()) {
        icall_int_get_fn screen_width =
            (icall_int_get_fn)resolve_icall_cached("UnityEngine.Screen::get_width");
        icall_int_get_fn screen_height =
            (icall_int_get_fn)resolve_icall_cached("UnityEngine.Screen::get_height");
        icall_int_get_fn system_width =
            (icall_int_get_fn)resolve_icall_cached("UnityEngine.Display::get_systemWidth");
        icall_int_get_fn system_height =
            (icall_int_get_fn)resolve_icall_cached("UnityEngine.Display::get_systemHeight");

        if (screen_width != NULL) out[0] = screen_width();
        if (screen_height != NULL) out[1] = screen_height();
        if (system_width != NULL) out[2] = system_width();
        if (system_height != NULL) out[3] = system_height();
        out[4] = screen_width != NULL ? 1 : 0;
        out[5] = system_width != NULL ? 1 : 0;

        __android_log_print(
            ANDROID_LOG_INFO, "NteGfxEndfield",
            "screen=%dx%d display=%dx%d (screenApi=%d displayApi=%d)",
            out[0], out[1], out[2], out[3], out[4], out[5]);
    }

    jintArray result = (*env)->NewIntArray(env, 6);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 6, out);
    return result;
}

JNIEXPORT jfloat JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_applyScalingFactor(
        JNIEnv *env, jobject self, jfloat value) {
    (void) env;
    (void) self;

    if (!ensure_il2cpp()) return -1.0f;

    icall_float_get_fn read_factor = (icall_float_get_fn)resolve_icall_cached(
        "UnityEngine.QualitySettings::get_resolutionScalingFixedDPIFactor");
    icall_float_set_fn write_factor = (icall_float_set_fn)resolve_icall_cached(
        "UnityEngine.QualitySettings::set_resolutionScalingFixedDPIFactor");

    if (read_factor == NULL || write_factor == NULL) {
        __android_log_print(
            ANDROID_LOG_WARN, "NteGfxEndfield", "scaling factor icall unresolved (get=%p set=%p)",
            (void *)read_factor, (void *)write_factor);
        return -3.0f;
    }

    float before = read_factor();
    if (before > 0.0f && before < 1.0f) {
        write_factor(value);
    }
    float after = read_factor();
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield",
        "scalingFactor before=%.4f target=%.4f after=%.4f", before, value, after);
    return before;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_writeFloat(
        JNIEnv *env, jobject self, jlong base, jlong offset, jfloat value) {
    (void) env;
    (void) self;
    if (base == 0) return -1;
    volatile float *slot = (volatile float *)(uintptr_t)(base + (uintptr_t)offset);
    float before = *slot;
    *slot = value;
    float after = *slot;
    __android_log_print(
        ANDROID_LOG_INFO, "NteGfxEndfield",
        "writeFloat off=0x%lx %.6f -> %.6f (now %.6f)",
        (unsigned long)offset, before, value, after);
    return 0;
}

JNIEXPORT jlongArray JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_probe(JNIEnv *env, jobject self, jlong base) {
    (void) self;
    jlong out[16];
    memset(out, 0, sizeof(out));

    if (base != 0) {
        uintptr_t manager = screen_manager(base);
        out[0] = (jlong)manager;
        if (manager != 0) {
            uintptr_t vtable = *(volatile uintptr_t *)manager;
            out[1] = (jlong)vtable;
            if (vtable != 0) {
                out[2] = (jlong)(*(volatile uintptr_t *)(vtable + 0x10));
                out[3] = (jlong)(*(volatile uintptr_t *)(vtable + 0xc0));
                out[4] = (jlong)(*(volatile uintptr_t *)(vtable + 0xc8));
                out[5] = (jlong)(*(volatile uintptr_t *)(vtable + 0xf8));
            }
            /* effective pair first: this is what the renderer reads */
            out[6] = *(volatile int *)(manager + 0xf0);
            out[7] = *(volatile int *)(manager + 0xf4);
            /* requested pair: what SetResolution stores */
            out[8] = *(volatile int *)(manager + 0x08);
            out[9] = *(volatile int *)(manager + 0x0c);
        }

        out[10] = (jlong)(*(volatile uintptr_t *)(uintptr_t)(base + got_set_buffers_geometry));
        out[11] = (jlong)(*(volatile uintptr_t *)(uintptr_t)(base + got_from_surface));
        out[12] = (jlong)(*(volatile uintptr_t *)(uintptr_t)(base + got_get_width));
        out[13] = (jlong)(*(volatile uintptr_t *)(uintptr_t)(base + got_get_height));
        out[14] = (jlong)(base + plt_stub_set_buffers_geometry);
        out[15] = (jlong)base;
    }

    jlongArray result = (*env)->NewLongArray(env, 16);
    if (result != NULL) {
        (*env)->SetLongArrayRegion(env, result, 0, 16, out);
    }
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_screenSize(JNIEnv *env, jobject self, jlong base) {
    (void) env;
    (void) self;
    int width = ((int_getter)(base + width_getter))();
    int height = ((int_getter)(base + height_getter))();
    return ((jlong)(uint32_t)width << 32) | (uint32_t)height;
}

JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_EndfieldNative_setScreenSize(
        JNIEnv *env, jobject self, jlong base, jint width, jint height) {
    (void) env;
    (void) self;
    int fullscreen = ((int_getter)(base + fullscreen_getter))();
    ((resolution_setter_fn)(base + resolution_setter))(width, height, fullscreen, 0);
}
