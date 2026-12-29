#pragma once

/*
 * Optional Genshin 7.3 CN Vulkan effects. Only the game's dispatch during
 * renderer initialization is decorated. Screen, swapchain and main scene
 * dimensions are owned by the game and the existing resolution setting.
 */
#include <vulkan/vulkan_core.h>

typedef struct {
    VkExtent2D from, to;
} FxSize;

static bool fx_same(VkExtent2D a, VkExtent2D b) {
    return a.width == b.width && a.height == b.height;
}

static bool fx_part(uint32_t size, uint32_t full, uint32_t divisor) {
    // Odd dimensions may be rounded in either direction by Unity.
    return size == full / divisor || size == (full + divisor - 1) / divisor;
}

static bool fx_ratio(VkExtent2D size, VkExtent2D full, uint32_t divisor) {
    return fx_part(size.width, full.width, divisor) &&
           fx_part(size.height, full.height, divisor);
}

static bool fx_candidate(const VkImageCreateInfo *image, VkExtent2D full, FxSize *out) {
    if (full.width < 960 || full.height < 480 || full.width <= full.height ||
        full.width > 8192 || full.height > 4096 ||
        image->imageType != VK_IMAGE_TYPE_2D || image->extent.depth != 1 ||
        image->arrayLayers != 1 || image->mipLevels != 1 ||
        image->samples != VK_SAMPLE_COUNT_1_BIT ||
        image->tiling != VK_IMAGE_TILING_OPTIMAL ||
        (image->flags & (VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT | VK_IMAGE_CREATE_SPARSE_BINDING_BIT)) ||
        !(image->usage & (VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT)))
        return false;
    VkExtent2D src = { image->extent.width, image->extent.height };
    if (!fx_ratio(src, full, 2) && !fx_ratio(src, full, 4)) return false;
    *out = (FxSize){src, full};
    return true;
}

// Only a full pass gets promoted. Subrects of that pass (such as scissors)
// use shared rounded boundaries so adjacent rectangles never overlap.
static int32_t fx_edge(uint32_t v, uint32_t src, uint32_t dst) {
    return (int32_t)((v * dst + src / 2) / src);
}

static VkRect2D fx_rect(VkRect2D in, FxSize dim) {
    uint32_t x = (uint32_t)in.offset.x, y = (uint32_t)in.offset.y;
    if (x > dim.from.width || in.extent.width > dim.from.width - x ||
        y > dim.from.height || in.extent.height > dim.from.height - y) return in;
    VkRect2D out;
    out.offset.x = fx_edge(x, dim.from.width, dim.to.width);
    out.offset.y = fx_edge(y, dim.from.height, dim.to.height);
    out.extent.width = fx_edge(x + in.extent.width, dim.from.width, dim.to.width) - out.offset.x;
    out.extent.height = fx_edge(y + in.extent.height, dim.from.height, dim.to.height) - out.offset.y;
    return out;
}

static VkViewport fx_viewport(VkViewport in, FxSize dim) {
    float width = (float)dim.from.width, height = (float)dim.from.height;
    if (in.x < 0 || in.y < 0 || in.y > height || in.x + in.width > width ||
        in.y + in.height < 0 || in.y + in.height > height) return in;
    // Retain Vulkan's negative-height orientation and original depth range.
    in.x = in.x * dim.to.width / width;
    in.width = in.width * dim.to.width / width;
    in.y = in.y * dim.to.height / height;
    in.height = in.height * dim.to.height / height;
    return in;
}

typedef struct { P handle; FxSize size; } FxEntry;
typedef struct {
    unsigned count;
    FxEntry items[512];
} FxTable;

// Tables hold only the small subset of resized attachments. Delete on the
// matching destroy callback so handle reuse cannot carry a stale size.
static FxTable fx_images, fx_views, fx_frames, fx_commands;
static pthread_mutex_t fx_lock = PTHREAD_MUTEX_INITIALIZER;
static VkExtent2D fx_output;
static VkDevice fx_device;
static bool fx_pause;
static unsigned fx_reported;

static bool fx_find(const FxTable *t, P h, FxSize *out) {
    for (unsigned i = 0; i < t->count; ++i) {
        if (t->items[i].handle != h) continue;
        *out = t->items[i].size;
        return true;
    }
    return false;
}

static void fx_forget(FxTable *t, P h) {
    for (unsigned i = 0; i < t->count; ++i) {
        if (t->items[i].handle != h) continue;
        --t->count;
        t->items[i] = t->items[t->count];
        return;
    }
}

