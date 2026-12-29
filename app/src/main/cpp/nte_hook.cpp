// libnte_hook.so — 《异环》(<pkg>) 安卓 arm64 载荷。
//
// 由鸢梦画质助手（LSPosed 模块）在游戏进程内 System.load 加载。
//
// 能力：
//   反虚化 —— 反射定位
//       /Script/HTGame.HTAbilityCharacter.UpdateOpacityMaskVal
//       /Script/HTGame.HTFadeComponent.UpdateFade
//     两个 UFUNCTION，从各自 exec thunk 里解出原生实现，做 inline hook，
//     遮罩端点须通过同场景连续录屏确认，默认使用 1 并同步处理玩家相机。
//
// 已被真机证伪、因此不再做的方向（见 docs/交接报告_20261213.md）：
//   - 改 HTPlayerCameraManager 的 0x351C / 0x3520 两个「距离平方」字段：无任何视觉效果；
//   - 原地改 FString 里的 UID 数字：界面每帧重新格式化，改了也不显示。
//
// UID 只替换本机角色编号控件，关闭后恢复控件原文。
#define LOG_TAG "NteHook"

#include <android/log.h>
#include <jni.h>
#include <signal.h>
#include <setjmp.h>
#include <fcntl.h>
#include <inttypes.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cstddef>
#include "nte_frame_options.h"
#include <mutex>
#include <string>
#include <vector>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" void A64HookFunction(void *const symbol, void *const replace, void **result);

