#pragma once
#include <math.h>
#include <stdbool.h>
#include <stdint.h>

// Runtime settings are replaced on some scene changes. Never restore a
// previous pipeline's value into the replacement instance.
typedef struct {
    int32_t owner;
    double original;
    double applied;
    bool active;
} RailOverride;

static bool override_owned(RailOverride state, int32_t owner, double current) {
    return state.active && state.owner == owner && isfinite(current) && current == state.applied;
}

static bool render_scale_target(double current) {
    return isfinite(current) && current >= 0.25 && current < 1.0;
}

// Use the game's own shadow atlas sizes. A 2048 atlas can supply only 1024
// per side for each of four cascades. Leave unusual or larger values alone.
static double shadow_atlas_target(double current) {
    if (current == 512 || current == 1024 || current == 2048) return current * 2;
    return current;
}

typedef enum { KEEP_SETTING, APPLY_SETTING, RESTORE_SETTING } RailAction;

// An enabled override is never used as the baseline of the next adjustment.
// A game-provided change supersedes the old baseline on the next sample.
static RailAction rail_action(RailOverride *state, int32_t owner, double current,
                              double target, bool native) {
    if (!isfinite(current) || current <= 0) return KEEP_SETTING;
    if (override_owned(*state, owner, current)) return native ? KEEP_SETTING : RESTORE_SETTING;
    state->active = false;
    return native && current != target && isfinite(target) && target > 0 ? APPLY_SETTING : KEEP_SETTING;
}
