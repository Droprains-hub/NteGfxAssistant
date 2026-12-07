#include <jni.h>
#include <link.h>
#include <stdint.h>
#include <string.h>

/*
 * Blue/Azur + Petit in-process memory helper.
 *
 * The loaded ELF ranges and build signatures are checked before
 * the module calls version-specific Unity functions. Everything here is a direct read,
 * a direct write with a memory barrier, or a call to a already-verified
 * libunity.so function pointer.
 *
 * IMPORTANT: this library must NOT install inline hooks.
 * On 2026-12-05 an A64HookFunction trampoline attached to libunity.so's
 * QualitySettings default initializer (0x172A95C) crashed UnityMain with
 * SIGSEGV / SEGV_ACCERR inside __memcpy_aarch64_simd, four seconds after
 * com.miHoYo.Planet launched. The whole QualitySettings/lodBias hook
 * experiment has been removed; do not reintroduce it.
 */

struct unity_mapping {
    uint64_t target;
    uint64_t cached;
    uint64_t code_start;
    uint64_t code_end;
    uintptr_t base;
};

static int segment_contains(const ElfW(Phdr) *segment, uint64_t start, uint64_t end, unsigned flags) {
    return segment->p_type == PT_LOAD && (segment->p_flags & flags) == flags &&
           start >= segment->p_vaddr && end >= start &&
           end - segment->p_vaddr <= segment->p_memsz;
}

static int find_unity_mapping(struct dl_phdr_info *library, size_t ignored, void *opaque) {
    (void) ignored;
    const char *path = library->dlpi_name;
    const char *separator = strrchr(path, '/');
    if (strcmp(separator == NULL ? path : separator + 1, "libunity.so") != 0) return 0;

    struct unity_mapping *mapping = (struct unity_mapping *)opaque;
    int target = 0, cached = 0, code = 0;
    for (size_t index = 0; index < library->dlpi_phnum; ++index) {
        const ElfW(Phdr) *segment = &library->dlpi_phdr[index];
        target |= segment_contains(segment, mapping->target, mapping->target + 4, PF_R | PF_W);
        cached |= segment_contains(segment, mapping->cached, mapping->cached + 8, PF_R | PF_W);
        code |= segment_contains(segment, mapping->code_start, mapping->code_end, PF_R | PF_X);
    }
    if (!target || !cached || !code) return 0;
    mapping->base = library->dlpi_addr;
    return 1;
}

