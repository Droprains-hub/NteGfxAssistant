// Match the running UE layout and the login widget's three music choices.
// No changes to the installed game, the Wwise banks, or shared playback functions.
#include <android/log.h>
#include <jni.h>
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <elf.h>
#include <initializer_list>

namespace {
using Addr = uintptr_t;
Addr names, objects;
int musicEntry, selectorStart, frameOffset;
int cursor = 0;
Addr base, widgetClass, graph, instance, loginClass, login;
bool armed = false, playing = false;

struct Span { Addr start, end; bool writable; };
Span regions[16384];
size_t used;
bool contains(Addr a, size_t bytes, bool write=false) {
    size_t lo=0, hi=used;
    while(lo<hi) {
        size_t mid=(lo+hi)/2;
        if (regions[mid].start <= a) lo = mid+1; else hi = mid;
    }
    return lo && a < regions[lo-1].end && bytes <= regions[lo-1].end-a &&
           (!write || regions[lo-1].writable);
}
template<class T> T readAt(Addr a) {
    T v{};
    if (contains(a,sizeof(v))) memcpy(&v,reinterpret_cast<const void*>(a),sizeof(v));
    return v;
}
Addr ptr(Addr a) { return readAt<Addr>(a); }

bool namePool(Addr at) {
    const auto first = ptr(at);
    return first && contains(first,20) && readAt<uint32_t>(at-8)<8192 &&
        !memcmp(reinterpret_cast<const void*>(first+2),"None",4) &&
        !memcmp(reinterpret_cast<const void*>(first+8),"ByteProperty",12);
}
bool objectArray(Addr table) {
    int n=readAt<int>(table+36), capacity=readAt<int>(table+32);
    int chunks=readAt<int>(table+44);
    if(n<20000 || n>5000000 || capacity<n || capacity>8000000 ||
       chunks<1 || chunks>128 || chunks*65536<n) return false;
    Addr first=ptr(ptr(table+16));
    int matches=0;
    for(int i=1;first && i<32;++i) {
        auto obj=ptr(first+i*24);
        if(obj && readAt<int>(obj+12)==i && ptr(obj+16)) ++matches;
    }
    return matches>=16;
}
bool resolveTables() {
    if(names && objects) return true;
    for(Addr p : {0x1061bf00UL,0x1061d400UL,0xfae4880UL}) {
        if(!namePool(base+p)) continue;
        names=p;
        for(Addr delta : {0x59de8UL,0x59de8UL+8,0x59de8UL-8}) {
            if(objectArray(base+p+delta)){ objects=p+delta; break; }
        }
        if(objects) break;
    }
    // Other regional builds may relocate both globals independently.
    if(!names || !objects) {
        const auto eh=readAt<Elf64_Ehdr>(base);
        if(eh.e_phnum>128 || eh.e_phentsize!=sizeof(Elf64_Phdr)) return false;
        for(int i=0;i<eh.e_phnum && (!names || !objects);++i) {
            auto p=readAt<Elf64_Phdr>(base+eh.e_phoff+i*sizeof(Elf64_Phdr));
            if(p.p_type!=PT_LOAD || !(p.p_flags&PF_W) || p.p_memsz>(128ULL<<20)) continue;
            Addr low=base+p.p_vaddr+p.p_filesz, high=base+p.p_vaddr+p.p_memsz;
            for(size_t j=0;j<used && (!names || !objects);++j) {
                if(!regions[j].writable) continue;
                Addr start=low>regions[j].start?low:regions[j].start;
                Addr end=high<regions[j].end?high:regions[j].end;
                for(Addr a=(start+7)&~Addr(7);a+48<=end;a+=8) {
                    const auto *v=reinterpret_cast<const uint32_t*>(a);
                    if(!names && v[0]<8192 && v[1]<131072 && v[3] && namePool(a+8)) names=a+8-base;
                    if(!objects && v[9]>=20000 && v[9]<=v[8] && v[11]>0 && v[11]<=128 &&
                        objectArray(a)) objects=a-base;
                    if(names && objects) break;
                }
            }
        }
    }
    return names && objects;
}
bool name(Addr object, const char *expected) {
    if (!object) return false;
    auto id = readAt<uint32_t>(object + 24);
    if ((id >> 16) >= 256) return false;
    Addr block = ptr(base + names + (id >> 16) * 8);
    if (!block) return false;
    Addr entry = block + 2 * (id & 65535);
    auto h = readAt<uint16_t>(entry);
    size_t len = strlen(expected);
    return !(h & 1) && (h >> 6) == len && contains(entry+2,len) &&
           !memcmp(reinterpret_cast<const void*>(entry+2),expected,len);
}
bool locate() {
    FILE *maps = fopen("/proc/self/maps", "re");
    if (!maps) return false;
    char line[1024];
    used = 0;
    base = 0;
    while (fgets(line, sizeof(line), maps)) {
        unsigned long start, end, offset;
        char perms[5];
        if (sscanf(line, "%lx-%lx %4s %lx", &start, &end, perms, &offset)!=4 || perms[0]!='r') continue;
        if (!offset && strstr(line, "/libUnreal.so") && !base) base = start;
        if (used && regions[used-1].end == start && regions[used-1].writable == (perms[1]=='w')) {
            regions[used-1].end=end;
        } else if (used < sizeof(regions)/sizeof(*regions)) {
            regions[used++] = {start,end,perms[1]=='w'};
        }
    }
    fclose(maps);
    return base != 0;
}

// BP_PlayVideoBGM takes an Index. Check the entire dispatch table, its event
// names and the two graph entry points before selecting any alternate music.
bool validate(Addr fn, Addr script) {
    int size=readAt<int>(fn+104);
    if (!widgetClass || (size!=1060 && size!=1105) || !contains(script,size,true) || ptr(fn + 32) != widgetClass ||
        !name(ptr(fn + 16), "Function")) return false;
    int delta=size-1060;
    const char *events[] = {"Play_Music_UI_Login_BaiTian", "Play_Music_UI_Login_HuangHun", "Play_Music_UI_Login"};
    for (int i = 0; i < 3; ++i) {
        Addr selector = script + delta + 750 + 48*i, event = script + delta + 920 + 64*i;
        if (readAt<uint8_t>(selector-1) != 0x1d || readAt<int>(selector) != i+1 ||
            readAt<int>(selector+6) != 870+delta+64*i || !name(ptr(event),events[i]) ||
            !name(ptr(event-9),"PostEventGlobal") || !name(ptr(selector-18),"NotEqual_IntInt")) return false;
    }
    for(Addr field=ptr(widgetClass+0x70), n=0;field && n<128;field=ptr(field+24),++n) {
        if(!name(field+8,"UberGraphFrame") || readAt<int>(field+0x30)!=8) continue;
        frameOffset=readAt<int>(field+0x44);
        break;
    }
    if(frameOffset<0x300 || frameOffset>0x4000 || frameOffset%8) return false;
    musicEntry=721+delta;
    selectorStart=750+delta;
    return true;
}

// Closing settings leaves the widget alive and its Visibility unchanged.
// CommonActivatableWidget::bIsActive is set only while its panel is open.
bool settingsActive(Addr chunks, int count) {
    constexpr Addr activeOffset = 0x3e0;
    static Addr settings = 0;
    static int previousCount = 0, retry = 0;
    auto isSettings = [](Addr obj) {
        return obj && name(obj, "BPUI_Setting_C") && name(ptr(obj+16), "BPUI_Setting_C");
    };
    if (settings && !isSettings(settings)) {
        settings = 0;
        retry = 0;
    }
    // Normally the first visit adds objects. Occasionally UE reuses slots.
    // Avoid scanning the full array on every poll while the user is idle.
    if (!settings && (count != previousCount || retry-- <= 0)) {
        previousCount = count;
        retry = 7;
        for (int i = count - 1; i >= 0; --i) {
            Addr chunk = ptr(chunks + (i >> 16)*8);
            Addr obj = chunk ? ptr(chunk + (i & 65535)*24) : 0;
            if (isSettings(obj)) {
                settings = obj;
                break;
            }
        }
    }
    return settings && readAt<uint8_t>(settings + activeOffset) == 1;
}

int poll(int requested, bool hasVideo) {
    if (!locate() || !resolveTables()) return 0;
    Addr table = base + objects;
    int count = readAt<int>(table + 36);
    Addr chunks = ptr(table+16);
    if (!chunks || count < 50000) return 0;
    if (count > 300000) return armed ? -1 : 0;
    if (count < cursor) cursor = 0;
    // Name entries may still be under construction. Retry until the UI is ready.
    if (!instance || !graph || !loginClass || !widgetClass) {
        for (int i = cursor; i < count; ++i) {
            Addr chunk = ptr(chunks + (i >> 16)*8);
            Addr obj = chunk ? ptr(chunk + (i & 65535)*24) : 0;
            if (!obj) continue;
            Addr cls = ptr(obj+16);
            if (name(obj,"BPUI_UpdaterBG_C")) {
                if (name(cls,"WidgetBlueprintGeneratedClass")) widgetClass = obj;
                else if (cls && cls == widgetClass) instance = obj;
            } else if (name(obj,"ExecuteUbergraph_BPUI_UpdaterBG")) graph = obj;
            else if (name(obj,"BPUI_Login_C")) {
                if (name(cls,"WidgetBlueprintGeneratedClass")) loginClass = obj;
                else if (cls && cls == loginClass) login = obj;
            }
        }
        cursor = count;
        if (!instance || !graph || !widgetClass || !loginClass) {
            if (count > 90000) cursor = 0;
            return 0;
        }
    }
    if (ptr(instance+16)!=widgetClass || !name(instance,"BPUI_UpdaterBG_C") ||
        !name(graph,"ExecuteUbergraph_BPUI_UpdaterBG")) return -1;
    if(!armed && !validate(graph,ptr(graph+96))) return 0;
    Addr frame = ptr(instance+frameOffset);
    if (!frame) return playing ? -1 : 0;
    int entry = readAt<int>(frame), index = readAt<int>(frame+40);
    if (entry == 605) return -1;
    if (!armed) {
        Addr script = ptr(graph+96);
        if (index || entry == musicEntry) return -1; // never superimpose two tracks
        if (requested == 4) {
            // No matching branch for Index 1..3. The prepared local track plays instead.
            for (int i=0;i<3;++i) *reinterpret_cast<uint8_t*>(script+selectorStart+48*i) = 0;
        }
        armed = true;
        __android_log_print(ANDROID_LOG_INFO,"NteLogin","login ready, music=%d",requested);
    }
    if (entry == musicEntry && index >= 1 && index <= 3) playing = true;
    if (!playing) return 0;
    // UE reuses slots left by the updater. A newly created login screen may
    // precede the previous high-water mark even when the object count grows.
    if (!login) {
        // Search from the newest widgets and check only class identity.
        for (int i=count-1; i>=0; --i) {
            Addr chunk = ptr(chunks + (i >> 16)*8);
            Addr obj = chunk ? ptr(chunk + (i & 65535)*24) : 0;
            if (obj && ptr(obj+16)==loginClass && name(obj,"BPUI_Login_C")) {
                login=obj;
                break;
            }
        }
    }
    if (login && (ptr(login+16)!=loginClass || !name(login,"BPUI_Login_C"))) return -1;
    if (!login) return 1;
    return hasVideo && settingsActive(chunks, count) ? 3 : 2;
}
}
extern "C" JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_NteLoginPlayer_poll(JNIEnv*, jobject, jint mode, jboolean hasVideo) {
    int state = poll(mode, hasVideo);
    if (state < 0) __android_log_print(ANDROID_LOG_INFO,"NteLogin","leaving login, armed=%d playing=%d",armed,playing);
    return state;
}
