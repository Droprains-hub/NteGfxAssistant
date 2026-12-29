#define _GNU_SOURCE

#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>

#include "And64InlineHook.hpp"

/*
 * Genshin Impact 7.3.0 (CN, libyuanshen.so build 4747e8f0...).
 * Engine-layer hooks verified on device via temporary Frida probes:
 *   - PC key HUD: native input/UI switch in the in-level main page.
 *   - Near-camera fade: override only the two camera-bound fade components
 *     while their factor is recomputed, then restore the original field.
 * The game process is never modified on disk.
 */

#define LOG_TAG "NteGfxGenshin"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

typedef uintptr_t P;

/* 7.3 ARM64 layouts. Global ABI metadata cross-checked against
 * Qi-2007/vovotool profile.hpp. Select by ELF identity, never by store. */
static bool global_layout;
#define ABI(cn, global) (global_layout ? (global) : (cn))
static const uint8_t GLOBAL_BUILD_ID[20] = {0xfb,0x64,0x83,0x88,0x41,0xd8,0xe2,0x83,0xd2,0x74,0x6d,0xda,0x26,0x9e,0xf9,0x26,0x98,0x38,0xa1,0x7f};
static const uint8_t BUILD_ID[20] = {
    0x47, 0x47, 0xe8, 0xf0, 0xe2, 0xca, 0xf1, 0x13, 0x4b, 0xc7,
    0x7e, 0x43, 0x5e, 0x18, 0xa0, 0x58, 0x0c, 0xa0, 0x9b, 0x51,
};
#define RVA_TICK ABI(0xba63254, 0xcafcb0c)
#define RVA_SET_DEVICE ABI(0xba5f07c, 0xcaf6930)
#define RVA_SET_CONTROLLER ABI(0x9d260d0, 0x8386504)
#define RVA_SELECT_MAPS ABI(0xe7fb0d8, 0xdd2ff9c)
#define RVA_SWITCH_MODE ABI(0xe90745c, 0xdd89ca0)
#define RVA_FADE_RECALC ABI(0xc44a16c, 0xbbad2b8)
#define RVA_SINGLETON_ROOT ABI(0x15cce5e8, 0x15d04f28)

#define OFF_ROOT_MANAGER ABI(0x9110, 0x90e0)
#define OFF_ROOT_INPUT ABI(0x8f30, 0x8f10)
#define OFF_ROOT_CONFIG ABI(0xf18, 0xe60)
#define OFF_ROOT_SOURCES ABI(0xeb8, 0xf00)
#define OFF_ROOT_KEYBOARD ABI(0x10c0, 0x1120)
#define OFF_SOURCES_MOUSE ABI(0xc8, 0xd0)
#define OFF_CONFIG_PLATFORM 0x88
#define OFF_INPUT_BINDING ABI(0xb8, 0x110)
#define OFF_BINDING_PLAYER ABI(0x40, 0xa8)
#define OFF_MOUSE_SOURCE    0x150
#define OFF_KEYBOARD_SOURCE 0x100
#define OFF_DISABLE_KEYBOARD 0x10
#define OFF_DISABLE_MOUSE    0x11
#define OFF_CONTROLLER_ENABLED ABI(0xd5, 0xd4)
#define OFF_DEVICE ABI(0x350, 0x304)
#define OFF_INPUT_MODE ABI(0x164, 0x17c)
#define OFF_MANAGER_STACK ABI(0x190, 0x40)
#define OFF_STACK_ITEMS ABI(0x18, 0x10)
#define OFF_STACK_COUNT ABI(0x20, 0x24)
#define OFF_PAGE_COMPONENT ABI(0xe0, 0x190)
#define OFF_CLASS_NAME ABI(0x78, 0x28)
#define OFF_ARRAY_LENGTH    0x18
#define OFF_ARRAY_DATA      0x20
#define OFF_ROOT_CAMERA ABI(0x9200, 0x93e0)
#define OFF_CAMERA_WORLD ABI(0x48, 0x180)
#define OFF_WORLD_CAMERA ABI(0x528, 0x520)
#define OFF_CAMERA_BINDING ABI(0x5a8, 0xc50)
#define OFF_FADE_COMPONENT_A ABI(0x20, 0x58)
#define OFF_FADE_COMPONENT_B ABI(0x70, 0x88)
#define OFF_FADE_OWNER_A ABI(0x58, 0x70)
#define OFF_FADE_OWNER_B ABI(0x60, 0x30)
#define OFF_FADE_OWNER ABI(0x28, 0x28)
#define OFF_FADE_FACTOR ABI(0x18c, 0x194)

