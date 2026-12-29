// CN 3.4.0 (451), Unity Android ARM64. Called only on the Unity player thread.
// Use the player's getters and setters, leaving resource files and code intact.
#include <jni.h>
#include <link.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>

#define JNI_METHOD(name) Java_com_yunxi_ntegfx_xposed_ZenlessNative_##name
enum {
    RATE = 1, SCREEN = 2,
    GET_RATE = 0x7bb924, SET_RATE = 0x7bb948, FORCE_45 = 0xabdc20,
    GET_MANAGER = 0x867670, VTABLE = 0x19cd558,
    GET_WIDTH = 0xb091c8, GET_HEIGHT = 0xb091e0,
    GET_MODE = 0xb09338, SET_SIZE = 0xb093dc,
};
typedef int (*GetInt)(void);
typedef void (*SetInt)(int);
typedef void (*SetSize)(int, int, int, int);
typedef uintptr_t (*GetManager)(void);
typedef struct {
    uintptr_t base, code_start, code_end, pipeline;
    unsigned flags;
} Image;
static _Thread_local Image unity;

static bool contains(const struct dl_phdr_info *lib, uintptr_t offset, size_t bytes, unsigned flags) {
    for (int i = 0; i < lib->dlpi_phnum; ++i) {
        const ElfW(Phdr) *p = lib->dlpi_phdr + i;
        if (p->p_type == PT_LOAD && (p->p_flags & flags) == flags &&
            offset >= p->p_vaddr && bytes <= p->p_memsz &&
            offset - p->p_vaddr <= p->p_memsz - bytes) return true;
    }
    return false;
}

typedef struct { uint32_t rva, instruction; } Pin;
static bool matches(const struct dl_phdr_info *lib, const Pin *pins, size_t count) {
    for (size_t i = 0; i < count; ++i) {
        const Pin p = pins[i];
        if (!contains(lib, p.rva, 4, PF_R | PF_X) ||
            *(const uint32_t *)(lib->dlpi_addr + p.rva) != p.instruction) return false;
    }
    return true;
}

static bool matching_logic(const struct dl_phdr_info *lib) {
    const uint8_t id[] = {4,0,0,0, 8,0,0,0, 3,0,0,0, 'G','N','U',0,
                          0x2b,0x3d,0xb0,0xb7,0x2e,0x94,0xbc,0x94};
    return contains(lib, 0x308, sizeof id, PF_R) &&
           !memcmp((const void *)(lib->dlpi_addr + 0x308), id, sizeof id);
}

static int check_unity(struct dl_phdr_info *lib, size_t size, void *data) {
    (void)size;
    const char *name = strrchr(lib->dlpi_name, '/');
    if (strcmp(name ? name + 1 : lib->dlpi_name, "libunity.so")) return 0;

    // ELF .note.gnu.build-id includes the name and descriptor lengths and type.
    const uint8_t note[] = {4,0,0,0, 8,0,0,0, 3,0,0,0, 'G','N','U',0,
                            0x70,0xf9,0x0b,0x4b,0x37,0x4f,0x49,0x72};
    if (!contains(lib, 0x308, sizeof(note), PF_R) ||
        memcmp((const void *)(lib->dlpi_addr + 0x308), note, sizeof(note))) return 1;

    static const Pin pacing[] = {
        {GET_RATE, 0xf81f0ffe}, {0x7bb928, 0x940c08be}, {0x7bb92c, 0xb0009368},
        {0x7bb938, 0xb94d2108}, {0x7bb93c, 0x1a881120}, {SET_RATE, 0xa9bf4ffe},
        {0x7bb94c, 0x2a0003f3}, {0x7bb950, 0x940c08b4}, {0x7bb95c, 0x1a931108},
        {0x7bb960, 0xb0009369}, {0x7bb964, 0xb90d2128}, {0x7bb96c, 0x140c270f},
        {FORCE_45, 0xd00080c0}, {0xabdc2c, 0x17ed9d72}, {0xac56b4, 0x97f3d89c},
    };
    static const Pin screen[] = {
        {GET_MANAGER, 0xb0009288}, {0x867674, 0xf9417100}, {0x867678, 0xd65f03c0},
        {GET_WIDTH, 0xf81f0ffe}, {0xb091cc, 0x97f57929}, {0xb091d4, 0xf9405d01},
        {GET_HEIGHT, 0xf81f0ffe}, {0xb091e4, 0x97f57923}, {0xb091ec, 0xf9406101},
        {GET_MODE, 0xf81f0ffe}, {0xb0933c, 0x97f578cd}, {0xb09344, 0xf9407901},
        {SET_SIZE, 0xf81d0ffe}, {0xb093e8, 0x2a0303f3}, {0xb093f8, 0x97f5789e},
        {0xb0940c, 0x2a1303e4}, {0xb09418, 0xf9400905}, {0xb09420, 0xd61f00a0},
        {0x8692e4, 0x29010801}, {0x8692e8, 0x29021003}, {0x8692ec, 0xd65f03c0},
    };
    Image *image = data;
    image->base = lib->dlpi_addr;
    for (int i = 0; i < lib->dlpi_phnum; ++i) {
        const ElfW(Phdr) *p = lib->dlpi_phdr + i;
        if (p->p_type == PT_LOAD && (p->p_flags & PF_X)) {
            image->code_start = image->base + p->p_vaddr;
            image->code_end = image->code_start + p->p_memsz;
        }
    }
    if (contains(lib, 0x1a28d20, 4, PF_R | PF_W) &&
        matches(lib, pacing, sizeof(pacing) / sizeof(*pacing))) image->flags |= RATE;
    if (contains(lib, 0x1ab82e0, 8, PF_R | PF_W) && contains(lib, VTABLE, 0xf8, PF_R) &&
        matches(lib, screen, sizeof(screen) / sizeof(*screen))) image->flags |= SCREEN;
    return 1;
}

