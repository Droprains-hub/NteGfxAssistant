#pragma once
// The UE limit of zero and the assistant's "release control" must stay distinct.
namespace FrameOptions {
constexpr int Uncapped = -1;
constexpr int Off = 0;
constexpr int Rates[] = {30, 45, 60, 90, 120, 144, 165, Uncapped};
constexpr int Count = sizeof(Rates) / sizeof(Rates[0]);

constexpr int Index(int fps) {
    for (int i = 0; i < Count; ++i) if (Rates[i] == fps) return i;
    return -1;
}

constexpr int Target(int manual, bool menu, int selected) {
    if (manual > 0) return manual;
    return menu && Index(selected) >= 0 ? selected : Off;
}

constexpr float Limit(int target, float previous) {
    return target == Off ? previous : target == Uncapped ? 0.f : float(target);
}
}
