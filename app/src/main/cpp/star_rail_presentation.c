// Unity presentation and local UI input. Managed objects remain in the
// current Canvas callback's closure. No Lua state is retained by JNI.
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <stdint.h>
#include <string.h>
#include "star_rail_module.h"
#include "star_rail_camera.h"
#include "star_rail_visibility.h"
#include "star_rail_orbit.h"
#include "star_rail_hud.h"
#include "star_rail_frame_menu.h"

#define INFO(...) __android_log_print(ANDROID_LOG_INFO, "NteGfxStarRail", __VA_ARGS__)
typedef struct lua_State State;
typedef int (*Callback)(State *);
typedef int (*Continuation)(State *, int);
static RegisterHook subscribe;
static int (*equal_value)(State *, int, int);
static int (*raw_fetch)(State *, int);
static int (*readonly_table)(State *, int);
static void (*raw_assign)(State *, int);
static atomic_bool attached;

// Loaded from the instance of the UI runtime used by the Unity player.
static int (*get_field)(State *, int, const char *);
static int (*get_top)(State *);
static void (*set_top)(State *, int);
static int (*check_stack)(State *, int);
static int (*get_global)(State *, const char *);
static int (*get_path)(State *, int, const char *);
static int (*type_of)(State *, int);
static const char *(*type_name)(State *, int);
static void (*push_key)(State *, const char *);
static void (*push_number)(State *, double);
static void (*push_bool)(State *, int);
static void (*push_nil)(State *);
static void (*push_int)(State *, int);
static void (*push_value)(State *, int);
static void (*push_function)(State *, Callback, const char *, int, Continuation);
static Callback (*read_function)(State *, int);
static int (*item_at)(State *, int);
static int (*set_property)(State *, int);
static int (*to_bool)(State *, int);
static double (*read_number)(State *, int, int *);
static const char *(*as_text)(State *, int, size_t *);
static int (*protected_call)(State *, int, int, int);
static void (*new_array)(State *, int, int);
static void (*set_array)(State *, int, int);
static int (*get_array)(State *, int, int);
static int (*registry_index)(void);
static int (*up_index)(int);

// Only the Unity render thread updates this session. The 250 ms pulse comes
// from the same player as the camera and frame-rate controls.
static _Thread_local struct {
    bool inside, pc, fade, listening, login_listening, native_resolution;
    unsigned tick, next, nextScan, nextPage, pass;
    int count, recent, tries;
} ui;
static int upvalue;
static _Thread_local RailFrameMenu frame_menu = {.saved = RAIL_MENU_OFF};
static void frame_row(State *s, int cs, int content, int count);
static void frame_popup(State *s, int cs);

static bool typed(State *s, int index, const char *name) {
    const char *what = type_name(s, type_of(s, index));
    return what && !strcmp(what, name);
}

// Callers retain positive indices. A new member lookup discards temporaries
// above the object. All calls into managed code use the protected xLua APIs.
static bool member(State *s, int obj, const char *key, const char *kind) {
    set_top(s, obj);
    return !get_path(s, obj, key) && typed(s, -1, kind);
}

static bool method0(State *s, int obj, const char *name) {
    if (!member(s, obj, name, "function")) return false;
    push_value(s, obj);
    return !protected_call(s, 1, 1, 0);
}

static int flag(State *s, int obj, const char *key) {
    return member(s, obj, key, "boolean") ? to_bool(s, -1) : -1;
}

static double number(State *s, int obj, const char *key) {
    if (!member(s, obj, key, "number")) return -1;
    int ok = 0;
    double value = read_number(s, -1, &ok);
    return ok ? value : -1;
}

static bool game_object(State *s, int cs, const char *path) {
    set_top(s, cs);
    if (get_path(s, cs, "UnityEngine.GameObject.Find") || !typed(s, -1, "function")) return false;
    push_key(s, path);
    return !protected_call(s, 1, 1, 0) && typed(s, -1, "userdata");
}