JNIEXPORT jint JNICALL JNI_METHOD(attach)(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    unity = (Image){0};
    dl_iterate_phdr(check_unity, &unity);
    return (jint)unity.flags;
}

JNIEXPORT jint JNICALL JNI_METHOD(targetRate)(JNIEnv *env, jobject self, jint goal) {
    (void)env; (void)self;
    if (!(unity.flags & RATE) || goal < 1 || goal > 999) return 0;
    const GetInt get = (GetInt)(unity.base + GET_RATE);
    int current = get();
    if (current == goal || current < -1 || current > 999) return current;
    // Respect Unity's own force-45fps flag. A normal 45 FPS setting is still adjustable.
    if (current == 45 && (((GetInt)(unity.base + FORCE_45))() & 1)) return current;
    ((SetInt)(unity.base + SET_RATE))(goal);
    return get();
}

static uintptr_t screen_manager(void) {
    if (!(unity.flags & SCREEN)) return 0;
    const uintptr_t b = unity.base;
    const uintptr_t manager = ((GetManager)(b + GET_MANAGER))();
    if (!manager || manager % sizeof(uintptr_t) || *(const uintptr_t *)manager != b + VTABLE) return 0;
    const uintptr_t *slots = (const uintptr_t *)(b + VTABLE);
    if (slots[0x10/8] != b + 0x8692e4 || slots[0xb8/8] != b + 0x749fd8 ||
        slots[0xc0/8] != b + 0x7ed184 || slots[0xf0/8] != b + 0x7bb2b0) return 0;
    return manager;
}

JNIEXPORT jlong JNICALL JNI_METHOD(screenSize)(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    if (!screen_manager()) return 0;
    int w = ((GetInt)(unity.base + GET_WIDTH))();
    int h = ((GetInt)(unity.base + GET_HEIGHT))();
    if (w < 200 || w > 8192 || h < 200 || h > 8192) return 0;
    return ((jlong)w << 32) | (uint32_t)h;
}

JNIEXPORT jboolean JNICALL JNI_METHOD(requestSize)(JNIEnv *env, jobject self, jint w, jint h) {
    (void)env; (void)self;
    if (h < 200 || w < h || w > 8192) return JNI_FALSE;
    uintptr_t manager = screen_manager();
    if (!manager) return JNI_FALSE;
    // Never ask for a smaller drawing area, including during a mode change.
    int width = ((GetInt)(unity.base + GET_WIDTH))();
    int height = ((GetInt)(unity.base + GET_HEIGHT))();
    if (height < 200 || width < height || w < width || h < height || (w == width && h == height))
        return JNI_FALSE;
    // The post-late-update consumer clears all four fields to -1. Never overwrite
    // an outstanding request from the game, including changes of display mode.
    const volatile int32_t *pending = (const volatile int32_t *)(manager + 8);
    for (int i = 0; i < 4; ++i) if (pending[i] != -1) return JNI_FALSE;
    int mode = ((GetInt)(unity.base + GET_MODE))();
    if (mode < 0 || mode > 2) return JNI_FALSE;
    // 2019.4 CN takes refresh by value. Zero retains Unity's default choice.
    ((SetSize)(unity.base + SET_SIZE))(w, h, mode, 0);
    return pending[0] == w && pending[1] == h && pending[2] == mode && pending[3] == 0;
}

// These use the existing player-thread render callback and the checked image above.
#include "zenless_scale.h"
#include "zenless_player.h"
#include "zenless_visuals.h"
#include "zenless_menu.h"
