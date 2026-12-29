// 鸣潮（com.kurogame.mingchao 3.8.1 / arm64-v8a）大世界右下角特征码隐藏载荷。
//
// 生效链路（与 UID逻辑.md 记录的 C# IL 一致）：
//   CSharpScript.Game.Module.UidShow.UidView.OnStart
//     -> UUIText::SetText(FriendMyUid)            <- 本载荷在此处取得控件实例
// 载荷只把该 UUIText 自身的 bIsUIActiveSelf 置为 false；
// 视图根节点、第 1 个 UUIItem、好友页 / 商店 / 照片水印共用的文本键都不改动。
//
// 控件身份不写死地址：每次通过 UObjectBaseUtility::GetPathName 取外层链，
// 只接受包含匹配串（默认 UiView_UID_Prefab）的 UUIText，因此其他界面的同名文本不受影响。
// 关闭开关时仅恢复本载荷写过的实例；游戏自己重新写入的状态视为接管并放弃恢复。
//
// 取样（GetPathName）只在文本写入入口执行，且总量受 kMaxLookups 约束；
// Clear / BeginDestroy 这类销毁链路入口**不挂钩**（本版本这两个函数分别只有 8 字节与 4 字节，
// 内联挂钩会覆写相邻函数），视图失效改由 UWorld 指针变化兜底。

#include <jni.h>
#include <android/log.h>
#include <ctype.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <atomic>
#include <sys/uio.h>

#include "And64InlineHook.hpp"

#define TAG "NteGfxUid"

