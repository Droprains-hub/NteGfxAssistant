#pragma once

#include <stddef.h>

/* CN 7.3 builds the grass LOD list from a temporary record after selecting
 * the quality preset. It also builds a separate culling frustum every frame.
 * Only the global list and the frustum are adjusted. Keep custom layers,
 * disabled bands and transitions between the near meshes untouched. */
typedef struct {
    float distance[5];
    uint8_t enabled[5];
} GrassLods;

_Static_assert(offsetof(GrassLods, enabled) == 20, "Unexpected grass LOD layout");
static P grass_manager_slot;
static P (*original_grass_lods)(P, P);
static P (*original_grass_frustum)(P, P, P, float);
static _Atomic bool grass_extended;

static float grass_distance(float value) {
    float scale = distance_scale[DIST_VEGETATION];
    /* GPU grass packs distances into 10 bits. Never wrap invalid presets. */
    if (!(scale > 1.f && scale <= 7.f && value > 0.f && value <= 1023.f / scale)) return value;
    return value * scale;
}

static int grass_outer_band(const GrassLods *lods) {
    int outer = -1;
    float last = 0.f;
    for (int i = 0; i < 5; ++i) {
        if (!lods->enabled[i]) continue;
        float d = lods->distance[i];
        if (lods->enabled[i] != 1 || !isfinite(d) || d <= last) return -1;
        outer = i;
        last = d;
    }
    return outer;
}

static P apply_grass_lods(P dst, P src) {
    P manager = read_ptr(grass_manager_slot);
    if (!manager || dst != manager + 0x80) return original_grass_lods(dst, src);

    /* Only 25 bytes are present on the caller's stack. The callee consumes
     * them synchronously. Don't edit the shared asset or accumulate scaling. */
    GrassLods copy = {0};
    size_t size = offsetof(GrassLods, enabled) + sizeof(copy.enabled);
    int band = read_mem(src, &copy, size) ? grass_outer_band(&copy) : -1;
    if (band >= 0) {
        float value = copy.distance[band];
        float scaled = grass_distance(value);
        if (scaled > value) {
            copy.distance[band] = scaled;
            P result = original_grass_lods(dst, (P)&copy);
            atomic_store(&grass_extended, true);
            static _Atomic unsigned reports;
            if (atomic_fetch_add_explicit(&reports, 1, memory_order_relaxed) < 4) {
                LOGI("Grass LOD%d original=%g factor=%g requested=%g",
                     band, value, distance_scale[DIST_VEGETATION], scaled);
            }
            return result;
        }
    }
    atomic_store(&grass_extended, false);
    return original_grass_lods(dst, src);
}

static P apply_grass_frustum(P camera, P context, P output, float range) {
    if (atomic_load(&grass_extended)) {
        float scaled = grass_distance(range);
        static _Atomic bool reported;
        if (scaled > range && !atomic_load_explicit(&reported, memory_order_relaxed) &&
            !atomic_exchange_explicit(&reported, true, memory_order_relaxed)) {
            LOGI("Grass frustum original=%g requested=%g", range, scaled);
        }
        range = scaled;
    }
    return original_grass_frustum(camera, context, output, range);
}

static void setup_grass(P base) {
    if (distance_scale[DIST_VEGETATION] <= 1.f) return;
    P lods = base + 0x599c49c, frustum = base + 0x59b8b60;
    if (global_layout ||
        !matches(base + 0x59b9674, (uint32_t[]){0xd10543ff, 0x6d0b3bef, 0x6d0c33ed, 0x6d0d2beb}) ||
        !matches(lods, (uint32_t[]){0xf81b0ffe, 0xa90167fa, 0xa9025ff8, 0xa90357f6}) ||
        !matches(frustum, (uint32_t[]){0xd10543ff, 0x6d0f3bef, 0x6d1033ed, 0x6d112beb})) {
        LOGW("Grass distance unavailable for this engine layout");
        return;
    }
    grass_manager_slot = base + 0x162a9d00;
    /* Install the passive side first. It forwards unmodified values until a
     * valid global LOD list has actually been extended. */
    A64HookFunction((void *)frustum, (void *)apply_grass_frustum, (void **)&original_grass_frustum);
    if (original_grass_frustum) {
        A64HookFunction((void *)lods, (void *)apply_grass_lods, (void **)&original_grass_lods);
    }
    if (!original_grass_lods) LOGW("Grass distance callbacks unavailable");
}
