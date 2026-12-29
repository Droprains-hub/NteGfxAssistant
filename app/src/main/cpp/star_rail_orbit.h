#pragma once
#include <stdbool.h>
#include <math.h>

typedef struct {
    double height;
    double radius;
} CameraOrbit;

static inline bool same_orbit(CameraOrbit a, CameraOrbit b) {
    return fabs(a.height - b.height) < .0001 && fabs(a.radius - b.radius) < .0001;
}

// Cinemachine represents its vertical axis as [0,1]. Keep the middle rig,
// orbit lengths and collision settings. Leave a small radius to retain a
// defined yaw at the poles. Never narrow an already wider orbit.
static inline bool expanded_orbit(CameraOrbit in, int index, CameraOrbit *out) {
    if (!out || (index != 0 && index != 2) ||
        !(in.radius > 0 && in.radius <= 50) ||
        !(index == 0 ? in.height > 0 : in.height < 0)) return false;
    double length = hypot(in.height, in.radius);
    if (!(length > .1 && length <= 50)) return false;
    const double sin88 = .9993908270190958, cos88 = .0348994967025011;
    if (in.radius <= length * cos88 + .0001) return false;
    out->height = copysign(length * sin88, in.height);
    out->radius = length * cos88;
    return true;
}