static void fx_remember(FxTable *t, P h, FxSize size) {
    fx_forget(t, h);
    if (t->count < sizeof(t->items)/sizeof(t->items[0])) {
        t->items[t->count++] = (FxEntry){h, size};
    } else if (!fx_pause) {
        fx_pause = true;
        LOGW("Effects tracking full, suspending new promotions");
    }
}

static void fx_log_size(unsigned step, const char *name, FxSize size) {
    unsigned bit = step << (fx_ratio(size.from, size.to, 4) ? 8 : 0);
    if (fx_reported & bit) return;
    fx_reported |= bit;
    LOGI("Effects %s %ux%u -> %ux%u", name, size.from.width, size.from.height,
         size.to.width, size.to.height);
}

#define FX_API_LIST(X) \
    X(CreateSwapchainKHR) X(CreateImage) X(DestroyImage) X(CreateImageView) \
    X(DestroyImageView) X(CreateFramebuffer) X(DestroyFramebuffer) \
    X(BeginCommandBuffer) X(CmdBeginRenderPass) X(CmdEndRenderPass) \
    X(CmdSetViewport) X(CmdSetScissor)
#define FX_INDEX(name) fx_idx_##name,
enum { FX_API_LIST(FX_INDEX) fx_count };
#undef FX_INDEX
#define FX_DECLARE(name) static _Atomic(PFN_vk##name) fx_real_##name;
FX_API_LIST(FX_DECLARE)
#undef FX_DECLARE
#define FX_CALL(name) atomic_load_explicit(&fx_real_##name, memory_order_acquire)
static _Atomic unsigned fx_mask;
static const unsigned fx_all = (1u << fx_count) - 1u;

static VkResult fx_CreateSwapchainKHR(VkDevice d, const VkSwapchainCreateInfoKHR *info,
                                     const VkAllocationCallbacks *alloc, VkSwapchainKHR *out) {
    VkResult result = FX_CALL(CreateSwapchainKHR)(d, info, alloc, out);
    if (result == VK_SUCCESS && info->imageExtent.width > info->imageExtent.height &&
        info->imageExtent.width >= 960 && info->imageExtent.height >= 480) {
        pthread_mutex_lock(&fx_lock);
        if (!fx_device || fx_device == d) {
            fx_device = d;
            fx_output = info->imageExtent;
            fx_reported = 0;
            LOGI("Effects output %ux%u, scene request %dx%d, dispatch=%x",
                 fx_output.width, fx_output.height, goal_w, goal_h, atomic_load(&fx_mask));
        }
        pthread_mutex_unlock(&fx_lock);
    }
    return result;
}

static VkResult fx_CreateImage(VkDevice d, const VkImageCreateInfo *info,
                               const VkAllocationCallbacks *alloc, VkImage *out) {
    PFN_vkCreateImage create = FX_CALL(CreateImage);
    if (!(info->usage & (VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT)) ||
        atomic_load(&fx_mask) != fx_all) return create(d, info, alloc, out);
    FxSize size;
    pthread_mutex_lock(&fx_lock);
    bool promote = !fx_pause && d == fx_device && fx_candidate(info, fx_output, &size);
    pthread_mutex_unlock(&fx_lock);
    if (!promote) return create(d, info, alloc, out);
    VkImageCreateInfo copy = *info;
    copy.extent.width = size.to.width;
    copy.extent.height = size.to.height;
    VkResult result = create(d, &copy, alloc, out);
    pthread_mutex_lock(&fx_lock);
    if (result == VK_SUCCESS) {
        fx_remember(&fx_images, (P)*out, size);
        fx_log_size(1, "image", size);
    } else {
        fx_pause = true;
        LOGW("Effects image failed (%d), suspending new promotions", result);
    }
    pthread_mutex_unlock(&fx_lock);
    if (result == VK_SUCCESS || result == VK_ERROR_DEVICE_LOST) return result;
    return create(d, info, alloc, out);
}

static VkResult fx_CreateImageView(VkDevice d, const VkImageViewCreateInfo *info,
                                   const VkAllocationCallbacks *alloc, VkImageView *out) {
    VkResult result = FX_CALL(CreateImageView)(d, info, alloc, out);
    if (result != VK_SUCCESS || info->subresourceRange.baseMipLevel != 0) return result;
    pthread_mutex_lock(&fx_lock);
    FxSize size;
    if (d == fx_device && fx_find(&fx_images, (P)info->image, &size))
        fx_remember(&fx_views, (P)*out, size);
    pthread_mutex_unlock(&fx_lock);
    return result;
}

