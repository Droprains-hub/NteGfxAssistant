#pragma once
#include <stdbool.h>

// Camera transparency has two independent channels. Do not change a general
// shader alpha, animation target, or any of the dialogue/postprocessing flags.
static bool is_camera_fade(double elevation, double distance) {
    return elevation >= 0 && elevation <= 1 && distance >= 0 && distance <= 1 &&
           (elevation < 0.9999 || distance < 0.9999);
}

