// Included in star_rail_presentation.c to share its protected Canvas operations.
// No raw managed pointers. The Canvas owns only its short-lived input observer.
#define RATE_DIALOG "/UIRoot/Dialog/SettingsImageSelectDialog(Clone)"
#define RATE_GRID "Contents/SelectOptionPanel/ScrollView/Viewport/Content"
#define RATE_BUTTON "RPG.Client.AnimatorButton.UnderlyingSystemType"
#define RATE_LABEL "Root/Contents/FuctionArea/DropDownPanel/OptionBtn/Text"
static const char *const rate_extra[] = {"NteGfxRate90", "NteGfxRate120"};
static const int rate_options[] = {30, 60, 90, 120};
static _Thread_local struct {
    int32_t row, dialog;
    int original, written, marked;
    bool listening;
} rate_ui;

static bool frame_title(State *s, int cs, int root, const char *path) {
    char title[48];
    return find_node(s, root, path) && widget(s, cs, root + 1, UI_TEXT) &&
           object_name(s, root + 2, "text", title, sizeof(title)) &&
           (!strcmp(title, "帧率") || !strcmp(title, "幀率") ||
            !strcmp(title, "FPS") || !strcmp(title, "Frame Rate"));
}

static int frame_label(State *s, int cs, int root, const char *path) {
    char text[32];
    if (!find_node(s, root, path) || !widget(s, cs, root + 1, UI_TEXT) ||
        !object_name(s, root + 2, "text", text, sizeof(text))) return 0;
    return rail_menu_parse(text);
}

static void frame_row(State *s, int cs, int content, int count) {
    int rate = rail_menu_current(&frame_menu);
    if (rate < 0 && !rate_ui.written) return;
    int row = content + 1;
    for (int i = 0; i < count; ++i) {
        if (!child_at(s, content, i) || !visible(s, row) ||
            !frame_title(s, cs, row, "Root/Contents/Title/TextTitle")) continue;
        int shown = frame_label(s, cs, row, RATE_LABEL);
        int32_t id;
        if (!shown || !pipeline_id(s, row + 2, &id)) return;
        if (rate_ui.row != id || shown != rate_ui.written) {
            rate_ui.row = id;
            rate_ui.original = shown;
            rate_ui.written = 0;
        }
        int wanted = rate > 0 ? rate : rate_ui.original;
        if (shown != wanted && set_string(s, row + 2, "text", rail_menu_label(wanted)))
            rate_ui.written = rate > 0 ? wanted : 0;
        return;
    }
}

static int rate_event(State *s) {
    int valid = 0;
    double value = read_number(s, upvalue, &valid);
    if (!valid || !(value >= 256 && value < 256 * 100001)) return 0;
    unsigned tag = (unsigned)value;
    rail_menu_click(&frame_menu, tag / 256, (int)(tag % 256));
    ui.nextPage = 0;
    return 0;
}

static bool rate_listener(State *s, int cs, int node, int action, bool copy) {
    int event = node + 2;
    if (!widget(s, cs, node, RATE_BUTTON) || !member(s, node + 1, "onClick", "userdata")) return false;
    if (copy && !method0(s, event, "RemoveAllListeners")) return false;
    if (!member(s, event, "AddListener", "function")) return false;
    push_value(s, event);
    push_number(s, frame_menu.sequence * 256 + action);
    push_function(s, rate_event, "StarRailFrameChoice", 1, NULL);
    return !protected_call(s, 2, 0, 0);
}