// Check every bound view. Mixed render targets (including UI, shadow maps,
// history and screen attachments) keep their original framebuffer dimensions.
static bool fx_attachments(const VkFramebufferCreateInfo *info, FxSize *size) {
    if (!info->pAttachments || !info->attachmentCount || info->layers != 1 ||
        (info->flags & VK_FRAMEBUFFER_CREATE_IMAGELESS_BIT)) return false;
    VkExtent2D expected = {info->width, info->height};
    for (uint32_t i = 0; i < info->attachmentCount; ++i) {
        FxSize current;
        if (!fx_find(&fx_views, (P)info->pAttachments[i], &current) ||
            !fx_same(expected, current.from) || (i && !fx_same(size->to, current.to))) return false;
        *size = current;
    }
    return true;
}

static VkResult fx_CreateFramebuffer(VkDevice d, const VkFramebufferCreateInfo *info,
                                     const VkAllocationCallbacks *alloc, VkFramebuffer *out) {
    PFN_vkCreateFramebuffer create = FX_CALL(CreateFramebuffer);
    FxSize size;
    pthread_mutex_lock(&fx_lock);
    bool promote = d == fx_device && fx_attachments(info, &size);
    pthread_mutex_unlock(&fx_lock);
    if (!promote) return create(d, info, alloc, out);
    VkFramebufferCreateInfo copy = *info;
    copy.width = size.to.width;
    copy.height = size.to.height;
    VkResult result = create(d, &copy, alloc, out);
    pthread_mutex_lock(&fx_lock);
    if (result == VK_SUCCESS) {
        fx_remember(&fx_frames, (P)*out, size);
        fx_log_size(2, "framebuffer", size);
    } else {
        fx_pause = true;
        LOGW("Effects framebuffer failed (%d), suspending new promotions", result);
    }
    pthread_mutex_unlock(&fx_lock);
    if (result == VK_SUCCESS || result == VK_ERROR_DEVICE_LOST) return result;
    return create(d, info, alloc, out);
}

#define FX_DESTROY(kind, table) \
    static void fx_Destroy##kind(VkDevice d, Vk##kind obj, const VkAllocationCallbacks *a) { \
        pthread_mutex_lock(&fx_lock); \
        if (d == fx_device) fx_forget(&table, (P)obj); \
        pthread_mutex_unlock(&fx_lock); \
        FX_CALL(Destroy##kind)(d, obj, a); \
    }
FX_DESTROY(Image, fx_images)
FX_DESTROY(ImageView, fx_views)
FX_DESTROY(Framebuffer, fx_frames)
#undef FX_DESTROY

static void fx_end(VkCommandBuffer cmd) {
    pthread_mutex_lock(&fx_lock);
    fx_forget(&fx_commands, (P)cmd);
    pthread_mutex_unlock(&fx_lock);
}

static VkResult fx_BeginCommandBuffer(VkCommandBuffer cmd, const VkCommandBufferBeginInfo *info) {
    fx_end(cmd);
    return FX_CALL(BeginCommandBuffer)(cmd, info);
}

static void fx_CmdBeginRenderPass(VkCommandBuffer cmd, const VkRenderPassBeginInfo *info,
                                  VkSubpassContents contents) {
    FxSize size;
    VkRenderPassBeginInfo copy;
    pthread_mutex_lock(&fx_lock);
    fx_forget(&fx_commands, (P)cmd);
    if (info->renderArea.offset.x == 0 && info->renderArea.offset.y == 0 &&
        fx_find(&fx_frames, (P)info->framebuffer, &size) &&
        fx_same(info->renderArea.extent, size.from)) {
        copy = *info;
        copy.renderArea.extent = size.to;
        info = &copy;
        fx_remember(&fx_commands, (P)cmd, size);
        fx_log_size(4, "render pass", size);
    }
    pthread_mutex_unlock(&fx_lock);
    FX_CALL(CmdBeginRenderPass)(cmd, info, contents);
}

static void fx_CmdEndRenderPass(VkCommandBuffer cmd) {
    fx_end(cmd);
    FX_CALL(CmdEndRenderPass)(cmd);
}

static void fx_CmdSetViewport(VkCommandBuffer cmd, uint32_t first, uint32_t count,
                              const VkViewport *in) {
    VkViewport copy[16];
    FxSize size;
    pthread_mutex_lock(&fx_lock);
    if (count && count <= 16 && fx_find(&fx_commands, (P)cmd, &size)) {
        for (uint32_t i = 0; i < count; ++i) copy[i] = fx_viewport(in[i], size);
        if (copy[0].width != in[0].width) fx_log_size(8, "viewport", size);
        in = copy;
    }
    pthread_mutex_unlock(&fx_lock);
    FX_CALL(CmdSetViewport)(cmd, first, count, in);
}