/* ---- safe reads / writes ---- */
static P clean_ptr(P p) { return p & 0x00ffffffffffffffULL; }

static bool read_mem(P addr, void *dst, size_t n) {
    if (clean_ptr(addr) < 4096) return false;
    struct iovec local = { dst, n };
    struct iovec remote = { (void *)clean_ptr(addr), n };
    return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == (ssize_t)n;
}

static P read_ptr(P addr) {
    P v = 0;
    read_mem(addr, &v, sizeof(v));
    return v;
}

static int32_t read_i32(P addr, int32_t fallback) {
    int32_t v = fallback;
    if (!read_mem(addr, &v, sizeof(v))) return fallback;
    return v;
}

static float read_float(P addr, float fallback) {
    float v = fallback;
    if (!read_mem(addr, &v, sizeof(v))) return fallback;
    return v;
}

static bool write_mem(P addr, const void *src, size_t n) {
    if (clean_ptr(addr) < 4096) return false;
    memcpy((void *)clean_ptr(addr), src, n);
    return true;
}

static void write_u8(P addr, uint8_t v) { write_mem(addr, &v, sizeof(v)); }
static void write_i32(P addr, int32_t v) { write_mem(addr, &v, sizeof(v)); }
static void write_float(P addr, float v) { write_mem(addr, &v, sizeof(v)); }

static bool class_is(P object, const char *name) {
    if (!object) return false;
    P klass = read_ptr(object);
    if (!klass) return false;
    P text = read_ptr(klass + OFF_CLASS_NAME);
    if (!text) return false;
    char actual[80] = {0};
    size_t len = strlen(name) + 1;
    if (len >= sizeof(actual)) return false;
    return read_mem(text, actual, len) && memcmp(actual, name, len) == 0;
}

static uint64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)ts.tv_nsec / 1000000ULL;
}

/* ---- state ---- */
static _Atomic P g_base = 0;
static _Atomic int g_pc_enabled = 0;
static _Atomic int g_fade_enabled = 0;

/* ---- PC UI ---- */
typedef void (*tick_fn)(void *, void *);
typedef void (*set_device_fn)(void *, int, bool, void *);
typedef bool (*switch_mode_fn)(void *, int, int, void *);
typedef void (*set_controller_fn)(void *, bool, void *);
typedef void (*select_maps_fn)(void *, int, void *);
typedef void (*fade_recalc_fn)(void *, void *);

static tick_fn g_orig_tick = NULL;
static set_device_fn g_orig_set_device = NULL;
static switch_mode_fn g_orig_switch_mode = NULL;
static fade_recalc_fn g_orig_fade_recalc = NULL;
static set_controller_fn g_direct_set_controller = NULL;
static select_maps_fn g_direct_select_maps = NULL;
static set_device_fn g_direct_set_device = NULL;
static switch_mode_fn g_direct_switch_mode = NULL;

static P g_manager = 0, g_input = 0, g_binding = 0, g_platform = 0, g_keyboard = 0, g_mouse = 0;
static _Atomic int g_pc_applied = 0;
static uint64_t g_apply_retry_at = 0;
static bool g_pc_wait_logged = false;
static bool g_pc_suppress_logged = false;

static bool resolve_core(P base) {
    P root = read_ptr(base + RVA_SINGLETON_ROOT);
    if (!root) return false;
    P manager = read_ptr(root + OFF_ROOT_MANAGER);
    P input = read_ptr(root + OFF_ROOT_INPUT);
    P config = read_ptr(root + OFF_ROOT_CONFIG);
    P sources = read_ptr(root + OFF_ROOT_SOURCES);
    if (!class_is(manager, "IPMOMCBHCEE") || !class_is(input, "OGFHCKBNINB") ||
        !class_is(config, "ConfigVars") || !sources) return false;
    P platform = read_ptr(config + OFF_CONFIG_PLATFORM);
    P binding = read_ptr(input + OFF_INPUT_BINDING);
    P keyboard = read_ptr(root + OFF_ROOT_KEYBOARD);
    P mouse = read_ptr(sources + OFF_SOURCES_MOUSE);
    if (!class_is(platform, "PlatformVars") || !class_is(binding, "IAIBEHLKPBO") ||
        !class_is(keyboard, "Keyboard") || !class_is(mouse, "Mouse")) return false;
    P mouse_source = read_ptr(mouse + OFF_MOUSE_SOURCE);
    P keyboard_source = read_ptr(keyboard + OFF_KEYBOARD_SOURCE);
    P player = read_ptr(binding + OFF_BINDING_PLAYER);
    if (!class_is(mouse_source, "UnityUnifiedMouseSource") ||
        !class_is(keyboard_source, "UnityUnifiedKeyboardSource") ||
        !class_is(player, "Player")) return false;
    g_manager = manager;
    g_input = input;
    g_binding = binding;
    g_platform = platform;
    g_keyboard = keyboard;
    g_mouse = mouse;
    return true;
}