namespace {

// ---------------------------------------------------------------- 常量 ----
static char kConfigDir[256]{};
// UObjectBase（ARM64 实测）
constexpr uint32_t kClassOffset = 0x10;
constexpr uint32_t kNameOffset = 0x18;
constexpr uint32_t kOuterOffset = 0x20;
constexpr uint32_t kPropertyLinkOffset = 0x70;   // UStruct::ChildProperties
constexpr uint32_t kFieldNextOffset = 0x18;      // FField::Next
constexpr uint32_t kFieldSizeOffset = 0x30;      // FProperty::ElementSize（本构建）
constexpr uint32_t kFieldOffsetOffset = 0x44;    // FProperty::Offset

// UFunction（本构建实测，Func 与 PC profile 的 +0xD8 一致）
constexpr uint32_t kUFunctionNumParmsOffset = 0xB4;   // uint16
constexpr uint32_t kUFunctionParmsSizeOffset = 0xB6;  // uint16
constexpr uint32_t kUFunctionFuncOffset = 0xD8;       // uintptr，exec thunk 入口

// 不同游戏版本的静态布局：FNamePool 的 Blocks[] 表偏移和相机类字段偏移会变。
// 条目 = [uint16 header][text]，len = header >> 6，header & 1 = wide，
// 条目地址 = blocks[id >> 16] + (id & 0xFFFF) * 2（offset 单位是 2 字节）。
constexpr uint32_t kNameOffsetScale = 2;
constexpr const char *kSelfCheckName = "HTPlayerCameraManager";

struct Layout {
    const char *tag;
    uint64_t blocks_offset;
    uint32_t fade_distance_square;
    uint32_t hide_distance_square;
    uint32_t pitch_fade_curve;
    uint32_t normal_camera_settings;
    uint32_t normal_fade_distance;
    uint32_t normal_hide_distance;
};

constexpr Layout kLayouts[] = {
    // 1.6 官服热更库（Build ID 805fc840…，274,261,632 B）
    {"1.6-hot", 0x1061bf00ull, 0x352C, 0x3530, 0x3538, 0xB118, 0xB118 + 0x544, 0xB118 + 0x54C},
    // 1.6 官服 APK 内置库（Build ID 82bb1fde…，274,267,072 B）
    {"1.6-apk", 0x1061d400ull, 0x352C, 0x3530, 0x3538, 0xB118, 0xB118 + 0x544, 0xB118 + 0x54C},
    // 1.5 官服热更库（旧版本兼容）
    {"1.5", 0xfae4880ull, 0x351C, 0x3520, 0x3528, 0xB108, 0xB108 + 0x544, 0xB108 + 0x54C},
};
Layout g_layout = kLayouts[0];
bool g_layout_ok = false;

struct Region {
    uint64_t start, end, offset;
    char perms[5];
};

struct Module {
    uint64_t base = 0, size = 0;
    std::vector<std::pair<uint64_t, uint64_t>> rw_spans;   // 全部 RW PT_LOAD（含 .bss）
};

struct ObjectArray {
    uint64_t array = 0;        // FUObjectArray 自身地址（用来随时重读 NumElements）
    uint64_t chunks = 0;
    int32_t num_elements = 0;
    int valid = 0;
};

int g_mem = -1;
bool g_mem_writable = false;
std::vector<Region> g_regions;
Module g_module;
ObjectArray g_objects;
uint64_t g_metaclass = 0;
uint64_t g_camera_class = 0;
bool g_names_ok = false;

// 帧率接管（定义放在这里，WriteStatus 早于 FPS 代码块）。
std::atomic<int> g_target_fps{0};
std::atomic<int> g_fps_tries{0};
uint64_t g_fps_data = 0;      // t.MaxFPS 值的存放地址（float）
float g_fps_last = -1.0f;

// 进程内访问的兜底：untrusted_app 域常常不允许打开 /proc/self/mem。
// 守卫必须是 thread_local 的：进程里还有渲染、音频、GC 等几十个线程，
// 它们合法的 SIGSEGV 绝不能被我们 longjmp 到工作线程上。
thread_local sigjmp_buf tls_jump;
thread_local volatile sig_atomic_t tls_armed = 0;

void SegvHandler(int) {
    if (tls_armed) {
        tls_armed = 0;
        siglongjmp(tls_jump, 1);
    }
    signal(SIGSEGV, SIG_DFL);
    raise(SIGSEGV);
}

bool SafeRead(uint64_t addr, void *out, size_t n) {
    if (sigsetjmp(tls_jump, 1) != 0) return false;
    tls_armed = 1;
    memcpy(out, reinterpret_cast<const void *>(addr), n);
    tls_armed = 0;
    return true;
}

std::atomic<bool> g_running{true};
std::atomic<bool> g_anti_fade{false};
std::atomic<bool> g_diagnose{false};
std::atomic<int> g_stage{0};

// ---------------------------------------------------------------- 基础 ----
bool Pread(uint64_t addr, void *out, size_t size) {
    if (g_mem >= 0 &&
        pread(g_mem, out, size, static_cast<off_t>(addr)) == static_cast<ssize_t>(size))
        return true;
    return SafeRead(addr, out, size);
}

template <typename T>
bool Read(uint64_t addr, T &value) {
    return Pread(addr, &value, sizeof(T));
}

// 写内存同样要守卫：地址写不进去时不能让游戏崩。
bool SafeWrite(uint64_t addr, const void *src, size_t n) {
    if (sigsetjmp(tls_jump, 1) != 0) return false;
    tls_armed = 1;
    memcpy(reinterpret_cast<void *>(addr), src, n);
    tls_armed = 0;
    return true;
}

std::vector<Region> ParseMaps() {
    std::vector<Region> regions;
    FILE *f = fopen("/proc/self/maps", "re");
    if (!f) return regions;
    char line[4096];
    while (fgets(line, sizeof(line), f)) {
        Region r{};
        unsigned long long s = 0, e = 0, off = 0;
        char perms[8] = {0};
        if (sscanf(line, "%llx-%llx %4s %llx", &s, &e, perms, &off) < 4) continue;
        r.start = s;
        r.end = e;
        r.offset = off;
        memcpy(r.perms, perms, 5);
        regions.push_back(r);
    }
    fclose(f);
    std::sort(regions.begin(), regions.end(),
              [](const Region &a, const Region &b) { return a.start < b.start; });
    return regions;
}

bool FindModule() {
    FILE *f = fopen("/proc/self/maps", "re");
    if (!f) return false;
    uint64_t base = ~0ull, end = 0;
    char line[4096];
    while (fgets(line, sizeof(line), f)) {
        if (!strstr(line, "libUnreal.so")) continue;
        unsigned long long s = 0, e = 0, off = 0;
        if (sscanf(line, "%llx-%llx %*s %llx", &s, &e, &off) < 3) continue;
        if (off == 0) base = std::min<uint64_t>(base, s);
        end = std::max<uint64_t>(end, e);
    }
    fclose(f);
    if (base == ~0ull || end <= base) return false;
    g_module.rw_spans.clear();
    g_module.base = base;
    g_module.size = end - base;
    uint8_t eh[64];
    if (!Pread(base, eh, sizeof(eh)) || memcmp(eh, "\x7f" "ELF", 4) != 0) return false;
    uint64_t phoff = 0;
    uint16_t phentsize = 0, phnum = 0;
    memcpy(&phoff, eh + 0x20, 8);
    memcpy(&phentsize, eh + 0x36, 2);
    memcpy(&phnum, eh + 0x38, 2);
    for (int i = 0; i < phnum; ++i) {
        uint8_t ph[56];
        if (!Pread(base + phoff + uint64_t(i) * phentsize, ph, sizeof(ph))) break;
        uint32_t type = 0, flags = 0;
        uint64_t vaddr = 0, filesz = 0, memsz = 0;
        memcpy(&type, ph + 0, 4);
        memcpy(&flags, ph + 4, 4);
        memcpy(&vaddr, ph + 16, 8);
        memcpy(&filesz, ph + 32, 8);
        memcpy(&memsz, ph + 40, 8);
        if (type != 1) continue;
        if (!(flags & 2)) continue;
        g_module.rw_spans.push_back({base + vaddr, base + vaddr + memsz});
    }
    return !g_module.rw_spans.empty();
}

bool InModule(uint64_t addr) {
    return addr >= g_module.base && addr < g_module.base + g_module.size;
}

// 注意：maps 权限串是 "r-xp"，执行位在 perms[2]。
bool InModuleText(uint64_t addr) {
    if (!InModule(addr)) return false;
    for (const auto &r : g_regions) {
        if (r.perms[0] != 'r' || r.perms[2] != 'x') continue;
        if (addr >= r.start && addr < r.end) return true;
    }
    return false;
}

bool LooksLikeObject(uint64_t obj) {
    uint64_t vtable = 0, cls = 0, cls_vtable = 0;
    if (!Read(obj, vtable) || !InModule(vtable)) return false;
    if (!Read(obj + kClassOffset, cls) || cls < 0x1000) return false;
    if (!Read(cls, cls_vtable) || !InModule(cls_vtable)) return false;
    return true;
}

// ------------------------------------------------------------ GObjects ----
// Reject unmapped candidates before dereferencing values from the data sections.
bool MappedForScan(uint64_t address, size_t bytes) {
    auto it = std::upper_bound(g_regions.begin(), g_regions.end(), address,
        [](uint64_t a, const Region &r) { return a < r.start; });
    if (it == g_regions.begin()) return false;
    --it;
    return it->perms[0] == 'r' && address < it->end && bytes <= it->end - address;
}

// RW 段在进程里会被拆成多个 mapping（.data / .bss 匿名段），按 region 逐段填充。
bool ReadSegment(uint64_t lo, uint64_t hi, std::vector<uint8_t> &buf) {
    uint64_t span = hi > lo ? hi - lo : 0;
    if (span == 0 || span > (256ull << 20)) return false;
    buf.assign(size_t(span), 0);
    bool any = false;
    for (const auto &r : g_regions) {
        uint64_t s = std::max(lo, r.start);
        uint64_t e = std::min(hi, r.end);
        if (s >= e || r.perms[0] != 'r') continue;
        if (!Pread(s, buf.data() + (s - lo), size_t(e - s))) return false;
        any = true;
    }
    return any;
}

uint64_t discoveredPool = 0;
bool FindObjectArray() {
    std::vector<uint8_t> buf;
    // FUObjectArray 可能在 .data 也可能在 .bss，两个 RW 段都要扫（外部探针实测如此）。
    for (const auto &sp : g_module.rw_spans) {
    if (!ReadSegment(sp.first, sp.second, buf)) continue;
    size_t span = buf.size();
    for (size_t off = 0; off + 48 <= span; off += 8) {
        // FNamePool begins with None and ByteProperty across supported UE builds.
        if(!discoveredPool) {
            uint32_t index, cursor;
            uint64_t block;
            memcpy(&index,buf.data()+off,4);
            memcpy(&cursor,buf.data()+off+4,4);
            memcpy(&block,buf.data()+off+8,8);
            if(index>0 && index<8192 && cursor>0 && cursor<=131072 && block>0x10000000 && !(block&4095)) {
                char tag[20];
                if(MappedForScan(block,sizeof(tag)) && Pread(block,tag,sizeof(tag)) &&
                   !memcmp(tag+2,"None",4) && !memcmp(tag+8,"ByteProperty",12))
                    discoveredPool=sp.first+off+8-g_module.base;
            }
        }
        ObjectArray a{};
        int32_t max_elements = 0, num_elements = 0, max_chunks = 0, num_chunks = 0;
        memcpy(&a.chunks, buf.data() + off + 16, 8);
        memcpy(&max_elements, buf.data() + off + 32, 4);
        memcpy(&num_elements, buf.data() + off + 36, 4);
        memcpy(&max_chunks, buf.data() + off + 40, 4);
        memcpy(&num_chunks, buf.data() + off + 44, 4);
        if (num_elements < 20000 || num_elements > 5000000) continue;
        if (max_elements < num_elements || max_elements > 8000000) continue;
        if (num_chunks < 1 || num_chunks > 64 || max_chunks < num_chunks || max_chunks > 256)
            continue;
        if (!MappedForScan(a.chunks,8)) continue;
        uint64_t chunk = 0;
        if (!Read(a.chunks,chunk) || !MappedForScan(chunk,32*24)) continue;
        a.num_elements = num_elements;
        int valid = 0;
        for (int i = 0; i < 32; ++i) {
            uint64_t obj = 0;
            if (!Read(chunk + uint64_t(i) * 24, obj) || !MappedForScan(obj,24)) continue;
            if (LooksLikeObject(obj)) ++valid;
        }
        if (valid > g_objects.valid) {
            a.valid = valid;
            a.array = sp.first + off;
            g_objects = a;
        }
    }
    }
    return g_objects.valid >= 16;
}

// 对象数量会随加载增长（进大世界后大量新类/对象），每次扫描前必须重读，
// 否则后加载的 UClass（比如 HTFadeComponent）索引超出旧上限就永远找不到。
void RefreshObjectCount() {
    if (!g_objects.array) return;
    int32_t n = 0;
    if (Read(g_objects.array + 0x24, n) && n > g_objects.num_elements && n < 8000000)
        g_objects.num_elements = n;
}

uint64_t ObjectAt(int index) {
    if (index < 0 || index >= g_objects.num_elements) return 0;
    uint64_t chunk = 0;
    if (!Read(g_objects.chunks + uint64_t(index >> 16) * 8, chunk) || chunk == 0) return 0;
    uint64_t obj = 0;
    Read(chunk + uint64_t(index & 0xFFFF) * 24, obj);
    return obj;
}

uint64_t ClassOf(uint64_t obj) {
    uint64_t cls = 0;
    Read(obj + kClassOffset, cls);
    return cls;
}

// UClass 元类：全进程唯一一个 ClassPrivate 指向自己的对象。
bool FindMetaclass() {
    for (int i = 0; i < g_objects.num_elements; ++i) {
        uint64_t obj = ObjectAt(i);
        if (!obj || !LooksLikeObject(obj)) continue;
        if (ClassOf(obj) == obj) {
            g_metaclass = obj;
            LOGI("UClass metaclass 0x%" PRIx64 " (index %d)", obj, i);
            return true;
        }
    }
    return false;
}

bool HasFloatFields(uint64_t uclass, uint32_t o1, uint32_t o2) {
    uint64_t field = 0;
    if (!Read(uclass + kPropertyLinkOffset, field)) return false;
    bool has1 = false, has2 = false;
    for (int i = 0; field && i < 600; ++i) {
        uint8_t raw[0x50] = {0};
        if (!Pread(field, raw, sizeof(raw))) break;
        uint32_t size = 0, off = 0;
        memcpy(&size, raw + kFieldSizeOffset, 4);
        memcpy(&off, raw + kFieldOffsetOffset, 4);
        if (size == 4 && off == o1) has1 = true;
        if (size == 4 && off == o2) has2 = true;
        if (has1 && has2) return true;
        uint64_t next = 0;
        memcpy(&next, raw + kFieldNextOffset, 8);
        if (next == field) break;
        field = next;
    }
    return has1 && has2;
}

bool NameOf(uint64_t obj, std::string &out);
bool FindCameraClass() {
    if (g_camera_class) return true;
    if (!g_metaclass && !FindMetaclass()) return false;
    for (int i = 0; i < g_objects.num_elements; ++i) {
        uint64_t obj = ObjectAt(i);
        if (!obj || !LooksLikeObject(obj)) continue;
        if (ClassOf(obj) != g_metaclass) continue;
        if (!HasFloatFields(obj, g_layout.fade_distance_square, g_layout.hide_distance_square)) continue;
        std::string type;
        if (!NameOf(obj,type) || type!=kSelfCheckName) continue;
        g_camera_class = obj;
        LOGI("camera class 0x%" PRIx64, obj);
        return true;
    }
    return false;
}

// --------------------------------------------------------------- FName ----
std::string EntryText(uint64_t at) {
    uint16_t header = 0;
    if (!Read(at, header)) return {};
    uint32_t len = header >> 6;
    bool wide = (header & 1) != 0;
    if (len == 0 || len > 512) return {};
    std::string s;
    if (!wide) {
        std::vector<char> tmp(len);
        if (!Pread(at + 2, tmp.data(), len)) return {};
        for (uint32_t i = 0; i < len; ++i) {
            unsigned char c = static_cast<unsigned char>(tmp[i]);
            if (c < 0x20 || c > 0x7E) return {};
            s.push_back(char(c));
        }
    } else {
        std::vector<uint16_t> tmp(len);
        if (!Pread(at + 2, tmp.data(), size_t(len) * 2)) return {};
        for (uint32_t i = 0; i < len; ++i) {
            if (tmp[i] < 0x20 || tmp[i] > 0x7E) return {};
            s.push_back(char(tmp[i]));
        }
    }
    return s;
}

std::string ResolveName(uint32_t id) {
    uint64_t block = 0;
    if ((id >> 16) >= 8192 || !Read(g_module.base + g_layout.blocks_offset + uint64_t(id >> 16) * 8, block) || !block)
        return {};
    return EntryText(block + uint64_t(id & 0xFFFF) * kNameOffsetScale);
}

bool NameOf(uint64_t obj, std::string &out) {
    uint32_t id = 0;
    if (!Read(obj + kNameOffset, id)) return false;
    out = ResolveName(id);
    return !out.empty();
}

std::string ClassNameOf(uint64_t obj) {
    uint64_t cls = ClassOf(obj);
    if (!cls) return {};
    std::string n;
    NameOf(cls, n);
    return n;
}

// 名字表自检：按已知布局逐个尝试，相机管理器类名必须能解成 "HTPlayerCameraManager"。
// 全部失配时什么都不 hook，避免在未知构建上读错表或写错偏移。
bool ValidateNameTable() {
    if (g_names_ok) return true;
    if (!g_layout_ok) {
        Layout inferred=kLayouts[0];
        inferred.tag="1.6-regional";
        inferred.blocks_offset=discoveredPool;
        for (const auto &layout : {kLayouts[0], kLayouts[1], kLayouts[2], inferred}) {
            if(!layout.blocks_offset || (discoveredPool && layout.blocks_offset!=discoveredPool)) continue;
            g_layout = layout;
            g_camera_class = 0;
            if (!FindCameraClass()) continue;
            std::string name;
            if (!NameOf(g_camera_class, name) || name != kSelfCheckName) continue;
            g_layout_ok = true;
            LOGI("layout=%s blocks=0x%" PRIx64 " camera class=0x%" PRIx64,
                 layout.tag, layout.blocks_offset, g_camera_class);
            break;
        }
        if (!g_layout_ok) {
            LOGE("name table selfcheck failed: no known layout matches");
            return false;
        }
    }
    g_names_ok = true;
    return true;
}

// ------------------------------------------------------- UClass/UFunction ----
uint64_t FindUClassByName(const char *want) {
    if (!g_metaclass) return 0;
    RefreshObjectCount();
    for (int i = 0; i < g_objects.num_elements; ++i) {
        uint64_t obj = ObjectAt(i);
        if (!obj || !LooksLikeObject(obj)) continue;
        if (ClassOf(obj) != g_metaclass) continue;
        std::string name;
        if (!NameOf(obj, name)) continue;
        if (name == want) return obj;
    }
    return 0;
}

uint64_t FindUFunction(uint64_t uclass, const char *want, uint16_t expect_parms,
                       uint16_t expect_bytes) {
    if (!uclass) return 0;
    RefreshObjectCount();
    for (int i = 0; i < g_objects.num_elements; ++i) {
        uint64_t obj = ObjectAt(i);
        if (!obj) continue;
        uint64_t outer = 0;
        if (!Read(obj + kOuterOffset, outer) || outer != uclass) continue;
        if (ClassNameOf(obj) != "Function") continue;
        std::string fname;
        if (!NameOf(obj, fname) || fname != want) continue;
        uint16_t num_parms = 0, parms_size = 0;
        if (!Read(obj + kUFunctionNumParmsOffset, num_parms)) continue;
        if (!Read(obj + kUFunctionParmsSizeOffset, parms_size)) continue;
        if (num_parms != expect_parms || parms_size != expect_bytes) {
            LOGE("%s signature mismatch: parms=%u bytes=%u", want, num_parms, parms_size);
            continue;
        }
        return obj;
    }
    return 0;
}

// exec thunk 是 UHT 生成的「解包参数 → 转调原生实现」适配层：
// thunk 内（到第一条 RET 为止）最后一次跳到模块代码段的 BL/B 就是原生实现。
uint64_t ResolveNative(uint64_t thunk) {
    if (!thunk || !InModuleText(thunk)) return 0;
    uint64_t native = 0;
    const int kScan = 160;
    for (int i = 0; i < kScan; ++i) {
        uint32_t w = 0;
        uint64_t pc = thunk + uint64_t(i) * 4;
        if (!Read(pc, w)) break;
        if (w == 0xD65F03C0) break;   // RET：thunk 到此结束
        if ((w & 0xFC000000) != 0x94000000 && (w & 0xFC000000) != 0x14000000) continue;
        int64_t imm = static_cast<int32_t>(w << 6) >> 6;
        uint64_t target = pc + uint64_t(imm << 2);
        if (target == pc) continue;
        if (target >= thunk && target < thunk + uint64_t(kScan) * 4) continue;  // thunk 内跳转
        if ((target & 3) || !InModuleText(target)) continue;
        native = target;
    }
    return native;
}

// ------------------------------------------------------------- 反虚化 ----
using MaskFn = void (*)(void *, float);
using FadeFn = void (*)(void *, float, float);

MaskFn g_orig_mask = nullptr;
FadeFn g_orig_fade = nullptr;
uint64_t g_mask_native = 0, g_fade_native = 0;
uint64_t g_mask_thunk = 0, g_fade_thunk = 0;
bool g_mask_hooked = false, g_fade_hooked = false;
std::atomic<long long> g_mask_calls{0}, g_fade_calls{0};
std::atomic<float> g_mask_last{0.0f};
std::atomic<float> g_fade_last_a{0.0f}, g_fade_last_b{0.0f};
// 诊断：历史计数仅表示入参低于阈值，不能推断角色可见性。
std::atomic<float> g_mask_min{1.0f};
std::atomic<float> g_fade_min_a{1.0f}, g_fade_min_b{1.0f};
std::atomic<long long> g_mask_fade_calls{0}, g_fade_fade_calls{0};
// UpdateFade 的入参是否强制成 1.0：0 = 原样透传（默认）；1 = 强制（仅实验用）
std::atomic<int> g_fade_mode{0};
std::atomic<int> g_mask_mode{1};

constexpr float MaskOutput(bool enabled, int mode, float input) {
    return !enabled ? input : mode == 2 ? 0.f : mode == 1 ? 1.f : input;
}
static_assert(MaskOutput(false, 2, .5f) == .5f && MaskOutput(true, 0, .5f) == .5f);
static_assert(MaskOutput(true, 1, 0.f) == 1.f && MaskOutput(true, 2, 1.f) == 0.f);

void UpdateMin(std::atomic<float> &slot, float v) {
    float cur = slot.load(std::memory_order_relaxed);
    while (v < cur && !slot.compare_exchange_weak(cur, v, std::memory_order_relaxed)) {
    }
}

void MaskDetour(void *self, float value) {
    g_mask_calls.fetch_add(1, std::memory_order_relaxed);
    g_mask_last.store(value, std::memory_order_relaxed);
    UpdateMin(g_mask_min, value);
    if (value < 0.999f) g_mask_fade_calls.fetch_add(1, std::memory_order_relaxed);
    if (g_orig_mask) g_orig_mask(self, MaskOutput(g_anti_fade.load(), g_mask_mode.load(), value));
}

void FadeDetour(void *self, float a, float b) {
    g_fade_calls.fetch_add(1, std::memory_order_relaxed);
    g_fade_last_a.store(a, std::memory_order_relaxed);
    g_fade_last_b.store(b, std::memory_order_relaxed);
    UpdateMin(g_fade_min_a, a);
    UpdateMin(g_fade_min_b, b);
    if (a < 0.999f || b < 0.999f) g_fade_fade_calls.fetch_add(1, std::memory_order_relaxed);
    if (!g_orig_fade) return;
    // 默认原样透传：把入参强制成 1.0 会让淡出瞬间跳到终点
    //（真机现象：角色「直接变透明、没有过渡」），所以只在 fade_mode=1 时才强制。
    const bool force = g_anti_fade.load() && g_fade_mode.load(std::memory_order_relaxed) == 1;
    g_orig_fade(self, force ? 1.0f : a, force ? 1.0f : b);
}

bool TryInstallAntiFade() {
    if (g_mask_hooked && g_fade_hooked) return true;
    if (!ValidateNameTable()) return false;

    if (!g_mask_hooked) {
        uint64_t cls = FindUClassByName("HTAbilityCharacter");
        uint64_t fn = FindUFunction(cls, "UpdateOpacityMaskVal", 1, 4);
        uint64_t thunk = 0;
        if (fn) Read(fn + kUFunctionFuncOffset, thunk);
        uint64_t native = ResolveNative(thunk);
        if (native) {
            g_mask_thunk = thunk;
            g_mask_native = native;
            A64HookFunction(reinterpret_cast<void *>(native), reinterpret_cast<void *>(MaskDetour),
                            reinterpret_cast<void **>(&g_orig_mask));
            g_mask_hooked = g_orig_mask != nullptr;
            LOGI("mask hook %s native=0x%" PRIx64 " thunk=0x%" PRIx64,
                 g_mask_hooked ? "ok" : "FAILED", native, thunk);
        }
    }

    if (!g_fade_hooked) {
        uint64_t cls = FindUClassByName("HTFadeComponent");
        uint64_t fn = FindUFunction(cls, "UpdateFade", 2, 8);
        uint64_t thunk = 0;
        if (fn) Read(fn + kUFunctionFuncOffset, thunk);
        uint64_t native = ResolveNative(thunk);
        if (native) {
            g_fade_thunk = thunk;
            g_fade_native = native;
            A64HookFunction(reinterpret_cast<void *>(native), reinterpret_cast<void *>(FadeDetour),
                            reinterpret_cast<void **>(&g_orig_fade));
            g_fade_hooked = g_orig_fade != nullptr;
            LOGI("fade hook %s native=0x%" PRIx64 " thunk=0x%" PRIx64,
                 g_fade_hooked ? "ok" : "FAILED", native, thunk);
        }
    }
    return g_mask_hooked && g_fade_hooked;
}

// ------------------------------------------------------------ 隐藏 UID ----
// 本构建实测（textprobe）：
//   UTextBlock::Text 属性      = +0x188，16 字节 FText = {ITextData*, 0}
//   ITextData 里的 source 串    = +0x20，UTF-16 FString，Num 含结尾 null
//   UTextBlock::SetText 原生实现 = TextBlock 虚表槽 115（+0x398）
//   显示 UID 的控件             = BPUI_RoleID_C 里的 TextBlock_RoleID
//
// 做法：inline hook 原生 SetText(this, const FText*)。
//   命中 UID 数字控件时保存原文，使用新 FText 显示指定文案，关闭时恢复原文。
constexpr uint32_t kTextBlockTextOffset = 0x188;
constexpr uint32_t kITextDataSourceStringOffset = 0x20;
constexpr uint32_t kSetTextVtableSlot = 115;
constexpr int kMaxUidWidgets = 8;
const std::u16string kUidCaption = u"已隐藏";

using SetTextFn = void (*)(void *, const void *);

SetTextFn g_orig_settext = nullptr;
uint64_t g_settext_native = 0;
uint64_t g_textblock_class = 0;
bool g_settext_hooked = false;
std::atomic<bool> g_hide_uid{false};
std::atomic<long long> g_settext_calls{0};
std::atomic<long long> g_uid_hits{0};
std::atomic<long long> g_uid_masked{0};
std::atomic<long long> g_uid_restored{0};

std::mutex g_uid_mutex;
uint64_t g_uid_widgets[kMaxUidWidgets] = {0};
int g_uid_widget_count = 0;
uint32_t g_uid_name_ids[kMaxUidWidgets] = {0};
int g_uid_name_id_count = 0;

struct SavedUid {
    uint64_t widget = 0;
    int32_t len = 0;
    std::u16string original;
};
SavedUid g_saved[kMaxUidWidgets];

bool IsUidWidgetName(uint32_t id) {
    {
        std::lock_guard<std::mutex> lock(g_uid_mutex);
        for (int i = 0; i < g_uid_name_id_count; ++i)
            if (g_uid_name_ids[i] == id) return true;
    }
    std::string name = ResolveName(id);
    if (name.empty()) return false;
    std::string lower = name;
    for (char &c : lower)
        if (c >= 'A' && c <= 'Z') c = char(c - 'A' + 'a');
    if (lower.find("roleid") == std::string::npos && lower.find("uid") == std::string::npos)
        return false;
    std::lock_guard<std::mutex> lock(g_uid_mutex);
    if (g_uid_name_id_count < kMaxUidWidgets) g_uid_name_ids[g_uid_name_id_count++] = id;
    return true;
}

void RememberUidWidget(uint64_t obj) {
    std::lock_guard<std::mutex> lock(g_uid_mutex);
    for (int i = 0; i < g_uid_widget_count; ++i)
        if (g_uid_widgets[i] == obj) return;
    if (g_uid_widget_count < kMaxUidWidgets) g_uid_widgets[g_uid_widget_count++] = obj;
}

// 读出 FText 里的 source FString；成功时返回 data 指针与长度（不含结尾 null）。
bool ReadSourceString(uint64_t ftext, uint64_t &data, int32_t &len) {
    uint64_t itd = 0;
    if (!Read(ftext, itd) || !itd) return false;
    uint64_t vtable = 0;
    if (!Read(itd, vtable) || !InModule(vtable)) return false;
    int32_t num = 0, maxv = 0;
    if (!Read(itd + kITextDataSourceStringOffset, data)) return false;
    if (!Read(itd + kITextDataSourceStringOffset + 8, num)) return false;
    if (!Read(itd + kITextDataSourceStringOffset + 12, maxv)) return false;
    if (!data || num < 1 || num > 256 || maxv < num || maxv > 4096) return false;
    len = num - 1;
    return true;
}

// 读出 FText 的 source 串内容（不限制内容形态），用于校验我们自己造的文本。
bool ReadSourceText(uint64_t ftext, std::vector<uint16_t> &out, int32_t &len) {
    uint64_t data = 0;
    if (!ReadSourceString(ftext, data, len)) return false;
    out.assign(size_t(len) + 1, 0);
    if (!Pread(data, out.data(), out.size() * 2)) return false;
    return out[size_t(len)] == 0;
}

// 读出 FText 的 source 串并判断内容：
//   1 = 纯数字（原始 UID），2 = 全是 '*'，3 = 本模块固定文案，0 = 其他 / 读不到
int ClassifySource(uint64_t ftext, std::vector<uint16_t> &buf, int32_t &len) {
    uint64_t data = 0;
    if (!ReadSourceString(ftext, data, len)) return 0;
    buf.assign(size_t(len) + 1, 0);
    if (!Pread(data, buf.data(), buf.size() * 2)) return 0;
    if (buf[size_t(len)] != 0) return 0;
    bool digits = true, stars = true;
    for (int32_t i = 0; i < len; ++i) {
        const uint16_t c = buf[size_t(i)];
        if (c < '0' || c > '9') digits = false;
        if (c != 0x2A) stars = false;
    }
    if (digits) return 1;
    if (size_t(len) == kUidCaption.size() &&
        memcmp(buf.data(), kUidCaption.data(), len * sizeof(char16_t)) == 0) return 3;
    if (stars) return 2;
    return 0;
}

void SaveOriginal(uint64_t widget, const std::vector<uint16_t> &buf, int32_t len) {
    std::lock_guard<std::mutex> lock(g_uid_mutex);
    for (int i = 0; i < g_uid_widget_count; ++i) {
        if (g_uid_widgets[i] != widget) continue;
        g_saved[i].widget = widget;
        g_saved[i].len = len;
        g_saved[i].original.assign(buf.begin(), buf.begin() + len);
    }
}

// ---- 用引擎自己的 Conv_StringToText 新建 FText ----
// 原生签名（反汇编实测）：static FText Conv_StringToText(const FString& InString)
//   x0 = FString*（把 [x0] 当 data、[x0+8] 当 num 读）
//   x8 = 16 字节 FText 的 sret 槽
// 不能原地改控件自己的 FText：它的显示串是缓存的，改 source 界面不变，
// 重新 SetText 同一个 FText 也还是旧缓存（两种都实测过）。
// 新建一个 FText 再喂给 SetText，缓存自然是新的，开/关两个方向都能生效。
struct FTextRaw {
    void *a;
    uint64_t b;
    // 关键：引擎的 FText 有非平凡析构，按 Itanium C++ ABI 走 x8 隐式返回指针。
    // 这里也必须是非平凡（给了析构但不做任何事），否则编译器会把 16 字节
    // 当成纯 POD 用 x0/x1 返回，调用约定就和引擎对不上（实测 conv 解析出来也调不通）。
    ~FTextRaw() {}
};
struct FStringRaw {
    void *data;
    int32_t num;
    int32_t max;
};
using ConvFn = FTextRaw (*)(const void *fstring);

ConvFn g_conv_fn = nullptr;
uint64_t g_conv_native = 0;
std::atomic<uint64_t> g_conv_scan{0};
std::atomic<int> g_conv_selftest{-1};   // -1 未测，0 失败，1 通过

bool BuildFText(const uint16_t *text, int32_t len, FTextRaw &out) {
    if (!g_conv_fn || !text || len <= 0 || len > 256) return false;
    std::vector<uint16_t> buf(text, text + len);
    buf.push_back(0);                          // FString 的 num 含结尾 null
    FStringRaw fs{buf.data(), int32_t(buf.size()), int32_t(buf.size())};
    out = g_conv_fn(&fs);
    if (!out.a) return false;
    // 自检：产出的必须真的是我们给的内容，否则宁可不改
    std::vector<uint16_t> got;
    int32_t got_len = 0;
    if (!ReadSourceText(reinterpret_cast<uint64_t>(&out), got, got_len)) return false;
    if (got_len != len) return false;
    for (int32_t i = 0; i < len; ++i)
        if (got[size_t(i)] != text[i]) return false;
    return true;
}

bool PushUidText(void *widget, const uint16_t *text, int32_t len) {
    FTextRaw ftext{};
    if (!BuildFText(text, len, ftext)) return false;
    if (!g_orig_settext) return false;
    g_orig_settext(widget, &ftext);
    return true;
}

bool LooksLikeTextBlock(uint64_t obj) {
    if (!obj) return false;
    uint64_t vtable = 0, cls = 0;
    if (!Read(obj, vtable) || !InModule(vtable)) return false;
    if (!Read(obj + kClassOffset, cls)) return false;
    return cls != 0 && cls == g_textblock_class;
}

void ApplyPendingUidState();

void SetTextDetour(void *self, const void *in_text) {
    g_settext_calls.fetch_add(1, std::memory_order_relaxed);
    bool replaced = false;
    if (self && in_text && g_orig_settext && g_conv_fn) {
        const uint64_t obj = reinterpret_cast<uint64_t>(self);
        uint32_t id = 0;
        if (Pread(obj + kNameOffset, &id, sizeof(id)) && IsUidWidgetName(id)) {
            g_uid_hits.fetch_add(1, std::memory_order_relaxed);
            RememberUidWidget(obj);
            std::vector<uint16_t> buf;
            int32_t len = 0;
            const int state = ClassifySource(reinterpret_cast<uint64_t>(in_text), buf, len);
            if (state == 1 && len >= 6 && g_hide_uid.load(std::memory_order_relaxed)) {
                SaveOriginal(obj, buf, len);
                const auto &text = kUidCaption;
                if (!text.empty() &&
                    PushUidText(self, reinterpret_cast<const uint16_t *>(text.data()),
                                static_cast<int32_t>(text.size()))) {
                    g_uid_masked.fetch_add(1, std::memory_order_relaxed);
                    replaced = true;   // 已经用固定文本的新 FText 喂给控件了
                }
            }
        }
    }
    if (!replaced && g_orig_settext) g_orig_settext(self, in_text);
    // 搭车：能走到这里说明我们在游戏线程上，可以安全地改别的控件。
    ApplyPendingUidState();
}

// 开关切换后的补应用：把控件换成目标内容（新建 FText，不动游戏自己的内存）。
void ApplyPendingUidState() {
    if (!g_orig_settext || !g_conv_fn) return;
    uint64_t local[kMaxUidWidgets];
    int n = 0;
    {
        std::lock_guard<std::mutex> lock(g_uid_mutex);
        n = g_uid_widget_count;
        for (int i = 0; i < n; ++i) local[i] = g_uid_widgets[i];
    }
    if (!n) return;
    const bool hide = g_hide_uid.load(std::memory_order_relaxed);
    for (int i = 0; i < n; ++i) {
        const uint64_t obj = local[i];
        uint32_t id=0;
        if (!LooksLikeTextBlock(obj) || !Read(obj+kNameOffset,id) || !IsUidWidgetName(id)) continue;
        std::vector<uint16_t> buf;
        int32_t len = 0;
        const int state = ClassifySource(obj + kTextBlockTextOffset, buf, len);
        if (!hide && state == 3) {
            std::u16string original;
            {
                std::lock_guard<std::mutex> lock(g_uid_mutex);
                if (g_saved[i].widget == obj) original = g_saved[i].original;
            }
            if (!original.empty() && PushUidText(reinterpret_cast<void *>(obj),
                    reinterpret_cast<const uint16_t *>(original.data()), int32_t(original.size()))) {
                g_uid_restored.fetch_add(1, std::memory_order_relaxed);
                std::lock_guard<std::mutex> lock(g_uid_mutex);
                if (g_saved[i].widget == obj) g_saved[i] = {};
            }
            continue;
        }
        if (state == 0) continue;
        if (hide && state == 1) SaveOriginal(obj, buf, len);
        if (!hide || state != 1 || len < 6) continue;
        const auto &text = kUidCaption;
        if (text.empty()) continue;
        if (PushUidText(reinterpret_cast<void *>(obj),
                        reinterpret_cast<const uint16_t *>(text.data()),
                        static_cast<int32_t>(text.size())))
            g_uid_masked.fetch_add(1, std::memory_order_relaxed);
    }
}

// 在 Conv_StringToText 的 exec thunk 里找原生实现：
// 找「先给 x8 赋栈地址（16 字节 FText 走 sret），紧接着 BL」的那一条，
// 并要求目标函数开头就是 LDR w9,[x0,#8]; LDR x0,[x0]（把 x0 当 FString 读）。
uint64_t ResolveConvStringToText() {
    uint64_t cls = FindUClassByName("KismetTextLibrary");
    uint64_t fn = FindUFunction(cls, "Conv_StringToText", 2, 32);
    if (!fn) return 0;
    uint64_t thunk = 0;
    if (!Read(fn + kUFunctionFuncOffset, thunk) || !InModuleText(thunk)) return 0;
    for (int i = 2; i < 240; ++i) {
        uint32_t w = 0;
        const uint64_t pc = thunk + uint64_t(i) * 4;
        if (!Read(pc, w)) break;
        if (w == 0xD65F03C0) break;                       // 第一条 RET
        if ((w & 0xFC000000) != 0x94000000) continue;      // 只要 BL
        uint32_t prev = 0;
        if (!Read(pc - 4, prev)) continue;
        if ((prev & 0xFFC003FF) != 0x910003E8) continue;   // ADD x8, sp, #imm
        int64_t imm = static_cast<int32_t>(w << 6) >> 6;
        const uint64_t target = pc + uint64_t(imm << 2);
        if (!InModuleText(target)) continue;
        uint32_t sig[2] = {0};
        if (!Pread(target, sig, sizeof(sig))) continue;
        if (sig[0] == 0xB9400809 && sig[1] == 0xF9400000) return target;
    }
    return 0;
}

bool SelfTestConv() {
    const uint16_t probe[] = {0x2A, 0x2A, 0x2A, 0x2A, 0x2A, 0x2A, 0x2A, 0x2A};
    FTextRaw out;
    out.a = nullptr;
    out.b = 0;
    return BuildFText(probe, 8, out);
}

bool ensureTextConversion() {
    if (!g_conv_native) {
        if (g_conv_selftest.load() == 0) return false;   // 已经失败过，不再重试
        if (!g_conv_scan.load()) g_conv_scan = ResolveConvStringToText();
        const uint64_t found = g_conv_scan.load();
        if (!found) return false;
        g_conv_fn = reinterpret_cast<ConvFn>(found);
        const bool ok = SelfTestConv();
        g_conv_selftest = ok ? 1 : 0;
        if (!ok) {
            LOGE("conv self-test failed at 0x%" PRIx64, found);
            g_conv_fn = nullptr;
            return false;
        }
        g_conv_native = found;
        LOGI("conv native=0x%" PRIx64 " (module+0x%" PRIx64 ")", found, found - g_module.base);
    }
    return true;
}

bool TryInstallUid() {
    if (g_settext_hooked && g_conv_native) return true;
    if (!ValidateNameTable()) return false;
    if (!g_textblock_class) g_textblock_class = FindUClassByName("TextBlock");
    if (!g_textblock_class) return false;

    // Confirm the SetText virtual slot in this build before touching the widget.
    uint64_t setter=FindUFunction(g_textblock_class,"SetText",1,16), thunk=0;
    if(!setter || !Read(setter+kUFunctionFuncOffset,thunk) || !InModuleText(thunk)) return false;
    bool validSlot=false;
    for(int i=0;i<96;++i) {
        uint32_t op=0;
        if(!Read(thunk+4*i,op) || op==0xd65f03c0) break;
        if((op&0xfffffc00u)==(0xf9400000u|(kSetTextVtableSlot<<10))) {validSlot=true;break;}
    }
    if(!validSlot) return false;
    // 先解决「怎么造 FText」：没有它就不装 hook（宁可不改，也不要改坏）。
    if (!ensureTextConversion()) return false;

    RefreshObjectCount();
    uint64_t vtable = 0;
    for (int i = 0; i < g_objects.num_elements; ++i) {
        uint64_t obj = ObjectAt(i);
        if (!obj || !LooksLikeObject(obj)) continue;
        if (ClassOf(obj) != g_textblock_class) continue;
        if (!vtable) {
            uint64_t v = 0;
            if (Read(obj, v) && InModule(v)) vtable = v;
        }
        uint32_t id = 0;
        if (Read(obj + kNameOffset, id) && IsUidWidgetName(id)) RememberUidWidget(obj);
    }
    if (!vtable) return false;

    uint64_t native = 0;
    if (!Read(vtable + uint64_t(kSetTextVtableSlot) * 8, native)) return false;
    if (!InModuleText(native)) {
        LOGE("SetText slot %u not in text: 0x%" PRIx64, kSetTextVtableSlot, native);
        return false;
    }
    A64HookFunction(reinterpret_cast<void *>(native), reinterpret_cast<void *>(SetTextDetour),
                    reinterpret_cast<void **>(&g_orig_settext));
    g_settext_native = native;
    g_settext_hooked = g_orig_settext != nullptr;
    LOGI("settext hook %s native=0x%" PRIx64 " (module+0x%" PRIx64 ") widgets=%d",
         g_settext_hooked ? "ok" : "FAILED", native, native - g_module.base, g_uid_widget_count);
    return g_settext_hooked;
}

// ---------------------------------------------------------------- 配置 ----
std::string ReadConfigFile(const char *name) {
    char path[512];
    snprintf(path, sizeof(path), "%s%s", kConfigDir, name);
    FILE *f = fopen(path, "re");
    if (!f) return {};
    char buffer[512] = {0};
    size_t n = fread(buffer, 1, sizeof(buffer) - 1, f);
    fclose(f);
    std::string s(buffer, n);
    while (!s.empty() && (s.back() == 10 || s.back() == 13 || s.back() == ' ')) s.pop_back();
    return s;
}

bool FileExists(const char *name) {
    char path[512];
    snprintf(path, sizeof(path), "%s%s", kConfigDir, name);
    return access(path, F_OK) == 0;
}

// 相机字段偏移随游戏版本变化，先验证反射属性名/偏移再操作实例。
uint32_t DistanceOffset(int i) {
    switch (i) {
        case 0: return g_layout.fade_distance_square;
        case 1: return g_layout.hide_distance_square;
        case 2: return g_layout.normal_fade_distance;
        default: return g_layout.normal_hide_distance;
    }
}
struct CameraState {
    uint64_t obj=0, owner=0, curve=0;
    int index=-1, curveIndex=-1;
    float original[4]{};
} camera;
bool cameraApplied=false;
int cameraRestores=0;
bool CameraFields() {
    uint64_t field=0;
    if (!Read(g_camera_class+0x70,field)) return false;
    unsigned found=0;
    for(int n=0;field && n<600;++n) {
        uint32_t off=0,sz=0,id=0;
        if(!Read(field+0x44,off)||!Read(field+0x30,sz)||!Read(field+32,id)) break;
        if(off==g_layout.fade_distance_square && sz==4 && ResolveName(id)=="PlayerFadeDistanceSquare") found|=1;
        if(off==g_layout.hide_distance_square && sz==4 && ResolveName(id)=="PlayerHideDistanceSquare") found|=2;
        if(off==g_layout.pitch_fade_curve && sz==8 && ResolveName(id)=="PlayerPitchFadeCurve") found|=4;
        if(off==g_layout.normal_camera_settings && sz==0x558 && ResolveName(id)=="NormalCameraSettings") found|=8;
        if(found==15) return true;
        if(!Read(field+24,field)) break;
    }
    return false;
}
bool LiveCamera(const CameraState& c) {
    uint64_t pc=0,back=0;
    int idx=-1;
    uint32_t flags=0;
    return c.obj && ObjectAt(c.index)==c.obj && Read(c.obj+12,idx) && idx==c.index &&
        Read(c.obj+8,flags) && !(flags & (0x10|0x20|0x8000|0x10000)) &&
        Read(c.obj+0x2c8,pc) && pc && pc==c.owner &&
        Read(pc+0x380,back) && back==c.obj;
}
bool CaptureCamera() {
    static int cursor=0;
    RefreshObjectCount();
    struct ClassCheck { uint64_t cls; bool match; } cache[256]{};
    // Bound discovery work during startup and map changes.
    for(int n=0;n<32768;++n) {
        if(cursor>=g_objects.num_elements) {cursor=0;break;}
        CameraState c;
        c.index=cursor++;
        c.obj=ObjectAt(c.index);
        if(!c.obj) continue;
        uint64_t cls=ClassOf(c.obj);
        if(!cls) continue;
        auto &entry=cache[(cls>>4)&255];
        if(entry.cls!=cls) {
            entry.cls=cls;
            uint64_t base=cls;
            for(int k=0;base && base!=g_camera_class && k<12;++k)
                if(!Read(base+0x40,base)) {base=0;break;}
            entry.match=base==g_camera_class;
        }
        if(!entry.match || !Read(c.obj+0x2c8,c.owner) || !c.owner || !LiveCamera(c)) continue;
        if(!CameraFields()) continue;
        if(!Read(c.obj+g_layout.pitch_fade_curve,c.curve)) continue;
        if(c.curve && (!Read(c.curve+12,c.curveIndex)||ObjectAt(c.curveIndex)!=c.curve)) continue;
        for(int i=0;i<4;++i) {
            if(!Read(c.obj+DistanceOffset(i),c.original[i]) ||
                !(c.original[i]>=0 && c.original[i]<=10000000.f)) return false;
        }
        // A new world publishes the manager before its normal settings are populated.
        // Revisit the instance once initialization finishes, never save placeholder zeros.
        if(!c.curve || c.original[0]<=0 || c.original[1]<=0 ||
           c.original[2]<=0 || c.original[3]<=0) {
            cursor=c.index;
            return false;
        }
        if(!LiveCamera(c)) continue;
        cursor=c.index;
        camera=c;
        return true;
    }
    return false;
}
void UpdateCamera() {
    if(!g_names_ok) return;
    if(!LiveCamera(camera)) {camera={};cameraApplied=false;}
    bool on=g_anti_fade.load();
    if(!camera.obj && (!on || !CaptureCamera())) return;
    bool ok=true;
    for(int i=0;i<4;++i) {
        float v=0, desired=on?0.f:camera.original[i];
        auto a=camera.obj+DistanceOffset(i);
        if(!Read(a,v) || (v!=desired && (on || v==0) && !SafeWrite(a,&desired,4))) ok=false;
    }
    uint64_t current=0,desired=on?0:camera.curve;
    if(!Read(camera.obj+g_layout.pitch_fade_curve,current)) ok=false;
    else if(current!=desired && (on || !current)) {
        if((desired && ObjectAt(camera.curveIndex)!=desired) ||
           !SafeWrite(camera.obj+g_layout.pitch_fade_curve,&desired,8)) ok=false;
    }
    cameraApplied=on && ok;
    if(!on && ok) {camera={};++cameraRestores;}
}

void LoadConfig() {
    const auto mask = ReadConfigFile("mask_mode");
    g_mask_mode = mask.empty() || mask == "1" ? 1 : mask == "2" ? 2 : 0;
    g_anti_fade = ReadConfigFile("anti_fade") == "1";
    g_hide_uid = ReadConfigFile("uid_on") == "1";
    const std::string mode = ReadConfigFile("fade_mode");
    g_fade_mode = mode == "1" ? 1 : 0;
    g_diagnose = FileExists("diagnose");
}

#include "nte_settings_menu.h"

void WriteStatus(const char *state) {
    char path[512];
    snprintf(path, sizeof(path), "%sstatus.txt", kConfigDir);
    FILE *f = fopen(path, "we");
    if (!f) return;
    fprintf(f,
            "state=%s\npid=%d\nobjects=%d\nstage=%d\nnames_ok=%d\nlayout=%s\n"
            "camera_class=0x%" PRIx64 "\nanti_fade=%d\ndiagnose=%d\n",
            state, getpid(), g_objects.num_elements, g_stage.load(), int(g_names_ok),
            g_layout_ok ? g_layout.tag : "none", g_camera_class,
            int(g_anti_fade), int(g_diagnose));
    fprintf(f,
            "camera_original=%.1f,%.1f,%.1f,%.1f\ncamera_active=%d\ncamera_addr=%lx\ncamera_restores=%d\nmask_mode=%d\nmask_hooked=%d\nmask_native=0x%" PRIx64 "\nmask_thunk=0x%" PRIx64 "\n"
            "mask_calls=%lld\nmask_last=%.4f\nmask_min=%.4f\nmask_fade_calls=%lld\n",
            camera.original[0],camera.original[1],camera.original[2],camera.original[3],
            int(cameraApplied), camera.obj, cameraRestores, g_mask_mode.load(), int(g_mask_hooked), g_mask_native, g_mask_thunk, g_mask_calls.load(),
            double(g_mask_last.load()), double(g_mask_min.load()), g_mask_fade_calls.load());
    fprintf(f,
            "fade_hooked=%d\nfade_native=0x%" PRIx64 "\nfade_thunk=0x%" PRIx64 "\n"
            "fade_calls=%lld\nfade_last=%.4f,%.4f\nfade_min=%.4f,%.4f\nfade_fade_calls=%lld\n",
            int(g_fade_hooked), g_fade_native, g_fade_thunk, g_fade_calls.load(),
            double(g_fade_last_a.load()), double(g_fade_last_b.load()),
            double(g_fade_min_a.load()), double(g_fade_min_b.load()), g_fade_fade_calls.load());
    fprintf(f,
            "hide_uid=%d\nsettext_hooked=%d\nsettext_native=0x%" PRIx64 "\n"
            "settext_calls=%lld\nuid_widgets=%d\nuid_hits=%lld\nuid_masked=%lld\nuid_restored=%lld\n",
            int(g_hide_uid.load()), int(g_settext_hooked), g_settext_native,
            g_settext_calls.load(), g_uid_widget_count, g_uid_hits.load(), g_uid_masked.load(),
            g_uid_restored.load());
    fprintf(f,
            "uid_text_len=%d\nfade_mode=%d\nconv_scan=0x%" PRIx64 "\nconv_selftest=%d\n"
            "conv_native=0x%" PRIx64 "\nfps_target=%d\nfps_data=0x%" PRIx64 "\nfps_last=%.1f\n",
            int(kUidCaption.size()), g_fade_mode.load(), g_conv_scan.load(),
            g_conv_selftest.load(), g_conv_native,
            SettingsMenu::requested(), g_fps_data, double(g_fps_last));
    SettingsMenu::status(f);
    fclose(f);
}

// ---------------------------------------------------------------- 帧率 ----
// Resolve the pair UEngine::GetMaxFPS / SetMaxFPS from their common UE implementation.
// Only accept the matching adjacent variable and data slots. No calls to the engine.
inline uint32_t U32(const uint8_t *p) { uint32_t v; memcpy(&v, p, 4); return v; }
inline bool IsAdrp(uint32_t i) { return (i & 0x9f000000u) == 0x90000000u; }
inline bool IsAddImm(uint32_t i) { return (i & 0xff800000u) == 0x91000000u; }
inline bool IsLdrImm64(uint32_t i) { return (i & 0xffc00000u) == 0xf9400000u; }
inline bool IsBlr(uint32_t i, uint32_t rt) {
    return (i & 0xfffffc1fu) == 0xd63f0000u && ((i >> 5) & 0x1f) == rt;
}
bool InWritable(uint64_t a) {
    for (const auto &sp : g_module.rw_spans) if (a >= sp.first && a < sp.second) return true;
    return false;
}
inline uint64_t AdrpTarget(uint32_t insn, uint64_t pc) {
    int64_t imm = int64_t((((insn >> 5) & 0x7ffffu) << 2) | ((insn >> 29) & 3u));
    if (imm & (1 << 20)) imm -= (1 << 21);
    return (pc & ~uint64_t(0xfff)) + uint64_t(imm) * 0x1000;
}

uint64_t fpsSlot=0;
float fpsSaved[2]{};
int lastTarget=0;
bool fpsBinding(uint64_t slot, uint64_t &data) {
    uint64_t var=0,vt=0;
    float v[2]{};
    return InWritable(slot) && Read(slot-8,var) && var && Read(var,vt) && InModule(vt) &&
        Read(slot,data) && data==var+0x50 && !(data&3) &&
        Pread(data,v,sizeof(v)) && v[0]>=0 && v[0]<=1000 && v[1]>=0 && v[1]<=1000;
}
uint64_t fpsPair(const uint32_t *op,uint64_t pc) {
    if (op[0]!=0xa9be7bfd || op[1]!=0xf9000bf3 || op[2]!=0x910003fd ||
        (op[3]&0x9f00001f)!=0x90000008 || (op[4]&0xffc003ff)!=0xf9400113 ||
        op[8]!=0xbc687a60 || op[11]!=0xd65f03c0 || op[15]!=op[8] ||
        op[18]!=op[11] || op[19]!=0xd10143ff || (op[26]&0x9f00001f)!=0x90000009 ||
        (op[30]&0xffc003ff)!=0xf9400133 || op[31]!=0xf9400268 || op[34]!=0xd63f0100) return 0;
    uint64_t data=AdrpTarget(op[3],pc+12)+((op[4]>>10)&4095)*8;
    uint64_t var=AdrpTarget(op[26],pc+104)+((op[30]>>10)&4095)*8;
    return var+8==data ? data : 0;
}
bool ResolveMaxFps() {
    uint64_t data=0;
    g_regions=ParseMaps();
    auto accept=[&](uint64_t slot) {
        if(!slot || !fpsBinding(slot,data)) return false;
        fpsSlot=slot;
        g_fps_data=data;
        LOGI("GetMaxFPS verified +0x%lx",slot-g_module.base);
        return true;
    };
    for(uint64_t off : {0x61278acULL,0x6125988ULL,0x5f7ab60ULL}) {
        uint32_t words[36];
        const auto pc=g_module.base+off;
        if(InModuleText(pc) && Pread(pc,words,sizeof(words)) && accept(fpsPair(words,pc))) return true;
    }
    // Other packages may move the getter. Never select an ambiguous pair.
    std::vector<uint32_t> buf(262144+36);
    uint64_t candidate=0;
    for(const auto &r:g_regions) {
        if(r.perms[0]!='r' || r.perms[2]!='x' || !InModule(r.start)) continue;
        for(auto a=r.start;a+144<=r.end;a+=1048576) {
            const size_t len=std::min<size_t>(r.end-a,buf.size()*4);
            if(!Pread(a,buf.data(),len)) continue;
            for(size_t i=0;i+36<=len/4;++i) {
                if(buf[i]!=0xa9be7bfd) continue;
                auto slot=fpsPair(&buf[i],a+i*4);
                if(!slot || !fpsBinding(slot,data)) continue;
                if(candidate && candidate!=slot) return false;
                candidate=slot;
            }
        }
    }
    return accept(candidate);
}
bool ApplyMaxFps(int target) {
    uint64_t data=0;
    if(!fpsBinding(fpsSlot,data) || data!=g_fps_data) {
        g_fps_data=fpsSlot=0;
        g_fps_tries=0;
        lastTarget=0;
        return false;
    }
    for(int i=0;i<2;++i) {
        float cur=0;
        if(!Read(data+i*4,cur)) return false;
        if(!lastTarget || cur!=FrameOptions::Limit(lastTarget,0)) fpsSaved[i]=cur;
        float want=FrameOptions::Limit(target,fpsSaved[i]);
        if(cur!=want && !SafeWrite(data+4*i,&want,4)) return false;
    }
    lastTarget=target;
    float now[2]{};
    if(!Pread(data,now,sizeof(now)) || (target && (now[0]!=FrameOptions::Limit(target,0) || now[1]!=FrameOptions::Limit(target,0))))return false;
    g_fps_last=now[0];
    return true;
}

// ---------------------------------------------------------------- 线程 ----
void *Worker(void *) {
    int tick = 0;
    while (g_running) {
        if (!g_module.base) {
            g_regions = ParseMaps();
            g_stage = 0;
            if (!FindModule()) {
                sleep(2);
                continue;
            }
            g_stage = 1;
            LOGI("libUnreal base=0x%" PRIx64, g_module.base);
        }
        if (!g_objects.num_elements) {
            g_regions = ParseMaps();
            g_stage = 1;
            if (!FindObjectArray()) {
                sleep(2);
                continue;
            }
            LOGI("FUObjectArray found: %d objects", g_objects.num_elements);
        }
        LoadConfig();

        // 帧率：解析一次 cvar，之后每秒回写一次（机型档案/菜单档位随时可能改回去）。
        if(tick%10==0 && !SettingsMenu::installed && !SettingsMenu::unsupported) {
            RefreshObjectCount();
            SettingsMenu::install();
        }
        SettingsMenu::updateState();
        const int targetFps = SettingsMenu::requested();
        if (targetFps && !g_fps_data && tick%10==0 && g_fps_tries.load()<10) {
            g_fps_tries++;
            ResolveMaxFps();
        }
        if(g_fps_data && (targetFps || lastTarget)) ApplyMaxFps(targetFps);
        g_stage = 2;
        if((g_anti_fade || g_hide_uid) && !g_names_ok) RefreshObjectCount();
        const bool fade_ok = !g_anti_fade || (tick%10==0 ? TryInstallAntiFade() : g_mask_hooked && g_fade_hooked);
        const bool uid_ok = !g_hide_uid || (tick%10==0 ? TryInstallUid() : g_settext_hooked);
        if (fade_ok && uid_ok) {
            g_stage = 3;
        } else if (tick % 20 == 0) {
            LOGI("hooks not ready yet (fade=%d uid=%d)", int(fade_ok), int(uid_ok));
        }

        UpdateCamera();
        if (tick++ % 5 == 0) WriteStatus(g_diagnose ? "diagnose" : "running");
        usleep(300 * 1000);
    }
    return nullptr;
}

}  // namespace