static void fx_CmdSetScissor(VkCommandBuffer cmd, uint32_t first, uint32_t count, const VkRect2D *in) {
    VkRect2D copy[16];
    FxSize size;
    pthread_mutex_lock(&fx_lock);
    if (count && count <= 16 && fx_find(&fx_commands, (P)cmd, &size)) {
        for (uint32_t i = 0; i < count; ++i) copy[i] = fx_rect(in[i], size);
        if (copy[0].extent.width != in[0].extent.width) fx_log_size(16, "scissor", size);
        in = copy;
    }
    pthread_mutex_unlock(&fx_lock);
    FX_CALL(CmdSetScissor)(cmd, first, count, in);
}

static _Atomic(PFN_vkGetInstanceProcAddr) fx_instance_proc;
static _Atomic(PFN_vkGetDeviceProcAddr) fx_device_proc;
static PFN_vkVoidFunction fx_lookup(const char *name, PFN_vkVoidFunction original);

static PFN_vkVoidFunction fx_from_device(VkDevice d, const char *name) {
    return fx_lookup(name, atomic_load(&fx_device_proc)(d, name));
}

static PFN_vkVoidFunction fx_from_instance(VkInstance inst, const char *name) {
    return fx_lookup(name, atomic_load(&fx_instance_proc)(inst, name));
}

static PFN_vkVoidFunction fx_lookup(const char *name, PFN_vkVoidFunction original) {
    if (!original || !name) return original;
    if (!strcmp(name, "vkGetDeviceProcAddr")) {
        PFN_vkGetDeviceProcAddr empty = NULL;
        atomic_compare_exchange_strong(&fx_device_proc, &empty, (PFN_vkGetDeviceProcAddr)original);
        return (PFN_vkVoidFunction)fx_from_device;
    }
    // The CN renderer loads its complete instance table first. Keep that
    // dispatch for subsequent requests, including device-level lookups.
#define FX_RESOLVE(api) \
    if (!strcmp(name, "vk" #api)) { \
        PFN_vk##api empty = NULL; \
        atomic_compare_exchange_strong(&fx_real_##api, &empty, (PFN_vk##api)original); \
        unsigned bit = 1u << fx_idx_##api; \
        unsigned was = atomic_fetch_or(&fx_mask, bit); \
        if ((was | bit) == fx_all && was != fx_all) LOGI("Effects Vulkan dispatch ready"); \
        return (PFN_vkVoidFunction)fx_##api; \
    }
    FX_API_LIST(FX_RESOLVE)
#undef FX_RESOLVE
    return original;
}
#undef FX_API_LIST
#undef FX_CALL

static P (*fx_initialize)(void);
static P fx_slot;

static P fx_renderer_init(void) {
    PFN_vkGetInstanceProcAddr *slot = (PFN_vkGetInstanceProcAddr *)fx_slot;
    PFN_vkGetInstanceProcAddr saved = (PFN_vkGetInstanceProcAddr)read_ptr(fx_slot);
    if (!saved || saved == fx_from_instance) {
        LOGW("Effects renderer resolver unavailable");
        return fx_initialize();
    }
    atomic_store(&fx_instance_proc, saved);
    PFN_vkGetInstanceProcAddr expected = saved;
    if (!__atomic_compare_exchange_n(slot, &expected, fx_from_instance, false,
                                     __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE))
        return fx_initialize();
    P result = fx_initialize();
    expected = fx_from_instance;
    __atomic_compare_exchange_n(slot, &expected, saved, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE);
    if (atomic_load(&fx_mask) != fx_all) LOGW("Effects incomplete Vulkan dispatch (%x)", atomic_load(&fx_mask));
    return result;
}

static void setup_effects(P base) {
    // Build ID is checked by the caller. The CN initialization and the
    // resolver load were additionally checked against the local 7.3 library.
    if (global_layout ||
        !matches(base + 0x56ec800, (uint32_t[]){0xa9ba7bfd, 0xa9016ffc, 0xa90267fa, 0xa9035ff8}) ||
        !matches(base + 0x56ec838, (uint32_t[]){0xd0085d15, 0xf0085d14, 0xf0fd7081, 0x9124ec21})) {
        LOGW("Effects renderer ABI unavailable");
        return;
    }
    fx_slot = base + 0x1628e510;
    A64HookFunction((void *)(base + 0x56ec800), (void *)fx_renderer_init, (void **)&fx_initialize);
    if (!fx_initialize) LOGW("Effects renderer init unavailable");
    else LOGI("Effects waiting for Vulkan renderer");
}

