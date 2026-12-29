#pragma once
// CN 451 Unity scripting API. Cache metadata, never unrooted managed objects.
// All calls below run on the Unity player thread between renders.
_Static_assert(sizeof(void *) == 8, "Zenless requires ARM64");
typedef void *Ref;
typedef Ref (*Invoke)(Ref, Ref, void **, Ref *);
typedef struct {
    Ref (*find)(const char *, const char *, const char *);
    Ref (*method)(Ref, const char *, int);
    Ref (*parent)(Ref);
    const char *(*name)(Ref);
    Ref (*next_method)(Ref, void **);
    const char *(*method_name)(Ref);
    unsigned (*nargs)(Ref);
    Ref (*param)(Ref, unsigned);
    Ref (*from_type)(Ref);
    Ref (*next_field)(Ref, void **);
    const char *(*field_name)(Ref);
    int (*field_flags)(Ref);
    size_t (*offset)(Ref);
    Ref (*field_type)(Ref);
    Ref (*class_of)(Ref);
    Ref (*type_of)(Ref);
    Ref (*string)(const char *);
    const uint16_t *(*chars)(Ref);
    int (*length)(Ref);
    Invoke call;
    uintptr_t engine, logic;
    uintptr_t code_start, code_end;
} Scripting;
static _Thread_local Scripting ui;
static int check_player(struct dl_phdr_info *lib, size_t size, void *data) {
    (void)size;
    Scripting *s = data;
    const char *name = strrchr(lib->dlpi_name, '/');
    name = name ? name + 1 : lib->dlpi_name;
    if (!strcmp(name, "libil2cpp.so")) {
        if (!matching_logic(lib)) return 0;
        s->logic = lib->dlpi_addr;
        for (int i = 0; i < lib->dlpi_phnum; i++) {
            const ElfW(Phdr) *h = lib->dlpi_phdr + i;
            if (h->p_type == PT_LOAD && (h->p_flags & PF_X)) {
                s->code_start = s->logic + h->p_vaddr;
                s->code_end = s->code_start + h->p_memsz;
            }
        }
    } else if (!strcmp(name, "libunity.so") && lib->dlpi_addr == unity.base) {
        static const Pin api[] = {
            {0xa49698, 0xd10183ff}, {0xa497f8, 0xaa1403e1}, {0xa49800, 0x97ffe8bd},
            {0x561b64, 0x94139ecd}, {0xa4331c, 0xf81f0ffe}, {0xa43324, 0x9119c108},
            {0xa433b8, 0x2a1f03e3}, {0xa433c0, 0x14000001}, {0xa432dc, 0x90008488},
            {0xa432e0, 0x911a2108}, {0xa433a8, 0x90008488}, {0xa433ac, 0x91198108},
            {0xa4432c, 0xd0007ed5}, {0xa4433c, 0xf94362b5}, {0xa44340, 0xf90007ff},
            {0xa44344, 0xf94002a8}, {0xa44348, 0xd63f0100}, {0xa44378, 0xf94002a8},
            {0x8e8e88, 0x94056d26}, {0x8e8ea4, 0x94056cd8}, {0x8e8eb8, 0x94056cc1},
            {0xa44410, 0xf0008468}, {0xa44414, 0x91196108}, {0xa441bc, 0xf81f0ffe},
            {0xa441c4, 0x911e4108}, {0xa441d8, 0xf81f0ffe}, {0xa441e0, 0x911e2108},
            {0xa44204, 0xf81f0ffe}, {0xa4420c, 0x911e8108}, {0xa44220, 0xf0008468},
            {0xa44224, 0x911ea108}, {0xa4457c, 0xf0008468}, {0xa44580, 0x911b4108},
            {0xa431cc, 0xf81f0ffe}, {0xa431d4, 0x91238108}, {0xa43190, 0xf81f0ffe},
            {0xa43198, 0x91244108}, {0xa431bc, 0x90008488}, {0xa431c0, 0x91246108},
            {0xa435d4, 0x90008488}, {0xa435d8, 0x91236108}, {0xa438dc, 0x90008488},
            {0xa438e0, 0x9124c108}, {0xa43274, 0xf81f0ffe}, {0xa43280, 0x911b8108},
            {0xa43294, 0x9128a108}, {0xa43cf4, 0xf81f0ffe}, {0xa43cfc, 0x91272108},
            {0xa43d10, 0xf81f0ffe}, {0xa43d18, 0x91270108}, {0xa43c40, 0xf81f0ffe},
            {0xa43c48, 0x9127a108}, {0xa43688, 0xaa1303e3}, {0xa4368c, 0xf942c508},
            {0xa43690, 0xf9400108},
        };
        if (matches(lib, api, sizeof api / sizeof api[0]) && contains(lib, 0x1ad3998, 8, PF_R | PF_W) &&
            contains(lib, 0x1a1e6c0, 8, PF_R) && contains(lib, 0x1ad3640, 8, PF_R | PF_W))
            s->engine = lib->dlpi_addr;
    }
    return 0;
}
static inline const char *class_name(Ref cls) {
    return cls ? ui.name(cls) : "-";
}
static inline const char *object_name(Ref object) {
    return object ? class_name(ui.class_of(object)) : "-";
}
static inline Ref core(const char *type) {
    return ui.find("UnityEngine.CoreModule.dll", "UnityEngine", type);
}
static inline Ref logic(const char *type) {
    return ui.find("Logic.dll", "MoleMole", type);
}
static inline Ref run(Ref method, Ref self, void **args) {
    if (!method) return NULL;
    Ref exception = NULL;
    Ref value = ui.call(method, self, args, &exception);
    if (exception) return NULL;
    return value;
}
static bool setup_ui(void) {
    if (!unity.base) return false;
    Scripting s = {0};
    dl_iterate_phdr(check_player, &s);
    if (!s.engine || !s.logic) return false;
    const uintptr_t b = s.engine;
    s.call = *(Invoke const *)(b + 0x1ad3998);
    if ((uintptr_t)s.call < s.code_start || (uintptr_t)s.call >= s.code_end || ((uintptr_t)s.call & 3))
        return false;
    s.find = (void *)(b + 0xa49698);
    s.method = (void *)(b + 0xa433b8);
    s.parent = (void *)(b + 0xa432dc);
    s.name = (void *)(b + 0xa4331c);
    s.next_method = (void *)(b + 0xa433a8);
    s.method_name = (void *)(b + 0xa431cc);
    s.nargs = (void *)(b + 0xa43190);
    s.param = (void *)(b + 0xa431bc);
    s.from_type = (void *)(b + 0xa4457c);
    if (*(const uintptr_t *)(b + 0x1a1e6c0) != b + 0x1ad3640) return false;
    s.next_field = *(Ref(*const *)(Ref, void **))(b + 0x1ad3640);
    if ((uintptr_t)s.next_field < s.code_start || (uintptr_t)s.next_field >= s.code_end ||
        ((uintptr_t)s.next_field & 3))
        return false;
    s.field_name = (void *)(b + 0xa441bc);
    s.field_flags = (void *)(b + 0xa441d8);
    s.offset = (void *)(b + 0xa44204);
    s.field_type = (void *)(b + 0xa44220);
    s.class_of = (void *)(b + 0xa438dc);
    s.type_of = (void *)(b + 0xa43274);
    s.string = (void *)(b + 0xa43c40);
    s.chars = (void *)(b + 0xa43cf4);
    s.length = (void *)(b + 0xa43d10);
    ui = s;
    Ref screen = core("Screen");
    if (!screen || strcmp(class_name(screen), "Screen")) return false;
    Ref getter = ui.method(screen, "get_width", 0);
    if (!getter || ui.nargs(getter) != 0 || strcmp(ui.method_name(getter), "get_width")) return false;
    Ref width = run(getter, NULL, NULL);
    if (!width || strcmp(object_name(width), "Int32")) return false;
    int w;
    memcpy(&w, (const char *)width + 16, 4);
    if (w < 200 || w > 8192 || w != ((GetInt)(b + GET_WIDTH))()) return false;
    Ref vector = core("Vector3");
    if (!vector || strcmp(class_name(vector), "Vector3")) return false;
    Ref field = ((Ref(*)(Ref, const char *))(b + 0xa44410))(vector, "x");
    if (!field || strcmp(ui.field_name(field), "x")) return false;
    void *it = NULL;
    Ref f;
    int seen = 0;
    while ((f = ui.next_field(vector, &it)) && ++seen <= 32) {
        if (f == field) {
            Ref ty = ui.field_type(f);
            return ty && !strcmp(class_name(ui.from_type(ty)), "Single") && !(ui.field_flags(f) & 16);
        }
    }
    return false;
}

