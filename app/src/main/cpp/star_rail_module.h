#pragma once
#include <stdint.h>

typedef int (*RegisterHook)(void *, void *, void **);
typedef struct {
    uint32_t api;
    RegisterHook hook;
    int (*unhook)(void *);
} RailAPI;
typedef void (*LibraryLoaded)(const char *, void *);

LibraryLoaded rail_presentation_init(RegisterHook hook);

