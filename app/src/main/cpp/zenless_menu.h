#pragma once

// Keep the game's two data indices untouched. Every visible choice is an
// independent copy of the native option in the existing dropdown Content.
enum { FPS_COUNT = 7, FUN_COUNT = 3, UNSUPPORTED = -2, MENU_OPEN = 1 };
static const struct {
    int fps;
    const char *label;
    const uint16_t *caption;
} choices[] = {{30, "30", u"30"},    {60, "60", u"60"},    {90, "90", u"90"},        {120, "120", u"120"},
               {144, "144", u"144"}, {165, "165", u"165"}, {-1, "不限制", u"不限制"}};
static const char *const fun_values[] = {"开启", "你关得掉吗？",
                                         "<size=21>【此选项仅供娱乐，无任何作用】</size>"};
static const char *const fun_titles[] = {"DLSS", "光线追踪", "路径追踪"};
static const char *const fun_names[] = {"ZenlessDLSS", "ZenlessRayTracing", "ZenlessPathTracing"};
static const char *const fun_control = "Root/GeneralDropDownBox";
static const char *const option_text = "Label/Content/Text";

static int choice_index(int rate) {
    for (int i = 0; i < FPS_COUNT; i++)
        if (choices[i].fps == rate) return i;
    return -1;
}

typedef struct {
    int controller_id, dropdown_id, extra_ids[FUN_COUNT];
    int pending_extra, pending_ticks, showing_extra;
} Menu;
static _Thread_local Menu menu;

typedef struct {
    float x, y;
} Vec2;
typedef struct {
    float x, y, z;
} Vec3;
typedef struct {
    float x, y, w, h;
} Box;
static inline bool unbox(Ref v, const char *kind, void *out, size_t n) {
    if (!is(v, kind)) return false;
    memcpy(out, (const char *)v + 16, n);
    return true;
}
static inline bool rectangle(Ref transform, Box *box) {
    return unbox(property(transform, "get_rect"), "Rect", box, sizeof *box);
}
static inline bool as_point(Ref t, const char *name, Vec3 *p) {
    Ref m = overload(classof(t), name, 1, "Vector3");
    return m && unbox(run(m, t, (void *[]){p}), "Vector3", p, sizeof *p);
}
static inline bool center_in(Ref root, Ref target, Vec3 *p) {
    Box b;
    if (!rectangle(target, &b)) return false;
    *p = (Vec3){b.x + b.w * .5f, b.y + b.h * .5f, 0};
    return as_point(target, "TransformPoint", p) && as_point(root, "InverseTransformPoint", p);
}
static inline bool set_value(Ref v, const char *n, void *arg) {
    return exec_method(op(classof(v), n, 1), v, (void *[]){arg});
}
static inline Ref find_component(Ref obj, const char *name) {
    Ref g = go(obj), m = overload(classof(g), "GetComponents", 1, "Type");
    Ref type = core("Component");
    Ref a = m && type ? run(m, g, (void *[]){ui.type_of(type)}) : NULL;
    ElementArray list = array_of_refs(a, 64);
    for (int i = 0; i < list.count; i++) {
        Ref item = array_item(list, i);
        if (is(item, name)) return item;
    }
    return NULL;
}
static inline Ref popup(Ref row) {
    Ref pop = member(row, "IKHMOMOIEMI", "UIGeneralDynamicTipsPopWindowController");
    Ref tip = member(pop, "FNGCCMJDHBA", "UIBaseDynamicTipsWidgetController");
    return is(tip, "UIGeneralDropDownTipsWidgetController") ? tip : NULL;
}
static inline Ref named_child(Ref t, const char *name) {
    Ref find = overload(classof(t), "Find", 1, "String");
    return find ? run(find, t, (void *[]){ui.string(name)}) : NULL;
}
static inline bool active(Ref t, bool state) {
    return opt(go(t), "SetActive", state);
}
static inline bool settext(Ref c, const char *s) {
    Ref text = ui.string(s), set = overload(classof(c), "set_text", 1, "String");
    return text && set && exec_method(set, c, (void *[]){text});
}
static inline Ref textof(Ref t, const char *path) {
    return component(named_child(t, path), ui_type("Text"));
}
static inline bool caption(Ref t, const char *path, const char *s) {
    return settext(textof(t, path), s);
}
static inline Ref clone_ui(Ref t, Ref p, const char *name) {
    Ref base = core("Object");
    if (!base || !t || !p) return NULL;
    Ref it = NULL, m, copy = NULL;
    while ((m = ui.next_method(base, &it))) {
        if (!strcmp(ui.method_name(m), "Instantiate") && ui.nargs(m) == 3 &&
            !strcmp(param(m, 0), "Object") && !strcmp(param(m, 1), "Transform") &&
            !strcmp(param(m, 2), "Boolean")) {
            copy = m;
            break;
        }
    }
    if (!copy) return NULL;
    bool world = false;
    Ref obj = run(copy, NULL, (void *[]){go(t), p, &world});
    if (!is(obj, "GameObject")) return NULL;
    exec_method(op(classof(obj), "set_name", 1), obj, (void *[]){ui.string(name)});
    return tr(obj);
}
static inline Ref add_ui(Ref t, Ref type) {
    Ref obj = go(t), method = overload(classof(obj), "AddComponent", 1, "Type");
    return method && type ? run(method, obj, (void *[]){ui.type_of(type)}) : NULL;
}
// Only remove a listener-bearing button on our new copy, never on the source.
static inline bool detach_copy_button(Ref v) {
    Ref destroy = overload(core("Object"), "DestroyImmediate", 1, "Object");
    if (!destroy || !v) return false;
    return exec_method(destroy, NULL, (void *[]){v});
}
static inline Ref add_toggle(Ref t, const char *old) {
    Ref btn = find_component(t, old);
    if (!btn || !detach_copy_button(btn)) return NULL;
    Ref toggle = add_ui(t, ui_type("Toggle"));
    if (!toggle) return NULL;
    opt(toggle, "set_isOn", false);
    return toggle;
}
static inline Ref popup_grid(Ref t) {
    Ref view = member(t, "_view", "EGIMHPGLNPB");
    return member(view, "MFGNLADMKFA", "GridLayoutGroup");
}
static inline bool touched(Ref t) {
    Ref v = component(t, ui_type("Toggle"));
    if (!unbox_bool(property(v, "get_isOn"))) return false;
    opt(v, "set_isOn", false);
    return true;
}
static inline Ref box_label(Ref r) {
    return member(member(r, "_view", "BFMNJANHHJD"), "EIPAIDNPJPE", "UILocalizationText");
}

