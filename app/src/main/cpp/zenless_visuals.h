#pragma once

// Work on the boxed copy returned by Dictionary.get_Item and let set_Item
// publish it. This keeps the game's reference fields and GC barriers intact.
static bool avatar_dither(Ref config) {
    Ref map = member(config, "CharacterCameraDitheringDatas", "Dictionary`2");
    int count = list_count(map);
    if (count < 1 || count > 128) return false;
    Ref get = op(classof(map), "get_Item", 1), set = op(classof(map), "set_Item", 2);
    if (strcmp(param(get, 0), "String") || strcmp(param(set, 0), "String") ||
        strcmp(param(set, 1), "CharacterCameraDitheringData") ||
        strcmp(class_name(returns(get)), "CharacterCameraDitheringData"))
        return false;

    Ref key = ui.string("Avatar_Default_Dither_DistanceCurve");
    Ref value = key ? run(get, map, (void *[]){key}) : NULL;
    if (!is(value, "CharacterCameraDitheringData") ||
        strcmp(class_name(ui.parent(classof(value))), "ValueType"))
        return false;
    Ref a = fieldat(classof(value), "DitherAlphaMinMaxValues");
    Ref d = fieldat(classof(value), "DitherFadeDistance");
    Ref vector = core("Vector2");
    if (!a || !d || !vector || ui.offset(a) != 0x24 || fieldclass(a) != vector || ui.offset(d) != 0x1c ||
        fieldclass(d) != vector)
        return false;

    // The city has a separate angle-based fade for the local avatar. Only
    // accept the CN 451 inline struct and its two leading Boolean fields.
    Ref field = fieldat(classof(config), "LocalAvatarElevRatioDitheringInfo");
    Ref type = fieldclass(field);
    if (!type || strcmp(class_name(type), "LocalAvatarElevationRatioDitheringData") ||
        strcmp(class_name(ui.parent(type)), "ValueType") || ui.offset(field) != 0x60)
        return false;
    Ref use = fieldat(type, "IsUseCamElevationRatio"), city = fieldat(type, "IsOnlyMainCityAvatar");
    if (!use || !city || strcmp(class_name(fieldclass(use)), "Boolean") ||
        fieldclass(city) != fieldclass(use) || ui.offset(use) != 16 || ui.offset(city) != 17)
        return false;
    uint8_t *local = (uint8_t *)config + ui.offset(field);
    if (local[0] > 1 || local[1] != 1) return false;

    float alpha[2], distance[2];
    if (!readfield(value, a, alpha, sizeof alpha) || !readfield(value, d, distance, sizeof distance))
        return false;
    if (alpha[0] == 0.f && alpha[1] == 1.f && distance[0] == 0.35f && distance[1] == 1.5f) {
        // Keep a nonzero interval for the shader's interpolation.
        static const float opaque[] = {1.f, 1.f}, near_clip[] = {0.001f, 0.002f};
        memcpy((char *)value + ui.offset(a), opaque, sizeof opaque);
        memcpy((char *)value + ui.offset(d), near_clip, sizeof near_clip);
        if (!exec_method(set, map, (void *[]){key, (char *)value + 16})) return false;
        Ref check = run(get, map, (void *[]){key});
        if (classof(check) != classof(value) || !readfield(check, a, alpha, 8) ||
            !readfield(check, d, distance, 8))
            return false;
    }
    if (alpha[0] != 1.f || alpha[1] != 1.f || distance[0] != .001f || distance[1] != .002f) return false;
    if (local[0]) local[0] = 0;
    return true;
}

JNIEXPORT jboolean JNICALL JNI_METHOD(antiFade)(JNIEnv *env, jobject self) {
    (void)env;
    (void)self;
    if (!player_ready()) return JNI_FALSE;
    Ref type = ui.find("Logic.dll", "MoleMole.Config", "CommonDitherConfigs");
    ElementArray configs = array_of_refs(objects_of(type, true), 8);
    bool applied = false;
    for (int i = 0; i < configs.count; i++) {
        Ref cfg = array_item(configs, i);
        if (cfg && classof(cfg) == type && avatar_dither(cfg)) applied = true;
    }
    return applied;
}

// Only match the permanent in-world UID, never a profile, nickname or chat.
// The number stays in the game. No text is stored or logged by the module.
static bool uid_label(Ref s) {
    if (!is(s, "String")) return false;
    int n = ui.length(s);
    if (n < 9 || n > 48) return false;
    const uint16_t *v = ui.chars(s);
    if (v[0] != 'U' || v[1] != 'I' || v[2] != 'D') return false;
    int i = 3;
    while (i < n && (v[i] == ' ' || v[i] == ':' || v[i] == 0xff1a))
        i++;
    int start = i;
    while (i < n && v[i] >= '0' && v[i] <= '9')
        i++;
    return i == n && i - start >= 6 && i - start <= 15;
}

// The shared caption includes the UID prefix. It contains only BMP characters,
// so JNI's modified UTF-8 and the player's UTF-8 agree for this literal.
static bool replace_uid_label(JNIEnv *env, jstring caption, const uint16_t *wanted, Ref text) {
    if (!is(text, "TextItalicAdobeStyle")) return false;
    Ref current = property(text, "get_text");
    if (string_eq(current, wanted)) return true;
    if (!uid_label(current)) return false;
    const char *chars = (*env)->GetStringUTFChars(env, caption, NULL);
    if (!chars) return false;
    Ref next = ui.string(chars);
    (*env)->ReleaseStringUTFChars(env, caption, chars);
    if (!string_eq(next, wanted)) return false;

    // Permit the longer caption to extend to the left of the right-aligned number.
    int overflow = 1;
    Ref wrap = overload(classof(text), "set_horizontalOverflow", 1, "HorizontalWrapMode");
    if (wrap) exec_method(wrap, text, (void *[]){&overflow});
    Ref setter = overload(classof(text), "set_text", 1, "String");
    return exec_method(setter, text, (void *[]){next}) && string_eq(property(text, "get_text"), wanted);
}

JNIEXPORT jboolean JNICALL JNI_METHOD(replaceUid)(JNIEnv *env, jobject self, jstring caption) {
    (void)self;
    if (!player_ready() || !env || !caption) return JNI_FALSE;
    jsize length = (*env)->GetStringLength(env, caption);
    if (length < 1 || length > 64) return JNI_FALSE;
    jchar wanted[65] = {0};
    (*env)->GetStringRegion(env, caption, 0, length, wanted);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    static _Thread_local int label_id;
    Ref label = by_id(label_id);
    if (label && visible(label) &&
        string_eq(property(go(parent(tr(label))), "get_name"), u"FormalVersionTips") &&
        replace_uid_label(env, caption, wanted, label))
        return JNI_TRUE;
    label_id = 0;
    Ref cls = logic("UIFormalVersionTipsPopWindowController");
    ElementArray windows = array_of_refs(objects_of(cls, false), 4);
    for (int i = 0; i < windows.count; i++) {
        Ref window = array_item(windows, i);
        if (!window || classof(window) != cls) continue;
        Ref root = tr(window);
        if (!string_eq(property(go(root), "get_name"), u"FormalVersionTips") ||
            !string_eq(property(go(parent(root)), "get_name"), u"NonSafeArea"))
            continue;
        int count = children(root);
        for (int j = 0; j < count && count <= 24; j++) {
            Ref text = component(child(root, j), ui_type("Text"));
            if (replace_uid_label(env, caption, wanted, text)) {
                label_id = instance(text);
                return JNI_TRUE;
            }
        }
    }
    return JNI_FALSE;
}