static P top_ui_context(void) {
    if (!g_manager) return 0;
    P stack = read_ptr(g_manager + OFF_MANAGER_STACK);
    if (!class_is(stack, "Stack`1")) return 0;
    P items = read_ptr(stack + OFF_STACK_ITEMS);
    int32_t count = read_i32(stack + OFF_STACK_COUNT, 0);
    int32_t capacity = read_i32(items + OFF_ARRAY_LENGTH, 0);
    if (count < 1 || count > 32 || capacity < count || capacity > 128) return 0;
    return read_ptr(items + OFF_ARRAY_DATA + (P)(count - 1) * sizeof(P));
}

static bool in_main_page(void) {
    P context = top_ui_context();
    if (!context) return false;
    P component = read_ptr(context + OFF_PAGE_COMPONENT);
    return class_is(component, "MonoInLevelMainPage");
}

static bool pc_mode_locked(void) {
    if (!atomic_load_explicit(&g_pc_enabled, memory_order_relaxed)) return false;
    if (!atomic_load_explicit(&g_pc_applied, memory_order_relaxed)) return false;
    if (!g_manager || !g_input) return false;
    return read_i32(g_manager + OFF_DEVICE, -1) == 1 && read_i32(g_input + OFF_INPUT_MODE, -1) == 2;
}

static void set_device_hook(void *self, int device, bool refresh, void *method) {
    if (device != 1 && (P)self == g_manager && pc_mode_locked()) {
        if (!g_pc_suppress_logged) {
            g_pc_suppress_logged = true;
            LOGI("PC UI suppressed automatic device switch");
        }
        return;
    }
    if (g_orig_set_device) g_orig_set_device(self, device, refresh, method);
}

static bool switch_mode_hook(void *self, int device, int mode, void *method) {
    if ((P)self == g_input && (device != 1 || mode != 2) && pc_mode_locked()) {
        if (!g_pc_suppress_logged) {
            g_pc_suppress_logged = true;
            LOGI("PC UI suppressed automatic input mode switch");
        }
        return false;
    }
    if (g_orig_switch_mode) return g_orig_switch_mode(self, device, mode, method);
    return false;
}

static void apply_pc_ui(P base) {
    if (!resolve_core(base)) return;
    if (!atomic_load(&g_pc_applied)) {
        uint64_t now = now_ms();
        if (now < g_apply_retry_at) return;
        if (!in_main_page()) {
            if (!g_pc_wait_logged) {
                g_pc_wait_logged = true;
                LOGI("PC UI waiting for in-level main page");
            }
            return;
        }
        switch_mode_fn sw = g_orig_switch_mode ? g_orig_switch_mode : g_direct_switch_mode;
        if (!sw || !sw((void *)g_input, 1, 2, NULL)) {
            g_apply_retry_at = now + 1000;
            if (!g_pc_wait_logged) {
                g_pc_wait_logged = true;
                LOGI("PC UI native transition pending");
            }
            return;
        }
        if (!resolve_core(base)) return;
        LOGI("PC UI native in-level transition completed");
    }
    write_u8(g_platform + OFF_DISABLE_KEYBOARD, 0);
    write_u8(g_platform + OFF_DISABLE_MOUSE, 0);
    if (g_direct_set_controller) {
        g_direct_set_controller((void *)g_keyboard, true, NULL);
        g_direct_set_controller((void *)g_mouse, true, NULL);
    }
    set_device_fn sd = g_orig_set_device ? g_orig_set_device : g_direct_set_device;
    if (sd) sd((void *)g_manager, 1, true, NULL);
    write_i32(g_input + OFF_INPUT_MODE, 2);
    if (g_direct_select_maps) g_direct_select_maps((void *)g_binding, 2, NULL);
    atomic_store(&g_pc_applied, 1);
    LOGI("PC UI applied");
}

/* ---- near-camera fade (anti-fade) ---- */
typedef struct {
    P object;
    P owner;
} FadeTarget;

static __thread FadeTarget fade_targets[2];
static _Atomic unsigned long g_fade_overrides = 0;
static _Atomic int g_fade_targets_count = -1;
static _Atomic int g_fade_override_logged = 0;