namespace {

// ---------------------------------------------------------------- FString ----

// Android 版 TCHAR 为 char16_t（UUIText::SetText 内部走 TArray<char16_t>），
// FString = { char16_t* Data; int32 Num; int32 Max; }。
struct FStringView {
    char16_t *data;
    int32_t num;
    int32_t max;
};

// 让 clang 走 x8 间接返回，与 libUE4.so 中非平凡 16 字节返回值的调用约定一致。
struct PathString {
    char16_t *data;
    int32_t num;
    int32_t max;
    PathString() : data(nullptr), num(0), max(0) {}
    PathString(const PathString &other)
            : data(other.data), num(other.num), max(other.max) {}
};

// -------------------------------------------------------------- 目标符号 ----

struct Symbols {
    void *setText = nullptr;          // UUIText::SetText(const FString&, bool)     0x444 字节
    void *setTextKey = nullptr;       // UUIText::SetTextKey(const FString&)       0x74 字节
    void *showTextNew = nullptr;      // UUIText::ShowTextNew(const FString&)      0x2c 字节 ← 实际入口
    void *setUIActive = nullptr;      // UUIItem::SetUIActive(bool)               0x64 字节
    void *isUIActiveSelf = nullptr;   // UUIItemWrapperFriendUtil::UUIItem_IsUIActiveSelf
    void *worldTick = nullptr;        // UWorld::Tick(ELevelTick, float)          0x1260 字节
    void *execSetText = nullptr;      // UUIText::execSetText   ← C# 反射调用入口  0x108 字节
    void *execShowTextNew = nullptr;  // UUIText::execShowTextNew                  0xbc 字节
    void *execShowText = nullptr;     // UUIText::execShowText                     0x150 字节
    void *localSetTextKey = nullptr;  // LGUILocalizationBase::SetTextKey(const FString&) 0x74 字节
    void *addIntArgs = nullptr;       // UUIText::AddIntArgs(int)                   0x98 字节
    void *addStringArgs = nullptr;    // UUIText::AddStringArgs(FString)            0xa0 字节
    void *addStringArgsBase = nullptr; // LGUILocalizationBase::AddStringArgs        0xe4 字节
    void *addStringArgsThunk = nullptr; // _ZThn1976_ 基类子对象入口                  0xa0 字节
    void *setTextKeyId = nullptr;     // UUIText::SetTextKey(FString, int)          0xb0 字节
    void *setTextKeyIdBase = nullptr; // LGUILocalizationBase::SetTextKey(FString,int) 0x2c 字节
    void *positionInScreen = nullptr;  // UUIItemWrapperFriendUtil::UUIItem_GetPositionInScreen
    void *getText = nullptr;          // UUITextWrapperFriendUtil::UUIText_GetText   0x70 字节
    void *getPathName = nullptr;      // UObjectBaseUtility::GetPathName(const UObject*) const
};

// 挂钩长度约束（关键）：And64InlineHook 会在函数首部改写至少 4 条指令（16 字节），
// 因此**不能**挂钩相邻符号间距小于 16 字节的函数——那会覆盖紧邻的下一个函数。
// 实测本版本里 UUIText::Clear 只有 8 字节（尾跳存根）、UUIText::BeginDestroy 只有 4 字节（单个 ret），
// 早前版本同时挂钩这两者，进入大世界的转场阶段即 SIGSEGV。两者现已全部移除。
constexpr struct {
    const char *name;
    size_t offset;
    uintptr_t rva;
    bool optional;
} kSymbols[] = {
    {"_ZN7UUIText7SetTextERK7FStringb", offsetof(Symbols, setText), 0xa224a60, true},
    {"_ZN7UUIText10SetTextKeyERK7FString", offsetof(Symbols, setTextKey), 0xa2279f0, true},
    {"_ZN7UUIText11ShowTextNewERK7FString", offsetof(Symbols, showTextNew), 0xa2286e8, true},
    {"_ZN7UUIItem11SetUIActiveEb", offsetof(Symbols, setUIActive), 0xa1f48a0, false},
    {"_ZN24UUIItemWrapperFriendUtil22UUIItem_IsUIActiveSelfEP7UUIItem",
     offsetof(Symbols, isUIActiveSelf), 0xbab4130, false},
    // 不能用 FEngineLoop::Tick：既有载荷已在该函数首部写入跳转，二次改写会破坏双方。
    {"_ZN6UWorld4TickE10ELevelTickf", offsetof(Symbols, worldTick), 0xf22c19c, false},
    {"_ZN7UUIText11execSetTextEP7UObjectR6FFramePv", offsetof(Symbols, execSetText), 0xa43b4a8,
     true},
    {"_ZN7UUIText15execShowTextNewEP7UObjectR6FFramePv", offsetof(Symbols, execShowTextNew),
     0xa439cf8, true},
    {"_ZN7UUIText12execShowTextEP7UObjectR6FFramePv", offsetof(Symbols, execShowText), 0xa439db4,
     true},
    // C# 的 LguiUtil.SetLocalText 直接调用本地化基类，绕过 UUIText 自身的 thunk，
    // 这是 UidView 填充 "FriendMyUid" 的真实入口。
    {"_ZN20LGUILocalizationBase10SetTextKeyERK7FString",
     offsetof(Symbols, localSetTextKey), 0xa227a64, true},
    // 玩家 UID 是作为单个整数参数注入的，这是与文案语言无关的身份特征。
    {"_ZN7UUIText10AddIntArgsEi", offsetof(Symbols, addIntArgs), 0xa227b50, true},
    // 玩家 UID 实际是通过字符串参数注入（PlayerId.ToString()），纯数字参数即身份特征。
    {"_ZN7UUIText13AddStringArgsE7FString", offsetof(Symbols, addStringArgs), 0xa227ee0, true},
    {"_ZN20LGUILocalizationBase13AddStringArgsE7FString", offsetof(Symbols, addStringArgsBase),
     0xa227f80, true},
    {"_ZThn1976_N7UUIText13AddStringArgsE7FString", offsetof(Symbols, addStringArgsThunk),
     0xa228064, true},
    {"_ZN7UUIText10SetTextKeyE7FStringi", offsetof(Symbols, setTextKeyId), 0xa227864, true},
    {"_ZN20LGUILocalizationBase10SetTextKeyE7FStringi", offsetof(Symbols, setTextKeyIdBase),
     0xa227914, true},
    // 位置判据：右下角水印在屏幕上的坐标是可读且与语言无关的身份特征。
    {"_ZN24UUIItemWrapperFriendUtil27UUIItem_GetPositionInScreenEP7UUIItemb",
     offsetof(Symbols, positionInScreen), 0xbab4460, true},
    // 只读接口：用于在运行期确认控件当前显示的文本特征（例如是否以数字结尾）。
    {"_ZN24UUITextWrapperFriendUtil15UUIText_GetTextEP7UUIText", offsetof(Symbols, getText),
     0xbab8418, true},
    {"_ZNK18UObjectBaseUtility11GetPathNameEPK7UObject", offsetof(Symbols, getPathName),
     0xce7e514, false},
};

Symbols g_sym;
void *g_ue_handle = nullptr;
uintptr_t g_ue_base = 0;

// ----------------------------------------------------------------- 日志 ----

constexpr int kMaxPathRecords = 1200;

int g_log_fd = -1;
pthread_mutex_t g_log_mutex = PTHREAD_MUTEX_INITIALIZER;
std::atomic<int> g_path_records{0};
std::atomic<int> g_lookups{0};
std::atomic<long> g_set_text_calls{0};
std::atomic<long> g_match_events{0};
std::atomic<long> g_exec_calls{0};
std::atomic<long> g_local_key_calls{0};
std::atomic<int> g_key_logs{0};
std::atomic<uintptr_t> g_world{0};
std::atomic<int> g_world_aki{0};   // 当前世界是否为大世界（AkiWorld_WP）
int g_scan_tick = 0;
int g_tick_track = 0;
int g_repair_tick = 0;
int g_repair_cursor = 0;
std::atomic<int> g_dump_logs{0};

constexpr int kMaxKeyLogs = 200;
constexpr int kMaxBigIntLogs = 80;
std::atomic<int> g_big_int_logs{0};
std::atomic<int> g_uidarg_logs{0};
std::atomic<long> g_string_arg_calls{0};
std::atomic<int> g_track_logs{0};
std::atomic<int> g_track_lookups{0};

// 取路径会遍历 Outer 链；场景卸载期间对象可能已处于半销毁状态，
// 因此只在文本写入入口取样，并且有总量上限，避免长会话里无限遍历。
// 取样预算：每次 GetPathName 都要拼一条 512 字节的字符串，所以必须封顶，避免拖慢游戏线程。
// 战斗场景一次会话文本写入可达 2 万次，若从头累计，1500 会在加载阶段就耗尽、水印随后没机会入槽；
// 因此预算在"刚进入大世界"时重置一次——水印正是在那一刻写入的。
constexpr int kMaxLookups = 1500;

// 加载界面（Splash / LaunchScene）的文本是纯噪声，进入大世界后不再需要，
// 跳过它们的记录可以保证世界内的取样不被上限截断。
bool isNoisePath(const char *path) {
    return strstr(path, "LaunchScene") != nullptr || strstr(path, "/Splash") != nullptr;
}

void logLine(const char *format, ...) {
    char buffer[900];
    va_list args;
    va_start(args, format);
    int count = vsnprintf(buffer, sizeof(buffer), format, args);
    va_end(args);
    if (count <= 0) return;
    if (count > (int)sizeof(buffer) - 1) count = (int)sizeof(buffer) - 1;
    __android_log_print(ANDROID_LOG_INFO, TAG, "%s", buffer);
    if (g_log_fd < 0) return;
    pthread_mutex_lock(&g_log_mutex);
    ssize_t ignored = write(g_log_fd, buffer, (size_t)count);
    ignored = write(g_log_fd, "\n", 1);
    (void)ignored;
    pthread_mutex_unlock(&g_log_mutex);
}

// ----------------------------------------------------------------- 状态 ----

char g_flag_path[256] = {0};
char g_match_path[256] = {0};

char g_match[4096] = "UiView_UID_Prefab";
pthread_mutex_t g_match_mutex = PTHREAD_MUTEX_INITIALIZER;
// 匹配串可在游戏运行中修改；每次变化递增，缓存随之失效（避免数据竞争）。
std::atomic<int> g_match_generation{1};

std::atomic<int> g_desired{0};   // 开关文件里的值
std::atomic<int> g_applied{0};   // 游戏线程已落实的值
std::atomic<int> g_pending{0};
std::atomic<int> g_rearm{0};
int g_screen_w = 0;   // 由 Java 侧传入，供右下角规则使用
int g_screen_h = 0;     // 匹配串变化后需要按新串重新裁决已入槽实例

// 诊断阶段需要一次性选中大量实例（用于确认目标是否在候选集合内），因此放宽槽位数。
// 战斗场景一次会话可以有 2000+ 次文本写入，512 个槽不够用；每个槽约 0.5 KB，1024 个约 0.5 MB。
constexpr int kSlots = 1024;

// 基类 / this 调整入口收到的是基类子对象地址，减去 _ZThn1976_ 编码的偏移才是 UUIText 本体。
constexpr ptrdiff_t kLocalizationBaseOffset = 1976;

// A cached address can survive a level transition or be reused by another widget.
struct WidgetIdentity {
    uintptr_t vtable;
    uint32_t flags;
    int32_t index;
    uintptr_t type;
    uint64_t name;
    uintptr_t outer;
};

bool copyReadable(void *dst, void *src, size_t size);

bool readIdentity(void *item, WidgetIdentity &id) {
    constexpr uint32_t destroying = 0x8000u | 0x10000u; // BeginDestroyed / FinishDestroyed
    return item && copyReadable(&id, item, sizeof(id)) && id.vtable && id.type &&
           id.index >= 0 && !(id.flags & destroying);
}

struct Slot {
    WidgetIdentity identity{};
    void *item = nullptr;
    char16_t original[96] = {}, replacement[96] = {};
    int owned = 0;   // 1 = 当前 inactive 是本载荷写入的，可恢复
    float x = 0.0f;  // 记录入槽时的屏幕坐标（位置规则只靠这个，不再回读对象，
    float y = 0.0f;  // 避免对已销毁实例调用引擎函数）
    int textlen = 0; // 最近一次写入的文本长度，用于排除同一角落的短标签/按钮文字
    unsigned char alog = 0;  // 自定义文本诊断：0 未记录，1 已探针，2 已记录结果
    unsigned char hit = 0;   // 1 = 曾经满足过位置判据，淘汰时受保护（水印只写一次，丢了就再也抓不回来）
    char path[112] = {0};   // 记住路径，匹配串变化时可立即重新裁决，无需等游戏重写文本
};

// 只在游戏线程访问（SetText / SetUIActive / Tick 钩子）。
Slot g_slots[kSlots];
unsigned char g_scanned[kSlots] = {0};

bool stillLive(Slot &slot) {
    WidgetIdentity now{};
    const auto &old = slot.identity;
    if (readIdentity(slot.item, now) && now.vtable == old.vtable && now.index == old.index &&
        now.type == old.type && now.name == old.name && now.outer == old.outer) return true;
    slot = Slot{};
    return false;
}

// 匹配串里的 "@" 指令在运行期解析，改配置即可换判据，无需重装载荷。
struct Rule {
    int generation = -1;
    bool box = false;        // 位置矩形判据（@box=x1,y1,x2,y2，绝对坐标）
    bool corner = false;     // 右下角判据（@corner=x,y，相对屏幕宽高的比例）
    bool scan = false;       // 只读扫描（@scan）：导出已入槽控件的坐标与路径
    bool track = false;      // 记录所有被显示过的 UI 元素（@track）
    long long idlt = 0;      // 控件序号上界（@idlt=N）：只处理 UITextActor_<id> 且 id < N
    float cx = 0.86f;
    float cy = 0.965f;
    float x1 = 0.0f;
    float y1 = 0.0f;
    float x2 = 0.0f;
    float y2 = 0.0f;
};

Rule g_rule;
float g_min_x = 0.0f;
float g_min_y = 0.0f;
float g_max_x = 0.0f;
float g_max_y = 0.0f;
int g_track_count = 0;

constexpr int kCacheSize = 256;

struct CacheEntry {
    void *item = nullptr;
    int verdict = 0;   // 1 命中，2 不命中
    int generation = 0;
};

CacheEntry g_cache[kCacheSize];

bool g_in_hook = false;   // 游戏线程内的重入保护

typedef void (*SetTextFn)(void *, const void *, bool);
typedef void (*SetTextKeyFn)(void *, const void *);
typedef void (*SetActiveFn)(void *, bool);
typedef unsigned char (*IsActiveFn)(void *);
typedef void (*WorldTickFn)(void *, int, float);
typedef void (*ExecFn)(void *, void *, void *);
typedef void (*AddIntFn)(void *, int);
typedef void (*AddStringFn)(void *, const void *);

struct Float2 {
    float x;
    float y;
};
typedef Float2 (*PositionFn)(void *, bool);
typedef PathString (*GetPathFn)(const void *, const void *);

SetTextFn g_set_text_original = nullptr;
SetTextKeyFn g_set_text_key_original = nullptr;
SetTextKeyFn g_show_text_new_original = nullptr;
SetActiveFn g_set_active_original = nullptr;
WorldTickFn g_world_tick_original = nullptr;
ExecFn g_exec_set_text_original = nullptr;
ExecFn g_exec_show_text_new_original = nullptr;
ExecFn g_exec_show_text_original = nullptr;
SetTextKeyFn g_local_set_text_key_original = nullptr;
typedef void (*SetTextKeyIdFn)(void *, const void *, int);
SetTextKeyIdFn g_set_text_key_id_original = nullptr;
SetTextKeyIdFn g_set_text_key_id_base_original = nullptr;
AddIntFn g_add_int_args_original = nullptr;
AddStringFn g_add_string_args_original = nullptr;
AddStringFn g_add_string_args_base_original = nullptr;
AddStringFn g_add_string_args_thunk_original = nullptr;

// ------------------------------------------------------------- 引擎读写 ----

bool itemActive(void *item) {
    if (item == nullptr || g_sym.isUIActiveSelf == nullptr) return false;
    return ((IsActiveFn)g_sym.isUIActiveSelf)(item) != 0;
}

void itemSetActive(void *item, bool value) {
    if (item == nullptr || g_set_active_original == nullptr) return;
    g_set_active_original(item, value);
}

int cacheIndex(const void *item) {
    return (int)(((uintptr_t)item >> 4) & (kCacheSize - 1));
}

int cacheLookup(void *item) {
    const CacheEntry &entry = g_cache[cacheIndex(item)];
    if (entry.item != item) return 0;
    return entry.generation == g_match_generation.load() ? entry.verdict : 0;
}

void cacheStore(void *item, int verdict) {
    CacheEntry &entry = g_cache[cacheIndex(item)];
    entry.item = item;
    entry.verdict = verdict;
    entry.generation = g_match_generation.load();
}

const char *slotPath(void *item) {
    for (int i = 0; i < kSlots; i++) {
        if (g_slots[i].item == item && g_slots[i].path[0] != '\0') return g_slots[i].path;
    }
    return nullptr;
}

bool slotHas(void *item) {
    for (int i = 0; i < kSlots; i++) {
        if (g_slots[i].item == item) return true;
    }
    return false;
}

// 返回 1 表示新占用了槽位（调用方据此决定是否打印一条记录）。
int rememberSlot(void *item, const char *path, Float2 pos, int textlen) {
    int free_slot = -1;
    for (int i = 0; i < kSlots; i++) {
        if (g_slots[i].item == item && stillLive(g_slots[i])) {
            if (g_slots[i].path[0] == '\0' && path != nullptr) {
                snprintf(g_slots[i].path, sizeof(g_slots[i].path), "%s", path);
            }
            if (pos.x != 0.0f || pos.y != 0.0f) {
                g_slots[i].x = pos.x;
                g_slots[i].y = pos.y;
            }
            if (textlen > 0) g_slots[i].textlen = textlen;
            return 0;
        }
        if (g_slots[i].item == nullptr && free_slot < 0) free_slot = i;
    }
    if (free_slot < 0) {
        // 淘汰顺序：先让未被判据命中过的让位，其次才是被命中过的。
        // 早期实现只按"最低索引且未被接管"回收，而水印是会话最早入槽的对象、索引最低，
        // 于是文本量大的场景（战斗/弹幕）会先把它挤出去；它只写一次，丢掉就再也抓不回来。
        for (int i = 0; i < kSlots; i++) {
            if (g_slots[i].owned == 0 && g_slots[i].hit == 0) {
                free_slot = i;
                break;
            }
        }
    }
    if (free_slot < 0) {
        for (int i = 0; i < kSlots; i++) {
            if (g_slots[i].owned == 0) {   // 已被游戏接管的旧实例优先让位
                free_slot = i;
                break;
            }
        }
    }
    if (free_slot < 0) free_slot = 0;
    WidgetIdentity identity{};
    if (!readIdentity(item, identity)) return 0;
    g_slots[free_slot].identity = identity;
    g_slots[free_slot].item = item;
    g_slots[free_slot].owned = 0;
    g_slots[free_slot].hit = 0;
    g_slots[free_slot].original[0] = 0;
    g_slots[free_slot].x = pos.x;
    g_slots[free_slot].y = pos.y;
    g_slots[free_slot].textlen = textlen;
    g_slots[free_slot].alog = 0;
    g_slots[free_slot].path[0] = '\0';
    g_scanned[free_slot] = 0;
    if (path != nullptr) snprintf(g_slots[free_slot].path, sizeof(g_slots[free_slot].path), "%s", path);
    return 1;
}

void setOwnership(void *item, int owned) {
    for (int i = 0; i < kSlots; i++) {
        if (g_slots[i].item == item) g_slots[i].owned = owned ? 1 : 0;
    }
}

// 一旦被判据命中就在槽位上打保护标记：水印这种"只写一次"的对象丢了不会重来。
void markHit(void *item) {
    for (int i = 0; i < kSlots; i++) {
        if (g_slots[i].item == item) g_slots[i].hit = 1;
    }
}

void dropAllSlots() {
    for (int i = 0; i < kSlots; i++) {
        g_slots[i].item = nullptr;
        memset(g_slots[i].original, 0, sizeof(g_slots[i].original));
        g_slots[i].owned = 0;
        g_slots[i].x = 0.0f;
        g_slots[i].y = 0.0f;
        g_slots[i].textlen = 0;
    }
}

void dropAllCache() {
    for (int i = 0; i < kCacheSize; i++) {
        g_cache[i].item = nullptr;
        g_cache[i].verdict = 0;
    }
}

bool containsIgnoreCase(const char *haystack, const char *needle) {
    if (needle[0] == '\0') return false;
    // 大小写不敏感：不同版本的资源名写法可能变化。
    size_t needle_length = strlen(needle);
    for (size_t i = 0; haystack[i] != '\0'; i++) {
        size_t j = 0;
        while (j < needle_length && haystack[i + j] != '\0' &&
               tolower((unsigned char)haystack[i + j]) ==
                   tolower((unsigned char)needle[j])) {
            j++;
        }
        if (j == needle_length) return true;
    }
    return false;
}

bool matchesTarget(const char *haystack) {
    char needle[sizeof(g_match)];
    pthread_mutex_lock(&g_match_mutex);
    memcpy(needle, g_match, sizeof(needle));
    pthread_mutex_unlock(&g_match_mutex);
    if (needle[0] == '\0') return false;
    // 支持用 , ; 或空白分隔的多个片段（任意命中即可），便于在实机上做二分定位。
    for (char *cursor = needle; *cursor != '\0';) {
        while (*cursor == ',' || *cursor == ';' || *cursor == ' ' || *cursor == '\t') cursor++;
        if (*cursor == '\0') break;
        char *end = cursor;
        while (*end != '\0' && *end != ',' && *end != ';' && *end != ' ' && *end != '\t') end++;
        char saved = *end;
        *end = '\0';
        bool hit = containsIgnoreCase(haystack, cursor);
        *end = saved;
        if (hit) return true;
        if (saved == '\0') break;
        cursor = end + 1;
    }
    return false;
}

// 从路径里取出 UI 控件序号：...PersistentLevel.UITextActor_2147472395.UITextComponent?
// 序号在同一个会话内唯一，可作为二分定位的键（跨会话会变化，只用于诊断）。
long long actorIdOf(const char *path) {
    const char *mark = strstr(path, "Actor_");
    if (mark == nullptr) return 0;
    const char *cursor = mark + 6;
    if (*cursor < '0' || *cursor > '9') return 0;
    long long value = 0;
    while (*cursor >= '0' && *cursor <= '9') {
        value = value * 10 + (*cursor - '0');
        cursor++;
    }
    return value;
}

bool pathMatches(const char *path) {
    if (path == nullptr || path[0] == '\0') return false;
    if (matchesTarget(path)) return true;
    if (g_rule.idlt > 0) {
        long long id = actorIdOf(path);
        if (id > 0 && id < g_rule.idlt) return true;
    }
    return false;
}


// 读取控件在屏幕上的坐标；不支持时返回 {0,0}（由调用方按无效处理）。
Float2 readScreenPosition(void *item) {
    Float2 zero = {0.0f, 0.0f};
    if (item == nullptr || g_sym.positionInScreen == nullptr) return zero;
    Float2 value = ((PositionFn)g_sym.positionInScreen)(item, false);
    if (value.x < -1.0e6f || value.x > 1.0e6f || value.y < -1.0e6f || value.y > 1.0e6f) return zero;
    return value;
}

// 取对象外层链（含所属 UMG 视图类的名字）。取不到时返回空串。
// 注意：这里刻意不调用 FMemory::Free 释放 GetPathName 的缓冲区——
// 释放时机无法与对象析构顺序对齐，得到的是可控的小量泄漏（受 kMaxLookups 约束）。
void readObjectPath(void *item, char *out, size_t out_size, int *char_count) {
    out[0] = '\0';
    if (char_count != nullptr) *char_count = 0;
    if (g_sym.getPathName == nullptr || item == nullptr) return;
    PathString path = ((GetPathFn)g_sym.getPathName)(item, nullptr);
    if (path.data == nullptr || path.num <= 0) return;
    if (path.num < (int32_t)out_size) {
        if (char_count != nullptr) *char_count = path.num;
        size_t written = 0;
        for (int32_t i = 0; i < path.num && written + 1 < out_size; i++) {
            char16_t ch = path.data[i];
            out[written++] = (ch != 0 && ch < 0x80) ? (char)ch : '?';
        }
        out[written] = '\0';
    }
}

// 右下角规则：不看控件名与文本内容，只按屏幕位置判定。
// Wuthering Waves 的“特征码”水印固定在屏幕右下角，且不同会话的控件名会变化，
// 因此位置是这里唯一稳定的判据。匹配串里出现 @box=x1,y1,x2,y2 即启用此模式。
void refreshRule() {
    int generation = g_match_generation.load();
    if (g_rule.generation == generation) return;
    char raw[sizeof(g_match)];
    pthread_mutex_lock(&g_match_mutex);
    memcpy(raw, g_match, sizeof(raw));
    pthread_mutex_unlock(&g_match_mutex);
    g_rule.box = false;
    g_rule.corner = false;
    g_rule.scan = strstr(raw, "@scan") != nullptr;
    g_rule.track = strstr(raw, "@track") != nullptr;
    g_rule.idlt = 0;
    const char *idlt = strstr(raw, "@idlt=");
    if (idlt != nullptr) g_rule.idlt = strtoll(idlt + 6, nullptr, 10);
    const char *corner = strstr(raw, "@corner=");
    if (corner != nullptr) {
        float cx = 0.0f;
        float cy = 0.0f;
        if (sscanf(corner + 8, "%f,%f", &cx, &cy) == 2 && cx > 0.0f && cy > 0.0f) {
            g_rule.corner = true;
            g_rule.cx = cx;
            g_rule.cy = cy;
            logLine("rule corner=%.3f,%.3f screen=%dx%d", cx, cy, g_screen_w, g_screen_h);
        }
    }
    const char *box = strstr(raw, "@box=");
    if (box != nullptr) {
        float x1 = 0.0f;
        float y1 = 0.0f;
        float x2 = 0.0f;
        float y2 = 0.0f;
        if (sscanf(box + 5, "%f,%f,%f,%f", &x1, &y1, &x2, &y2) == 4) {
            g_rule.box = true;
            g_rule.x1 = x1;
            g_rule.y1 = y1;
            g_rule.x2 = x2;
            g_rule.y2 = y2;
            logLine("rule box=%.0f,%.0f,%.0f,%.0f scan=%d track=%d", x1, y1, x2, y2,
                    g_rule.scan ? 1 : 0, g_rule.track ? 1 : 0);
        }
    }
    g_rule.generation = generation;
}

bool inBoxPosition(Float2 pos) {
    if (!g_rule.box) return false;
    if (pos.x == 0.0f && pos.y == 0.0f) return false;
    return pos.x >= g_rule.x1 && pos.x <= g_rule.x2 && pos.y >= g_rule.y1 && pos.y <= g_rule.y2;
}

// 加载界面阶段的坐标读取有风险，非大世界一律不取。
Float2 positionIfUseful(void *item, const char *path) {
    Float2 zero = {0.0f, 0.0f};
    if (path != nullptr && isNoisePath(path)) return zero;
    if (g_world_aki.load() == 0) return zero;
    return readScreenPosition(item);
}

// 位置判据只比较入槽时记录下来的坐标，不对对象做任何回读。
bool slotInBox(int index) {
    if (!g_rule.box) return false;
    float x = g_slots[index].x;
    float y = g_slots[index].y;
    if (x == 0.0f && y == 0.0f) return false;
    return x >= g_rule.x1 && x <= g_rule.x2 && y >= g_rule.y1 && y <= g_rule.y2;
}

// 文本控件：只有 UITextActor / UITextComponent 这类组件才参与右下角判据，
// 避免把同位置的头像、按钮等其它控件一起关掉。
bool isTextPath(const char *path) {
    if (path == nullptr) return false;
    return strstr(path, "UITextComponent") != nullptr || strstr(path, "UITextActor") != nullptr;
}

bool positionInCorner(Float2 pos) {
    if (!g_rule.corner) return false;
    if (g_screen_w <= 0 || g_screen_h <= 0) return false;
    if (pos.x <= 0.0f || pos.y <= 0.0f) return false;
    if (pos.x > (float)g_screen_w || pos.y > (float)g_screen_h) return false;
    return pos.x >= g_rule.cx * (float)g_screen_w && pos.y >= g_rule.cy * (float)g_screen_h;
}

// 特征码是“特征码：<9 位编号>”这类长串（实测写入长度 31），而同一角落里的按钮、
// 图标旁标签通常只有 2-4 个字。要求长度下限可以把误伤面收窄到长文本。
constexpr int kCornerMinTextLen = 12;

// 右下角判据：文本控件 + 大世界 + 坐标落在右下角 + 文本足够长。
bool cornerWanted(const char *path, Float2 pos, int textlen) {
    if (!g_rule.corner) return false;
    if (!isTextPath(path)) return false;
    // 长度未知（0）说明该实例是从反射入口进入、没带文本参数，不能因此排除；
    // 只有明确是短文本时才否决。
    if (textlen > 0 && textlen < kCornerMinTextLen) return false;
    if (g_world_aki.load() == 0) return false;
    return positionInCorner(pos);
}

// 一个已经取到路径与坐标的实例是否属于目标。
bool itemWanted(const char *path, Float2 pos, int textlen) {
    if (pathMatches(path)) return true;
    return cornerWanted(path, pos, textlen);
}

bool slotWanted(int index) {
    Float2 pos = {g_slots[index].x, g_slots[index].y};
    return slotInBox(index) || itemWanted(g_slots[index].path, pos, g_slots[index].textlen);
}

void noteExtent(Float2 pos) {
    if (g_track_count == 0) {
        g_min_x = g_max_x = pos.x;
        g_min_y = g_max_y = pos.y;
    } else {
        if (pos.x < g_min_x) g_min_x = pos.x;
        if (pos.x > g_max_x) g_max_x = pos.x;
        if (pos.y < g_min_y) g_min_y = pos.y;
        if (pos.y > g_max_y) g_max_y = pos.y;
    }
    g_track_count++;
}

void hideNow(void *item) {
    if (!itemActive(item)) return;
    bool previous = g_in_hook;
    g_in_hook = true;
    itemSetActive(item, false);
    g_in_hook = previous;
}

void restoreNow(void *item) {
    if (itemActive(item)) return;
    bool previous = g_in_hook;
    g_in_hook = true;
    itemSetActive(item, true);
    g_in_hook = previous;
}

void applyState(int enabled) {
    for (int i = 0; i < kSlots; i++) {
        void *item = g_slots[i].item;
        if (item == nullptr || !stillLive(g_slots[i])) continue;
        if (enabled == 1) {
            // 只隐藏当前规则命中的实例：槽位里同时存着大量候选控件，
            // 无差别隐藏会把整个 HUD 关掉（并且对已销毁实例调用会崩溃）。
            if (!slotWanted(i)) continue;
            if (!itemActive(item)) {
                // 已经不可见：可能由游戏关闭，也可能是上一轮隐藏仍未恢复。
                continue;
            }
            hideNow(item);
            g_slots[i].owned = 1;
        } else {
            if (g_slots[i].owned && !itemActive(item)) restoreNow(item);
            // 保留实例，便于再次开启时无需等待游戏重写文本。
            g_slots[i].owned = 0;
        }
    }
}

// 仅在世界更新时处理开关，避免在文本写入和激活回调中重入。
void applyIfPending() {
    if (!g_pending.exchange(0)) return;
    int enabled = g_desired.load();
    bool previous = g_in_hook;
    g_in_hook = true;
    applyState(enabled);
    g_in_hook = previous;
    g_applied.store(enabled);
    logLine("apply enabled=%d (tick)", enabled);
}

void noticeText(void *item, const FStringView *text, const char *source) {
    if (item == nullptr) return;
    char path[512];
    path[0] = '\0';
    Float2 pos = {0.0f, 0.0f};
    int verdict = cacheLookup(item);
    if (verdict == 0) {
        int lookups = g_lookups.load();
        if (lookups >= kMaxLookups) return;   // 到达上限后不再采样，只使用已有判定
        g_lookups.fetch_add(1);
        // 先写 begin 再取路径：若日志停在 begin 之后没有对应 ok，说明崩溃发生在取路径内部。
        bool trace = lookups < 400;
        if (trace) logLine("lookup#%d src=%s begin", lookups, source);
        int chars = 0;
        readObjectPath(item, path, sizeof(path), &chars);
        refreshRule();
        if (g_rule.corner || g_rule.box) pos = positionIfUseful(item, path);
        bool matched = itemWanted(path, pos, text != nullptr ? text->num : 0) ||
                       inBoxPosition(pos);
        verdict = matched ? 1 : 2;
        cacheStore(item, verdict);
        if (trace) logLine("lookup#%d src=%s ok", lookups, source);
        if (!isNoisePath(path) && g_path_records.load() < kMaxPathRecords) {
            g_path_records.fetch_add(1);
            int length = text != nullptr ? text->num : 0;
            bool digits = length > 0;
            int tail = 0;   // 结尾连续数字个数（只记个数，不记内容）
            if (text != nullptr && text->data != nullptr) {
                for (int32_t i = 0; i < text->num && i < 24; i++) {
                    char16_t ch = text->data[i];
                    if (ch < '0' || ch > '9') {
                        digits = false;
                        break;
                    }
                }
                for (int32_t i = text->num - 1; i >= 0 && tail < 24; i--) {
                    char16_t ch = text->data[i];
                    if (ch < '0' || ch > '9') break;
                    tail++;
                }
            }
            // 只记录控件路径、字符数与数字特征，不落任何号码内容。
            // 内容 ID 是纯 ASCII 的本地化配置键（如 Aki.UiXxx），单独记下便于定位控件；
            // 非 ASCII（真实界面文案、玩家输入）一律不记。
            char textId[68];
            textId[0] = '\0';
            if (text != nullptr && text->data != nullptr && text->num > 0 && text->num < 64) {
                bool ascii = true;
                for (int32_t i = 0; i < text->num; i++) {
                    char16_t ch = text->data[i];
                    if (ch < 0x20 || ch > 0x7e) {
                        ascii = false;
                        break;
                    }
                }
                if (ascii) {
                    for (int32_t i = 0; i < text->num; i++) textId[i] = (char)text->data[i];
                    textId[text->num] = '\0';
                }
            }
            logLine("cand src=%s pos=%.0f,%.0f path='%s' chars=%d textlen=%d digits=%d tail=%d "
                    "verdict=%d id='%s'",
                    source, pos.x, pos.y, path, chars, length, digits ? 1 : 0, tail, verdict,
                    textId);
        }
        if (matched) {
            logLine("match path='%s'", path);
            markHit(item);
        }
        // 文本候选无论是否命中都入槽：布局完成前写下的文本坐标是无效值，
        // 只能先记住实例，之后再补读坐标判定（水印正是这种只写一次的文本）。
        if (isTextPath(path)) {
            rememberSlot(item, path, pos, text != nullptr ? text->num : 0);
        }
    }
    if (verdict != 1) return;
    if (path[0] == '\0') {
        const char *stored = slotPath(item);
        if (stored != nullptr) snprintf(path, sizeof(path), "%s", stored);
    }
    if (isTextPath(path)) rememberSlot(item, path, pos, text != nullptr ? text->num : 0);
    g_match_events.fetch_add(1);
    if (g_applied.load() == 1) {
        hideNow(item);
        setOwnership(item, 1);
    }
}

// ----------------------------------------------------------------- 钩子 ----

void hookSetText(void *self, const void *text, bool flag) {
    g_set_text_calls.fetch_add(1);
    if (!g_in_hook) {
        g_in_hook = true;
        noticeText(self, (const FStringView *)text, "set");
        g_in_hook = false;
    }
    if (g_set_text_original != nullptr) g_set_text_original(self, text, flag);
}

void hookSetTextKey(void *self, const void *text) {
    if (!g_in_hook) {
        g_in_hook = true;
        noticeText(self, (const FStringView *)text, "key");
        g_in_hook = false;
    }
    if (g_set_text_key_original != nullptr) g_set_text_key_original(self, text);
}

void hookShowTextNew(void *self, const void *text) {
    if (!g_in_hook) {
        g_in_hook = true;
        noticeText(self, (const FStringView *)text, "shownew");
        g_in_hook = false;
    }
    if (g_show_text_new_original != nullptr) g_show_text_new_original(self, text);
}

void hookSetUIActive(void *self, bool value) {
    bool ours = g_in_hook != false;
    // 游戏自己写本载荷跟踪的实例即视为接管，之后不再恢复。
    if (!ours) setOwnership(self, 0);
    if (g_set_active_original != nullptr) g_set_active_original(self, value);
    if (ours || !value) return;
    refreshRule();
    // 记录模式：把所有被显示过的 UI 元素（含容器）连同屏幕坐标与路径存档，
    // 水印不经过任何文本写入入口，只能从“被显示”这一事件里找。
    if (g_rule.track) {
        if (!slotHas(self) && g_track_lookups.load() < 1200) {
            g_track_lookups.fetch_add(1);
            char path[256];
            int chars = 0;
            readObjectPath(self, path, sizeof(path), &chars);
            Float2 pos = positionIfUseful(self, path);
            if (path[0] != '\0' && rememberSlot(self, path, pos, 0) != 0 && !isNoisePath(path)) {
                noteExtent(pos);
                if (g_track_logs.load() < 400) {
                    g_track_logs.fetch_add(1);
                    logLine("track pos=%.0f,%.0f path='%s' chars=%d", pos.x, pos.y, path, chars);
                }
            }
        }
    }
    // 诊断用的绝对坐标矩形：控件被显示且坐标落在矩形内时立即隐藏。
    // 正式判据（右下角）不在这里做——它统一由文本写入入口与补读逻辑判定，
    // 避免对同位置的按钮/标签发生误判。
    if (g_desired.load() == 1 && g_world_aki.load() != 0 && g_rule.box) {
        Float2 pos = readScreenPosition(self);
        if (inBoxPosition(pos)) {
            hideNow(self);
            rememberSlot(self, nullptr, pos, 0);
            setOwnership(self, 1);
            char path[256];
            int chars = 0;
            readObjectPath(self, path, sizeof(path), &chars);
            logLine("boxhide pos=%.0f,%.0f path='%s' chars=%d", pos.x, pos.y, path, chars);
        }
    }
}

// C# 侧通过 UFUNCTION 反射调用，真正进入引擎的入口是 exec* 版本；
// 原生 ShowTextNew 若是虚函数，会被控件子类覆盖，这里只认 exec 入口。
void enterFromExec(void *self, const char *source) {
    g_exec_calls.fetch_add(1);
    if (g_in_hook) return;
    g_in_hook = true;
    noticeText(self, nullptr, source);
    g_in_hook = false;
}

void hookExecSetText(void *self, void *frame, void *result) {
    enterFromExec(self, "exectext");
    if (g_exec_set_text_original != nullptr) g_exec_set_text_original(self, frame, result);
}

void hookExecShowTextNew(void *self, void *frame, void *result) {
    enterFromExec(self, "execnew");
    if (g_exec_show_text_new_original != nullptr) {
        g_exec_show_text_new_original(self, frame, result);
    }
}

void hookExecShowText(void *self, void *frame, void *result) {
    enterFromExec(self, "execshow");
    if (g_exec_show_text_original != nullptr) g_exec_show_text_original(self, frame, result);
}

// 只记录键名本身（本地化表里的字符串键，如 FriendMyUid），不涉及玩家数据。
void logLocalizationKey(const FStringView *key) {
    if (key == nullptr || key->data == nullptr || key->num <= 0 || key->num > 40) return;
    if (g_key_logs.load() >= kMaxKeyLogs) return;
    char buffer[48];
    for (int32_t i = 0; i < key->num; i++) {
        char16_t ch = key->data[i];
        // 含非 ASCII 说明不是资源键，跳过（避免把界面文案写进日志）。
        if (ch < 0x20 || ch > 0x7e) return;
        buffer[i] = (char)ch;
    }
    buffer[key->num] = '\0';
    bool interesting = false;
    for (int32_t i = 0; i + 2 < key->num; i++) {
        if (tolower((unsigned char)buffer[i]) == 'u' &&
            tolower((unsigned char)buffer[i + 1]) == 'i' &&
            tolower((unsigned char)buffer[i + 2]) == 'd') {
            interesting = true;
            break;
        }
    }
    if (!interesting && g_key_logs.load() >= 60) return;
    g_key_logs.fetch_add(1);
    logLine("key='%s'", buffer);
}

void hookLocalSetTextKey(void *self, const void *text) {
    g_local_key_calls.fetch_add(1);
    if (!g_in_hook) {
        g_in_hook = true;
        logLocalizationKey((const FStringView *)text);
        noticeText(self, (const FStringView *)text, "localkey");
        g_in_hook = false;
    }
    if (g_local_set_text_key_original != nullptr) g_local_set_text_key_original(self, text);
}

void handleSetTextKeyId(void *item, const FStringView *key) {
    g_local_key_calls.fetch_add(1);
    if (g_in_hook) return;
    g_in_hook = true;
    logLocalizationKey(key);
    noticeText(item, key, "keyid");
    g_in_hook = false;
}

void hookSetTextKeyId(void *self, const void *key, int id) {
    handleSetTextKeyId(self, (const FStringView *)key);
    if (g_set_text_key_id_original != nullptr) g_set_text_key_id_original(self, key, id);
}

void hookSetTextKeyIdBase(void *self, const void *key, int id) {
    handleSetTextKeyId((char *)self - kLocalizationBaseOffset, (const FStringView *)key);
    if (g_set_text_key_id_base_original != nullptr) {
        g_set_text_key_id_base_original(self, key, id);
    }
}

// 玩家 UID 以单个整数参数注入文本；记录“哪个控件收到几位整数”，不记录数值本身。
void logBigIntArg(void *item, int value) {
    if (g_big_int_logs.load() >= kMaxBigIntLogs) return;
    int digits = 1;
    for (int v = value; v >= 10; v /= 10) digits++;
    char path[512];
    int chars = 0;
    readObjectPath(item, path, sizeof(path), &chars);
    if (path[0] == '\0') return;
    g_big_int_logs.fetch_add(1);
    logLine("bigint path='%s' digits=%d chars=%d", path, digits, chars);
}

void hookAddIntArgs(void *self, int value) {
    if (!g_in_hook && value >= 1000000) {
        g_in_hook = true;
        logBigIntArg(self, value);
        g_in_hook = false;
    }
    if (g_add_int_args_original != nullptr) g_add_int_args_original(self, value);
}

// 纯数字的字符串参数＝玩家 UID 这一类身份数值。只记位数与控件路径，不记内容。
void handleStringArg(void *item, const FStringView *view) {
    if (g_in_hook || view == nullptr || view->data == nullptr) return;
    if (view->num < 6 || view->num > 12) return;
    bool all_digits = true;
    for (int32_t i = 0; i < view->num; i++) {
        char16_t ch = view->data[i];
        if (ch < '0' || ch > '9') {
            all_digits = false;
            break;
        }
    }
    if (!all_digits) return;
    if (g_uidarg_logs.load() >= kMaxBigIntLogs) return;
    g_in_hook = true;
    g_uidarg_logs.fetch_add(1);
    char path[512];
    int chars = 0;
    readObjectPath(item, path, sizeof(path), &chars);
    logLine("uidarg path='%s' digits=%d chars=%d", path, (int)view->num, chars);
    g_in_hook = false;
}

void hookAddStringArgs(void *self, const void *text) {
    g_string_arg_calls.fetch_add(1);
    handleStringArg(self, (const FStringView *)text);
    if (g_add_string_args_original != nullptr) g_add_string_args_original(self, text);
}

void hookAddStringArgsBase(void *self, const void *text) {
    g_string_arg_calls.fetch_add(1);
    handleStringArg((char *)self - kLocalizationBaseOffset, (const FStringView *)text);
    if (g_add_string_args_base_original != nullptr) g_add_string_args_base_original(self, text);
}

void hookAddStringArgsThunk(void *self, const void *text) {
    g_string_arg_calls.fetch_add(1);
    handleStringArg((char *)self - kLocalizationBaseOffset, (const FStringView *)text);
    if (g_add_string_args_thunk_original != nullptr) {
        g_add_string_args_thunk_original(self, text);
    }
}

// 开关变化只能在游戏线程落实；UWorld::Tick 在大世界每帧调用，正好满足这个时机。
// 同时用它做生命周期兜底：世界指针变化说明发生了转场/重登，旧视图已不可信，直接丢弃记录，
// 避免对已销毁对象调用 SetUIActive。
// 匹配串变化后的即时重新裁决：已入槽实例自带路径，可以立刻判定新匹配串是否仍然命中，
// 命中则保持隐藏，不再命中则恢复。这样改配置后无需等待游戏重写文本或重进界面。
void rearmSlots() {
    // 规则刚变：先解析，再让所有已入槽实例按新规则重新裁决。
    g_rule.generation = -1;
    refreshRule();
    memset(g_scanned, 0, sizeof(g_scanned));
    g_dump_logs.store(0);
    g_track_logs.store(0);
    g_track_lookups.store(0);
    int enabled = g_desired.load();
    int hidden = 0;
    int restored = 0;
    for (int i = 0; i < kSlots; i++) {
        void *item = g_slots[i].item;
        if (item == nullptr || !stillLive(g_slots[i])) continue;
        bool matched = slotWanted(i);
        if (enabled == 1 && matched) {
            if (itemActive(item)) {
                hideNow(item);
                hidden++;
            }
            g_slots[i].owned = 1;
        } else {
            if (g_slots[i].owned && !itemActive(item)) {
                restoreNow(item);
                restored++;
            }
            g_slots[i].owned = 0;
        }
    }
    dropAllCache();
    logLine("rearm hidden=%d restored=%d enabled=%d slots=%d", hidden, restored, enabled,
            g_track_count);
}

// "@scan" 诊断模式：不改动任何可见性，只把已入槽控件的坐标与路径导出，便于定位目标。
// 刻意不再调用 UUIText_GetText：该接口在本版本返回的 FString 结构不可信（实测 len 为负的
// 垃圾值），继续解引用会读非法地址；坐标则稳定可得。
bool scanMode() {
    return g_rule.scan;
}

void scanSlotsForDigits() {
    int explored = 0;
    for (int i = 0; i < kSlots; i++) {
        void *item = g_slots[i].item;
        if (item == nullptr || g_slots[i].path[0] == '\0') continue;
        explored++;
        if (g_scanned[i]) continue;
        g_scanned[i] = 1;
        if (g_slots[i].x == 0.0f && g_slots[i].y == 0.0f) continue;
        if (g_dump_logs.load() < 300) {
            g_dump_logs.fetch_add(1);
            logLine("slot pos=%.0f,%.0f path='%s'", g_slots[i].x, g_slots[i].y, g_slots[i].path);
        }
    }
    logLine("scanrun slots=%d", explored);
}

// 布局完成前写入的文本，入槽时坐标还是无效值（实测会出现负的世界坐标），
// 这类实例永远不会自己再写一次文本，需要定期补读坐标，补齐后才能判定并隐藏。
void repairSlots() {
    if (g_desired.load() == 0) return;
    if (!g_rule.corner && !g_rule.box) return;
    if (g_world_aki.load() == 0) return;
    int attempts = 0;
    // 轮转游标：坐标一直无效的实例会占满配额，必须从头到尾轮流处理，
    // 否则排在后面的候选（含水印）永远轮不到。
    int start = g_repair_cursor;
    for (int n = 0; n < kSlots && attempts < 24; n++) {
        int i = (start + n) % kSlots;
        if (g_slots[i].item == nullptr) continue;
        if (!isTextPath(g_slots[i].path)) continue;
        float x = g_slots[i].x;
        float y = g_slots[i].y;
        bool valid = x > 0.0f && y > 0.0f && x <= (float)g_screen_w && y <= (float)g_screen_h;
        if (valid) continue;
        attempts++;
        g_repair_cursor = (i + 1) % kSlots;
        if (!stillLive(g_slots[i])) continue;
        Float2 pos = readScreenPosition(g_slots[i].item);
        if (pos.x <= 0.0f || pos.y <= 0.0f) continue;
        g_slots[i].x = pos.x;
        g_slots[i].y = pos.y;
        bool wanted = cornerWanted(g_slots[i].path, pos, g_slots[i].textlen) ||
                      (g_rule.box && inBoxPosition(pos));
        if (wanted) g_slots[i].hit = 1;
        if (g_desired.load() == 1 && wanted && itemActive(g_slots[i].item)) {
            hideNow(g_slots[i].item);
            g_slots[i].owned = 1;
            logLine("repairhide pos=%.0f,%.0f path='%s'", pos.x, pos.y, g_slots[i].path);
        }
    }
}

// Mode 2 edits only verified numeric spans. Keep the original on the game thread.
constexpr char16_t kUidCaption[] = u"已隐藏";

bool copyReadable(void *dst, void *src, size_t size) {
    iovec local{dst, size}, remote{src, size};
    return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == (ssize_t)size;
}

bool replaceUidLabel(const char16_t *src, char16_t *out) {
    // 标签文案随语言变化（中文「特征码」/英文「UID」），还可能被后续版本改称，
    // 因此不绑定具体文案，只认"前 8 个字内出现冒号、其后是 6–16 位数字"。
    // 位数下限 6 是为了不误伤 "12:30" 这类同一角落的短数字文本。
    int sep = -1;
    for (int i = 0; i < 8 && src[i] != 0; i++) {
        if (src[i] == u':' || src[i] == u'：') {
            sep = i;
            break;
        }
    }
    if (sep < 1) return false;
    int start = sep + 1;
    while (src[start] == u' ' || src[start] == 0xa0 || src[start] == 0x3000) ++start;
    int end = start;
    while (src[end] >= u'0' && src[end] <= u'9') ++end;
    if (end - start < 6 || end - start > 16) return false;
    constexpr size_t captionLen = sizeof(kUidCaption) / sizeof(char16_t) - 1;
    size_t tail = 0;
    while (src[end + tail]) ++tail;
    if (start + captionLen + tail >= 96) return false;
    memcpy(out, src, start * sizeof(char16_t));
    memcpy(out + start, kUidCaption, captionLen * sizeof(char16_t));
    memcpy(out + start + captionLen, src + end, (tail + 1) * sizeof(char16_t));
    return true;
}

void updateAliases() {
    static bool edited = false;
    bool enabled = g_desired.load() == 2 && g_world_aki.load();
    if ((!enabled && !edited) || !g_set_text_original || g_in_hook) return;
    edited = false;
    for (int i = 0; i < kSlots; ++i) {
        Slot &slot = g_slots[i];
        if (!slot.item) continue;
        bool wanted = enabled && cornerWanted(slot.path, {slot.x, slot.y}, slot.textlen);
        if (wanted) slot.hit = 1;
        if (enabled && !wanted && slot.alog == 0 && slot.x > 0.8f * g_screen_w &&
            slot.y > 0.9f * g_screen_h) {
            slot.alog = 3;   // 落在右下角但未通过判据：打印出来看差在哪一层
            logLine("aliasnear x=%.0f y=%.0f len=%d path='%s'", slot.x, slot.y, slot.textlen,
                    slot.path);
        }
        if ((!wanted && !slot.original[0]) || !stillLive(slot)) continue;
        // UE 3.8.1 UUIText::SetText compares FString at this + 0x828.
        FStringView field{};
        char16_t current[96] = {}, next[96] = {};
        bool readable = copyReadable(&field, (char*)slot.item + 0x828, sizeof(field)) &&
                        field.num >= 2 && field.num <= 96 && field.max >= field.num &&
                        copyReadable(current, field.data, field.num * 2) &&
                        current[field.num - 1] == 0;
        if (!readable) {
            edited |= slot.original[0] != 0;
            if (wanted && slot.alog == 0) {
                slot.alog = 1;
                logLine("aliasprobe ok=0 num=%d max=%d ptr=%p x=%.0f y=%.0f len=%d path='%s'",
                        field.num, field.max, (void *)field.data, slot.x, slot.y, slot.textlen,
                        slot.path);
            }
            continue;
        }
        if (wanted && slot.alog == 0) {
            slot.alog = 1;
        }
        if (slot.original[0] && memcmp(current, slot.replacement, sizeof(current)))
            memset(slot.original, 0, sizeof(slot.original));
        if (wanted) {
            if (!replaceUidLabel(slot.original[0] ? slot.original : current, next)) {
                if (slot.alog == 1) {
                    slot.alog = 2;
                    logLine("uid label mismatch");
                }
                continue;
            }
            if (!slot.original[0]) memcpy(slot.original, current, sizeof(current));
            memcpy(slot.replacement, next, sizeof(next));
            edited = true;
        } else {
            memcpy(next, slot.original, sizeof(next));
            memset(slot.original, 0, sizeof(slot.original));
        }
        if (!memcmp(current, next, sizeof(next))) continue;
        int len = 1;
        while (next[len-1]) ++len;
        FStringView value{next, len, 96};
        g_in_hook = true;
        g_set_text_original(slot.item, &value, true);
        g_in_hook = false;
        logLine("uid display custom=%d len=%d", wanted, len - 1);
    }
}

void hookWorldTick(void *world, int tick_type, float delta) {
    uintptr_t current = (uintptr_t)world;
    if (current != g_world.load()) {
        uintptr_t previous = g_world.exchange(current);
        if (previous != 0) {
            dropAllSlots();
            dropAllCache();
            g_track_count = 0;
            logLine("world changed %p -> %p, slots dropped", (void *)previous, (void *)current);
        }
        // 记录当前世界的性质：只有大世界的控件才允许做坐标判据。
        char world_path[192];
        int chars = 0;
        readObjectPath(world, world_path, sizeof(world_path), &chars);
        // 3.8.1 大世界的路径也可能以 /Game/Aki/Map/Level/ 开头。
        constexpr char levelPrefix[] = "/Game/Aki/Map/Level/";
        bool aki = strstr(world_path, "AkiWorld") != nullptr ||
                   strncmp(world_path, levelPrefix, sizeof(levelPrefix) - 1) == 0;
        g_world_aki.store(aki ? 1 : 0);
        // 每个大世界都有自己的候选控件和取样配额。
        if (aki) {
            g_lookups.store(0);
            g_track_lookups.store(0);
            logLine("lookup budget reset for gameplay world");
        }
        logLine("world path='%s' chars=%d aki=%d", world_path, chars, aki ? 1 : 0);
    }
    refreshRule();
    if (scanMode() && ++g_scan_tick % 120 == 0) scanSlotsForDigits();
    if (++g_repair_tick % 60 == 0) repairSlots();
    if (g_rule.track && ++g_tick_track % 240 == 0 && g_track_count > 0) {
        logLine("extent min=%.0f,%.0f max=%.0f,%.0f n=%d slots=%d", g_min_x, g_min_y, g_max_x,
                g_max_y, g_track_count, g_track_lookups.load());
    }
    if (g_rearm.exchange(0)) {
        rearmSlots();
    }
    applyIfPending();
    if (g_repair_tick % 12 == 0) updateAliases();
    if (g_world_tick_original != nullptr) g_world_tick_original(world, tick_type, delta);
}

// ---------------------------------------------------------- 初始化与轮询 ----

uintptr_t findModuleBase(const char *name) {
    FILE *maps = fopen("/proc/self/maps", "r");
    if (maps == nullptr) return 0;
    char line[512];
    uintptr_t base = 0;
    size_t name_length = strlen(name);
    while (fgets(line, sizeof(line), maps) != nullptr) {
        const char *path = strchr(line, '/');
        if (path == nullptr) continue;
        size_t length = strlen(path);
        while (length > 0 && (path[length - 1] == '\n' || path[length - 1] == '\r')) length--;
        if (length < name_length) continue;
        if (memcmp(path + length - name_length, name, name_length) != 0) continue;
        base = (uintptr_t)strtoull(line, nullptr, 16);
        break;
    }
    fclose(maps);
    return base;
}

// 只查找已映射的 libUE4.so：RTLD_NOLOAD 不会触发提前映射。
bool resolveSymbols() {
    if (g_ue_handle == nullptr) {
        g_ue_handle = dlopen("libUE4.so", RTLD_NOW | RTLD_NOLOAD);
    }
    if (g_ue_base == 0) g_ue_base = findModuleBase("libUE4.so");
    if (g_ue_handle == nullptr && g_ue_base == 0) return false;

    for (size_t i = 0; i < sizeof(kSymbols) / sizeof(kSymbols[0]); i++) {
        void *address = g_ue_handle != nullptr ? dlsym(g_ue_handle, kSymbols[i].name) : nullptr;
        if (address == nullptr) address = dlsym(RTLD_DEFAULT, kSymbols[i].name);
        if (address == nullptr && g_ue_base != 0) {
            address = (void *)(g_ue_base + kSymbols[i].rva);
        }
        if (address == nullptr) {
            if (kSymbols[i].optional) continue;
            return false;
        }
        *(void **)((char *)&g_sym + kSymbols[i].offset) = address;
    }
    return true;
}

bool installHooks() {
    if (g_sym.setText != nullptr) {
        A64HookFunction(g_sym.setText, (void *)hookSetText, (void **)&g_set_text_original);
    }
    if (g_sym.setTextKey != nullptr) {
        A64HookFunction(g_sym.setTextKey, (void *)hookSetTextKey,
                        (void **)&g_set_text_key_original);
    }
    if (g_sym.showTextNew != nullptr) {
        A64HookFunction(g_sym.showTextNew, (void *)hookShowTextNew,
                        (void **)&g_show_text_new_original);
    }
    if (g_sym.execSetText != nullptr) {
        A64HookFunction(g_sym.execSetText, (void *)hookExecSetText,
                        (void **)&g_exec_set_text_original);
    }
    if (g_sym.execShowTextNew != nullptr) {
        A64HookFunction(g_sym.execShowTextNew, (void *)hookExecShowTextNew,
                        (void **)&g_exec_show_text_new_original);
    }
    if (g_sym.execShowText != nullptr) {
        A64HookFunction(g_sym.execShowText, (void *)hookExecShowText,
                        (void **)&g_exec_show_text_original);
    }
    if (g_sym.localSetTextKey != nullptr) {
        A64HookFunction(g_sym.localSetTextKey, (void *)hookLocalSetTextKey,
                        (void **)&g_local_set_text_key_original);
    }
    if (g_sym.addIntArgs != nullptr) {
        A64HookFunction(g_sym.addIntArgs, (void *)hookAddIntArgs,
                        (void **)&g_add_int_args_original);
    }
    if (g_sym.addStringArgs != nullptr) {
        A64HookFunction(g_sym.addStringArgs, (void *)hookAddStringArgs,
                        (void **)&g_add_string_args_original);
    }
    if (g_sym.addStringArgsBase != nullptr) {
        A64HookFunction(g_sym.addStringArgsBase, (void *)hookAddStringArgsBase,
                        (void **)&g_add_string_args_base_original);
    }
    if (g_sym.addStringArgsThunk != nullptr) {
        A64HookFunction(g_sym.addStringArgsThunk, (void *)hookAddStringArgsThunk,
                        (void **)&g_add_string_args_thunk_original);
    }
    if (g_sym.setTextKeyId != nullptr) {
        A64HookFunction(g_sym.setTextKeyId, (void *)hookSetTextKeyId,
                        (void **)&g_set_text_key_id_original);
    }
    if (g_sym.setTextKeyIdBase != nullptr) {
        A64HookFunction(g_sym.setTextKeyIdBase, (void *)hookSetTextKeyIdBase,
                        (void **)&g_set_text_key_id_base_original);
    }
    A64HookFunction(g_sym.setUIActive, (void *)hookSetUIActive,
                    (void **)&g_set_active_original);
    A64HookFunction(g_sym.worldTick, (void *)hookWorldTick, (void **)&g_world_tick_original);

    bool text_trigger = g_set_text_original != nullptr || g_show_text_new_original != nullptr ||
                        g_set_text_key_original != nullptr ||
                        g_exec_show_text_new_original != nullptr ||
                        g_exec_set_text_original != nullptr;
    return text_trigger && g_set_active_original != nullptr && g_world_tick_original != nullptr;
}

int readFlag(const char *path) {
    if (path[0] == '\0') return 0;
    int fd = open(path, O_RDONLY);
    if (fd < 0) return 0;
    char buffer[68] = {};
    ssize_t count = read(fd, buffer, sizeof(buffer) - 1);
    close(fd);
    // Internal mode 2 replaces text. Legacy 2+hex files only signal enabled.
    if (count == 1 && buffer[0] == '1') return 2;
    if (buffer[0] == '2' && count >= 5 && count <= 65 && count % 4 == 1) {
        for (int i=1; i<count; ++i)
            if (!strchr("0123456789abcdefABCDEF",buffer[i]) || !buffer[i]) return 0;
        return 2;
    }
    return 0;
}

void readMatchString() {
    if (g_match_path[0] == '\0') return;
    int fd = open(g_match_path, O_RDONLY);
    if (fd < 0) return;
    char buffer[sizeof(g_match)] = {0};
    ssize_t count = read(fd, buffer, sizeof(buffer) - 1);
    close(fd);
    if (count <= 0) return;
    while (count > 0 && (buffer[count - 1] == '\n' || buffer[count - 1] == '\r' ||
                         buffer[count - 1] == ' ' || buffer[count - 1] == '\t')) {
        buffer[--count] = '\0';
    }
    if (count == 0) return;
    char previous[sizeof(g_match)];
    pthread_mutex_lock(&g_match_mutex);
    memcpy(previous, g_match, sizeof(previous));
    if (strcmp(previous, buffer) != 0) memcpy(g_match, buffer, sizeof(g_match));
    pthread_mutex_unlock(&g_match_mutex);
    if (strcmp(previous, buffer) != 0) {
        g_match_generation.fetch_add(1);
        g_path_records.store(0);
        g_rearm.store(1);
        logLine("match '%s'", buffer);
    }
}

void *pollWorker(void *) {
    int beats = 0;
    for (;;) {
        readMatchString();
        int desired = readFlag(g_flag_path);
        if (desired != g_desired.load()) {
            logLine("flag=%d", desired);
            g_desired.store(desired);
            g_pending.store(1);
        }
        if (++beats % 30 == 0) {
            logLine("beat settext=%ld exec=%ld localkey=%ld strarg=%ld lookup=%d matched=%ld applied=%d",
                    g_set_text_calls.load(), g_exec_calls.load(), g_local_key_calls.load(),
                    g_string_arg_calls.load(), g_lookups.load(), g_match_events.load(),
                    g_applied.load());
        }
        usleep(400 * 1000);
    }
    return nullptr;
}

void *installWorker(void *) {
    // 模块在 Application 创建后加载，libUE4.so 可能尚未映射；就绪前重试。
    for (int attempt = 0; attempt < 600; attempt++) {
        if (!resolveSymbols()) {
            usleep(200 * 1000);
            continue;
        }
        if (installHooks()) {
            logLine("ready text=%p/%p/%p exec=%p/%p/%p active=%p tick=%p path=%p",
                    g_set_text_original, g_show_text_new_original, g_set_text_key_original,
                    g_exec_set_text_original, g_exec_show_text_new_original,
                    g_exec_show_text_original, g_set_active_original,
                    g_world_tick_original, g_sym.getPathName);
        } else {
            logLine("hook install failed");
        }
        return nullptr;   // 只尝试一次，避免重复改写同一函数
    }
    logLine("give up: libUE4.so symbols unavailable");
    return nullptr;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_wuwa_UidNative_start(JNIEnv *env, jclass, jstring log_path,
                                           jstring flag_path, jstring match_path, jint screen_w,
                                           jint screen_h) {
    if (log_path == nullptr || flag_path == nullptr) return -1;
    const char *log_chars = env->GetStringUTFChars(log_path, nullptr);
    const char *flag_chars = env->GetStringUTFChars(flag_path, nullptr);
    const char *match_chars = match_path == nullptr
                                  ? nullptr
                                  : env->GetStringUTFChars(match_path, nullptr);
    if (log_chars != nullptr) {
        snprintf(g_flag_path, sizeof(g_flag_path), "%s", flag_chars == nullptr ? "" : flag_chars);
        if (match_chars != nullptr) snprintf(g_match_path, sizeof(g_match_path), "%s", match_chars);
        g_log_fd = open(log_chars, O_WRONLY | O_CREAT | O_TRUNC, 0644);
        logLine("start pid=%d log=%s flag=%s match=%s screen=%dx%d", getpid(), log_chars,
                g_flag_path, g_match_path, (int)screen_w, (int)screen_h);
    }
    if (log_chars != nullptr) env->ReleaseStringUTFChars(log_path, log_chars);
    if (flag_chars != nullptr) env->ReleaseStringUTFChars(flag_path, flag_chars);
    if (match_chars != nullptr) env->ReleaseStringUTFChars(match_path, match_chars);

    g_screen_w = (int)screen_w;
    g_screen_h = (int)screen_h;
    readMatchString();
    g_desired.store(readFlag(g_flag_path));
    g_applied.store(g_desired.load());

    pthread_t installer;
    if (pthread_create(&installer, nullptr, installWorker, nullptr) != 0) return -2;
    pthread_detach(installer);

    pthread_t poller;
    if (pthread_create(&poller, nullptr, pollWorker, nullptr) != 0) return -3;
    pthread_detach(poller);
    return 0;
}
