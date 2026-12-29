#include <stddef.h>
#include "star_rail_module.h"

// Only the local presentation runtime needs an early library notification.
// Scene sizing is shared with post-processing via the active CRP settings.
__attribute__((visibility("default"), used)) LibraryLoaded native_init(const RailAPI *api) {
    if (!api || !api->hook) return NULL;
    return rail_presentation_init(api->hook);
}