static bool fade_value_ok(float v) {
    return isfinite(v) && v >= 0.0f && v <= 1.0f;
}

static bool valid_fade_target(FadeTarget target) {
    if (!target.object || !target.owner) return false;
    if (!class_is(target.object, "OOAOENNDLKH")) return false;
    if (read_ptr(target.object + OFF_FADE_OWNER) != target.owner) return false;
    return class_is(target.owner, "ABNINHDJNFG");
}

static void fade_recalc_hook(void *self, void *method) {
    P object = (P)self;
    bool override = false;
    float saved = 0.0f;
    if (atomic_load_explicit(&g_fade_enabled, memory_order_relaxed) && object) {
        for (int i = 0; i < 2; i++) {
            FadeTarget target = fade_targets[i];
            if (target.object != object || !valid_fade_target(target)) continue;
            float factor = read_float(object + OFF_FADE_FACTOR, -1.0f);
            if (fade_value_ok(factor)) {
                if (factor != 1.0f) {
                    override = true;
                    saved = factor;
                    write_float(object + OFF_FADE_FACTOR, 1.0f);
                    atomic_fetch_add(&g_fade_overrides, 1);
                    if (!atomic_exchange(&g_fade_override_logged, 1)) {
                        LOGI("Anti-fade override active factor=%.3f", (double)factor);
                    }
                }
            }
            break;
        }
    }
    if (g_orig_fade_recalc) g_orig_fade_recalc(self, method);
    if (override) write_float(object + OFF_FADE_FACTOR, saved);
}

static void update_avatar_fade(P base) {
    P root = read_ptr(base + RVA_SINGLETON_ROOT);
    P mgr = read_ptr(root + OFF_ROOT_CAMERA);
    P world = class_is(mgr, "IGCKGGHDHKB") ? read_ptr(mgr + OFF_CAMERA_WORLD) : 0;
    P camera = class_is(world, "FHCMIBMLCDE") ? read_ptr(world + OFF_WORLD_CAMERA) : 0;
    P binding = class_is(camera, "HHIKNMLNICD") ? read_ptr(camera + OFF_CAMERA_BINDING) : 0;
    bool binding_ok = class_is(binding, "GMAMEKJGNGF");
    int count = 0;
    for (int i = 0; i < 2; i++) {
        P object = binding_ok ? read_ptr(binding + (i ? OFF_FADE_COMPONENT_B : OFF_FADE_COMPONENT_A)) : 0;
        P owner = object ? read_ptr(object + OFF_FADE_OWNER) : 0;
        P bound_owner = binding_ok ? read_ptr(binding + (i ? OFF_FADE_OWNER_B : OFF_FADE_OWNER_A)) : 0;
        FadeTarget current = { object, owner };
        bool valid = binding_ok && owner == bound_owner && valid_fade_target(current);
        FadeTarget *target = &fade_targets[i];
        if (!valid) {
            *target = (FadeTarget){0, 0};
            continue;
        }
        bool changed = target->object != current.object || target->owner != current.owner;
        *target = current;
        count++;
        if (changed) fade_recalc_hook((void *)object, NULL);
    }
    int previous = atomic_exchange(&g_fade_targets_count, count);
    if (previous != count) LOGI("Anti-fade bound targets=%d", count);
}

/* ---- tick dispatch ---- */

/* Graphics ABI checked against the local CN library. Use the engine's frame
 * rate setter and let Unity own the allocation and lifetime of its targets. */
#include "genshin_frames.h"
static int goal_fps, goal_w, goal_h;
static bool effects_requested;
static void (*set_rate)(int);
static void (*set_size)(int,int,bool,int);
static void *(*main_camera)(void *);
typedef void (*layer_call)(void *,void *);
static layer_call rebuild, prepare;
static _Atomic bool scene_ready;
/* A scene transition may issue a fresh fullscreen request after the
 * startup resize. Keep window mode and requested refresh unchanged. */
