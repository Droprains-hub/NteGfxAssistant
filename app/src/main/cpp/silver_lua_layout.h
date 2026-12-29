#pragma once
#include <stddef.h>
#include <stdint.h>

// Android arm64 UnLua. Use the two calls in the game-thread dispatcher to locate
// Lua, which can move independently of the dispatcher when libUnreal is relinked.
namespace silver {
struct Layout {
    uintptr_t returnAddress;
    uintptr_t api;
};

// Byte offsets inside the compatible Lua 5.4 API, relative to lua_checkstack.
constexpr size_t checkStack = 0, getTop = 0x2b4, setTop = 0x2ec, loadBuffer = 0x6798;
constexpr size_t getPointer = 0x22c0, setPointer = 0x2ca8, pushInteger = 0x16c8;
constexpr size_t toInteger = 0x1074, protectedCall = 0x31bc;

inline bool branch(const uint32_t* code, size_t count, size_t at, size_t& target) {
    if (at >= count) return false;
    const uint32_t instruction = code[at];
    if ((instruction >> 26) != 0x25) return false; // BL, signed displacement in words
    const int64_t displacement = int64_t(instruction & 0x03ffffff) -
        ((instruction & 0x02000000) ? 0x04000000 : 0);
    const int64_t result = int64_t(at) + displacement;
    if (result < 0 || uint64_t(result) >= count) return false;
    target = size_t(result);
    return true;
}

inline bool identify(const uint32_t* code, size_t count, size_t start, Layout& result) {
    // The dispatcher passes LUA_MULTRET and a null continuation. The second
    // call restores the stack on the error path. Both targets must agree.
    constexpr uint32_t prefix[] = {
        0x12800002, 0xaa1f03e4, 0xaa1f03e5, 0x3100051f, 0x12800028, 0x1a891521, 0x4b010103,
    };
    if (start >= count || count - start < 13) return false;
    for (size_t i = 0; i < 7; ++i) if (code[start + i] != prefix[i]) return false;
    if (code[start + 8] != 0x2a0003f6 || code[start + 11] != 0xaa1303e0) return false;
    size_t call, restore;
    if (!branch(code, count, start + 7, call) || !branch(code, count, start + 12, restore) ||
        call < protectedCall / 4) return false;
    const size_t api = call - protectedCall / 4;
    if (restore != api + setTop / 4) return false;

    // Do not use a partially matching API. Every function invoked by the
    // embedded menu must be inside this readable, executable segment.
    constexpr struct { size_t offset; uint32_t words[5]; } required[] = {
        {checkStack,    {0xd100c3ff, 0xa9027bfd, 0x910083fd, 0xf81f83a0, 0xb81f43a1}},
        {getTop,        {0xd10043ff, 0xf90007e0, 0xf94007e8, 0xf9400908, 0xf94007e9}},
        {setTop,        {0xd10103ff, 0xa9037bfd, 0x9100c3fd, 0xf81f83a0, 0xb81f43a1}},
        {loadBuffer,    {0xd10183ff, 0xa9057bfd, 0x910143fd, 0xd53bd048, 0xf90003e8}},
        {getPointer,    {0xd101c3ff, 0xa9067bfd, 0x910183fd, 0xd53bd048, 0xf9000be8}},
        {setPointer,    {0xd10143ff, 0xa9047bfd, 0x910103fd, 0xd53bd048, 0xf90003e8}},
        {pushInteger,   {0xd10083ff, 0xf9000fe0, 0xf9000be1, 0xf9400fe8, 0xf9400908}},
        {toInteger,     {0xd10143ff, 0xa9047bfd, 0x910103fd, 0xd53bd048, 0xf9401508}},
        {protectedCall, {0xd10203ff, 0xa9077bfd, 0x9101c3fd, 0xd53bd048, 0xf9401508}},
    };
    for (const auto& fn : required) {
        const size_t pos = api + fn.offset / 4;
        if (pos >= count || count - pos < 5) return false;
        for (size_t i = 0; i < 5; ++i) if (code[pos + i] != fn.words[i]) return false;
    }
    result = {reinterpret_cast<uintptr_t>(code + start + 8), reinterpret_cast<uintptr_t>(code + api)};
    return true;
}

inline Layout locate(const uint32_t* code, size_t count) {
    Layout match{};
    for (size_t i = 0; i < count; ++i) {
        if (code[i] != 0x12800002) continue;
        Layout candidate{};
        if (!identify(code, count, i, candidate)) continue;
        if (match.api) return {}; // Ambiguous dispatcher
        match = candidate;
    }
    return match;
}
} // namespace silver