static void sync_caption(Ref r, int selected) {
    if (selected < 0 || selected >= FPS_COUNT) return;
    Ref label = box_label(r);
    if (!label || string_eq(property(label, "get_text"), choices[selected].caption)) return;
    settext(label, choices[selected].label);
}

static void discard_copy(Ref item) {
    if (!item) return;
    active(item, false);
    exec_method(overload(core("Object"), "Destroy", 1, "Object"), NULL, (void *[]){go(item)});
}

static bool frame_row(Ref r) {
    // Graphics page / Enum_Graphic_FrameRateIndependent (CN 3.4.0).
    return is(r, "UISettingEnumWidgetController") && visible(r) &&
           number(r, "EKGNIJPFHAB", "ESystemSettingType") == 5 &&
           number(r, "NKJMFMJOCBG", "KOMHJMBIHHL") == 110 && box_label(r) &&
           string_eq(property(go(tr(r)), "get_name"), u"GeneralDropDownBox");
}

static Ref current_row(Ref cls) {
    Ref row = by_id(menu.controller_id);
    if (frame_row(row)) return row;
    ElementArray arr = array_of_refs(objects_of(cls, false), 64);
    for (int j = 0; j < arr.count; j++) {
        row = array_item(arr, j);
        if (frame_row(row)) return row;
    }
    return NULL;
}

static void add_fun_rows(Ref r) {
    Ref row = parent(parent(tr(r))), content = parent(row);
    if (!string_eq(property(go(row), "get_name"), u"GeneralSettingsListRow") ||
        !string_eq(property(go(content), "get_name"), u"Content") ||
        !component(content, ui_type("VerticalLayoutGroup")))
        return;
    for (int i = 0; i < FUN_COUNT; i++) {
        Ref extra = named_child(content, fun_names[i]);
        if (!extra) {
            extra = clone_ui(row, content, fun_names[i]);
            Ref box = named_child(extra, fun_control);
            if (!box || !add_toggle(box, "UIButtonEx") ||
                !caption(extra, "LabelPanel/Label", fun_titles[i]) ||
                !caption(box, "LabelPanel/Label/01/Text01", fun_values[0])) {
                discard_copy(extra);
                continue;
            }
        }
        menu.extra_ids[i] = instance(named_child(extra, fun_control));
    }
}