static void fullscreen_size(int w,int h,bool fullscreen,int refresh) {
    if (atomic_load(&scene_ready) && fullscreen && w>=h && h>=200) {
        w=goal_w;
        h=goal_h;
    }
    set_size(w,h,fullscreen,refresh);
}
static bool primary(P layer) {
    if (!atomic_load(&scene_ready) || !class_is(layer,"PostProcessLayer")) return false;
    uint8_t offscreen,disabled;
    if (!read_mem(layer+0xd1,&offscreen,1) || offscreen ||
        !read_mem(layer+0x18,&disabled,1) || disabled) return false;
    P camera=read_ptr(layer+0x260);
    return class_is(camera,"Camera") && camera==(P)main_camera(NULL);
}
typedef struct { int w,h; } Dimensions;
static void log_target(P layer) {
    P texture=read_ptr(layer+0xb8);
    if (!class_is(texture,"RenderTexture")) return;
    P image=read_ptr(texture+0x10);
    Dimensions size;
    if (!image || !read_mem(image+0xe0,&size,sizeof size)) return;
    static __thread int w,h;
    static __thread uint64_t last;
    uint64_t t=now_ms();
    if (size.w!=w || size.h!=h || t-last>8000) {
        w=size.w; h=size.h; last=t;
        LOGI("Main camera target %dx%d, requested %dx%d", w,h,goal_w,goal_h);
    }
}
static void resize_layer(void *obj,void *ctx,layer_call call,bool allocating) {
    P layer=(P)obj;
    Dimensions old;
    if (!primary(layer) || !read_mem(layer+0x94,&old,sizeof old)) {
        call(obj,ctx); return;
    }
    Dimensions next={goal_w,goal_h};
    uint8_t upscale=0;
    if (allocating && read_mem(layer+0x160,&upscale,1) && upscale) {
        float factor=read_float(layer+0x168,0);
        if (!isfinite(factor) || factor<0.5f || factor>4) { call(obj,ctx); return; }
        next.w=(int)ceil((double)goal_w/factor);
        next.h=(int)ceil((double)goal_h/factor);
    }
    write_mem(layer+0x94,&next,sizeof next);
    call(obj,ctx);
    write_mem(layer+0x94,&old,sizeof old);
    if (allocating) log_target(layer);
    else {
        static __thread unsigned frames;
        if (!(frames++ % 180)) log_target(layer);
    }
}
static void build_targets(void *obj,void *ctx) { resize_layer(obj,ctx,rebuild,true); }
static void prepare_targets(void *obj,void *ctx) { resize_layer(obj,ctx,prepare,false); }
static void adjust_display(P base, int target) {
    static uint64_t next_check;
    static int tries;
    uint64_t t=now_ms();
    if (t<next_check) return;
    next_check=t+250;
    if (set_rate && target > 0) {
        int current=read_i32(base+ABI(0x15b69154, 0x15b9fa94),INT32_MIN);
        if (current!=target && current!=INT32_MIN) {
            set_rate(target);
            if (tries<5) LOGI("Engine FPS %d -> %d",current,read_i32(base+ABI(0x15b69154, 0x15b9fa94),0));
            tries++;
        }
    }
    if (!set_size || !atomic_load(&scene_ready)) return;
    static int attempts;
    static uint64_t next_resize;
    if (attempts>=3 || t<next_resize) return;
    P screen=read_ptr(base+ABI(0x16295f58, 0x162cc898));
    P table=read_ptr(screen);
    if (!table || read_ptr(table+0xe0)!=base+ABI(0x455e530, 0x4560b48) || read_ptr(table+0xe8)!=base+ABI(0x45839e4, 0x4586090)) return;
    int width=read_i32(screen+0x6c,0),height=read_i32(screen+0x70,0);
    if (height<200 || width<height || width>8192) return;
    next_resize=t+4000;
    if (width!=goal_w || height!=goal_h) {
        attempts++;
        LOGI("Engine screen %dx%d -> %dx%d",width,height,goal_w,goal_h);
        set_size(goal_w,goal_h,true,0);
    }
}
static bool matches(P address,const uint32_t sig[4]) {
    uint32_t current[4];
    return read_mem(address,current,sizeof current) && !memcmp(current,sig,sizeof current);
}

#include "genshin_distances.h"
#include "genshin_grass.h"
#include "genshin_models.h"
#include "genshin_effects.h"

