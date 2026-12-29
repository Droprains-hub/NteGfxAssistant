#pragma once
// Included in nte_hook.cpp, alongside the existing FName, FText and FPS helpers.
// Only the UI thread builds list items. The worker owns config I/O and t.MaxFPS.
namespace SettingsMenu {
using Addr = uintptr_t;
using namespace FrameOptions;
struct Profile {
    const char *id;
    uint32_t rows, refresh, choose, clear, add, select, grow, settings;
};
// The same three settings classes have been checked in each build. Ignore other
// game versions until their data and widget layouts have been checked as well.
constexpr Profile profiles[] = {
    {"2dee8b2c92e5d435f4bd2eefbf4f862b30283fa6",
     0x9aab588,0xbc78798,0xbc755c4,0xb3f3aa0,0xb3f3bb4,0xb3f3e14,0x2a7fe00,0xae6df48},
    {"805fc840976a163db73b1e5c476cfaf97d2496b3",
     0x9aab4d8,0xbc76f50,0xbc73d7c,0xb3f21c0,0xb3f22d4,0xb3f2534,0x2a7fe00,0xae6c6b4},
    {"82bb1fde3edb9aa73d7b8c51b42019508301ed7e",
     0x9aa8c9c,0xbc6172c,0xbc74930,0xb3e3e20,0xb3e3f34,0xb3e4194,0x2a7de00,0xae6252c}
};

struct Rows { Addr *data; int count, capacity; };
struct Section {
    FStringRaw key;
    FTextRaw label;
    uint8_t icon[0xa0];
};
struct alignas(8) Slot {
    Addr rowType;
    uint8_t category, pad[7];
    uint64_t platform;
    FTextRaw title;
    uint8_t type, padding[7];
    Addr table;
    uint32_t id, number;
    uint8_t rest[0x80];
};
static_assert(sizeof(Section)==0xc0 && sizeof(Slot)==0xc0 && offsetof(Slot, id)==0x38);
using ListFn = void (*)(Addr, Rows *, uint8_t);
using RefreshFn = void (*)(Addr, bool);
using ChoiceFn = void (*)(Addr, Addr, const FStringRaw *, int, const Section *);
ListFn originalRows = nullptr;
RefreshFn originalRefresh = nullptr;
ChoiceFn originalChoice = nullptr;
void (*clear)(Addr);
void (*add)(Addr, const Section *);
void (*selectAt)(Addr, int);
int (*grow)(int, Rows *, int *);
Addr (*userSettings)();
std::atomic<bool> installed{false}, enabled{false};
std::atomic<int> selected{Off}, pending{Off}, binds{0}, lists{0}, clicks{0};
std::atomic<int> funClicks[3]{};
bool unsupported = false;

template<typename T> T get(Addr a) {
    T out{};
    if (a) Read(a, out);
    return out;
}

int requested() {
    return Target(g_target_fps.load(),enabled.load(),selected.load());
}
void updateState() {
    const int save = pending.exchange(Off);
    if (Index(save) >= 0) {
        char file[512], tmp[512];
        snprintf(file,sizeof(file),"%sframe-choice",kConfigDir);
        snprintf(tmp,sizeof(tmp),"%sframe-choice.tmp",kConfigDir);
        bool ok = false;
        if (FILE *f = fopen(tmp,"we")) {
            const bool written = fprintf(f,"%d\n",save)>0;
            ok = fclose(f)==0 && written && rename(tmp,file)==0;
        }
        if (!ok) {
            int empty = Off;
            pending.compare_exchange_strong(empty,save);
        }
    }
    bool want = installed && !g_target_fps && FileExists("frame-menu") && !FileExists("fps");
    if (want == enabled) return;
    if (want) {
        auto stored = ReadConfigFile("frame-choice");
        int value=Off;
        for (int rate : Rates) if (stored==std::to_string(rate)) value=rate;
        selected=value;
        enabled=true;
    } else {
        enabled=false;
        selected=Off;
    }
}
void status(FILE *f) {
    fprintf(f,"menu_installed=%d\nmenu_active=%d\nmenu_selected=%d\nmenu_lists=%d\nmenu_binds=%d\nmenu_clicks=%d\nmenu_fun=%d,%d,%d\n",
        int(installed.load()),int(enabled.load()), selected.load(),lists.load(),binds.load(),clicks.load(),
        funClicks[0].load(),funClicks[1].load(),funClicks[2].load());
}

// Static backing for the three UI-only rows. No original DT record is changed.
// The list owns pointers only. UE copies keys and retains FText on insertion.
Slot fun[3]{};
constexpr uint32_t firstNumber = 73001;
constexpr const char16_t *titles[] = {u"DLSS",u"光线追踪",u"路径追踪"};
constexpr const char16_t *labels[] = {u"30",u"45",u"60",u"90",u"120",u"144",u"165",u"不限制",u"关",u"喵？"};
constexpr int funStart=Count;
constexpr int sectionCount=Count+2;
static_assert(sizeof(labels)/sizeof(labels[0])==sectionCount);
char16_t keys[sectionCount][5]{};
Section sections[sectionCount]{};
uint32_t fpsId=0;
bool labelsReady=false;
int funSelection[3]{};
thread_local bool binding=false;

bool makeText(const char16_t *s,FTextRaw &out) {
    int n=0;while(s[n]) ++n;
    return BuildFText(reinterpret_cast<const uint16_t *>(s),n,out);
}
bool prepareLabels() {
    if (labelsReady) return true;
    static bool tried=false;
    if (tried) return false;
    tried=true;
    for(int i=0;i<sectionCount;++i) {
        auto &s=sections[i];
        // Internal negative section keys cannot index a stock option table.
        keys[i][0]=u'-'; keys[i][1]=u'9'; keys[i][2]=u'7'; keys[i][3]=u'0'+i;
        s.key={keys[i],5,5};
        if (!makeText(labels[i],s.label)) return false;
    }
    for (int i=0;i<3;++i) if (!makeText(titles[i],fun[i].title)) return false;
    return labelsReady=true;
}

void buildRows(Addr db, Rows *rows, uint8_t category) {
    originalRows(db,rows,category);
    if (!installed || category!=0 || !rows || !rows->data || rows->count<1 ||
        rows->count>100 || rows->capacity<rows->count || rows->capacity>512) return;
    const Slot *fps=nullptr;
    int insert=0;
    for(int i=0;i<rows->count;++i) {
        auto *r=reinterpret_cast<const Slot *>(rows->data[i]);
        if (!r || r==&fun[0] || r==&fun[1] || r==&fun[2]) return;
        if (r->category || r->type || !r->table || r->number) continue;
        if (ResolveName(r->id)=="Graphics_FPS") {
            fps=r;
            insert=i+1;
        }
    }
    if (!fps || !prepareLabels()) return;
    fpsId=fps->id;
    ++lists;
    for(int i=0;i<3;++i) {
        auto &s=fun[i];
        s.rowType=fps->rowType;
        s.platform=fps->platform;
        s.table=fps->table;
        s.id=fpsId;
        s.number=firstNumber+i;
        // No option events or GPU settings on these rows.
    }
    if (rows->capacity<rows->count+3) grow(0x808,rows,&rows->capacity);
    if (!rows->data || rows->capacity<rows->count+3) return;
    memmove(rows->data+insert+3,rows->data+insert,(rows->count-insert)*sizeof(Addr));
    for(int i=0;i<3;++i) rows->data[insert+i]=reinterpret_cast<Addr>(&fun[i]);
    rows->count+=3;
}

enum { Other=-2, Fps=-1 };
int row(Addr slot) {
    if (!fpsId || !slot || get<uint32_t>(slot+0xae0)!=fpsId || get<uint8_t>(slot+0xad0)!=0) return Other;
    const auto number=get<uint32_t>(slot+0xae4);
    if (number==0) return Fps;
    return number>=firstNumber && number<firstNumber+3 ? int(number-firstNumber) : Other;
}
int initialIndex(Addr box) {
    int i=Index(selected.load());
    if (i>=0) return i;
    int original=get<int>(box+0x1480);
    if (original<0 || original>3) original=0;
    const Addr settings=userSettings();
    if (settings) {
        const float value=get<float>(settings+0xc8);
        for (int n=0;n<Count-1;++n) if (value==float(Rates[n])) return n;
        if (value==0.f) return Count-1;
    }
    return original==3 ? Index(120) : original;
}

void refreshRow(Addr slot,bool reset) {
    const int which = installed && !binding ? row(slot) : Other;
    if (which==Other || (which==Fps && !enabled)) {
        originalRefresh(slot,reset);
        return;
    }
    binding=true;
    // Let UE set up the recycled widget, scroll bounds and input delegates.
    // Use the stock row handle just for the synchronous stock binding pass.
    auto *number=reinterpret_cast<uint32_t *>(slot+0xae4);
    const auto saved=*number;
    if (which>=0) *number=0;
    originalRefresh(slot,reset);
    if (which>=0) *number=saved;
    const Addr box=get<Addr>(slot+0xa60);
    if (box && get<Addr>(box+0x658) && labelsReady) {
        const int index=which==Fps ? initialIndex(box) : funSelection[which];
        const int count=which==Fps ? Count : 2;
        const int start=which==Fps ? 0 : funStart;
        clear(box);
        for(int i=0;i<count;++i) add(box,&sections[start+i]);
        if (get<int>(box+0x1478)==count) {
            selectAt(box,index);
            if (which==Fps) {
                int empty=Off;
                selected.compare_exchange_strong(empty,Rates[index]);
                ++binds;
            }
        }
    }
    binding=false;
}

void choose(Addr slot,Addr widget,const FStringRaw *word,int index,const Section *section) {
    const int which=installed ? row(slot) : Other;
    if (which==Other) return originalChoice(slot,widget,word,index,section);
    if (binding) return;
    int key=-1;
    if (section && section->key.num==5 && section->key.data) {
        for(int i=0;i<sectionCount;++i)
            if (!memcmp(section->key.data,keys[i],sizeof(keys[i]))) { key=i;break; }
    }
    if (which>=0) {
        if (key==funStart || key==funStart+1) {
            funSelection[which]=key-funStart;
            ++funClicks[which];
        }
        return;
    }
    if (key<0) return originalChoice(slot,widget,word,index,section);
    if (enabled && key<Count) {
        selected=Rates[key];
        pending=Rates[key];
        ++clicks;
    }
}

const Profile *profile() {
    uint8_t id[20];
    if (!Pread(g_module.base+0x318,id,sizeof(id))) return nullptr;
    char text[41]{};
    for (int i=0;i<20;++i) snprintf(text+i*2,3,"%02x",id[i]);
    for (const auto &p : profiles) if (!strcmp(text,p.id)) return &p;
    return nullptr;
}
bool verified(const Profile &p) {
    const uint32_t offsets[]={p.rows,p.refresh,p.choose,p.clear,p.add,p.select,p.grow,p.settings};
    const uint64_t prologues[]={0xa9067bfdd10243ffULL,0xa9016ffca9ba7bfdULL,
        0xa9047bfdd10243ffULL,0xa9027bfdd10143ffULL,0xa9097bfdd10343ffULL,
        0xa9027bfdd10183ffULL,0xa9015ff8a9bc7bfdULL,0xf9000bf3a9be7bfdULL};
    for(int i=0;i<8;++i) {
        auto pc=g_module.base+offsets[i];
        if (!InModuleText(pc) || get<uint64_t>(pc)!=prologues[i]) return false;
    }
    return true;
}
void install() {
    if (unsupported || installed) return;
    const Profile *p=profile();
    if (!p || !verified(*p)) {unsupported=true;return;}
    if (!ValidateNameTable() || !ensureTextConversion()) return;
    auto addr=[](uint32_t offset){return reinterpret_cast<void *>(g_module.base+offset);};
    clear=reinterpret_cast<decltype(clear)>(addr(p->clear));
    add=reinterpret_cast<decltype(add)>(addr(p->add));
    selectAt=reinterpret_cast<decltype(selectAt)>(addr(p->select));
    grow=reinterpret_cast<decltype(grow)>(addr(p->grow));
    userSettings=reinterpret_cast<decltype(userSettings)>(addr(p->settings));
    unsupported=true; // Never patch an entry twice after a partial installation.
    A64HookFunction(addr(p->choose),reinterpret_cast<void *>(choose),reinterpret_cast<void **>(&originalChoice));
    if (!originalChoice) return;
    A64HookFunction(addr(p->refresh),reinterpret_cast<void *>(refreshRow),reinterpret_cast<void **>(&originalRefresh));
    if (!originalRefresh) return;
    A64HookFunction(addr(p->rows),reinterpret_cast<void *>(buildRows),reinterpret_cast<void **>(&originalRows));
    installed=originalRows!=nullptr;
}
}