typedef struct {
    Ref data;
    int count;
} ElementArray;
static inline Ref classof(Ref obj) {
    return obj ? ui.class_of(obj) : NULL;
}
static inline bool is(Ref obj, const char *name) {
    return obj && !strcmp(object_name(obj), name);
}
static inline Ref op(Ref type, const char *name, int argc) {
    return type ? ui.method(type, name, argc) : NULL;
}
static inline Ref property(Ref obj, const char *name) {
    return obj ? run(op(classof(obj), name, 0), obj, NULL) : NULL;
}
static inline Ref named_field(Ref type, const char *key) {
    if (!type) return NULL;
    Ref f = ((Ref(*)(Ref, const char *))(ui.engine + 0xa44410))(type, key);
    return f && !(ui.field_flags(f) & 16) && !strcmp(ui.field_name(f), key) ? f : NULL;
}
static inline Ref fieldclass(Ref f) {
    return f ? ui.from_type(ui.field_type(f)) : NULL;
}
static inline Ref fieldat(Ref type, const char *name) {
    for (int i = 0; type && i < 12; i++, type = ui.parent(type)) {
        Ref f = named_field(type, name);
        if (f) return f;
    }
    return NULL;
}
static inline bool readfield(Ref v, Ref f, void *p, size_t n) {
    if (!v || !f) return false;
    size_t offset = ui.offset(f);
    if (offset < 16 || offset > 0x10000 || n > 64 || (ui.field_flags(f) & 16)) return false;
    memcpy(p, (const char *)v + offset, n);
    return true;
}
static inline Ref member(Ref obj, const char *name, const char *type) {
    Ref f = fieldat(classof(obj), name), result = NULL;
    if (f && !strcmp(class_name(fieldclass(f)), type)) readfield(obj, f, &result, sizeof result);
    return result;
}
static inline int number(Ref obj, const char *name, const char *type) {
    Ref f = fieldat(classof(obj), name);
    int result = -999;
    if (f && !strcmp(class_name(fieldclass(f)), type)) readfield(obj, f, &result, 4);
    return result;
}
static inline int unbox_int(Ref obj, int def) {
    if (is(obj, "Int32")) memcpy(&def, (const char *)obj + 16, 4);
    return def;
}
static inline Ref overload(Ref cls, const char *name, unsigned count, const char *first) {
    for (int depth = 0; cls && depth < 12; depth++, cls = ui.parent(cls)) {
        Ref m;
        void *it = NULL;
        while ((m = ui.next_method(cls, &it))) {
            if (ui.nargs(m) != count || strcmp(ui.method_name(m), name)) continue;
            if (!first || (count && !strcmp(class_name(ui.from_type(ui.param(m, 0))), first))) return m;
        }
    }
    return NULL;
}
static inline ElementArray array_of_refs(Ref items, int limit) {
    ElementArray out = {NULL, 0};
    if (!items || !strstr(object_name(items), "[]")) return out;
    uintptr_t n;
    memcpy(&n, (const char *)items + 24, sizeof n);
    if (n > (unsigned)limit) return out;
    out.data = items;
    out.count = (int)n;
    return out;
}
static inline Ref array_item(ElementArray a, int i) {
    Ref item = NULL;
    if (a.data && i >= 0 && i < a.count)
        memcpy(&item, (const char *)a.data + 32 + i * sizeof item, sizeof item);
    return item;
}
static inline Ref objects_of(Ref cls, bool includeInactive) {
    if (!cls) return NULL;
    Ref method = includeInactive ? overload(core("Resources"), "FindObjectsOfTypeAll", 1, "Type")
                                 : overload(core("Object"), "FindObjectsOfType", 1, "Type");
    if (!method) return NULL;
    Ref type = ui.type_of(cls);
    return type ? run(method, NULL, (void *[]){type}) : NULL;
}
static inline int list_count(Ref list) {
    return list ? unbox_int(property(list, "get_Count"), -1) : -1;
}
static inline bool string_eq(Ref s, const uint16_t *want) {
    if (!is(s, "String")) return false;
    int n = ui.length(s);
    if (n < 0 || n > 128) return false;
    const uint16_t *val = ui.chars(s);
    for (int i = 0; i < n; i++)
        if (!want[i] || want[i] != val[i]) return false;
    return !want[n];
}