#define RATE_TRIGGER "UnityEngine.EventSystems.EventTrigger"
static bool rate_trigger(State *s, int cs, int events, const char *input, int action) {
    int entry = events + 1;
    set_top(s, events);
    if (get_path(s, cs, RATE_TRIGGER ".Entry") || !typed(s, -1, "table") ||
        protected_call(s, 0, 1, 0) || !typed(s, entry, "userdata")) return false;
    push_key(s, "eventID");
    if (get_path(s, cs, input) || set_property(s, entry) ||
        !member(s, entry, "callback", "userdata") || !member(s, entry + 1, "AddListener", "function")) return false;
    push_value(s, entry + 1);
    push_number(s, frame_menu.sequence * 256 + action);
    push_function(s, rate_event, "StarRailFrameSubmit", 1, NULL);
    if (protected_call(s, 2, 0, 0)) return false;
    set_top(s, entry);
    if (get_path(s, events, "Add") || !typed(s, -1, "function")) return false;
    push_value(s, events);
    push_value(s, entry);
    return !protected_call(s, 2, 0, 0);
}

// Both pointer and keyboard confirmation use the existing action button.
// Only the extra EventTrigger is owned by us. Release it with the popup so
// a pooled dialog cannot retain handlers when reused by another setting.
enum { CACHE_RATE_TRIGGER = MAX_VIEWS + 3 };
static void release_frame_submit(State *s, int cs) {
    if (!rate_ui.listening) return;
    rate_ui.listening = false;
    set_top(s, cs);
    get_array(s, upvalue, CACHE_RATE_TRIGGER);
    if (typed(s, cs + 1, "userdata") && !get_path(s, cs, "UnityEngine.Object.Destroy") &&
        typed(s, -1, "function")) {
        push_value(s, cs + 1);
        protected_call(s, 1, 0, 0);
    }
    set_top(s, cs);
    push_nil(s);
    set_array(s, upvalue, CACHE_RATE_TRIGGER);
}

static bool listen_frame_submit(State *s, int cs, int root, int grid) {
    if (!append_node(s, root, grid, "Contents/DialogBtnPanel/BtnConfirm") ||
        !add_widget(s, cs, grid + 1, RATE_TRIGGER ".UnderlyingSystemType")) return false;
    push_value(s, grid + 3);
    set_array(s, upvalue, CACHE_RATE_TRIGGER);
    rate_ui.listening = true;
    if (!member(s, grid + 3, "triggers", "userdata") ||
        !rate_trigger(s, cs, grid + 4, RATE_TRIGGER "Type.PointerClick", RAIL_MENU_CONFIRM)) return false;
    rate_trigger(s, cs, grid + 4, RATE_TRIGGER "Type.Submit", RAIL_MENU_CONFIRM);
    return true;
}

static void rate_mark(State *s, int cs, int node, bool selected) {
    int button = node + 1;
    if (widget(s, cs, node, RATE_BUTTON) && member(s, button, "SetChecked", "function")) {
        push_value(s, button);
        push_bool(s, selected);
        if (!protected_call(s, 2, 0, 0)) return;
        if (member(s, button, "SetChecked", "function")) {
            push_value(s, button);
            push_bool(s, selected);
            push_bool(s, 1);
            if (!protected_call(s, 3, 0, 0)) return;
        }
    }
    if (find_node(s, node, "Toggle/CheckMark") &&
        widget(s, cs, node + 1, "UnityEngine.CanvasGroup.UnderlyingSystemType"))
        set_float(s, node + 2, "alpha", selected ? 1 : 0);
}

static void remove_frame_options(State *s, int cs, int grid) {
    for (int i = 0; i < 2; ++i) {
        if (!find_node(s, grid, rate_extra[i])) continue;
        activate_ui(s, grid + 1, false);
        trim_ui(s, cs, grid + 1);
    }
}

// LoopGridView only positions the original two items. Place the entire
// cloned RectTransform, including its hit area, relative to the stock item.
static bool position_frame_option(State *s, int cs, int source, int item) {
    double x, y, height;
    set_top(s, item);
    if (get_path(s, source, "anchoredPosition") ||
        !read_axis(s, item + 1, "x", &x) || !read_axis(s, item + 1, "y", &y)) return false;
    set_top(s, item);
    if (get_path(s, source, "rect") || !read_axis(s, item + 1, "height", &height) ||
        height < 20 || height > 220) return false;
    return set_vec(s, cs, item, "anchoredPosition", x, y - height * 1.25);
}