static bool find_node(State *s, int tr, const char *path) {
    if (!member(s, tr, "Find", "function")) return false;
    push_value(s, tr);
    push_key(s, path);
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

// The event closure owns the renderers. A world change discards stale references
// on the next scan. No game entity, player identifier or shader is looked up.
enum { CACHE_CS = 0, CACHE_FIND = -1, CACHE_TYPE = -2, MAX_VIEWS = 128 };

static bool actor_type(State *s, int cs, int top) {
    set_top(s, top);
    if (get_path(s, cs, "RPG.Client.AppUtils.UnderlyingSystemType") || !typed(s, -1, "userdata") ||
        !member(s, top + 1, "Assembly", "userdata") || !member(s, top + 2, "GetType", "function"))
        return false;
    push_value(s, top + 2);
    push_key(s, "RPG.Client.CharacterShaderPropertyTransition");
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

static bool live_scene(State *s, int cs) {
    if (!actor_type(s, cs, cs) || get_path(s, cs, "UnityEngine.Object.FindObjectsOfType") ||
        !typed(s, -1, "function"))
        return false;
    push_value(s, cs + 3);
    return !protected_call(s, 1, 1, 0) && typed(s, -1, "userdata") && number(s, cs + 4, "Length") > 0;
}

static void refresh_renderers(State *s, int top) {
    set_top(s, top);
    get_array(s, upvalue, CACHE_FIND);
    // A settings-only session can already be listening when preferences arrive.
    // Resolve the camera helpers on demand so they never gate the dropdowns.
    if (!typed(s, -1, "function")) {
        set_top(s, top);
        get_array(s, upvalue, CACHE_CS);
        int cs = top + 1;
        if (!typed(s, cs, "table") || !actor_type(s, cs, cs)) return;
        set_array(s, upvalue, CACHE_TYPE);
        set_top(s, cs);
        if (get_path(s, cs, "UnityEngine.Object.FindObjectsOfType") || !typed(s, -1, "function"))
            return;
        set_array(s, upvalue, CACHE_FIND);
        set_top(s, top);
        get_array(s, upvalue, CACHE_FIND);
    }
    get_array(s, upvalue, CACHE_TYPE);
    if (!typed(s, -2, "function") || !typed(s, -1, "userdata") || protected_call(s, 1, 1, 0) ||
        !typed(s, -1, "userdata"))
        return;
    int array = top + 1;
    double length = number(s, array, "Length");
    if (!(length >= 0 && length < 65536)) return;
    int total = length > MAX_VIEWS ? MAX_VIEWS : (int)length;
    for (int i = 0; i < total; ++i) {
        set_top(s, array);
        push_int(s, i);
        if (item_at(s, array) || !typed(s, -1, "userdata")) {
            set_top(s, array);
            push_nil(s);
        }
        set_array(s, upvalue, i + 1);
    }
    for (int i = total; i < ui.count; ++i) {
        push_nil(s);
        set_array(s, upvalue, i + 1);
    }
    ui.count = total;
    if (ui.recent > total) ui.recent = 0;
}

static void clear_camera_fade(State *s, int top) {
    if (ui.tick >= ui.nextScan) {
        ui.nextScan = ui.tick + 8;
        refresh_renderers(s, top);
    }
    // Check the last affected model every draw, stagger the others over six
    // draws. ClearCameraDitherAlpha leaves cutscene / animation fades intact.
    ++ui.pass;
    for (int i = 1; i <= ui.count; ++i) {
        if (i != ui.recent && (ui.pass + (unsigned)i) % 6) continue;
        set_top(s, top);
        get_array(s, upvalue, i);
        if (!typed(s, -1, "userdata") || flag(s, top + 1, "isActiveAndEnabled") != 1) continue;
        double elevation = number(s, top + 1, "ElevationDitherAlpha");
        double distance = number(s, top + 1, "DistanceDitherAlpha");
        if (is_camera_fade(elevation, distance) && method0(s, top + 1, "ClearCameraDitherAlpha"))
            ui.recent = i;
    }
}

static bool widget(State *s, int cs, int node, const char *type) {
    if (!member(s, node, "GetComponent", "function") || !typed(s, node, "userdata")) return false;
    push_value(s, node);
    if (get_path(s, cs, type) || !typed(s, -1, "userdata")) return false;
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

static bool set_string(State *s, int index, const char *property, const char *str) {
    set_top(s, index);
    push_key(s, property);
    push_key(s, str);
    return !set_property(s, index);
}

static bool set_float(State *s, int index, const char *property, double f) {
    set_top(s, index);
    push_key(s, property);
    push_number(s, f);
    return !set_property(s, index);
}

static bool set_flag(State *s, int index, const char *property, int flag) {
    set_top(s, index);
    push_key(s, property);
    push_bool(s, flag);
    return !set_property(s, index);
}

static bool set_vec(State *s, int cs, int tr, const char *prop, double x, double y) {
    set_top(s, tr);
    push_key(s, prop);
    if (get_path(s, cs, "UnityEngine.Vector2") || !typed(s, -1, "table")) return false;
    push_number(s, x);
    push_number(s, y);
    return !protected_call(s, 2, 1, 0) && !set_property(s, tr);
}

static bool position(State *s, int cs, int tr, double a, double b, double l, double r, double y0, double y1) {
    return set_vec(s, cs, tr, "anchorMin", a, 1) && set_vec(s, cs, tr, "anchorMax", b, 1) &&
           set_vec(s, cs, tr, "offsetMin", l, y0) && set_vec(s, cs, tr, "offsetMax", r, y1);
}

static bool copy_graphic(State *s, int cs, int src, int parent) {
    set_top(s, src);
    if (get_path(s, cs, "UnityEngine.Object.Instantiate") || !typed(s, -1, "function")) return false;
    push_value(s, src);
    push_value(s, parent);
    push_bool(s, 0);
    return !protected_call(s, 3, 1, 0) && typed(s, -1, "userdata");
}

static bool write_display(State *s, int cs, int tr, const char *label) {
    if (!widget(s, cs, tr, "UnityEngine.UI.Text.UnderlyingSystemType")) return false;
    return set_flag(s, tr + 1, "raycastTarget", 0) && set_string(s, tr + 1, "text", label);
}

static void trim_ui(State *s, int cs, int tr) {
    set_top(s, tr);
    if (get_path(s, cs, "UnityEngine.Object.Destroy") || !typed(s, -1, "function")) return;
    if (!get_path(s, tr, "gameObject") && typed(s, -1, "userdata")) protected_call(s, 1, 0, 0);
    set_top(s, tr);
}

static bool add_widget(State *s, int cs, int tr, const char *kind) {
    if (!member(s, tr, "gameObject", "userdata") || !member(s, tr + 1, "AddComponent", "function"))
        return false;
    push_value(s, tr + 1);
    if (get_path(s, cs, kind) || !typed(s, -1, "userdata")) return false;
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}
static bool place_row(State *s, int cs, int panel, int h, int order) {
    if (!add_widget(s, cs, panel, "UnityEngine.UI.LayoutElement.UnderlyingSystemType") ||
        !set_float(s, panel + 2, "preferredHeight", h) || !set_float(s, panel + 2, "minHeight", h) ||
        !set_float(s, panel + 2, "flexibleWidth", 1))
        return false;
    if (!member(s, panel, "SetSiblingIndex", "function")) return false;
    push_value(s, panel);
    push_int(s, order);
    return !protected_call(s, 2, 0, 0);
}

static const struct {
    const char *name;
    const char *title;
} extraRows[] = {{"NteGfxDlss", "DLSS"}, {"NteGfxRayTracing", "光线追踪"}, {"NteGfxPathTracing", "路径追踪"}};
enum { ROWS = sizeof(extraRows) / sizeof(extraRows[0]) };
#define GRAPHICS_SCROLL "Root/Contents/GraphicsPanel/ScrollViewMask/ScrollView"
#define SETTINGS_PAGE "/UIRoot/Page/SettingsPage(Clone)"
#define PHONE_PAGE "/UIRoot/Page/MobilePhoneMainPage(Clone)"
#define LOOP_VIEW "SuperScrollView.LoopListView2.UnderlyingSystemType"

static bool append_node(State *s, int parent, int top, const char *path) {
    set_top(s, top);
    if (get_path(s, parent, "Find") || !typed(s, -1, "function")) return false;
    push_value(s, parent);
    push_key(s, path);
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

static bool reflow(State *s, int cs, int loop, int row, int index) {
    set_top(s, row);
    if (get_path(s, cs, "UnityEngine.UI.LayoutRebuilder.ForceRebuildLayoutImmediate") ||
        !typed(s, -1, "function"))
        return false;
    push_value(s, row);
    if (protected_call(s, 1, 0, 0)) return false;
    if (get_path(s, loop, "OnItemSizeChanged") || !typed(s, -1, "function")) return false;
    push_value(s, loop);
    push_int(s, index);
    return !protected_call(s, 2, 0, 0);
}

#define CHOICE_TYPE "UnityEngine.UI.Dropdown.UnderlyingSystemType"
#define CHOICE_NODE "NteGfxChoice"
static const char *const choiceLabels[] = {"开启", "你关得掉吗？", "【此选项仅供娱乐，无任何作用】"};
enum { CHOICE_COUNT = sizeof(choiceLabels) / sizeof(choiceLabels[0]) };

static bool value_zero(State *s, int control) {
    if (!member(s, control, "SetValueWithoutNotify", "function")) return set_float(s, control, "value", 0);
    push_value(s, control);
    push_int(s, 0);
    return !protected_call(s, 2, 0, 0);
}

// Use a newly constructed event and new option objects on an independent
// clone. Never publish a selection to the graphics settings controller.
static bool set_ref(State *s, int obj, const char *key, int ref) {
    push_key(s, key);
    push_value(s, ref);
    return !set_property(s, obj);
}

#define UI_TEXT "UnityEngine.UI.Text.UnderlyingSystemType"
static bool label_list(State *s, int cs, int node, bool includeHidden) {
    if (!member(s, node, "GetComponentsInChildren", "function")) return false;
    push_value(s, node);
    if (get_path(s, cs, UI_TEXT) || !typed(s, -1, "userdata")) return false;
    push_bool(s, includeHidden);
    return !protected_call(s, 3, 1, 0) && typed(s, -1, "userdata");
}
static bool bind_labels(State *s, int cs, int node, int dd) {
    bool cap = false, item = false;
    int count = -1;
    if (append_node(s, node, dd, "OptionBtn/Text") && widget(s, cs, dd + 1, UI_TEXT))
        cap = set_ref(s, dd, "captionText", dd + 2);
    if (member(s, dd, "template", "userdata") && label_list(s, cs, dd + 1, true)) {
        int arr = dd + 2;
        count = (int)number(s, arr, "Length");
        if (count > 0) {
            set_top(s, arr);
            push_int(s, 0);
            if (!item_at(s, arr) && typed(s, -1, "userdata")) item = set_ref(s, dd, "itemText", arr + 1);
        }
    }
    set_top(s, dd);
    return cap && item;
}

static void correct_label(State *s, int obj, const char *wanted) {
    if (member(s, obj, "text", "string") && !strcmp(as_text(s, -1, NULL), wanted)) return;
    set_string(s, obj, "text", wanted);
}

static void live_labels(State *s, int cs, int node) {
    if (find_node(s, node, "OptionBtn/Text") && widget(s, cs, node + 1, UI_TEXT))
        correct_label(s, node + 2, choiceLabels[0]);
    if (!label_list(s, cs, node, false)) return;
    int list = node + 1;
    int count = (int)number(s, list, "Length");
    // The expanded dropdown exposes its caption first, followed by the option labels.
    if (count != CHOICE_COUNT + 1) return;
    for (int i = 0; i < CHOICE_COUNT; ++i) {
        set_top(s, list);
        push_int(s, i + 1);
        if (!item_at(s, list) && typed(s, -1, "userdata")) correct_label(s, list + 1, choiceLabels[i]);
    }
}

static bool own_options(State *s, int cs, int control) {
    set_top(s, control);
    push_key(s, "onValueChanged");
    if (get_path(s, cs, "UnityEngine.UI.Dropdown.DropdownEvent") || !typed(s, -1, "table") ||
        protected_call(s, 0, 1, 0) || !typed(s, -1, "userdata") || set_property(s, control)) {
        return false;
    }
    if (!method0(s, control, "ClearOptions") || !member(s, control, "options", "userdata")) {
        return false;
    }
    int options = control + 1;
    for (int n = 0; n < CHOICE_COUNT; ++n) {
        if (!member(s, options, "Add", "function")) {
            return false;
        }
        push_value(s, options);
        if (get_path(s, cs, "UnityEngine.UI.Dropdown.OptionData") || !typed(s, -1, "table")) {
            return false;
        }
        push_key(s, choiceLabels[n]);
        if (protected_call(s, 1, 1, 0) || !typed(s, -1, "userdata") || protected_call(s, 2, 0, 0)) {
            return false;
        }
    }
    if (number(s, options, "Count") != CHOICE_COUNT || !value_zero(s, control) ||
        !method0(s, control, "RefreshShownValue")) {
        return false;
    }
    return true;
}

static bool new_choice(State *s, int cs, int panel, int root, int height) {
    if (!append_node(s, root, panel, "Contents/FuctionArea/DropDownPanelPC") ||
        !copy_graphic(s, cs, panel + 1, panel))
        return false;
    int node = panel + 2;
    if (!set_string(s, node, "name", CHOICE_NODE) || !position(s, cs, node, 1, 1, -356, 0, 1 - height, 0))
        return false;
    if (!widget(s, cs, node, CHOICE_TYPE) || !bind_labels(s, cs, node, node + 1)) return false;
    if (!own_options(s, cs, node + 1)) return false;
    if (!member(s, node, "gameObject", "userdata") || !member(s, node + 1, "SetActive", "function"))
        return false;
    push_value(s, node + 1);
    push_bool(s, 1);
    return !protected_call(s, 2, 0, 0);
}

static void clear_choices(State *s, int cs, int row) {
    for (int i = 0; i < ROWS; i++) {
        if (!find_node(s, row, extraRows[i].name) || !find_node(s, row + 1, CHOICE_NODE) ||
            !widget(s, cs, row + 2, CHOICE_TYPE))
            continue;
        int control = row + 3;
        if (number(s, control, "value") > 0) {
            value_zero(s, control);
        }
        live_labels(s, cs, row + 2);
    }
}

static bool display_row(State *s, int cs, int row, int root, int height, int i) {
    if (!find_node(s, root, "NormalFrame") || !copy_graphic(s, cs, root + 1, row)) return false;
    int panel = root + 2;
    if (!set_string(s, panel, "name", extraRows[i].name) || !position(s, cs, panel, 0, 1, 0, 0, -height, 0) ||
        !place_row(s, cs, panel, height, i + 1))
        goto failed;
    if (!append_node(s, root, panel, "Contents/Title/TextTitle") || !copy_graphic(s, cs, panel + 1, panel) ||
        !position(s, cs, panel + 2, 0, 0, 26, 178, -height, 0) ||
        !write_display(s, cs, panel + 2, extraRows[i].title))
        goto failed;
    if (!new_choice(s, cs, panel, root, height)) goto failed;
    return true;
failed:
    trim_ui(s, cs, panel);
    return false;
}

static bool visible(State *s, int tr) {
    return member(s, tr, "gameObject", "userdata") && flag(s, tr + 1, "activeInHierarchy") == 1;
}

static bool child_at(State *s, int root, int index) {
    if (!member(s, root, "GetChild", "function")) return false;
    push_value(s, root);
    push_int(s, index);
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

// Only decorate the graphics tab's title item. Unity builds it lazily and
// may pool the row when scrolling. Keep no pointers to page objects.
static void remove_rows(State *s, int cs, int row) {
    for (int n = 0; n < ROWS; ++n) {
        if (find_node(s, row, extraRows[n].name)) trim_ui(s, cs, row + 1);
    }
}

static void graphics_rows(State *s, int cs) {
    if (frame_menu.saved != RAIL_MENU_OFF || frame_menu.open) frame_popup(s, cs);
    if (!game_object(s, cs, SETTINGS_PAGE) || !member(s, cs + 1, "transform", "userdata") ||
        !find_node(s, cs + 2, GRAPHICS_SCROLL) || !visible(s, cs + 3)) {
        ui.tries = 0;
        return;
    }
    int scroll = cs + 3;
    if (!widget(s, cs, scroll, LOOP_VIEW)) return;
    int loop = scroll + 1;
    if (!append_node(s, scroll, loop, "Viewport/Content")) return;
    int content = loop + 1;
    int row = content + 1;
    double count = number(s, content, "childCount");
    if (!(count > 0 && count <= 128)) return;
    frame_row(s, cs, content, (int)count);

    for (int i = 0; i < (int)count; ++i) {
        if (!child_at(s, content, i) || !find_node(s, row, extraRows[0].name)) continue;
        if (append_node(s, row, row + 1, "SettingTitle") && visible(s, row + 2)) {
            clear_choices(s, cs, row);
            return;
        }
        // A recycled container no longer owns the title. Remove our view only.
        remove_rows(s, cs, row);
        ui.tries = 0;
        return;
    }
    if (ui.tries >= 3 || !child_at(s, content, 0) || !find_node(s, row, "SettingTitle") ||
        !visible(s, row + 1) || !find_node(s, row, "Root") || !visible(s, row + 1))
        return;
    int root = row + 1;
    if (!member(s, root, "rect", "userdata") && !member(s, root, "rect", "table")) return;
    double h = number(s, root + 1, "height");
    if (!(h >= 30 && h <= 160)) return;
    ++ui.tries;
    for (int n = 0; n < ROWS; ++n) {
        if (!display_row(s, cs, row, root, (int)h, n)) {
            remove_rows(s, cs, row);
            return;
        }
    }
    if (!reflow(s, cs, loop, row, 0)) {
        remove_rows(s, cs, row);
        return;
    }
    ui.tries = 0;
    INFO("Graphics dropdowns ready");
}

#define HUD_PAGE "/UIRoot/Page/MazeMainPage(Clone)"
#define EXPLORATION_CAMERA "3CFreelook3rdCamera"
enum { CACHE_FREELOOK = -3 };
typedef struct {
    CameraOrbit original, applied;
    bool changed;
} Endpoint;
static _Thread_local Endpoint endpoints[2];

static bool read_axis(State *s, int obj, const char *key, double *out) {
    if (!member(s, obj, key, "number")) return false;
    int ok = 0;
    *out = read_number(s, -1, &ok);
    return ok && isfinite(*out);
}
static bool orbit_value(State *s, int orbits, int index, CameraOrbit *value) {
    set_top(s, orbits);
    push_int(s, index);
    return !item_at(s, orbits) && typed(s, orbits + 1, "userdata") &&
           read_axis(s, orbits + 1, "m_Height", &value->height) &&
           read_axis(s, orbits + 1, "m_Radius", &value->radius);
}
static bool apply_orbit(State *s, int orbits, int index, CameraOrbit value) {
    if (!set_float(s, orbits + 1, "m_Height", value.height) ||
        !set_float(s, orbits + 1, "m_Radius", value.radius))
        return false;
    // Orbit is a value type. The array receives the updated copy.
    set_top(s, orbits + 1);
    push_int(s, index);
    push_value(s, orbits + 1);
    return !set_property(s, orbits);
}
static bool sync_orbits(State *s, int cam, bool enable) {
    if (!member(s, cam, "m_Orbits", "userdata") || number(s, cam + 1, "Length") != 3) return false;
    int arr = cam + 1;
    for (int j = 0; j < 2; ++j) {
        int i = j * 2;
        Endpoint *e = endpoints + j;
        CameraOrbit current, next;
        if (!orbit_value(s, arr, i, &current)) return false;
        if (e->changed) {
            if (same_orbit(current, e->applied)) {
                if (enable) continue;
                if (!apply_orbit(s, arr, i, e->original)) return false;
            }
            // A camera preset or zoom change supersedes our old snapshot.
            e->changed = false;
        }
        if (enable && expanded_orbit(current, i, &next) && apply_orbit(s, arr, i, next))
            *e = (Endpoint){current, next, true};
    }
    return true;
}
static bool is_exploration(State *s, int cs) {
    set_top(s, cs);
    if (get_path(s, cs, "RPG.Client.UIUtils.IsAdventurePhase") || !typed(s, -1, "boolean") || !to_bool(s, -1))
        return false;
    set_top(s, cs);
    if (!get_path(s, cs, "RPG.Client.GlobalVars.s_UIManager") && typed(s, -1, "userdata") &&
        flag(s, cs + 1, "IsInStoryMode") == 1)
        return false;
    return game_object(s, cs, HUD_PAGE) && flag(s, cs + 1, "activeInHierarchy") == 1 &&
           flag(s, cs + 1, "lightWeightDeactivateInTree") != 1 && !game_object(s, cs, PHONE_PAGE) &&
           !game_object(s, cs, SETTINGS_PAGE);
}

static void exploration_view(State *s, int cs) {
    bool active = ui.fade && is_exploration(s, cs);
    set_top(s, cs);
    get_array(s, upvalue, CACHE_FREELOOK);
    if (typed(s, cs + 1, "userdata")) {
        int cam = cs + 1;
        bool keep = active && flag(s, cam, "isActiveAndEnabled") == 1;
        if (sync_orbits(s, cam, keep) && keep) return;
        set_top(s, cs);
        push_nil(s);
        set_array(s, upvalue, CACHE_FREELOOK);
        memset(endpoints, 0, sizeof(endpoints));
    }
    if (!active) return;
    set_top(s, cs);
    if (get_path(s, cs, "UnityEngine.Object.FindObjectsOfType") || !typed(s, -1, "function") ||
        get_path(s, cs, "Cinemachine.CinemachineFreeLook.UnderlyingSystemType") ||
        !typed(s, -1, "userdata") || protected_call(s, 1, 1, 0) || !typed(s, -1, "userdata"))
        return;
    int arr = cs + 1;
    double count = number(s, arr, "Length");
    if (!(count > 0 && count <= 32)) return;
    for (int i = 0; i < (int)count; i++) {
        int cam = arr + 1;
        set_top(s, arr);
        push_int(s, i);
        if (item_at(s, arr) || !typed(s, cam, "userdata") || flag(s, cam, "isActiveAndEnabled") != 1 ||
            !member(s, cam, "name", "string"))
            continue;
        const char *name = as_text(s, -1, NULL);
        if (!name || strcmp(name, EXPLORATION_CAMERA)) continue;
        push_value(s, cam);
        set_array(s, upvalue, CACHE_FREELOOK);
        sync_orbits(s, cam, true);
        return;
    }
}

static bool object_name(State *s, int obj, const char *memberName, char *out, size_t size) {
    if (!member(s, obj, memberName, "string")) return false;
    const char *name = as_text(s, -1, NULL);
    if (!name || !*name || strlen(name) >= size) return false;
    strcpy(out, name);
    return true;
}

static int adaptive(State *s, int cs) {
    set_top(s, cs);
    if (get_path(s, cs, "RPG.Client.AppUtils.UIAdaptiveDeviceType") || !typed(s, -1, "userdata") ||
        get_path(s, cs, "RPG.GameCore.UIAdaptiveDeviceType.PC") || !typed(s, -1, "userdata"))
        return -1;
    return equal_value(s, cs + 1, cs + 2);
}
static void adaptive_switch(State *s, int cs) {
    if (adaptive(s, cs) != 0) return;
    set_top(s, cs);
    if (!get_path(s, cs, "RPG.Client.AppUtils") && typed(s, cs + 1, "table")) {
        push_key(s, "UIAdaptiveDeviceType");
        if (!get_path(s, cs, "RPG.GameCore.UIAdaptiveDeviceType.PC") && typed(s, -1, "userdata")) {
            set_property(s, cs + 1);
        }
    }
    set_top(s, cs);
}

// Override only the two values read by the local UI scripts. Do not change
// Unity Application.platform, sign-in identity, or game preferences.
static void local_mode(State *s, int cs, bool on) {
    static _Thread_local bool owned[2];
    static const char *const views[] = {"RPG.Client.UIUtils", "RPG.Client.AppUtils"};
    static const char *const keys[] = {"IsPCMode", "IsPCLayout"};
    for (int i = 0; i < 2; i++) {
        set_top(s, cs);
        if (get_path(s, cs, views[i]) || !typed(s, -1, "table")) continue;
        int idx = cs + 1;
        push_key(s, keys[i]);
        raw_fetch(s, idx);
        if (on && !typed(s, -1, "nil")) continue;
        if (!on && (!owned[i] || !typed(s, -1, "boolean") || !to_bool(s, -1))) continue;
        if (readonly_table(s, idx)) continue;
        set_top(s, idx);
        push_key(s, keys[i]);
        if (on) push_bool(s, 1);
        else push_nil(s);
        raw_assign(s, idx);
        owned[i] = on;
    }
    set_top(s, cs);
}

// Use the same selectors as the original binder, including its desktop
// branch for MazeMainPage and the action bar. Keep the original functions
// as closure values so phone / settings can still build their mobile tabs.

static _Thread_local bool menu_fallback;
static int prefer_ui(State *s) {
    if (ui.pc && !menu_fallback) {
        push_bool(s, 1);
        return 1;
    }
    int count = get_top(s);
    if (count < 8) {
        push_value(s, upvalue);
        for (int i = 1; i <= count; ++i)
            push_value(s, i);
        if (!protected_call(s, count, 1, 0)) return 1;
    }
    push_bool(s, 0);
    return 1;
}
static void layout_attempt(State *s, int cs) {
    static const char *const names[] = {"is_pc_layout", "is_pc_mode", "is_pc_or_ps_or_mobile_gamepad_mode"};
    set_top(s, cs);
    if (get_global(s, "G") || !typed(s, -1, "table") || !member(s, cs + 1, "Utils", "table")) return;
    int t = cs + 2;
    for (unsigned i = 0; i < sizeof(names) / sizeof(*names); i++) {
        if (!member(s, t, names[i], "function") || read_function(s, -1) == prefer_ui) continue;
        int original = t + 1;
        push_key(s, names[i]);
        push_value(s, original);
        push_function(s, prefer_ui, "DesktopUI", 1, NULL);
        set_property(s, t);
    }
    set_top(s, cs);
}

// Ask the existing UI input manager to configure its own action sets.
// Refuse an overload or parameter list other than the one requested.
static bool ui_method(State *s, int obj, const char *name, int argc) {
    if (!method0(s, obj, "GetType") || !typed(s, -1, "userdata") ||
        !member(s, obj + 1, "GetMethods", "function"))
        return false;
    push_value(s, obj + 1);
    push_int(s, 54); // DeclaredOnly, Instance, Public, NonPublic
    if (protected_call(s, 2, 1, 0) || !typed(s, -1, "userdata")) return false;
    int arr = obj + 2, m = obj + 3;
    double n = number(s, arr, "Length");
    if (!(n > 0 && n < 800)) return false;
    for (int i = 0; i < (int)n; i++) {
        set_top(s, arr);
        push_int(s, i);
        if (item_at(s, arr) || !typed(s, m, "userdata") || !member(s, m, "Name", "string")) continue;
        const char *label = as_text(s, -1, NULL);
        if (!label || strcmp(name, label)) continue;
        if (!method0(s, m, "GetParameters") || !typed(s, -1, "userdata") ||
            number(s, m + 1, "Length") != argc)
            continue;
        set_top(s, m);
        return true;
    }
    return false;
}
static bool view_call(State *s, int obj, const char *method) {
    if (!ui_method(s, obj, method, 0) || !member(s, obj + 3, "Invoke", "function")) return false;
    push_value(s, obj + 3);
    push_value(s, obj);
    push_int(s, 0);
    push_nil(s);
    push_nil(s);
    push_nil(s);
    return !protected_call(s, 6, 1, 0);
}

static bool ui_field(State *s, int obj, const char *key) {
    if (!method0(s, obj, "GetType") || !typed(s, -1, "userdata") ||
        !member(s, obj + 1, "GetField", "function"))
        return false;
    push_value(s, obj + 1);
    push_key(s, key);
    push_int(s, 52); // Instance, Public, NonPublic
    return !protected_call(s, 3, 1, 0) && typed(s, -1, "userdata");
}
static bool read_ui_field(State *s, int obj, const char *key) {
    if (!ui_field(s, obj, key) || !member(s, obj + 2, "GetValue", "function")) return false;
    push_value(s, obj + 2);
    push_value(s, obj);
    return !protected_call(s, 2, 1, 0);
}

static int native_action_count(State *s, int obj, const char *group) {
    if (!member(s, obj, group, "userdata") || !member(s, obj + 1, "Actions", "userdata")) return -1;
    return (int)number(s, obj + 2, "Count");
}
static int configured_actions(State *s, int obj) {
    if (!read_ui_field(s, obj, "_InControlActionDataDic")) return -2;
    if (typed(s, -1, "nil")) return 0;
    if (!typed(s, obj + 3, "userdata")) return -3;
    return (int)number(s, obj + 3, "Count");
}
static int input_manager(State *s, int cs) {
    set_top(s, cs);
    return !get_path(s, cs, "RPG.Client.GlobalVars.s_InControlActionsManager") && typed(s, -1, "userdata")
               ? cs + 1
               : 0;
}
static int keyboard_event(State *s, int cs, int obj) {
    if (!ui_method(s, obj, "_OnLastInputTypeChanged", 3)) return -1;
    if (get_path(s, cs, "System.Array.CreateInstance") || !typed(s, -1, "function") ||
        get_path(s, cs, "System.Object.UnderlyingSystemType") || !typed(s, -1, "userdata"))
        return -2;
    push_int(s, 3);
    if (protected_call(s, 2, 1, 0) || !typed(s, -1, "userdata")) return -3;
    int arr = obj + 4;
    static const char *types[] = {"InControl.BindingSourceType.KeyBindingSource",
                                  "InControl.InputDeviceClass.Keyboard",
                                  "InControl.InputDeviceStyle.Unknown"};
    for (int j = 0; j < 3; j++) {
        set_top(s, arr);
        push_int(s, j);
        if (get_path(s, cs, types[j]) || !typed(s, -1, "userdata") || set_property(s, arr)) return -4 - j;
    }
    set_top(s, arr);
    if (get_path(s, obj + 3, "Invoke") || !typed(s, -1, "function")) return -7;
    push_value(s, obj + 3);
    push_value(s, obj);
    push_int(s, 0);
    push_nil(s);
    push_value(s, arr);
    push_nil(s);
    return !protected_call(s, 6, 1, 0);
}
static bool ui_switch(State *s, int cs, int obj, const char *key, const char *constant) {
    if (!ui_field(s, obj, key) || flag(s, obj + 2, "IsInitOnly") != 0 ||
        !member(s, obj + 2, "SetValue", "function"))
        return false;
    push_value(s, obj + 2);
    push_value(s, obj);
    if (get_path(s, cs, constant) || !typed(s, -1, "userdata")) return false;
    return !protected_call(s, 3, 0, 0);
}

static bool finish_ui_state(State *s, int obj) {
    if (!ui_field(s, obj, "_InitConfigDataReady") || !member(s, obj + 2, "SetValue", "function"))
        return false;
    push_value(s, obj + 2);
    push_value(s, obj);
    push_bool(s, 1);
    return !protected_call(s, 3, 0, 0);
}

typedef struct {
    const char *group;
    const char *initialize;
} ActionGroup;
static const ActionGroup inputs[] = {
    {"SpecialActions", "_InitSpecialActions"},
    {"AdventureActions", "_InitAdventureActions"},
    {"BattleActions", "_InitBattleActions"},
    {"MenuActions", "_InitMenuActions"},
};
static bool initialize_inputs(State *s, int m) {
    int ready = flag(s, m, "InitConfigDataReady");
    if (ready == 1)
        return native_action_count(s, m, "AdventureActions") > 0 &&
               native_action_count(s, m, "MenuActions") > 0;
    if (ready != 0) return false;
    int rows = configured_actions(s, m);
    if (rows < 0 ||
        (!rows && (!view_call(s, m, "_InitInControlActionData") || configured_actions(s, m) <= 0)))
        return false;
    for (unsigned i = 0; i < sizeof(inputs) / sizeof(inputs[0]); i++) {
        int existing = native_action_count(s, m, inputs[i].group);
        if (existing < 0) return false;
        if (!existing &&
            (!view_call(s, m, inputs[i].initialize) || native_action_count(s, m, inputs[i].group) <= 0))
            return false;
    }
    return finish_ui_state(s, m) && flag(s, m, "InitConfigDataReady") == 1;
}

static bool initialize_keyboard(State *s, int cs) {
    int m = input_manager(s, cs);
    if (!m || !initialize_inputs(s, m)) return false;
    // The input manager owns default bindings and any existing user overrides.
    // Keep the bindings that came from the player.
    keyboard_event(s, cs, m);
    if (!member(s, m, "LastInputDeviceClass", "userdata") ||
        get_path(s, cs, "InControl.InputDeviceClass.Keyboard") || !typed(s, -1, "userdata"))
        return false;
    if (equal_value(s, m + 1, m + 2)) return true;
    if (ui_switch(s, cs, m, "_LastBindingSourceType", "InControl.BindingSourceType.KeyBindingSource") &&
        ui_switch(s, cs, m, "_LastInputDeviceClass", "InControl.InputDeviceClass.Keyboard"))
        return view_call(s, m, "_InputDeviceClassSwitched");
    return false;
}
static bool has_entry(State *s, int obj, const char *fn, const char *value) {
    if (!member(s, obj, fn, "function")) return false;
    push_value(s, obj);
    push_key(s, value);
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata");
}

static int active_icons(State *s, int cs) {
    set_top(s, cs);
    if (get_path(s, cs, "RPG.Client.GlobalVars.s_ModuleManager") || !typed(s, -1, "userdata") ||
        !member(s, cs + 1, "SystemOpenModule", "userdata"))
        return 0;
    int mm = cs + 2;
    if (method0(s, mm, "GetHudFuncEntranceList") && typed(s, mm + 1, "userdata")) return mm + 1;
    if (!member(s, mm, "GetHudFuncEntranceList", "function")) return 0;
    push_value(s, mm);
    if (get_path(s, cs, "RPG.GameCore.HudType.QuickEntrance") || !typed(s, -1, "userdata")) return 0;
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata") ? mm + 1 : 0;
}

#define HUD_TOP HUD_PAGE "/RightTopArea/AppIconList"
#define NATIVE_BUTTON "RPG.Client.MonoInControlButton.UnderlyingSystemType"
#define NATIVE_HINT "RPG.Client.MonoInControlTip.UnderlyingSystemType"

static int read_icon_ids(State *s, int cs, HudLink *data) {
    int l = active_icons(s, cs);
    if (!l) return 0;
    double n = number(s, l, "Count");
    if (!(n > 0 && n <= HUD_LIMIT)) return 0;
    int used = 0;
    for (int i = 0; i < (int)n; i++) {
        set_top(s, l);
        push_int(s, i);
        if (item_at(s, l) || !typed(s, -1, "userdata")) continue;
        double id = number(s, l + 1, "GotoID");
        if (!(id > 0 && id < 2147483647) || !member(s, l + 1, "FuncHudIconPath", "string")) continue;
        if (hud_entry(data + used, id, as_text(s, -1, NULL))) ++used;
    }
    return used;
}
static int native_links(State *s, int cs, HudLink *data) {
    int count = read_icon_ids(s, cs, data);
    if (!count) return 0;
    int m = input_manager(s, cs);
    if (!m || !member(s, m, "AdventureActions", "userdata") || !member(s, m + 1, "Actions", "userdata"))
        return 0;
    int list = m + 2;
    double n = number(s, list, "Count");
    if (!(n > 0 && n <= 512)) return 0;
    for (int i = 0; i < (int)n; i++) {
        set_top(s, list);
        push_int(s, i);
        if (item_at(s, list) || !typed(s, -1, "userdata") || !member(s, list + 1, "Name", "string")) continue;
        const char *name = as_text(s, -1, NULL);
        if (!hud_action(name) || strlen(name) >= sizeof(data->action)) continue;
        char action[sizeof(data->action)];
        strcpy(action, name);
        set_top(s, list);
        if (get_path(s, m, "GetInControlActionData") || !typed(s, -1, "function")) continue;
        push_value(s, m);
        push_key(s, action);
        if (protected_call(s, 2, 1, 0) || !typed(s, list + 1, "userdata") ||
            !member(s, list + 1, "GotoIDList", "userdata"))
            continue;
        int ids = list + 2;
        double length = number(s, ids, "Length");
        if (!(length >= 1 && length <= 128)) continue;
        for (int k = 0; k < (int)length; k++) {
            set_top(s, ids);
            push_int(s, k);
            if (item_at(s, ids) || !typed(s, -1, "number")) continue;
            int ok = 0;
            double id = read_number(s, -1, &ok);
            if (ok)
                for (int j = 0; j < count; j++)
                    if (data[j].id == id) strcpy(data[j].action, action);
        }
    }
    return count;
}
static const HudLink *mapped_operation(State *s, int cs, int node, const HudLink *data, int n) {
    if (!widget(s, cs, node, "UnityEngine.UI.Image.UnderlyingSystemType") ||
        !member(s, node + 1, "sprite", "userdata") || !member(s, node + 2, "name", "string"))
        return NULL;
    const char *icon = as_text(s, -1, NULL);
    if (!icon) return NULL;
    for (int j = 0; j < n; j++)
        if (data[j].action[0] && !strcmp(icon, data[j].icon)) return &data[j];
    return NULL;
}

static bool attach_existing_action(State *s, int cs, int control, const char *name) {
    if (!ui_field(s, control, "_PlayerAction")) return false;
    int f = control + 2;
    if (get_path(s, cs, "RPG.Client.GlobalVars.s_InControlActionsManager") || !typed(s, -1, "userdata") ||
        !has_entry(s, f + 1, "GetAdventureActionByName", name))
        return false;
    int action = f + 2;
    set_top(s, action);
    if (get_path(s, f, "SetValue") || !typed(s, -1, "function")) return false;
    push_value(s, f);
    push_value(s, control);
    push_value(s, action);
    return !protected_call(s, 3, 0, 0);
}

static bool field_bind(State *s, int obj, int field, int target) {
    set_top(s, target);
    if (get_path(s, field, "SetValue") || !typed(s, -1, "function")) return false;
    push_value(s, field);
    push_value(s, obj);
    push_value(s, target);
    return !protected_call(s, 3, 0, 0);
}
static bool owner_page(State *s, int cs, int control) {
    if (!ui_field(s, control, "_Controller") || get_path(s, cs, "RPG.Client.GlobalVars.s_UIManager") ||
        !typed(s, -1, "userdata") || !method0(s, control + 3, "TopPage") || !typed(s, -1, "userdata"))
        return false;
    int page = control + 4;
    char name[82] = {0};
    object_name(s, page, "Name", name, sizeof(name));
    if (strcmp(name, "TrainMainPage") && strcmp(name, "MazeMainPage")) return false;

    return field_bind(s, control, control + 2, page);
}
static bool own_animation(State *s, int cs, int node, int control) {
    if (!ui_field(s, control, "_AnimationButton")) return false;
    int f = control + 2;
    if (get_path(s, node, "GetComponent") || !typed(s, -1, "function")) return false;
    push_value(s, node);
    if (get_path(s, cs, "RPG.Client.AnimatorButton.UnderlyingSystemType") || !typed(s, -1, "userdata") ||
        protected_call(s, 2, 1, 0) || !typed(s, -1, "userdata"))
        return false;
    return field_bind(s, control, f, f + 1);
}

static bool link_parent(State *s, int node, int ctrl) {
    if (!ui_field(s, ctrl, "_ControllerGetter") || !member(s, ctrl + 2, "FieldType", "userdata"))
        return false;
    int type = ctrl + 3;
    if (get_path(s, node, "GetComponentInParent") || !typed(s, -1, "function")) return false;
    push_value(s, node);
    push_value(s, type);
    return !protected_call(s, 2, 1, 0) && typed(s, -1, "userdata") && field_bind(s, ctrl, ctrl + 2, type + 1);
}
static int ui_bool(State *s, int ctrl, const char *name) {
    return view_call(s, ctrl, name) && typed(s, -1, "boolean") ? to_bool(s, -1) : -1;
}

static bool exploration_input(State *s, int cs) {
    int m = input_manager(s, cs);
    if (!m || flag(s, m, "IsBlock") != 0 || flag(s, m, "IsInputFiledSelected") != 0 ||
        flag(s, m, "IsDropdownShow") != 0 || flag(s, m, "InControlInputEventEnabled") != 1)
        return false;
    if (!is_exploration(s, cs)) return false;
    set_top(s, cs);
    if (get_path(s, cs, "RPG.Client.GlobalVars.s_UIManager") || !typed(s, -1, "userdata")) return false;
    if (flag(s, cs + 1, "IsBlock") == 1 || number(s, cs + 1, "TopPageDialogCount") > 0) return false;
    if (!method0(s, cs + 1, "TopDialogOrPage") || !typed(s, -1, "userdata") ||
        !member(s, cs + 2, "Name", "string"))
        return false;
    const char *name = as_text(s, -1, NULL);
    return name && (!strcmp(name, "TrainMainPage") || !strcmp(name, "MazeMainPage"));
}

static bool activate_ui(State *s, int tr, bool on) {
    if (!member(s, tr, "gameObject", "userdata") || !member(s, tr + 1, "SetActive", "function")) return false;
    push_value(s, tr + 1);
    push_bool(s, on);
    return !protected_call(s, 2, 0, 0);
}

// Resolve the keyboard hint through the game's own action data and Textmap.
// Only the stock KeyMapInfoPanel's existing caption is refreshed.
static bool game_tip_caption(State *s, int cs, int txt, const char *action) {
    set_top(s, txt);
    if (get_path(s, cs, "RPG.Client.GlobalVars.s_InControlActionsManager") || !typed(s, -1, "userdata") ||
        !has_entry(s, txt + 1, "GetInControlActionData", action))
        return false;
    int data = txt + 2;
    char display[65] = {0};
    if (!method0(s, data, "GetKeyboardTipTextID") || !typed(s, data + 1, "userdata")) return false;
    int labelId = data + 1;
    if (!get_path(s, txt, "SafeSetTextID") && typed(s, -1, "function")) {
        push_value(s, txt);
        push_value(s, labelId);
        if (!protected_call(s, 2, 0, 0)) return true;
    }
    set_top(s, labelId);
    if (!get_path(s, cs, "RPG.Client.TextmapStatic.GetText") && typed(s, -1, "function")) {
        push_value(s, labelId);
        if (!protected_call(s, 1, 1, 0) && typed(s, -1, "string")) {
            const char *v = as_text(s, -1, NULL);
            if (v && strlen(v) < sizeof(display) && *v) strcpy(display, v);
        }
    }
    if (!*display) return false;
    correct_label(s, txt, display);
    return true;
}

static bool show_native_tip(State *s, int cs, int node, int hint, const char *action) {
    if (!read_ui_field(s, hint, "_Text") || !typed(s, -1, "userdata")) return false;
    bool caption = game_tip_caption(s, cs, hint + 3, action);
    // The original mobile prefab hides the key panel's parent while loading.
    // Restore the specific button that was visible before the load started.
    view_call(s, hint, "_ShowParentNode");
    if (!read_ui_field(s, hint, "_Text") || !typed(s, -1, "userdata") ||
        !member(s, hint + 3, "transform", "userdata"))
        return false;
    // Never activate a container above the bound button.
    int end = hint + 4;
    while (!equal_value(s, end, node)) {
        if (end >= hint + 10 || !member(s, end, "parent", "userdata")) return false;
        ++end;
    }
    for (int t = end; t >= hint + 4; --t) {
        if (!member(s, t, "gameObject", "userdata")) continue;
        if (flag(s, t + 1, "activeSelf") == 0) activate_ui(s, t, true);
        // Some tips (mission tracking and chat) arrive independently hidden.
        // Restrict the change to the caption prefab, never the gameplay control.
        char panel[52];
        if (caption && t != end && object_name(s, t, "name", panel, sizeof(panel)) &&
            !strcmp(panel, "KeyMapInfoPanel(Clone)") && member(s, t, "gameObject", "userdata") &&
            flag(s, t + 1, "lightWeightDeactivate") == 1)
            set_flag(s, t + 1, "lightWeightDeactivate", 0);
    }
    return caption;
}

// Only keep these references inside the current canvas closure. Actor
// renderers use positive indices. The scene and camera use 0 through -3.
enum { NODE, BUTTON, ACTION, PER_ITEM };
typedef struct {
    HudLink link;
    HudPress key;
    unsigned readyAt, stopAt;
    bool waiting, acceptsInput;
} HudItem;
static _Thread_local struct {
    HudItem items[2 * HUD_LIMIT];
    int count, extra;
    unsigned scan, mapUntil;
    int links;
    HudLink routes[HUD_LIMIT];
    bool keyboard, guideReady, guideShown;
} hud;

static int hud_idx(int i, int part) {
    return -4 - i * PER_ITEM - part;
}
static void keep_item(State *s, int i, int part, int obj) {
    push_value(s, obj);
    set_array(s, upvalue, hud_idx(i, part));
}
static bool get_item(State *s, int i, int part) {
    get_array(s, upvalue, hud_idx(i, part));
    return typed(s, -1, "userdata");
}
static void clear_item(State *s, int i) {
    HudItem *slot = hud.items + i;
    if (!slot->link.action[0]) return;
    *slot = (HudItem){0};
    for (int j = 0; j < PER_ITEM; j++) {
        push_nil(s);
        set_array(s, upvalue, hud_idx(i, j));
    }
}
static void leave_hud(State *s) {
    for (int i = 0; i < hud.count; i++)
        clear_item(s, i);
    for (int i = 0; i < hud.extra; i++)
        clear_item(s, HUD_LIMIT + i);
    hud.count = hud.links = hud.extra = 0;
    hud.scan = 0;
    hud.mapUntil = 0;
    hud.guideShown = hud.guideReady = false;
}
static bool object_field(State *s, int obj, const char *key) {
    return read_ui_field(s, obj, key) && typed(s, -1, "userdata");
}
static bool same_name(State *s, int obj, const char *field, const char *value) {
    char text[96];
    return object_name(s, obj, field, text, sizeof(text)) && !strcmp(text, value);
}

static bool prepare_button(State *s, int cs, int node, int i, const char *action) {
    if (!widget(s, cs, node, NATIVE_BUTTON)) return false;
    int btn = node + 1;
    if (!same_name(s, btn, "ActionName", action)) {
        if (!member(s, btn, "SetActionName", "function")) return false;
        push_value(s, btn);
        push_key(s, action);
        if (protected_call(s, 2, 0, 0) || !same_name(s, btn, "ActionName", action)) return false;
    }
    keep_item(s, i, BUTTON, btn);
    if (!object_field(s, btn, "_ControllerGetter")) link_parent(s, node, btn);
    if (!object_field(s, btn, "_Controller")) owner_page(s, cs, btn);
    if (!object_field(s, btn, "_AnimationButton")) own_animation(s, cs, node, btn);
    if (!object_field(s, btn, "_PlayerAction") &&
        (!attach_existing_action(s, cs, btn, action) || !object_field(s, btn, "_PlayerAction")))
        return false;
    if (!same_name(s, btn + 3, "Name", action)) return false;
    keep_item(s, i, ACTION, btn + 3);
    return true;
}

static bool prepare_tip(State *s, int cs, int node, const char *action) {
    if (!find_node(s, node, "KeyMapInfo") || !widget(s, cs, node + 1, NATIVE_HINT)) return false;
    int tip = node + 2;
    if (!same_name(s, tip, "Key", action)) {
        if (!member(s, tip, "SetInControlTipKey", "function")) return false;
        push_value(s, tip);
        push_key(s, action);
        push_bool(s, 1);
        if (protected_call(s, 3, 0, 0)) return false;
    }
    if (!ui_switch(s, cs, tip, "_CurInControlTipType", "RPG.Client.InControlTipType.Keyboard")) return false;
    return object_field(s, tip, "_PrefabObject") || view_call(s, tip, "_InitActionPrefabObject");
}

// The game loads KeyMapInfoPanel asynchronously. It can set the caption
// twice, once when spawning and once when applying its layout.
static void finish_tip(State *s, int cs, int i) {
    HudItem *slot = hud.items + i;
    int node = cs + 1, tip = node + 2;
    set_top(s, cs);
    if (!get_item(s, i, NODE) || !find_node(s, node, "KeyMapInfo") || !widget(s, cs, node + 1, NATIVE_HINT) ||
        !same_name(s, tip, "Key", slot->link.action)) {
        slot->waiting = false;
        return;
    }
    if (object_field(s, tip, "_PrefabObject") && show_native_tip(s, cs, node, tip, slot->link.action)) {
        slot->waiting = ui.tick < slot->stopAt;
        slot->readyAt = slot->stopAt;
        if (i >= HUD_LIMIT && !slot->waiting && !hud.guideShown &&
            same_name(s, node, "name", "ShutCutInfo(Clone)"))
            hud.guideReady = true;
    } else if (ui.tick > slot->stopAt) {
        view_call(s, tip, "_ShowParentNode");
        slot->waiting = false;
    }
}

// Several panels already carry a complete MonoInControlTip.Key. Load the
// stock keyboard view for visible hints only, with no button or input change.
static bool existing_hint(const char *panel) {
    static const char *const labels[] = {"NaviHint", "ShutCutInfo(Clone)", "BtnFriendChat",
                                         "RushBtn",  "MazeActionBtn",      "MazeSkillBtn"};
    for (unsigned i = 0; i < sizeof(labels) / sizeof(labels[0]); ++i)
        if (!strcmp(panel, labels[i])) return true;
    return false;
}
static void refresh_existing_hints(State *s, int cs) {
    if (!game_object(s, cs, HUD_PAGE) || !member(s, cs + 1, "GetComponentsInChildren", "function")) return;
    push_value(s, cs + 1);
    if (get_path(s, cs, NATIVE_HINT) || !typed(s, -1, "userdata")) return;
    push_bool(s, 0);
    if (protected_call(s, 3, 1, 0) || !typed(s, -1, "userdata")) return;
    int arr = cs + 2;
    double n = number(s, arr, "Length");
    if (!(n >= 0 && n <= 128)) return;
    int used = 0;
    for (int i = 0; i < (int)n && used < HUD_LIMIT; i++) {
        set_top(s, arr);
        push_int(s, i);
        int tip = arr + 1, node = tip + 2;
        char key[84], parent[72];
        if (item_at(s, arr) || !typed(s, tip, "userdata") || !object_name(s, tip, "Key", key, sizeof(key)) ||
            flag(s, tip, "isActiveAndEnabled") != 1 || flag(s, tip, "IsShowTip") != 1 ||
            flag(s, tip, "KeyboardTipEnable") != 1 || !member(s, tip, "transform", "userdata") ||
            !member(s, tip + 1, "parent", "userdata") ||
            !object_name(s, node, "name", parent, sizeof(parent)) || !existing_hint(parent))
            continue;
        if (strcmp(parent, "ShutCutInfo(Clone)") && (!member(s, node, "gameObject", "userdata") ||
                                                     flag(s, node + 1, "lightWeightDeactivateInTree") == 1))
            continue;
        int idx = HUD_LIMIT + used++;
        HudItem *slot = hud.items + idx;
        if (!strcmp(key, slot->link.action) && get_item(s, idx, NODE) && equal_value(s, node, -1) &&
            (slot->waiting || (find_node(s, node, "KeyMapInfo") && number(s, node + 1, "childCount") > 0)))
            continue;
        clear_item(s, idx);
        keep_item(s, idx, NODE, node);
        strcpy(slot->link.action, key);
        slot->waiting = prepare_tip(s, cs, node, key);
        slot->stopAt = ui.tick + 5;
    }
    for (int i = used; i < hud.extra; i++)
        clear_item(s, HUD_LIMIT + i);
    hud.extra = used;
}

// Only the guide itself is suppressed on first load. Let the game populate
// and arrange its own hints before revealing the bar, once per HUD entry.
static void desktop_guide(State *s, int cs) {
    if (!hud.guideReady || !exploration_input(s, cs)) return;
    hud.guideReady = false;
    if (!game_object(s, cs, HUD_PAGE "/ShortCutHintFullScreenPanel(Clone)") ||
        flag(s, cs + 1, "activeInHierarchy") != 1)
        return;
    hud.guideShown = true;
    if (flag(s, cs + 1, "lightWeightDeactivate") == 1) set_flag(s, cs + 1, "lightWeightDeactivate", 0);
}

static void refresh_hud_bindings(State *s, int cs) {
    if (ui.tick < hud.scan) return;
    hud.scan = ui.tick + 2;
    if (!exploration_input(s, cs)) {
        if (hud.count) leave_hud(s);
        return;
    }
    if (!hud.links || ui.tick >= hud.mapUntil) {
        hud.links = native_links(s, cs, hud.routes);
        hud.mapUntil = ui.tick + 120;
    }
    if (!hud.links || !game_object(s, cs, HUD_TOP) || !member(s, cs + 1, "transform", "userdata")) {
        leave_hud(s);
        return;
    }
    int list = cs + 2, node = list + 1;
    double count = number(s, list, "childCount");
    if (!(count > 0 && count <= HUD_LIMIT)) {
        leave_hud(s);
        return;
    }
    for (int i = (int)count; i < hud.count; ++i)
        clear_item(s, i);
    hud.count = (int)count;
    int bound = 0;
    for (int i = 0; i < hud.count; i++) {
        HudItem *slot = hud.items + i;
        if (!child_at(s, list, i)) {
            clear_item(s, i);
            continue;
        }
        bool known = slot->link.id && get_item(s, i, NODE) && equal_value(s, node, node + 1);
        if (known && slot->waiting) continue;
        if (!visible(s, node)) {
            clear_item(s, i);
            continue;
        }
        const HudLink *route = mapped_operation(s, cs, node, hud.routes, hud.links);
        if (!route) {
            clear_item(s, i);
            continue;
        }
        const char *action = route->action;
        if (known && !strcmp(action, slot->link.action) && slot->acceptsInput &&
            find_node(s, node, "KeyMapInfo") && visible(s, node + 1) &&
            number(s, node + 1, "childCount") > 0) {
            ++bound;
            continue;
        }
        clear_item(s, i);
        slot->link = *route;
        keep_item(s, i, NODE, node);
        slot->acceptsInput = prepare_button(s, cs, node, i, action);
        slot->waiting = prepare_tip(s, cs, node, action);
        slot->stopAt = ui.tick + 5;
        if (slot->acceptsInput) ++bound;
    }
    if (bound) hud.scan = ui.tick + 7;
    refresh_existing_hints(s, cs);
}

// Android supplies the action edges, but omits the final navigation submit
// on this HUD. Use the existing control only for its own press and release.
static bool navigation_ready(State *s, int cs, int i, bool up) {
    HudItem *slot = hud.items + i;
    if (!exploration_input(s, cs)) return false;
    set_top(s, cs);
    int node = cs + 1;
    if (!get_item(s, i, NODE) || !visible(s, node) || flag(s, node + 1, "lightWeightDeactivateInTree") == 1 ||
        !mapped_operation(s, cs, node, &slot->link, 1))
        return false;
    set_top(s, node);
    int btn = node + 1;
    if (!get_item(s, i, BUTTON) || !same_name(s, btn, "ActionName", slot->link.action) ||
        flag(s, btn, "isActiveAndEnabled") != 1 || flag(s, btn, "ActionEnabled") == 0 ||
        flag(s, btn, "SubmitEnabled") != 1 || ui_bool(s, btn, "IsInteractable") != 1 ||
        !object_field(s, btn, "_AnimationButton") || flag(s, btn + 3, "interactable") != 1 ||
        !object_field(s, btn, "_PlayerAction") || !get_item(s, i, ACTION) ||
        !equal_value(s, btn + 3, btn + 4) || ui_bool(s, btn, up ? "_IsFireUp" : "_IsFireDown") != 1)
        return false;
    set_top(s, btn);
    return true;
}
static void desktop_keys(State *s, int cs) {
    for (int i = HUD_LIMIT; i < HUD_LIMIT + hud.extra; ++i) {
        if (hud.items[i].waiting && ui.tick >= hud.items[i].readyAt) finish_tip(s, cs, i);
    }
    for (int i = 0; i < hud.count; i++) {
        HudItem *slot = hud.items + i;
        if (slot->waiting && ui.tick >= slot->readyAt) finish_tip(s, cs, i);
        if (!slot->acceptsInput) continue;
        set_top(s, cs);
        if (!get_item(s, i, ACTION)) continue;
        bool down = flag(s, cs + 1, "WasPressed") == 1, up = flag(s, cs + 1, "WasReleased") == 1;
        if (!down && !up) continue;
        bool ok = navigation_ready(s, cs, i, up);
        if (hud_released(&slot->key, ui.tick, down, up, ok)) {
            view_call(s, cs + 2, "_DoSubmit");
            for (int j = 0; j < hud.count; j++)
                hud.items[j].key.held = false;
            return;
        }
    }
}
static void desktop_ui(State *s, int cs) {
    bool was = menu_fallback;
    menu_fallback = game_object(s, cs, PHONE_PAGE) || game_object(s, cs, SETTINGS_PAGE);
    local_mode(s, cs, !menu_fallback);
    layout_attempt(s, cs);
    if (menu_fallback) {
        if (!was) {
            leave_hud(s);
            set_top(s, cs);
            if (!get_path(s, cs, "RPG.Client.AppUtils.ResetUIAdaptiveDeviceType") && typed(s, -1, "function"))
                protected_call(s, 0, 0, 0);
        }
        return;
    }
    adaptive_switch(s, cs);
    if (!hud.keyboard && ui.tick >= hud.scan) hud.keyboard = initialize_keyboard(s, cs);
    refresh_hud_bindings(s, cs);
    desktop_guide(s, cs);
}

// Mutate live CRP parameters on Unity's own thread. Both scene rendering and
// the final post-process pass read this object. A camera-only change leaves
// the final image downsampled and spends GPU time rendering discarded detail.
static _Thread_local struct {
    RailOverride scale, shadows;
    unsigned reports;
} graphics;

static bool pipeline_id(State *s, int obj, int32_t *id) {
    if (!method0(s, obj, "GetHashCode") || !typed(s, -1, "number")) return false;
    int ok = 0;
    double key = read_number(s, -1, &ok);
    if (!ok || !isfinite(key) || key < INT32_MIN || key > INT32_MAX || key != (int32_t)key) return false;
    *id = (int32_t)key;
    return true;
}

static void update_setting(State *s, int obj, int32_t id, RailOverride *state, const char *key,
                           double current, double target) {
    RailAction action = rail_action(state, id, current, target, ui.native_resolution);
    if (action == KEEP_SETTING) return;
    double value = action == APPLY_SETTING ? target : state->original;
    if (!set_float(s, obj, key, value) || number(s, obj, key) != value) return;
    if (action == APPLY_SETTING) *state = (RailOverride){id, current, value, true};
    else state->active = false;
    if (graphics.reports < 10) {
        INFO("Runtime %s %.6f -> %.6f", key, current, value);
        ++graphics.reports;
    }
}

static void render_settings(State *s, int cs) {
    if (!ui.native_resolution && !graphics.scale.active && !graphics.shadows.active) return;
    int obj = cs + 1;
    int32_t owner;
    if (member(s, cs, "RPG.CustomRP.CustomRenderPipelineAsset.Settings", "userdata") &&
        pipeline_id(s, obj, &owner)) {
        double scale = number(s, obj, "RenderScale");
        double atlas = number(s, obj, "MainLightShadowResolution");
        update_setting(s, obj, owner, &graphics.scale, "RenderScale", scale,
                       render_scale_target(scale) ? 1.0 : scale);
        update_setting(s, obj, owner, &graphics.shadows, "MainLightShadowResolution", atlas,
                       shadow_atlas_target(atlas));
    }
    set_top(s, cs);
}

#include "star_rail_frame_controls.inc"

// The Java messages also cover the title screen. In the world, a recreated
// label can regain its original text between those messages. Keep only the
// exact UI components in the Canvas closure. Never retain their original text.
typedef struct {
    char path[160], text[128];
    unsigned next;
    bool cached;
} Caption;

static _Thread_local Caption captions[2];

static bool copy_utf8(JNIEnv *env, jstring input, char *text, size_t size) {
    if (!input) return false;
    jsize bytes = (*env)->GetStringUTFLength(env, input);
    if (bytes < 1 || (size_t)bytes >= size) return false;
    (*env)->GetStringUTFRegion(env, input, 0, (*env)->GetStringLength(env, input), text);
    if ((*env)->ExceptionCheck(env)) return false;
    text[bytes] = 0;
    return true;
}

JNIEXPORT void JNICALL Java_com_yunxi_ntegfx_xposed_StarRailDisplay_nativeCaption(JNIEnv *env, jobject self,
                                                                                  jint slot, jstring path,
                                                                                  jstring text) {
    (void)self;
    if (slot < 0 || slot >= 2) return;
    Caption *caption = &captions[slot];
    caption->next = 0;
    if (!copy_utf8(env, path, caption->path, sizeof(caption->path)) ||
        !copy_utf8(env, text, caption->text, sizeof(caption->text)))
        caption->text[0] = 0;
}

static void replace_caption(State *s, int label, const char *replacement) {
    if (!member(s, label, "text", "string")) return;
    const char *visible = as_text(s, -1, NULL);
    if (visible && *visible && strcmp(visible, replacement)) set_string(s, label, "text", replacement);
}

static void draw_caption(State *s, int cs, int slot) {
    Caption *caption = &captions[slot];
    int cache = MAX_VIEWS + 1 + slot;
    if (caption->cached) {
        set_top(s, cs);
        get_array(s, upvalue, cache);
        if (*caption->text && typed(s, -1, "userdata") && flag(s, cs + 1, "isActiveAndEnabled") == 1) {
            replace_caption(s, cs + 1, caption->text);
            return;
        }
        push_nil(s);
        set_array(s, upvalue, cache);
        caption->cached = false;
        caption->next = 0;
    }
    if (!*caption->text || ui.tick < caption->next) return;
    caption->next = ui.tick + 1;
    if (!game_object(s, cs, caption->path) || !widget(s, cs, cs + 1, UI_TEXT)) return;
    push_value(s, cs + 2);
    set_array(s, upvalue, cache);
    caption->cached = true;
    replace_caption(s, cs + 2, caption->text);
}

// Subscribe after the world is ready. The sign-in UI has a separate, short-
// lived set of bindings, and cannot own a reference into the loaded scene.
static int draw_ui(State *s) {
    if (!ui.tick || ui.inside || !check_stack(s, 48)) return 0;
    ui.inside = true;
    int top = get_top(s);
    if (captions[0].cached || captions[1].cached || *captions[0].text || *captions[1].text) {
        get_array(s, upvalue, CACHE_CS);
        if (typed(s, -1, "table")) {
            draw_caption(s, top + 1, 0);
            draw_caption(s, top + 1, 1);
        }
        set_top(s, top);
    }
    if (ui.fade) clear_camera_fade(s, top);
    if (ui.pc && (hud.count || hud.extra) && !menu_fallback) {
        set_top(s, top);
        get_array(s, upvalue, CACHE_CS);
        if (typed(s, -1, "table")) desktop_keys(s, top + 1);
    }
    if (ui.tick >= ui.nextPage) {
        ui.nextPage = ui.tick + 1;
        set_top(s, top);
        get_array(s, upvalue, CACHE_CS);
        if (typed(s, -1, "table")) {
            render_settings(s, top + 1);
            if (ui.fade || endpoints[0].changed || endpoints[1].changed) exploration_view(s, top + 1);
            graphics_rows(s, top + 1);
            if (ui.pc) desktop_ui(s, top + 1);
        }
    }
    set_top(s, top);
    ui.inside = false;
    return 0;
}

// Login has its own short-lived Canvas. Keep its controls responsive without
// retaining any references to it when the game creates the world UI.
static int draw_login(State *s) {
    if (ui.listening || !ui.tick || ui.inside || ui.tick < ui.nextPage || !check_stack(s, 48)) return 0;
    ui.inside = true;
    ui.nextPage = ui.tick + 1;
    int top = get_top(s);
    get_array(s, upvalue, CACHE_CS);
    if (typed(s, -1, "table")) graphics_rows(s, top + 1);
    set_top(s, top);
    ui.inside = false;
    return 0;
}

static bool listen(State *s, int cs, Callback draw) {
    set_top(s, cs);
    if (get_path(s, cs, "UnityEngine.Canvas.willRenderCanvases") || !typed(s, -1, "function")) return false;
    push_key(s, "+");
    new_array(s, ui.fade ? 32 : 0, ui.pc ? 32 : 4);
    int cache = cs + 3;
    push_value(s, cs);
    set_array(s, cache, CACHE_CS);
    push_function(s, draw, draw == draw_ui ? "StarRailPresentation" : "StarRailSettings", 1, NULL);
    return !protected_call(s, 2, 0, 0);
}

static bool in_scene(State *s, int cs) {
    set_top(s, cs);
    if (!get_path(s, cs, "RPG.Client.UIUtils.IsAdventurePhase") && typed(s, -1, "boolean") && to_bool(s, -1))
        return true;
    return game_object(s, cs, PHONE_PAGE) || game_object(s, cs, HUD_PAGE);
}

// The loaded state is valid only for the duration of this call. Defer the
// frame work to Canvas itself, without polling a retained VM from JNI.
static int on_field(State *s, int index, const char *name) {
    int result = get_field(s, index, name);
    if (!ui.tick || ui.inside || ui.listening || ui.tick < ui.next) return result;
    ui.inside = true;
    ui.next = ui.tick + 2;
    int saved = get_top(s);
    if (check_stack(s, 48) && !get_global(s, "CS") && get_top(s) == saved + 1 && typed(s, -1, "table")) {
        int cs = saved + 1;
        // The pipeline exists before the world UI, including on the title screen.
        render_settings(s, cs);
        if (ui.pc) {
            local_mode(s, cs, true);
            layout_attempt(s, cs);
            adaptive_switch(s, cs);
        }
        if (((ui.fade || ui.pc) && live_scene(s, cs)) || in_scene(s, cs)) {
            if (ui.pc) hud.keyboard = initialize_keyboard(s, cs);
            ui.listening = listen(s, cs, draw_ui);
            if (ui.listening) INFO("Unity display ready, PC=%d, anti-fade=%d", ui.pc, ui.fade);
        } else if (!ui.login_listening && game_object(s, cs, SETTINGS_PAGE)) {
            ui.login_listening = listen(s, cs, draw_login);
        }
    }
    set_top(s, saved);
    ui.inside = false;
    return result;
}

JNIEXPORT jint JNICALL
Java_com_yunxi_ntegfx_xposed_StarRailDisplay_nativePresentation(JNIEnv *env, jobject self, jboolean pc,
                                                                jboolean fade, jboolean native_resolution,
                                                                jint menu_rate) {
    (void)env;
    (void)self;
    ui.pc = pc;
    ui.fade = fade;
    ui.native_resolution = native_resolution;
    ++ui.tick;
    return rail_menu_sync(&frame_menu, menu_rate, ui.tick);
}

static void on_library(const char *path, void *handle) {
    if (!path || !handle || !subscribe) return;
    const char *name = strrchr(path, '/');
    if (strcmp(name ? name + 1 : path, "libxluau.so") || atomic_exchange(&attached, true)) return;
#define BIND(field, name)                                                                                    \
    do {                                                                                                     \
        field = dlsym(handle, name);                                                                         \
        if (!field) return;                                                                                  \
    } while (0)
    BIND(equal_value, "lua_equal");
    BIND(raw_fetch, "lua_rawget");
    BIND(readonly_table, "lua_getreadonly");
    BIND(raw_assign, "lua_rawset");
    BIND(get_top, "lua_gettop");
    BIND(set_top, "lua_settop");
    BIND(check_stack, "lua_checkstack");
    BIND(get_global, "xlua_getglobal");
    BIND(get_path, "xlua_pgettable_bypath");
    BIND(type_of, "lua_type");
    BIND(type_name, "lua_typename");
    BIND(push_key, "lua_pushstring");
    BIND(push_bool, "lua_pushboolean");
    BIND(push_int, "lua_pushinteger");
    BIND(push_nil, "lua_pushnil");
    BIND(push_value, "lua_pushvalue");
    BIND(push_number, "lua_pushnumber");
    BIND(push_function, "lua_pushcclosurek");
    BIND(item_at, "xlua_pgettable");
    BIND(set_property, "xlua_psettable");
    BIND(to_bool, "lua_toboolean");
    BIND(read_number, "lua_tonumberx");
    BIND(protected_call, "lua_pcall");
    BIND(new_array, "lua_createtable");
    BIND(set_array, "lua_rawseti");
    BIND(get_array, "lua_rawgeti");
    BIND(registry_index, "xlua_get_registry_index");
    BIND(up_index, "xlua_upvalueindex");
    BIND(read_function, "lua_tocfunction");
    BIND(as_text, "lua_tolstring");
#undef BIND
    // xLua reserves two upvalues in managed function wrappers. This is a
    // native closure, using Luau's first upvalue for its private cache.
    upvalue = registry_index() - 3;
    if (upvalue != up_index(-1)) return;
    void *field = dlsym(handle, "lua_getfield");
    if (field && subscribe(field, (void *)on_field, (void **)&get_field))
        INFO("Unity presentation callback unavailable");
}

LibraryLoaded rail_presentation_init(RegisterHook hook) {
    subscribe = hook;
    return on_library;
}