static inline bool exec_method(Ref method, Ref self, void **args) {
    if (!method) return false;
    Ref e = NULL;
    ui.call(method, self, args, &e);
    return !e;
}
static inline const char *param(Ref m, unsigned i) {
    return m && ui.nargs(m) > i ? class_name(ui.from_type(ui.param(m, i))) : "-";
}
static inline Ref returns(Ref m) {
    Ref t = m ? ((Ref(*)(Ref))(ui.engine + 0xa435d4))(m) : NULL;
    return t ? ui.from_type(t) : NULL;
}

static inline Ref tr(Ref o) {
    return property(o, "get_transform");
}
static inline Ref parent(Ref t) {
    return property(t, "get_parent");
}
static inline Ref go(Ref o) {
    return property(o, "get_gameObject");
}
static inline Ref child(Ref t, int i) {
    return t ? run(op(classof(t), "GetChild", 1), t, (void *[]){&i}) : NULL;
}
static inline int children(Ref t) {
    return unbox_int(property(t, "get_childCount"), 0);
}
static inline Ref component(Ref obj, Ref type) {
    Ref m = overload(classof(obj), "GetComponent", 1, "Type");
    Ref c = type && m ? ui.type_of(type) : NULL;
    return c ? run(m, obj, (void *[]){c}) : NULL;
}
static inline bool unbox_bool(Ref v) {
    return is(v, "Boolean") && *((unsigned char *)v + 16) == 1;
}
static inline Ref ui_type(const char *name) {
    return ui.find("UnityEngine.UI.dll", "UnityEngine.UI", name);
}
static inline bool opt(Ref v, const char *method, bool b) {
    return exec_method(op(classof(v), method, 1), v, (void *[]){&b});
}
static inline int instance(Ref obj) {
    return unbox_int(property(obj, "GetInstanceID"), 0);
}
static inline bool visible(Ref t) {
    return unbox_bool(property(go(t), "get_activeInHierarchy"));
}

// Resolve through the engine's instance table. An object ID can disappear
// between frames when the game recycles a row or switches settings pages.
static inline Ref by_id(int id) {
    Ref get = id ? overload(core("Object"), "FindObjectFromInstanceID", 1, "Int32") : NULL;
    return get ? run(get, NULL, (void *[]){&id}) : NULL;
}
static bool player_ready(void) {
    static _Thread_local uintptr_t initialized;
    if (!unity.base || !(unity.flags & SCREEN)) return false;
    if (initialized == unity.base && ui.engine == initialized) return true;
    if (!screen_manager() || !setup_ui()) return false;
    if (!string_eq(ui.string("30"), u"30")) return false;
    initialized = unity.base;
    return true;
}