/* ld.so supplies the load bias independently of the APK's file offset. */
JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_unityBase(
        JNIEnv *env, jobject thiz, jlong target, jlong cached, jlong code_start, jlong code_end) {
    (void) env;
    (void) thiz;
    if (target < 0 || cached < 0 || code_start < 0 || code_end <= code_start) return 0;
    struct unity_mapping mapping = {
        .target = (uint64_t)target,
        .cached = (uint64_t)cached,
        .code_start = (uint64_t)code_start,
        .code_end = (uint64_t)code_end,
        .base = 0,
    };
    dl_iterate_phdr(find_unity_mapping, &mapping);
    return (jlong)mapping.base;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_readInt(JNIEnv *env, jobject thiz, jlong addr) {
    (void) env;
    (void) thiz;
    if (addr == 0) return 0;
    return (jint) (*(volatile int32_t *) (uintptr_t) addr);
}

JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_writeInt(JNIEnv *env, jobject thiz, jlong addr, jint value) {
    (void) env;
    (void) thiz;
    if (addr == 0) return JNI_FALSE;
    *(volatile int32_t *) (uintptr_t) addr = (int32_t) value;
    __sync_synchronize();
    return (*(volatile int32_t *) (uintptr_t) addr == (int32_t) value) ? JNI_TRUE : JNI_FALSE;
}

/*
 * Unity Application::set_targetFrameRate(int).
 * Writing s_TargetFrameRate alone does not trigger notify/apply, so the
 * setter must be called on the game's main thread.
 */
typedef void (*azur_set_target_frame_rate_t)(int);

JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_callSetTargetFrameRate(
        JNIEnv *env, jobject thiz, jlong fn, jint value) {
    (void) env;
    (void) thiz;
    if (fn == 0) return JNI_FALSE;
    __sync_synchronize();
    ((azur_set_target_frame_rate_t) (uintptr_t) fn)((int) value);
    return JNI_TRUE;
}

/** Read a pointer (e.g. the ScreenManager singleton at 0x1A6EF10). */
JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_readPtr(JNIEnv *env, jobject thiz, jlong addr) {
    (void) env;
    (void) thiz;
    if (addr == 0) return 0;
    return (jlong) (*(volatile uint64_t *) (uintptr_t) addr);
}

/*
 * Petit 1.0.0 Screen.SetResolution icall thunk at 0x98F8CC.
 * The thunk dereferences the refresh argument, so pass a valid int pointer.
 */
typedef void (*petit_set_resolution_t)(int width, int height, int fullscreen, int *refresh);

JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_callSetResolution(
        JNIEnv *env, jobject thiz, jlong fn, jint width, jint height, jint fullscreen) {
    (void) env;
    (void) thiz;
    if (fn == 0 || width <= 0 || height <= 0) return JNI_FALSE;
    int refresh = 0;
    __sync_synchronize();
    ((petit_set_resolution_t) (uintptr_t) fn)((int) width, (int) height, (int) fullscreen, &refresh);
    return JNI_TRUE;
}

/* ------------------------------------------------------------------
 * Azur Promilia 1.0.1 native resolution boost.
 *
 * GetScreenManager()  0x796AD4 (adrp/ldr/ret, returns the singleton)
 * SetResolution()     0x9B82B8 (this, width, height, fullscreen)
 *   -> ApplyResolution(0x9B7C08) + platform window/display update
 * current w/h         +0xE8 / +0xEC (Screen.width/height)
 * requested w/h       +0xA4 / +0xA8
 *
 * vtable+0x10 only writes the requested fields and does not update
 * Screen.width/height, hence the full wrapper is called instead.
 * Must run on the game main thread.
 * ------------------------------------------------------------------ */
#define SM_GETTER_OFF    0x796AD4L
#define SM_APPLY_RES_OFF 0x9B82B8L
#define SM_REQ_W_OFF     0xA4L
#define SM_REQ_H_OFF     0xA8L
#define SM_CUR_W_OFF     0xE8L
#define SM_CUR_H_OFF     0xECL

typedef void *(*sm_getter_t)(void);
typedef int (*sm_apply_res_t)(void *, int, int, int);

static void *sm_get_manager(jlong base) {
    if (base == 0) return NULL;
    sm_getter_t getter = (sm_getter_t) (uintptr_t) (base + SM_GETTER_OFF);
    return getter();
}

JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_callScreenSetResolution(
        JNIEnv *env, jobject thiz, jlong base, jint width, jint height, jint fullscreen) {
    (void) env;
    (void) thiz;
    if (width <= 0 || height <= 0) return JNI_FALSE;
    void *mgr = sm_get_manager(base);
    if (mgr == NULL) return JNI_FALSE;
    sm_apply_res_t apply = (sm_apply_res_t) (uintptr_t) (base + SM_APPLY_RES_OFF);
    apply(mgr, (int) width, (int) height, (int) fullscreen);
    __sync_synchronize();
    return JNI_TRUE;
}

/** requested width/height packed as (w << 32) | h; -1 when unavailable. */
JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_screenRequested(
        JNIEnv *env, jobject thiz, jlong base) {
    (void) env;
    (void) thiz;
    void *mgr = sm_get_manager(base);
    if (mgr == NULL) return -1;
    int w = *(volatile int32_t *) ((uintptr_t) mgr + SM_REQ_W_OFF);
    int h = *(volatile int32_t *) ((uintptr_t) mgr + SM_REQ_H_OFF);
    return ((jlong) w << 32) | (h & 0xffffffffL);
}

/** current width/height packed the same way; -1 when unavailable. */
JNIEXPORT jlong JNICALL
Java_com_yunxi_ntegfx_xposed_AzurNative_screenCurrent(
        JNIEnv *env, jobject thiz, jlong base) {
    (void) env;
    (void) thiz;
    void *mgr = sm_get_manager(base);
    if (mgr == NULL) return -1;
    int w = *(volatile int32_t *) ((uintptr_t) mgr + SM_CUR_W_OFF);
    int h = *(volatile int32_t *) ((uintptr_t) mgr + SM_CUR_H_OFF);
    return ((jlong) w << 32) | (h & 0xffffffffL);
}
