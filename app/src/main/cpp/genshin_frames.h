#pragma once

/* Menu and display share rates, not the game's unsorted AndroidPerf indices.
 * Zero leaves the current game setting alone. -1 is never passed to Unity. */
enum { FRAME_UNLIMITED = -1, FRAME_CHOICES = 9, STOCK_CHOICES = 4 };
static const struct {
    int rate;
    const uint16_t *label;
} frame_choices[FRAME_CHOICES] = {
    {24,u"24"}, {30,u"30"}, {45,u"45"}, {60,u"60"},
    {90,u"90"}, {120,u"120"}, {144,u"144"}, {165,u"165"}, {FRAME_UNLIMITED,u"不限制"}
};

static int frame_index(int rate) {
    for (int i=0; i<FRAME_CHOICES; ++i)
        if (frame_choices[i].rate == rate) return i;
    return -1;
}

static bool menu_requested;
static _Atomic bool menu_ready;
static _Atomic int menu_choice, menu_peak;

static int sync_frame_menu(int saved, int peak) {
    if (!atomic_load(&menu_ready) || peak < 1 || peak > 999) return 0;
    atomic_store(&menu_peak, peak);
    if (frame_index(saved) >= 0) {
        int empty = 0;
        atomic_compare_exchange_strong(&menu_choice, &empty, saved);
    }
    return atomic_load(&menu_choice);
}

static int frame_target(int manual) {
    if (manual || !atomic_load(&menu_ready)) return manual;
    int choice = atomic_load(&menu_choice);
    // Android Unity's default (-1) can cap at 30. Follow the fastest screen mode.
    return choice == FRAME_UNLIMITED ? atomic_load(&menu_peak) : choice;
}
