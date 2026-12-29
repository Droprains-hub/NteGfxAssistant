using System;
using System.Collections;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        public static void PrepareFrameMenu()
        {
            WuwaFrameMenu.Update(false);
            QualityMenu.Update(false);
        }

        public static void UpdateFrameMenu()
        {
            SetMenuScore();
            WuwaFrameMenu.Update(true);
            QualityMenu.Update(true);
        }

        public static void ReportQuality()
        {
            if (graphics != null)
            {
                graphics.RefreshDistance();
                graphics.RefreshQualityBoosts();
                graphics.RefreshEffectQuality();
            }
            if (!QualityMenu.Enabled) return;
            try
            {
                var settings = FindAssembly("UnrealEngine").GetType("UnrealEngine.UGameUserSettings", true)
                    .GetMethod("GetGameUserSettings", Members).Invoke(null, null);
                Log("Mobile quality applied=" + Call(settings, "GetMobileGameQualitySettingLevel"));
            }
            catch (Exception error) { FunError("quality read", error); }
        }

        // The game selects row 202053 for ANDROID_VERY_HIGH. Borrow only the
        // missing Android preset, leaving device identity and other gates alone.
        static class QualityMenu
        {
            internal static bool Enabled;
            internal const int Preview = -73505;
            internal const string Title = "\u6781\u81f4";
            internal const string Notice = "\u8d44\u6e90\u5305\u7f3a\u5931\uff0c\u5207\u6362\u5931\u8d25\uff0c\u8bf7\u8865\u5168\u8d44\u6e90\u5305\u540e\u91cd\u8bd5";
            const int AndroidVeryHigh = 25;
            const int VeryHigh = 4;
            static object displayConfig;
            static bool updating;

            internal static bool IsPreset(object data)
            {
                return Enabled && displayConfig != null && data != null && Convert.ToInt32(Get(data, "FunctionId")) == 10;
            }

            // Only the displayed widget gets this copy. No "Extreme" setting
            // reaches the settings registry, auto quality, or persistence.
            internal static object DisplayConfig { get { return displayConfig; } }

            internal static void Update(bool menu)
            {
                if (!Enabled || updating) return;
                updating = true;
                try
                {
                    var game = FindAssembly("Aki.Game");
                    var manager = Singleton(game, "GameSettingsManager");
                    var render = Singleton(game, "GameSettingsDeviceRender");
                    var id = Enum.ToObject(game.GetType("EFunction", true), 10);
                    var map = (IDictionary)Get(manager, "ValidApplyConfigMapInternal");
                    if (map == null || !map.Contains(id)) return;
                    var row = map[id];
                    string device = (string)Get(row, "Device");
                    if (device != "isBelowVeryHigh" && device != "isShowVeryHigh") return;
                    var cap = Call(manager, "GetMaxQualityLevelByResourceTier");
                    Log("Quality menu device=" + Get(render, "DeviceType") + " stock=" + device +
                        " resource=" + Call(manager, "GetResourceQualityTierForSettings") + " cap=" + (cap ?? "none"));
                    if (cap != null && Convert.ToInt32(cap) < VeryHigh) return;

                    var configs = (IEnumerable)Call(Singleton(game, "MenuBaseConfig"), "GetMenuConfigListByFunctionId", 10);
                    object high = null;
                    foreach (var candidate in configs)
                        if ((string)Get(candidate, "Device") == "isShowVeryHigh" &&
                            (int)Get(candidate, "Id") == 202053 &&
                            string.Join(",", (int[])Call(candidate, "OptionsValue")) == "0,1,2,3,4")
                            high = candidate;
                    if (high == null) { Log("Missing Android quality menu"); return; }

                    var features = (IDictionary)Get(render, "DeviceRenderFeatureCfgMap");
                    if (features == null) return;
                    object profile = features[VeryHigh];
                    if (profile == null)
                    {
                        var source = Singleton(game, "GameSettingsConfig");
                        foreach (var feature in (IEnumerable)Call(source, "GetDeviceRenderFeatureConfigListByDeviceId", AndroidVeryHigh))
                            if ((int)Get(feature, "DeviceId") == AndroidVeryHigh && (int)Get(feature, "QualityType") == VeryHigh)
                                profile = feature;
                    }
                    if (profile == null) { Log("Missing Android VeryHigh preset"); return; }
                    var names = (string[])Call(high, "OptionsName");
                    if (names.Length != 5) return;
                    Array.Resize(ref names, 6);
                    names[5] = names[4];
                    var display = WuwaFrameMenu.CloneOptions(high, names, new[] { 0, 1, 2, 3, 4, Preview });
                    if (!features.Contains(VeryHigh)) features[VeryHigh] = profile;
                    map[id] = high;
                    displayConfig = display;
                    if (menu)
                    {
                        var model = Singleton(game, "MenuModel");
                        var items = (IDictionary)Get(model, "MenuDataFunctionMap");
                        if (items != null && items.Contains(id)) Set(items[id], "MetaConfig", high);
                    }
                    Log("Quality menu ready profile=" + Get(profile, "Id") + " level=" + Get(profile, "QualityType") +
                        " shadow=" + Get(profile, "ShadowQuality") + " detail=" + Get(profile, "ImageDetail") +
                        " resolution=" + Get(profile, "ScreenPercentage"));
                }
                catch (Exception error) { FunError("quality menu", error); }
                finally { updating = false; }
            }
        }
    }
}