static void setup_graphics(P b) {
    if ((goal_fps || menu_requested) && matches(b+ABI(0x4b91fd8, 0x4b94568),(global_layout ? (uint32_t[]){0xf0088048,0xb90a9500,0xd65f03c0,0xf81d0ffe} : (uint32_t[]){0x90087ec8,0xb9015500,0xd65f03c0,0xf81d0ffe})))
        set_rate=(void(*)(int))(b+ABI(0x4b91fd8, 0x4b94568));
    if (!goal_w || !goal_h) return;
    if (!matches(b+ABI(0x4ba1490, 0x4ba3a20),(global_layout ? (uint32_t[]){0xb008b949,0x2a0103e8,0x2a0003e1,0xf9444d20} : (uint32_t[]){0x9008b7a9,0x2a0103e8,0x2a0003e1,0xf947ad20})) ||
        !matches(b+ABI(0x10eac2bc, 0x10f01784),(global_layout ? (uint32_t[]){0x17b56ec6,0x17b5878f,0x17b58791,0xb0029d08} : (uint32_t[]){0x17b6c5ef,0x17b6dd15,0x17b6dd17,0x90029e08})) ||
        !matches(b+ABI(0x90ef2f8, 0x88c27cc),(global_layout ? (uint32_t[]){0xd10343ff,0x6d0823e9,0xf9004bfe,0xa90a5ff8} : (uint32_t[]){0xd10343ff,0x6d0823e9,0xf9004bfe,0xa90a5ff8})) ||
        !matches(b+ABI(0x90f1b2c, 0x88c4ff4),(global_layout ? (uint32_t[]){0xa9bc67fe,0xa9015ff8,0xa90257f6,0xa9034ff4} : (uint32_t[]){0xa9bc67fe,0xa9015ff8,0xa90257f6,0xa9034ff4}))) {
        LOGW("Screen ABI unavailable"); return;
    }

    main_camera=(void*(*)(void*))(b+ABI(0x10eac2bc, 0x10f01784));
    A64HookFunction((void*)(b+ABI(0x90ef2f8, 0x88c27cc)),(void*)build_targets,(void**)&rebuild);
    A64HookFunction((void*)(b+ABI(0x90f1b2c, 0x88c4ff4)),(void*)prepare_targets,(void**)&prepare);
    if (rebuild && prepare)
        A64HookFunction((void*)(b+ABI(0x4ba1490, 0x4ba3a20)),(void*)fullscreen_size,(void**)&set_size);
    atomic_store(&scene_ready,rebuild && prepare && set_size);
    LOGI("Scene size %dx%d ready=%d",goal_w,goal_h,atomic_load(&scene_ready));
}

#include "genshin_load.h"

static void tick_hook(void *self, void *method) {
    if (g_orig_tick) g_orig_tick(self, method);
    P base = atomic_load_explicit(&g_base, memory_order_relaxed);
    if (!base) return;
    static __thread int entered = 0;
    if (entered) return;
    entered = 1;
    int target = frame_target(goal_fps);
    if (target || goal_w) adjust_display(base, target);
    if (atomic_load_explicit(&g_fade_enabled, memory_order_relaxed)) {
        update_avatar_fade(base);
    }
    if (atomic_load_explicit(&g_pc_enabled, memory_order_relaxed)) {
        if (atomic_load_explicit(&g_pc_applied, memory_order_relaxed)) {
            bool drifted = !g_manager || !g_input ||
                read_i32(g_manager + OFF_DEVICE, -1) != 1 ||
                read_i32(g_input + OFF_INPUT_MODE, -1) != 2;
            if (drifted && resolve_core(base)) apply_pc_ui(base);
        } else if (resolve_core(base) && (P)self == g_manager) {
            apply_pc_ui(base);
        }
    }
    entered = 0;
    // Presentation has its own frame deadline. Keep it outside the engine guard.
    if (dirty_vertices || atomic_load(&menu_ready)) animate_caption((P)self);
}

/* ---- install ---- */
typedef struct {
    uintptr_t rva;
    uint8_t bytes[16];
    const char *name;
} EnginePin;
static const EnginePin CN_PINS[] = {
    {0xba63254, {0xfe,0x0f,0x1e,0xf8,0xf4,0x4f,0x01,0xa9,0x68,0x10,0x05,0x90,0xf3,0x03,0x00,0xaa}, "tick"},
    {0xba5f07c, {0xff,0x83,0x01,0xd1,0xfe,0x23,0x00,0xf9,0xf4,0x4f,0x05,0xa9,0x88,0x10,0x05,0x90}, "setDevice"},
    {0x9d260d0, {0x08,0x00,0x40,0xf9,0x03,0x09,0x5d,0xa9,0x60,0x00,0x1f,0xd6,0xfe,0x0f,0x1e,0xf8}, "setController"},
    {0xe7fb0d8, {0xfe,0x0f,0x1e,0xf8,0xf4,0x4f,0x01,0xa9,0x88,0xa5,0x03,0xd0,0xf4,0x03,0x01,0x2a}, "selectMaps"},
    {0xe90745c, {0xff,0x83,0x02,0xd1,0xe8,0x33,0x00,0xfd,0xfe,0x37,0x00,0xf9,0xf8,0x5f,0x07,0xa9}, "switchInputMode"},
    {0xc44a16c, {0xff,0xc3,0x00,0xd1,0xfe,0x57,0x01,0xa9,0xf4,0x4f,0x02,0xa9,0xc8,0xc3,0x04,0xf0}, "avatarFadeRecalculate"},
};