static void poll_fun_rows(Ref r) {
    // Ask the existing graphics selector to open its own popup, then place
    // that popup beside this row. No entertainment choice reaches the game.
    if (menu.pending_ticks > 0) {
        if (--menu.pending_ticks == 0) menu.pending_extra = 0;
        return;
    }
    for (int i = 0; i < FUN_COUNT; i++) {
        Ref box = by_id(menu.extra_ids[i]);
        if (!box || !touched(box)) continue;
        Ref button = find_component(r, "UIButtonEx");
        if (opt(button, "SimulatePointerClick", true)) {
            menu.pending_extra = i + 1;
            menu.pending_ticks = 15;
        }
        break;
    }
}
// The stock popup assumes two rows and has no drag range. Reuse its own
// viewport and mask with a ScrollRect. Clamped movement prevents blank ends.
static inline bool set_vec2(Ref t, const char *n, float x, float y) {
    Vec2 v = {x, y};
    return set_value(t, n, &v);
}
static inline Ref scroll_widget(Ref t) {
    Ref view = member(t, "_view", "EGIMHPGLNPB");
    return member(view, "NDJKJGFOGKA", "MonoUITableScrollV2");
}

static bool scrolling(Ref t, Ref list, int selected) {
    Ref root = tr(t), grid = popup_grid(t);
    Ref layout = component(root, ui_type("VerticalLayoutGroup"));
    Ref fit = component(root, ui_type("ContentSizeFitter"));
    Ref stock = scroll_widget(t);
    Vec2 cell, space;
    if (!layout || !fit || !stock || !list ||
        !unbox(property(grid, "get_cellSize"), "Vector2", &cell, sizeof cell) ||
        !unbox(property(grid, "get_spacing"), "Vector2", &space, sizeof space) ||
        !(cell.x >= 200 && cell.x <= 900 && cell.y >= 30 && cell.y <= 160 && space.y >= 0 &&
          space.y <= 40))
        return false;
    Ref sc = add_ui(root, ui_type("ScrollRect"));
    if (!sc) return false;
    float step = cell.y + space.y;
    float height = 5 * step + space.y, full = FPS_COUNT * step + space.y;
    float pos = step * (selected - 2);
    if (pos < 0) pos = 0;
    if (pos > full - height) pos = full - height;
    int clamped = 2;
    if (opt(layout, "set_enabled", false) && opt(fit, "set_enabled", false) &&
        opt(stock, "set_enabled", false) && opt(sc, "set_horizontal", false) &&
        opt(sc, "set_vertical", true) && set_value(sc, "set_viewport", root) &&
        set_value(sc, "set_content", list) && set_value(sc, "set_movementType", &clamped) &&
        set_vec2(root, "set_sizeDelta", cell.x, height) && set_vec2(list, "set_anchorMin", .5f, 1) &&
        set_vec2(list, "set_anchorMax", .5f, 1) && set_vec2(list, "set_pivot", .5f, 1) &&
        set_vec2(list, "set_sizeDelta", cell.x, full) && set_vec2(list, "set_anchoredPosition", 0, pos))
        return true;
    opt(sc, "set_enabled", false);
    opt(layout, "set_enabled", true);
    opt(fit, "set_enabled", true);
    opt(stock, "set_enabled", true);
    return false;
}

static inline void position_popup(Ref t, Ref box) {
    Ref pop = tr(t), holder = parent(pop), root = parent(parent(holder));
    Box bounds;
    Vec3 target, at;
    if (!rectangle(root, &bounds) || !center_in(root, box, &target) || !center_in(root, holder, &at))
        return;
    Box sz, anchor;
    if (!rectangle(pop, &sz) || !rectangle(box, &anchor)) return;
    bool below = target.y >= bounds.y + bounds.h * .5f;
    Vec3 dst;
    if (!unbox(property(pop, "get_localPosition"), "Vector3", &dst, sizeof dst)) return;
    Vec2 pivot;
    if (!unbox(property(pop, "get_pivot"), "Vector2", &pivot, sizeof pivot)) return;
    float y = target.y + (below ? -1 : 1) * (.5f * anchor.h + 9.f);
    y += (below ? pivot.y - 1 : pivot.y) * sz.h;
    float x = target.x - at.x;
    y -= at.y;
    if (dst.x != x || dst.y != y) {
        dst.x = x;
        dst.y = y;
        set_value(pop, "set_localPosition", &dst);
    }
}
static inline void mark(Ref item, bool selected) {
    Ref anim = find_component(item, "Animator");
    if (anim) opt(anim, "set_enabled", false);
    Ref sel = child(item, 0);
    active(sel, selected);
    Ref cg = find_component(sel, "CanvasGroup");
    float alpha = selected ? 1.0f : 0.0f;
    if (cg) set_value(cg, "set_alpha", &alpha);
    Ref text = textof(item, option_text);
    float s = selected ? 0.f : 1.f;
    set_value(text, "set_color", (float[4]){s, s, s, 1});
}