extern "C" __attribute__((visibility("default"))) int ntehook_start() {
    {
        char bootPath[512];
        snprintf(bootPath, sizeof(bootPath), "%sboot.txt", kConfigDir);
        FILE *b = fopen(bootPath, "we");
        if (b) {
            fprintf(b, "pid=%d\n", getpid());
            fclose(b);
        }
    }
    g_mem = open("/proc/self/mem", O_RDWR | O_CLOEXEC);
    g_mem_writable = g_mem >= 0;
    if (g_mem < 0) g_mem = open("/proc/self/mem", O_RDONLY | O_CLOEXEC);
    LOGI("mem fd=%d writable=%d", g_mem, int(g_mem_writable));
    struct sigaction sa {};
    sa.sa_handler = SegvHandler;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = SA_NODEFER;
    sigaction(SIGSEGV, &sa, nullptr);
    sigaction(SIGBUS, &sa, nullptr);
    g_regions = ParseMaps();
    pthread_t thread;
    if (pthread_create(&thread, nullptr, Worker, nullptr) != 0) return -3;
    pthread_detach(thread);
    return 0;
}

extern "C" __attribute__((visibility("default"))) void ntehook_stop() { g_running = false; }

extern "C" JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_NteNative_start(JNIEnv *env, jclass, jstring packageName) {
    if (!packageName) return -10;
    const char *pkg = env->GetStringUTFChars(packageName, nullptr);
    if (!pkg) return -10;
    const int n = snprintf(kConfigDir, sizeof(kConfigDir), "/sdcard/Android/data/%s/files/ntegfx_hook/", pkg);
    const bool valid = *pkg && !strchr(pkg, '/') && !strstr(pkg, "..");
    env->ReleaseStringUTFChars(packageName, pkg);
    if (!valid || n <= 0 || n >= int(sizeof(kConfigDir))) return -10;
    return ntehook_start();
}

extern "C" JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_NteNative_setMaxFps(JNIEnv *, jclass, jint fps) {
    int v = int(fps);
    if (v < 30) v = 0;
    if (v > 240) v = 240;
    g_target_fps = v;
}

extern "C" JNIEXPORT void JNICALL
Java_com_yunxi_ntegfx_xposed_NteNative_stop(JNIEnv *, jclass) {
    ntehook_stop();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_NteNative_menuFrameRate(JNIEnv *, jclass) {
    return SettingsMenu::enabled && !g_target_fps ? SettingsMenu::selected.load() : 0;
}
