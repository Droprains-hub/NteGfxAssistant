using System;
using System.Collections.Generic;
using System.Globalization;
using System.Text;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        sealed partial class GraphicsSession
        {
            readonly ReflectionBoost reflections;
            readonly DetailBoost detail;
            bool inWorld;
            int graphicsReadbackId;

            internal void RefreshQualityBoosts()
            {
                if (applying || (reflections == null && !(inWorld && detail != null))) return;
                applying = true;
                try
                {
                    ApplyQualityBoosts("quality", null);
                    ScheduleGraphicsReadback("quality");
                }
                finally { applying = false; }
            }

            void ApplyQualityBoosts(string stage, StringBuilder state, string previousDetails = null)
            {
                if (stage == "world") inWorld = true;
                // Wait for the world profile, particularly the per-map texture groups.
                if (reflections == null && !(inWorld && detail != null)) return;
                try
                {
                    var get = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true)
                        .GetMethod("GetCVarString", Members);
                    var set = engine.GetType("UnrealEngine.UKuroStaticLibrary", true)
                        .GetMethod("SetConsoleVariableWithCurrentPriority_String", Members);
                    Func<string,string> read = key => (string)get.Invoke(null, new object[] { key });
                    Action<string,string> write = (key, value) => set.Invoke(null, new object[] { key, value });
                    if (reflections != null && previousDetails == null)
                    {
                        var report = new StringBuilder();
                        reflections.Apply(read, write, (key, e) => Warn("reflection " + key, e), report);
                        if (state != null) state.Append(report);
                        Log("Reflections " + stage + " " + report.ToString().Trim().Replace('\n', ' '));
                    }
                    if (inWorld && detail != null)
                    {
                        var report = new StringBuilder();
                        detail.ApplyChanged(read, write, (key, e) => Warn("detail " + key, e), report, previousDetails);
                        if (state != null) state.Append(report);
                        Log("Details " + stage + " " + report.ToString().Trim().Replace('\n', ' '));
                    }
                }
                catch (Exception e) { Warn("quality boosts", e); }
            }

            // One delayed, read-only check per application. A new world supersedes
            // the preceding settings callback. Never override a live thermal policy.
            void ScheduleGraphicsReadback(string stage)
            {
                if (reflections == null && !(inWorld && (detail != null || effectFps.HasValue || stage == "effects"))
                    && !values.ContainsKey("r.ScreenPercentage")) return;
                try
                {
                    int id = ++graphicsReadbackId;
                    Action<float> callback = delegate(float dt)
                    {
                        if (id != graphicsReadbackId || !ReferenceEquals(this, graphics)) return;
                        try
                        {
                            var render = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true);
                            var get = render.GetMethod("GetCVarString", Members);
                            Func<string,string> read = key => (string)get.Invoke(null, new object[] { key });
                            if (inWorld && (stage == "world" || stage == "effects" || effectFps.HasValue))
                                Log("Effects verify " + stage + " mode=" + EffectRate.Label(effectFps) +
                                    " " + EffectRate.Snapshot(read));
                            if (reflections != null) Log("Reflections verify " + stage + " " + reflections.Snapshot(read));
                            if (inWorld && detail != null) Log("Details verify " + stage + " " + detail.Snapshot(read));
                            string active;
                            if (values.TryGetValue("r.ScreenPercentage", out active))
                            {
                                var size = render.GetMethod("GetGameViewportSize", Members).Invoke(null, null);
                                Log("Precision " + stage + " wanted=" + active + " main=" + read("r.ScreenPercentage") +
                                    " secondary=" + read("r.SecondaryScreenPercentage.GameViewport") +
                                    " viewport=" + Get(size, "X") + "x" + Get(size, "Y"));
                            }
                        }
                        catch (Exception e) { Warn("graphics readback", e); }
                    };
                    var core = FindAssembly("Aki.Core");
                    var clock = core.GetType("TimerSystem", true).GetProperty("RealTimeInstance", Members).GetValue(null, null);
                    var tick = Delegate.CreateDelegate(core.GetType("TTimerAction", true), callback.Target, callback.Method);
                    Call(clock, "Delay", tick, 2400f, null, "NteGfx graphics readback", true, 1f);
                }
                catch (Exception e) { Warn("graphics check", e); }
            }
        }

        // The merged tier owns only this fixed set of reflection controls. Scaling
        // a switch or a special value such as -1 would produce invalid settings.
        sealed class ReflectionBoost
        {
            const string Steps = "r.Mobile.WaterSSRStep";
            const string Planes = "r.Kuro.PlanarReflection.MaxCountPerFrame";
            const string Capture = "r.ReflectionCaptureResolution";
            const string Prefix = "reflection_tier=";
            static readonly CultureInfo Invariant = CultureInfo.InvariantCulture;
            static readonly string[] Keys = {
                Steps, Planes, Capture,
                "r.Mobile.SSR", "r.Mobile.WaterSSR", "r.Water.SingleLayer.SSR",
                "r.Water.SingleLayer.RTR", "r.SSR.Temporal", "r.SSR.Stencil",
                "r.SSR.HalfResSceneColor", "r.SSR.MaxRoughness", "r.Roughness.Max",
                "r.SSGI.Enable", "r.SSGI.HalfRes", "r.SkyLight.RealTimeReflectionCapture",
                "r.Kuro.PlanarReflection.EnableGaussianPrefilter", "r.Mobile.UseScreenPassSSR",
                "r.Mobile.SceneObjMobileSSR", "r.Mobile.SSRLowPrecisionDepth",
                "r.Mobile.EnableLandscapeSSR", "r.SSR.Quality",
                "r.Mobile.EnableWaterReflection", "r.Mobile.ReflectionCaptureEnable",
                "r.Water.SingleLayer.Reflection", "r.Water.SingleLayer.PlanarReflection",
                "r.Water.SingleLayer.SSRTAA"
            };

            readonly int tier, factor;
            readonly Dictionary<string, int> original = new Dictionary<string, int>();
            readonly Dictionary<string, int> lastApplied = new Dictionary<string, int>();

            internal ReflectionBoost(int selected)
            {
                if (selected < 1 || selected > 3) throw new ArgumentOutOfRangeException("selected");
                tier = selected;
                factor = tier == 1 ? 2 : tier == 2 ? 5 : 8;
            }

            internal static bool Contains(string key) { return Array.IndexOf(Keys, key) >= 0; }

            internal static void RemoveOverrides(Dictionary<string,string> settings)
            {
                foreach (string key in Keys) settings.Remove(key);
            }

            int Scale(string key, int current, int maximum, StringBuilder report)
            {
                int basis, last;
                if (current < 1 || current > maximum) return current;
                if (!original.TryGetValue(key, out basis) || !lastApplied.TryGetValue(key, out last) || last != current)
                    original[key] = basis = current;
                report.Append("base.").Append(key).Append('=').Append(basis).Append('\n');
                int value = Math.Min(maximum, basis * factor);
                if (key == Capture)
                {
                    // Cube edges must be powers of two. Use the largest legal size
                    // within the budget and leave unusual project formats alone.
                    if ((basis & (basis - 1)) != 0) return current;
                    int size = basis;
                    while (size <= value / 2) size *= 2;
                    value = size;
                }
                return value;
            }

            float Target(string key, float current, StringBuilder report)
            {
                switch (key)
                {
                    case Steps: return Scale(key, (int)current, 128, report);
                    case Planes: return Scale(key, (int)current, 64, report);
                    case Capture: return Scale(key, (int)current, 1024, report);
                    case "r.SSR.Quality": return Math.Max(current, tier == 1 ? 1 : tier == 2 ? 2 : 4);
                    case "r.SSR.MaxRoughness": return Math.Max(current, tier == 1 ? .5f : tier == 2 ? .8f : 1f);
                    case "r.SSR.HalfResSceneColor":
                    case "r.Mobile.SSRLowPrecisionDepth": return 0;
                    // Leave the game's illumination pass and buffer scale together.
                    // Keep these in the readback like the material and RT controls.
                    case "r.SSGI.Enable":
                    case "r.SSGI.HalfRes":
                    case "r.Roughness.Max":
                    case "r.Water.SingleLayer.RTR": return current;
                    case "r.Water.SingleLayer.Reflection": return current > 0 ? current : 1;
                    default: return 1;
                }
            }

            internal void Apply(Func<string,string> read, Action<string,string> write,
                                Action<string,Exception> warn, StringBuilder report)
            {
                report.Append(Prefix).Append(tier).Append('\n').Append("reflection_factor=").Append(factor).Append('\n');
                foreach (string key in Keys)
                {
                    try
                    {
                        float current;
                        if (!Single.TryParse(read(key), NumberStyles.Float, Invariant, out current) ||
                            Single.IsNaN(current) || Single.IsInfinity(current))
                        {
                            report.Append(key).Append("=unavailable\n");
                            continue;
                        }
                        float target = Target(key, current, report);
                        if (Math.Abs(target - current) > .0001f) write(key, target.ToString(Invariant));
                        var actual = read(key);
                        int value;
                        if ((key == Steps || key == Planes || key == Capture) &&
                            Int32.TryParse(actual, NumberStyles.Integer, Invariant, out value))
                            lastApplied[key] = value;
                        report.Append(key).Append('=').Append(actual).Append('\n');
                    }
                    catch (Exception e) { warn(key, e); }
                }
            }

            internal string Snapshot(Func<string,string> read)
            {
                var log = new StringBuilder(Prefix).Append(tier);
                foreach (string key in Keys) log.Append(' ').Append(key).Append('=').Append(read(key));
                return log.ToString();
            }
        }
    }
}