static const EnginePin GLOBAL_PINS[] = {
    {0xcafcb0c, {0xfe,0x0f,0x1e,0xf8,0xf4,0x4f,0x01,0xa9,0xe8,0x8b,0x04,0xb0,0xf3,0x03,0x00,0xaa}, "tick"},
    {0xcaf6930, {0xff,0x83,0x01,0xd1,0xfe,0x23,0x00,0xf9,0xf4,0x4f,0x05,0xa9,0x08,0x8c,0x04,0xf0}, "setDevice"},
    {0x8386504, {0x08,0x00,0x40,0xf9,0x03,0x09,0x5d,0xa9,0x60,0x00,0x1f,0xd6,0xfe,0x0f,0x1e,0xf8}, "setController"},
    {0xdd2ff9c, {0xfe,0x0f,0x1e,0xf8,0xf4,0x4f,0x01,0xa9,0xe8,0xf9,0x03,0xd0,0xf4,0x03,0x01,0x2a}, "selectMaps"},
    {0xdd89ca0, {0xff,0x83,0x02,0xd1,0xe8,0x33,0x00,0xfd,0xfe,0x37,0x00,0xf9,0xf8,0x5f,0x07,0xa9}, "switchInputMode"},
    {0xbbad2b8, {0xff,0xc3,0x00,0xd1,0xfe,0x57,0x01,0xa9,0xf4,0x4f,0x02,0xa9,0x88,0x0a,0x05,0x90}, "avatarFadeRecalculate"},
};

struct find_ctx {
    P base;
    bool found;
    bool build_ok;
};

static int find_yuanshen_cb(struct dl_phdr_info *info, size_t size, void *data) {
    (void)size;
    const char *name = strrchr(info->dlpi_name, '/');
    if (!name) name = info->dlpi_name;
    else name++;
    if (strcmp(name, "libyuanshen.so") != 0) return 0;
    struct find_ctx *ctx = (struct find_ctx *)data;
    ctx->found = true;
    ctx->base = (P)info->dlpi_addr;
    for (size_t i = 0; i < info->dlpi_phnum; i++) {
        const ElfW(Phdr) *seg = &info->dlpi_phdr[i];
        if (seg->p_type != PT_NOTE) continue;
        P cursor = (P)info->dlpi_addr + seg->p_vaddr;
        size_t remaining = seg->p_filesz;
        while (remaining >= sizeof(ElfW(Nhdr))) {
            ElfW(Nhdr) note;
            if (!read_mem(cursor, &note, sizeof(note))) break;
            cursor += sizeof(note);
            remaining -= sizeof(note);
            size_t namesz = ((size_t)note.n_namesz + 3u) & ~(size_t)3u;
            size_t descsz = ((size_t)note.n_descsz + 3u) & ~(size_t)3u;
            if (namesz > remaining || descsz > remaining - namesz) break;
            if (note.n_type == NT_GNU_BUILD_ID && note.n_namesz == 4 &&
                note.n_descsz == sizeof(BUILD_ID)) {
                uint8_t id[sizeof(BUILD_ID)];
                uint8_t names[4];
                if (read_mem(cursor, names, 4) && memcmp(names, "GNU", 4) == 0 &&
                    read_mem(cursor + namesz, id, sizeof(id))) {
                    global_layout = memcmp(id, GLOBAL_BUILD_ID, sizeof(id)) == 0;
                    ctx->build_ok = global_layout || memcmp(id, BUILD_ID, sizeof(id)) == 0;
                    return 1;
                }
            }
            cursor += namesz + descsz;
            remaining -= namesz + descsz;
        }
    }
    return 1;
}

static bool verify_pins(P base) {
    bool ok = true;
    _Static_assert(sizeof(CN_PINS)==sizeof(GLOBAL_PINS), "layout pin counts differ");
    const EnginePin *pins = global_layout ? GLOBAL_PINS : CN_PINS;
    for (size_t i = 0; i < sizeof(CN_PINS) / sizeof(CN_PINS[0]); i++) {
        uint8_t bytes[16];
        if (!read_mem(base + pins[i].rva, bytes, sizeof(bytes)) ||
            memcmp(bytes, pins[i].bytes, sizeof(bytes)) != 0) {
            LOGW("Pin mismatch: %s at 0x%lx", pins[i].name, (unsigned long)pins[i].rva);
            ok = false;
        }
    }
    return ok;
}