static bool add_frame_options(State *s, int cs, int grid) {
    // Leave the game's event handlers on 30, 60, OK and Cancel intact.
    // The additional entries use the same prefab, text, grid and check animation.
    for (int i = 0; i < 2; ++i) {
        if (!child_at(s, grid, i)) return false;
        int item = grid + 2;
        if (!copy_graphic(s, cs, grid + 1, grid)) return false;
        if (!set_string(s, item, "name", rate_extra[i]) || !position_frame_option(s, cs, grid + 1, item) ||
            !find_node(s, item, "TextPanel/Text") ||
            !write_display(s, cs, item + 1, rail_menu_label(rate_options[i + 2])) ||
            !rate_listener(s, cs, item, rate_options[i + 2], true)) {
            trim_ui(s, cs, item);
            return false;
        }
        rate_mark(s, cs, item, false);
    }
    for (int i = 0; i < 2; ++i) {
        if (!child_at(s, grid, i) || !rate_listener(s, cs, grid + 1, rate_options[i], false)) return false;
    }
    return true;
}

static void frame_popup(State *s, int cs) {
    int root = cs + 2, grid = root + 1;
    int32_t id;
    if (!game_object(s, cs, RATE_DIALOG) || !member(s, cs + 1, "transform", "userdata") ||
        !pipeline_id(s, root, &id) || !find_node(s, root, RATE_GRID)) {
        release_frame_submit(s, cs);
        rail_menu_close(&frame_menu);
        return;
    }
    if (frame_menu.open && rate_ui.dialog != id) {
        release_frame_submit(s, cs);
        rail_menu_close(&frame_menu);
    }
    bool frame = frame_title(s, cs, root, "Contents/DialogTitle/Left/Text");
    if (!find_node(s, root, RATE_GRID)) return;
    if (!frame || frame_menu.saved < 0) {
        if (frame && frame_menu.open && (rate_ui.original == 30 || rate_ui.original == 60)) {
            for (int i = 0; i < 2; ++i) {
                if (child_at(s, grid, i)) rate_mark(s, cs, grid + 1, rate_options[i] == rate_ui.original);
            }
        }
        remove_frame_options(s, cs, grid);
        release_frame_submit(s, cs);
        rail_menu_close(&frame_menu);
        return;
    }
    int count = (int)number(s, grid, "childCount");
    if (count < 2 || count > 4) return;
    for (int i = 0; i < 2; ++i) {
        if (!child_at(s, grid, i) || frame_label(s, cs, grid + 1, "TextPanel/Text") != rate_options[i]) return;
    }
    if (frame_menu.open && count == 2 && !frame_menu.closing) {
        release_frame_submit(s, cs);
        rail_menu_close(&frame_menu);
    }
    if (!frame_menu.open) {
        if (count != 2) {
            remove_frame_options(s, cs, grid);
            return;
        }
        rail_menu_open(&frame_menu);
        rate_ui.dialog = id;
        rate_ui.marked = 0;
        if (!listen_frame_submit(s, cs, root, grid) || !add_frame_options(s, cs, grid)) {
            remove_frame_options(s, cs, grid);
            release_frame_submit(s, cs);
            rail_menu_close(&frame_menu);
            return;
        }
    }
    int rate = frame_menu.draft ? frame_menu.draft : rail_menu_current(&frame_menu);
    if (rate == 0 && rate_ui.marked) rate = rate_ui.original;
    if (frame_menu.closing || !rail_menu_option(rate) || rate_ui.marked == rate) return;
    for (int i = 0; i < 4; ++i) {
        if (!child_at(s, grid, i)) return;
        rate_mark(s, cs, grid + 1, rate_options[i] == rate);
    }
    rate_ui.marked = rate;
}
