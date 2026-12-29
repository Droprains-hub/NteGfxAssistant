#pragma once
#include <stdbool.h>
#include <string.h>

// A shortcut belongs to an unlocked, visible HUD item only when the game
// reports a matching icon and action route. Never infer keys from their order.
enum { HUD_LIMIT = 24 };
typedef struct {
    int id;
    char icon[92];
    char action[84];
} HudLink;

static inline bool hud_entry(HudLink *item, double id, const char *path) {
    if (!item || !path || !(id > 0 && id < 2147483647) || id != (int)id) return false;
    const char *start = strrchr(path, '/');
    start = start ? start + 1 : path;
    size_t n = strcspn(start, ".");
    if (!n || n >= sizeof(item->icon)) return false;
    memcpy(item->icon, start, n);
    item->icon[n] = 0;
    item->action[0] = 0;
    item->id = (int)id;
    return true;
}

static inline bool hud_action(const char *name) {
    static const char *const navigation[] = {
        "Maze_Activity", "Maze_BattlePass", "Maze_HandbookPage",
        "Maze_Bag", "Maze_Team", "Maze_Avatar"
    };
    if (!name) return false;
    for (size_t i = 0; i < sizeof(navigation) / sizeof(*navigation); i++)
        if (!strcmp(name, navigation[i])) return true;
    return false;
}

// A Canvas can draw more than once per input update. Only release a button
// which saw an eligible press on the same page, once per press.
typedef struct {
    bool held;
    unsigned since;
} HudPress;

static inline bool hud_released(HudPress *key, unsigned tick, bool down, bool up, bool ready) {
    if (!ready || (key->held && tick - key->since > 16u)) key->held = false;
    if (!ready) return false;
    if (down && !up) {
        if (!key->held) key->since = tick;
        key->held = true;
        return false;
    }
    if (!up) return false;
    bool submit = key->held;
    key->held = false;
    return submit;
}
