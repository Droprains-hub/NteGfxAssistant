#pragma once
// CN 451 computes the camera target separately from Screen.width/height.
// Use the same active pipeline accessor and renderScale property as that camera.
// Retain only the checked image, as the game may change assets between scenes.
enum {
    CURRENT_PIPELINE = 0x1fd91878, PIPELINE_TYPE = 0x1fdd26e8,
    SCALE_LIMITS = 0x1fdd1b28, GET_SCALE = 0x1ad06ff8, SET_SCALE = 0x1ad070d8,
};
typedef void *(*GetPipeline)(void);
typedef float (*GetScale)(void *, const void *);
typedef void (*SetScale)(void *, float, const void *);

static int check_pipeline(struct dl_phdr_info *lib, size_t size, void *data) {
    (void)size;
    const char *name = strrchr(lib->dlpi_name, '/');
    if (strcmp(name ? name + 1 : lib->dlpi_name, "libil2cpp.so")) return 0;
    static const Pin scale[] = {
        // Current asset lookup and UniversalRenderPipelineAsset type check.
        {0x1b86df58, 0x90022928}, {0x1b86df5c, 0xf9443d08}, {0x1b86df60, 0xd63f0100},
        {0x1b86df70, 0xaa0003f6}, {0x1b86df9c, 0xb0022b2a}, {0x1b86dfa0, 0xf943754a},
        {0x1b86dfb8, 0xeb0a011f}, {0x1b86dfbc, 0x54000040},
        // Getter, clamping setter, and the scale passed to the camera descriptor.
        {GET_SCALE, 0xa9bf4ffe}, {0x1ad07034, 0xbd40d260}, {SET_SCALE, 0xfc1e0fe8},
        {0x1ad07100, 0xd0028648}, {0x1ad07104, 0xf9459500}, {0x1ad07128, 0xbd00d260},
        {0x1b86e3b4, 0xaa1603e0}, {0x1b86e3bc, 0x97d2630f}, {0x1b86e3e4, 0xbd026260},
        {0x1b86e51c, 0xbd426268}, {0x1b86e548, 0x97ffd6a4}, {0x1b864380, 0x1e280809},
        {0x1b8643b0, 0x1e280828},
    };
    if (matching_logic(lib) && matches(lib, scale, sizeof scale / sizeof scale[0]) &&
        contains(lib, CURRENT_PIPELINE, sizeof(uintptr_t), PF_R) &&
        contains(lib, PIPELINE_TYPE, sizeof(uintptr_t), PF_R) &&
        contains(lib, SCALE_LIMITS, sizeof(uintptr_t), PF_R))
        *(uintptr_t *)data = lib->dlpi_addr;
    return 1;
}

JNIEXPORT jfloat JNICALL JNI_METHOD(ensureRenderScale)(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    if (!(unity.flags & SCREEN) || !screen_manager()) return 0;
    if (!unity.pipeline) dl_iterate_phdr(check_pipeline, &unity.pipeline);
    const uintptr_t b = unity.pipeline;
    if (!b) return 0;
    const uintptr_t current = *(const uintptr_t *)(b + CURRENT_PIPELINE);
    const uintptr_t expected = *(const uintptr_t *)(b + PIPELINE_TYPE);
    if (!expected || current < unity.code_start || current >= unity.code_end || (current & 3) ||
        !*(const uintptr_t *)(b + SCALE_LIMITS)) return 0;
    void *asset = ((GetPipeline)current)();
    if (!asset || (uintptr_t)asset % sizeof(uintptr_t) || *(const uintptr_t *)asset != expected)
        return 0;
    const GetScale get = (GetScale)(b + GET_SCALE);
    const float before = get(asset, NULL);
    if (!(before >= 0.1f && before <= 2.0f)) return 0;
    if (before < 1.0f) {
        ((SetScale)(b + SET_SCALE))(asset, 1.0f, NULL);
        if (get(asset, NULL) != 1.0f) return 0;
    }
    return before;
}
