#pragma once

/* CN 7.3 GameObject and renderer fields are pinned below. Classify the
 * render asset only. Layer 9 also includes animals and other models, and an
 * HLOD may just be a group of trees. Unknown assets keep their own settings. */
static int model_category(int layer, const char *name) {
    if (layer == 9 || layer == 18) {
        if (!strncmp(name, "Avatar_", 7) || !strncmp(name, "Npc_", 4) ||
            !strncmp(name, "NPC_", 4)) return DIST_CHARACTERS;
        return -1;
    }
    if (layer != 0 && layer != 11 && layer != 12 && layer != 14 && layer != 21) return -1;
    if (layer == 0 && !strncmp(name, "MergedMeshLod", 13) && name[13] >= '0' &&
        name[13] <= '7' && !strncmp(name + 14, "_NPC_Crowd_", 11)) return DIST_CHARACTERS;
    if (strncmp(name, "Area_", 5) && strncmp(name, "Property_", 9) &&
        strncmp(name, "Stages_", 7) && strncmp(name, "Layer_BigWorld_", 15) &&
        strncmp(name, "BigWorld_", 9) && strncmp(name, "Hallscene_", 10)) return -1;
    if (strstr(name, "_Water") || strstr(name, "_Terrain") || strstr(name, "_Rock") ||
        strstr(name, "_Ocl") || strstr(name, "_ShadowMesh")) return -1;
    if (strstr(name, "_Tree_") || strstr(name, "_Grass_") || strstr(name, "_Flower_") ||
        strstr(name, "_Bush_") || strstr(name, "_Plant_") || strstr(name, "_Guanmu_") ||
        strstr(name, "_Prop_ZDB_Hua_") || strstr(name, "_Prop_ZDB_Shu_") ||
        strstr(name, "_POI_Huatan_") || strstr(name, "_Prop_Huatan_")) return DIST_VEGETATION;
    if (strstr(name, "_Light_")) return DIST_LIGHT;
    if (strstr(name, "_Build_") || strstr(name, "_Building_") ||
        (strstr(name, "_City_") && strstr(name, "_HLOD"))) return DIST_BUILDINGS;
    return -1;
}

static int render_category(P component, int *layer_out) {
    if (!component) return -1;
    P go = read_ptr(component + 0x40);
    if (!go) return -1;
    int layer = read_i32(go + 0x1e8, -1);
    if ((unsigned)layer >= 32) return -1;
    char name[128];
    P text = read_ptr(go + 0x200);
    if (!text || !read_mem(text, name, sizeof(name)) || !memchr(name, 0, sizeof(name))) return -1;
    if (layer_out) *layer_out = layer;
    return model_category(layer, name);
}

static const char *model_category_name(int category) {
    switch (category) {
        case DIST_VEGETATION: return "vegetation";
        case DIST_CHARACTERS: return "character";
        case DIST_BUILDINGS: return "building";
        case DIST_LIGHT: return "light";
        default: return "unknown";
    }
}

static P (*original_model_levels)(P, P, int);
static P (*original_static_mesh)(P, P);

/* MiHoYoLodLoader copies up to eight input distances before normalizing
 * zeros, repeated entries and the per-profile cap. Retain all those rules. */
static P apply_model_levels(P loader, P values, int count) {
    if (count <= 0 || count > 8 || !values) return original_model_levels(loader, values, count);
    int layer = -1;
    int category = render_category(loader, &layer);
    if (category < 0 || distance_scale[category] <= 1.f)
        return original_model_levels(loader, values, count);

    float copy[8], scale = distance_scale[category];
    if (!read_mem(values, copy, (size_t)count * sizeof(float)))
        return original_model_levels(loader, values, count);
    int last = -1;
    for (int i = 0; i < count; ++i) {
        if (!isfinite(copy[i]) || copy[i] < 0.f) return original_model_levels(loader, values, count);
        if (copy[i] > 0.f && copy[i] < 1000.f) {
            copy[i] *= scale;
            last = i;
        }
    }
    if (last < 0) return original_model_levels(loader, values, count);
    P result = original_model_levels(loader, (P)copy, count);
    /* Include a crowd sample even if the active party loaded first. */
    static _Atomic unsigned reports[DIST_COUNT + 1];
    int report = category == DIST_CHARACTERS && layer == 18 ? DIST_COUNT : category;
    if (atomic_fetch_add_explicit(&reports[report], 1, memory_order_relaxed) < 3) {
        float applied = -1.f;
        P data = read_ptr(loader + 0x98);
        if (data && read_ptr(loader + 0xa8) == (P)count)
            applied = read_float(data + sizeof(float) * last, -1.f);
        LOGI("Model LOD category=%s layer=%d factor=%g band=%d original=%g requested=%g applied=%g",
             model_category_name(category), layer, scale, last,
             copy[last] / scale, copy[last], applied);
    }
    return result;
}

static bool scale_renderer_pair(P address, float scale, float original[2]) {
    float scaled[2];
    if (!read_mem(address, original, sizeof(scaled))) return false;
    for (int i = 0; i < 2; ++i) {
        if (!isfinite(original[i]) || original[i] < 0.f || original[i] > 1023.f / scale) return false;
        scaled[i] = original[i] * scale;
    }
    return original[0] > 0.f && write_mem(address, scaled, sizeof(scaled));
}

/* Building HLOD groups use relative offsets inside one freshly read block.
 * Check every span before applying anything, including the per-renderer tag
 * and ordering, so a malformed or shared entry cannot be scaled twice. */
static P (*original_building_group)(P, P);
static bool group_span(P data, size_t bytes, size_t slot, size_t length, size_t *offset) {
    if (slot > bytes || bytes - slot < sizeof(P)) return false;
    P delta = read_ptr(data + slot);
    if (!delta || delta > bytes - slot) return false;
    *offset = slot + delta;
    return !(*offset & 3) && length <= bytes - *offset;
}

