#pragma once

/* Category multipliers and quality levels are separate preferences. Never
 * forward a category change to the game's scene-wide quality setter. */
enum { DIST_VEGETATION, DIST_CHARACTERS, DIST_BUILDINGS, DIST_TERRAIN, DIST_LIGHT, DIST_TEXTURES, DIST_COUNT };
static float distance_scale[DIST_COUNT];

static float render_multiplier(int value) {
    return value == 2 || value == 5 || value == 7 ? (float)value : 1.f;
}

static void configure_distances(int vegetation, int characters, int buildings,
                                int terrain, int light, int textures) {
    distance_scale[DIST_VEGETATION] = render_multiplier(vegetation);
    distance_scale[DIST_CHARACTERS] = render_multiplier(characters);
    distance_scale[DIST_BUILDINGS] = render_multiplier(buildings);
    static const float factors[] = {1.f, 1.5f, 2.f, 3.f};
    const int levels[] = {terrain, light, textures};
    for (int i = DIST_TERRAIN; i < DIST_COUNT; ++i) {
        int level = levels[i - DIST_TERRAIN];
        distance_scale[i] = factors[level >= 0 && level <= 3 ? level : 0];
    }
}

static const struct {
    const char *key;
    int group;
} distance_keys[] = {
    /* Ambient crowd detail bands. Leave population and spawn policy alone. */
    {"crowdLodDistanceL1", DIST_CHARACTERS},
    {"crowdLodDistanceL2", DIST_CHARACTERS},
    {"terrainDistance", DIST_TERRAIN},
    {"terrainBlendDistance", DIST_TERRAIN},
    {"meshDepthBlendDistance", DIST_TERRAIN},
    {"lightViewDistanceRatio", DIST_LIGHT},
    {"shadowDistance", DIST_LIGHT},
    {"textureStreamingBudget", DIST_TEXTURES},
};

/* Read the exact managed name once, including its declared UTF-16 length.
 * Unrelated keys, malformed names and sentinel values pass through unchanged. */
static int distance_key(P name) {
    if (!name) return -1;
    int n = read_i32(name + 0x10, -1);
    uint16_t text[32];
    if (n <= 0 || n > 32 || !read_mem(name + 0x14, text, (size_t)n * sizeof(*text))) return -1;
    for (size_t i = 0; i < sizeof(distance_keys) / sizeof(distance_keys[0]); ++i) {
        const char *key = distance_keys[i].key;
        if (strlen(key) != (size_t)n) continue;
        int j = 0;
        while (j < n && text[j] == (uint16_t)key[j]) ++j;
        if (j == n) return (int)i;
    }
    return -1;
}

static bool (*original_quality_float)(void *, float);

static bool apply_distance(void *name, float value) {
    int id = distance_key((P)name);
    if (id < 0 || !isfinite(value) || value <= 0.f) return original_quality_float(name, value);
    float factor = distance_scale[distance_keys[id].group];
    float requested = value * factor;
    if (factor <= 1.f || !isfinite(requested)) return original_quality_float(name, value);

    bool accepted = original_quality_float(name, requested);
    /* Log the first success and failure per key. A successful setter does not
     * guarantee a corresponding increase in visible distance or residency. */
    static _Atomic unsigned reported[2];
    unsigned bit = 1u << id;
    if (!(atomic_fetch_or_explicit(&reported[accepted], bit, memory_order_relaxed) & bit)) {
        LOGI("Distance override %s original=%g factor=%g requested=%g accepted=%d",
             distance_keys[id].key, value, factor, requested, accepted);
    }
    return accepted;
}

static void setup_distances(P base) {
    bool enabled = false;
    for (size_t i = 0; i < sizeof(distance_keys) / sizeof(distance_keys[0]); ++i)
        enabled |= distance_scale[distance_keys[i].group] > 1.f;
    if (!enabled) return;
    /* CN 7.3 quality float dispatch, verified against the local build. */
    P dispatch = base + 0xafff410;
    static const uint32_t signature[] = {0xfc1f0fe8, 0xf90007fe, 0x1e204008, 0xb0056628};
    if (global_layout || !matches(dispatch, signature)) {
        LOGW("Distance settings unavailable for this engine layout");
        return;
    }
    A64HookFunction((void *)dispatch, (void *)apply_distance, (void **)&original_quality_float);
    if (!original_quality_float) {
        LOGW("Distance settings unavailable: quality callback failed");
        return;
    }
    LOGI("Distance settings characters=%g terrain=%g light=%g textures=%g",
         distance_scale[DIST_CHARACTERS], distance_scale[DIST_TERRAIN],
         distance_scale[DIST_LIGHT], distance_scale[DIST_TEXTURES]);
}