static void *worker_main(void *arg) {
    (void)arg;
    struct find_ctx ctx;
    memset(&ctx, 0, sizeof(ctx));
    for (int attempt = 0; attempt < 600; attempt++) {
        memset(&ctx, 0, sizeof(ctx));
        dl_iterate_phdr(find_yuanshen_cb, &ctx);
        if (ctx.found) break;
        usleep(100000);
    }
    if (!ctx.found) {
        LOGW("libyuanshen.so not found");
        return NULL;
    }
    if (!ctx.build_ok) {
        LOGW("Unsupported libyuanshen.so build; engine hooks skipped");
        return NULL;
    }
    if (!verify_pins(ctx.base)) {
        LOGW("Function pins mismatch; engine hooks skipped");
        return NULL;
    }
    P base = ctx.base;
    LOGI("Engine profile verified: %s", global_layout ? "Global" : "CN");
    atomic_store(&g_base, base);
    if (effects_requested) setup_effects(base);
    setup_distances(base);
    setup_grass(base);
    setup_model_distances(base);
    g_direct_set_controller = (set_controller_fn)(base + RVA_SET_CONTROLLER);
    g_direct_select_maps = (select_maps_fn)(base + RVA_SELECT_MAPS);
    g_direct_set_device = (set_device_fn)(base + RVA_SET_DEVICE);
    g_direct_switch_mode = (switch_mode_fn)(base + RVA_SWITCH_MODE);

    if (atomic_load(&g_pc_enabled)) {
        A64HookFunction((void *)(base + RVA_SET_DEVICE), (void *)&set_device_hook,
                        (void **)&g_orig_set_device);
        A64HookFunction((void *)(base + RVA_SWITCH_MODE), (void *)&switch_mode_hook,
                        (void **)&g_orig_switch_mode);
        if (!g_orig_set_device || !g_orig_switch_mode) {
            LOGW("PC UI mode-lock hooks unavailable; continuing with re-apply only");
        }
    }
    if (atomic_load(&g_fade_enabled)) {
        A64HookFunction((void *)(base + RVA_FADE_RECALC), (void *)&fade_recalc_hook,
                        (void **)&g_orig_fade_recalc);
        if (!g_orig_fade_recalc) {
            LOGW("Avatar fade hook failed; anti-fade disabled");
            atomic_store(&g_fade_enabled, 0);
        }
    }
    if (!global_layout) setup_caption(base);
    setup_graphics(base);
    bool has_menu = menu_requested && set_rate && setup_frame_menu(base);
    A64HookFunction((void *)(base + RVA_TICK), (void *)&tick_hook, (void **)&g_orig_tick);
    if (!g_orig_tick) {
        LOGW("Tick hook failed; engine hooks disabled");
        atomic_store(&g_pc_enabled, 0);
        atomic_store(&g_fade_enabled, 0);
        return NULL;
    }
    atomic_store(&menu_ready, has_menu);
    LOGI("Engine hooks installed pc_ui=%d anti_fade=%d menu=%d",
         atomic_load(&g_pc_enabled), atomic_load(&g_fade_enabled), has_menu);
    return NULL;
}

static _Atomic int g_started = 0;

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_GenshinEngineNative_start(
        JNIEnv *env, jobject self, jboolean pc_ui, jboolean anti_fade, jint fps, jint w, jint h, jboolean menu,
        jboolean effects, jint vegetation, jint characters, jint buildings,
        jint terrain, jint light, jint texture) {
    (void)env;
    (void)self;
    if (fps < 0 || fps > 999) return -2;
    if ((w || h) && (w<h || w>8192 || h<200)) return -3;
    if (atomic_exchange(&g_started, 1)) return 0;
    goal_fps=fps; goal_w=w; goal_h=h;
    effects_requested = effects == JNI_TRUE;
    configure_distances(vegetation, characters, buildings, terrain, light, texture);
    menu_requested = menu && fps == 0;
    atomic_store(&g_pc_enabled, pc_ui ? 1 : 0);
    atomic_store(&g_fade_enabled, anti_fade ? 1 : 0);
    pthread_t thread;
    if (pthread_create(&thread, NULL, worker_main, NULL) != 0) {
        atomic_store(&g_started, 0);
        return -1;
    }
    pthread_detach(thread);
    return 1;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_GenshinEngineNative_syncMenu(
        JNIEnv *env, jobject self, jint saved, jint peak) {
    (void)env;
    (void)self;
    return sync_frame_menu(saved, peak);
}