static unsigned extend_building_group(P data, size_t size, float scale) {
    if (!data || size < 48 || size > 1024 * 1024 || data > UINTPTR_MAX - size) return 0;
    int modules = read_i32(data, 0);
    size_t mod;
    if (modules <= 0 || modules > 256 ||
        !group_span(data, size, 8, (size_t)modules * 88, &mod) || mod != 48) return 0;
    uint32_t targets[256 * 8];
    unsigned count = 0;
    size_t end = mod + (size_t)modules * 88;
    for (int i = 0; i < modules; ++i, mod += 88) {
        int n = read_i32(data + mod + 72, -1);
        if (!n) continue;
        size_t lod;
        if (n < 0 || n > 8 || !group_span(data, size, mod + 80, (size_t)n * 24, &lod) || lod < end) return 0;
        end = lod + (size_t)n * 24;
        for (int j = 0; j < n; ++j, lod += 24) {
            size_t r;
            if (!group_span(data, size, lod + 16, 20, &r) || r < end ||
                (read_i32(data + r, 0) & 0xffff) != 0xabed) return 0;
            end = r + 20;
            if (read_i32(data + r + 12, -1) == 11) targets[count++] = (uint32_t)r + 4;
        }
    }
    unsigned changed = 0;
    for (unsigned i = 0; i < count; ++i) {
        float original[2];
        if (scale_renderer_pair(data + targets[i], scale, original)) ++changed;
    }
    return changed;
}

static P apply_building_group(P group, P archive) {
    P result = original_building_group(group, archive);
    float factor = distance_scale[DIST_BUILDINGS];
    uint8_t building;
    if (factor <= 1.f || !group || !read_mem(group + 0x78, &building, 1) || building != 1) return result;
    unsigned changed = extend_building_group(read_ptr(group + 0x50), (size_t)read_i32(group + 0x48, 0), factor);
    static _Atomic unsigned reports;
    if (changed && atomic_fetch_add_explicit(&reports, 1, memory_order_relaxed) < 3) {
        LOGI("Building HLOD factor=%g renderers=%u", factor, changed);
    }
    return result;
}

/* Static meshes have their own Renderer ratios, even when there is no
 * dynamic LOD loader. This callback follows a fresh deserialization. */
static P apply_static_mesh(P renderer, P archive) {
    P result = original_static_mesh(renderer, archive);
    int category = render_category(renderer, NULL);
    if (category < 0 || distance_scale[category] <= 1.f) return result;
    float scale = distance_scale[category];
    float original[2];
    if (!scale_renderer_pair(renderer + 0x154, scale, original)) return result;
    static _Atomic unsigned reports[DIST_COUNT];
    if (atomic_fetch_add_explicit(&reports[category], 1, memory_order_relaxed) < 3) {
        LOGI("Static mesh category=%s factor=%g view=%g->%g shader=%g->%g",
             model_category_name(category), scale, original[0],
             read_float(renderer + 0x154, -1.f), original[1], read_float(renderer + 0x158, -1.f));
    }
    return result;
}

static void setup_model_distances(P base) {
    if (distance_scale[DIST_VEGETATION] <= 1.f && distance_scale[DIST_CHARACTERS] <= 1.f &&
        distance_scale[DIST_BUILDINGS] <= 1.f && distance_scale[DIST_LIGHT] <= 1.f) return;
    if (global_layout ||
        !matches(base + 0x53a12b4, (uint32_t[]){0x9107a295, 0x5400028b, 0xf9406e68, 0xf9402a69}) ||
        !matches(base + 0x53a13c4, (uint32_t[]){0x91080280, 0x528008c2, 0xf100011f, 0x9a8802a1})) {
        LOGW("Model distance unavailable for this engine layout");
        return;
    }
    P levels = base + 0x59737c4, mesh = base + 0x58ab4a8;
    if (matches(levels, (uint32_t[]){0xd102c3ff, 0xa9057bfd, 0xa9066ffc, 0xa90767fa}) &&
        matches(base + 0x5973968, (uint32_t[]){0xf8498288, 0x7100079f, 0x1a9fc789, 0xbc4046a0})) {
        A64HookFunction((void *)levels, (void *)apply_model_levels, (void **)&original_model_levels);
    }
    if (!original_model_levels) LOGW("Model LOD callback unavailable");
    if (matches(mesh, (uint32_t[]){0xd10103ff, 0xf9000bfe, 0xa90257f6, 0xa9034ff4}) &&
        matches(base + 0x582e970, (uint32_t[]){0x91055261, 0x91001148, 0xeb09011f, 0x540000e9}) &&
        matches(base + 0x582e9a8, (uint32_t[]){0x91056261, 0xeb09015f, 0x540000a9, 0xaa1503e0})) {
        A64HookFunction((void *)mesh, (void *)apply_static_mesh, (void **)&original_static_mesh);
    }
    if (!original_static_mesh) LOGW("Static mesh callback unavailable");
    if (distance_scale[DIST_BUILDINGS] <= 1.f) return;
    P group = base + 0x4fdd0f0;
    if (matches(group, (uint32_t[]){0xd10203ff, 0xa9027bfd, 0xa9036ffc, 0xa90467fa}) &&
        matches(base + 0x4fdd910, (uint32_t[]){0x38078168, 0xf94002a8, 0x91000508, 0xf9402a69})) {
        A64HookFunction((void *)group, (void *)apply_building_group, (void **)&original_building_group);
    }
    if (!original_building_group) LOGW("Building HLOD callback unavailable");
}
