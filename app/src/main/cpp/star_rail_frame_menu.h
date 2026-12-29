#pragma once
#include <stdbool.h>
#include <string.h>

enum { RAIL_MENU_OFF = -1, RAIL_MENU_CONFIRM = 1, RAIL_MENU_CANCEL = 2 };

typedef struct {
    int saved, draft, confirmed, sending;
    unsigned sequence, wait_until;
    bool open, closing;
} RailFrameMenu;

static inline bool rail_menu_option(int value) {
    return value == 30 || value == 60 || value == 90 || value == 120;
}

static inline const char *rail_menu_label(int value) {
    switch (value) {
        case 30: return "<ub>30</ub>";
        case 60: return "<ub>60</ub>";
        case 90: return "<ub>90</ub>";
        case 120: return "<ub>120</ub>";
        default: return "";
    }
}

static inline int rail_menu_parse(const char *text) {
    if (!text) return 0;
    if (!strcmp(text, "30") || !strcmp(text, rail_menu_label(30))) return 30;
    if (!strcmp(text, "60") || !strcmp(text, rail_menu_label(60))) return 60;
    if (!strcmp(text, "90") || !strcmp(text, rail_menu_label(90))) return 90;
    if (!strcmp(text, "120") || !strcmp(text, rail_menu_label(120))) return 120;
    return 0;
}

static inline void rail_menu_close(RailFrameMenu *menu) {
    menu->draft = 0;
    menu->open = menu->closing = false;
}

static inline void rail_menu_open(RailFrameMenu *menu) {
    rail_menu_close(menu);
    // Listener tags include the popup generation. A pooled control from a
    // previous dialog cannot submit a selection for a subsequent dialog.
    menu->sequence = menu->sequence % 100000 + 1;
    menu->open = true;
}

static inline void rail_menu_click(RailFrameMenu *menu, unsigned sequence, int value) {
    if (!menu->open || menu->closing || menu->saved == RAIL_MENU_OFF || menu->sequence != sequence) return;
    if (rail_menu_option(value)) {
        menu->draft = value;
    } else if (value == RAIL_MENU_CONFIRM || value == RAIL_MENU_CANCEL) {
        if (value == RAIL_MENU_CONFIRM && rail_menu_option(menu->draft)) menu->confirmed = menu->draft;
        menu->draft = 0;
        menu->closing = true;
    }
}

// The assistant owns the saved selection. Hold a confirmed value only until
// the preference acknowledgement arrives or the short write window expires.
static inline int rail_menu_sync(RailFrameMenu *menu, int saved, unsigned tick) {
    if (saved != 0 && !rail_menu_option(saved)) saved = RAIL_MENU_OFF;
    if (saved != menu->saved || tick >= menu->wait_until) menu->sending = 0;
    if (saved != menu->saved) {
        menu->confirmed = menu->draft = 0;
        menu->saved = saved;
    }
    if (saved == RAIL_MENU_OFF || !menu->confirmed) return 0;
    menu->sending = menu->confirmed;
    menu->confirmed = 0;
    menu->wait_until = tick + 12;
    return menu->sending;
}

static inline int rail_menu_current(const RailFrameMenu *menu) {
    if (menu->confirmed) return menu->confirmed;
    return menu->sending ? menu->sending : menu->saved;
}