static bool create_choices(Ref tip, Ref list, int selected, bool fun) {
    Ref first = child(list, 0), second = child(list, 1);
    if (!find_component(first, "UITabButton") || !find_component(second, "UITabButton") ||
        !string_eq(property(textof(first, option_text), "get_text"), u"30") ||
        !string_eq(property(textof(second, option_text), "get_text"), u"60"))
        return false;
    Ref copies[FPS_COUNT] = {0};
    int count = fun ? FUN_COUNT : FPS_COUNT;
    for (int i = 0; i < count; i++) {
        Ref item = clone_ui(first, list, "ZenlessChoice");
        copies[i] = item;
        if (!item || !add_toggle(item, "UITabButton")) goto failure;
        Ref label = textof(item, option_text);
        if (fun && i == 2) opt(label, "set_supportRichText", true);
        if (!settext(label, fun ? fun_values[i] : choices[i].label)) goto failure;
        mark(item, selected == i);
    }
    if (active(first, false) && active(second, false) && (fun || scrolling(tip, list, selected)))
        return true;
failure:
    for (int i = 0; i < count; i++)
        discard_copy(copies[i]);
    active(first, true);
    active(second, true);
    return false;
}

static void close_pop(Ref t) {
    exec_method(op(classof(t), "CloseParent", 0), t, NULL);
}

static bool update_stock(Ref ctx, int index) {
    // Preserve the game's 30/60 preferences and its high-load confirmation.
    // The game never sees an out-of-range index.
    if (index < 0 || index > 1) return false;
    Ref action = member(ctx, "OnValueChange", "Action`2");
    Ref invoke = op(classof(action), "Invoke", 2);
    if (strcmp(param(invoke, 0), "Int32") || strcmp(param(invoke, 1), "Boolean")) return false;
    bool from_ui = true;
    return exec_method(invoke, action, (void *[]){&index, &from_ui});
}

static int poll_choices(Ref row, Ref t, Ref list, int selected) {
    Ref ctx = member(t, "POMFIEJNIPE", "UIGeneralDropDownControllerContext");
    int stock = number(ctx, "defaultSelectIndex", "Int32");
    int id = instance(list);
    if (!id || stock < 0 || stock > 1) return MENU_OPEN;
    if (menu.dropdown_id != id) {
        if (children(list) != 2) return MENU_OPEN;
        int fun = menu.pending_extra;
        int index = fun ? 0 : (selected < 0 ? stock : selected);
        if (!create_choices(t, list, index, fun != 0)) {
            if (fun) close_pop(t);
            return MENU_OPEN;
        }
        menu.dropdown_id = id;
        menu.showing_extra = fun;
        menu.pending_extra = menu.pending_ticks = 0;
    }
    int extra = menu.showing_extra;
    Ref box = extra ? by_id(menu.extra_ids[extra - 1]) : tr(row);
    if (!box) {
        close_pop(t);
        return MENU_OPEN;
    }
    position_popup(t, box);
    int count = extra ? FUN_COUNT : FPS_COUNT;
    if (children(list) != count + 2) return MENU_OPEN;
    for (int i = 0; i < count; i++) {
        Ref item = child(list, 2 + i);
        if (!touched(item)) continue;
        if (extra || (i < 2 && i != stock && !update_stock(ctx, i))) {
            close_pop(t);
            return MENU_OPEN;
        }
        close_pop(t);
        sync_caption(row, i);
        return choices[i].fps;
    }
    return MENU_OPEN;
}

JNIEXPORT jint JNICALL JNI_METHOD(menu)(JNIEnv *env, jobject self, jint rate) {
    (void)env;
    (void)self;
    if (!(unity.flags & RATE) || !player_ready()) return UNSUPPORTED;
    Ref cls = logic("UISettingEnumWidgetController");
    if (!cls || !ui_type("ScrollRect") || !ui_type("Toggle")) return UNSUPPORTED;
    Ref row = current_row(cls);
    if (!row) {
        menu = (Menu){0};
        return 0;
    }
    int id = instance(row);
    if (!id) return 0;
    if (menu.controller_id != id) {
        menu = (Menu){.controller_id = id};
        add_fun_rows(row);
    }
    int selected = choice_index(rate);
    sync_caption(row, selected);
    Ref tip = popup(row), list = tr(popup_grid(tip));
    if (list && visible(list)) return poll_choices(row, tip, list, selected);
    menu.dropdown_id = menu.showing_extra = 0;
    poll_fun_rows(row);
    return MENU_OPEN;
}
