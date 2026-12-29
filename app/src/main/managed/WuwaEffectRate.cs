using System;
using System.Globalization;
using System.Text;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        sealed partial class GraphicsSession
        {
            readonly EffectRate effectRate = new EffectRate();
            int? effectFps;

            void ReadEffectChoice()
            {
                int? selected = EffectRate.Parse(Read("effect_fps", 3));
                if (selected == effectFps) return;
                effectFps = selected;
                if (!inWorld) return;
                ApplyEffects("assistant", null);
                ScheduleGraphicsReadback("effects");
            }

            internal void RefreshEffectQuality()
            {
                if (applying || !inWorld || !effectFps.HasValue) return;
                ApplyEffects("quality", null);
            }

            void ApplyEffects(string stage, StringBuilder state)
            {
                // On mobile the game sets the interval again during world setup.
                // Wait until that point before remembering the original value.
                if (!inWorld) return;
                try
                {
                    var get = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true)
                        .GetMethod("GetCVarString", Members);
                    Func<string,string> read = key => (string)get.Invoke(null, new object[] { key });
                    string before = read(EffectRate.Interval);
                    effectRate.Apply(effectFps, before, value => {
                        var set = engine.GetType("UnrealEngine.UKuroStaticLibrary", true)
                            .GetMethod("SetConsoleVariableWithCurrentPriority_Float", Members);
                        set.Invoke(null, new object[] { EffectRate.Interval, value });
                    });
                    string observation = EffectRate.Snapshot(read);
                    if (state != null) state.Append("effect_fps=").Append(EffectRate.Label(effectFps))
                        .Append("\neffect_interval=").Append(read(EffectRate.Interval)).Append('\n');
                    Log("Effects " + stage + " mode=" + EffectRate.Label(effectFps) +
                        " before=" + before + " " + observation);
                }
                catch (Exception error) { Warn("effects", error); }
            }
        }

        // The mobile OnSetNiagaraQuality branch uses 0.033. Its own close path
        // sets -1. Neither changes the render frame pace or animation time scale.
        sealed class EffectRate
        {
            internal const string Interval = "Kuro.Niagara.SystemSimulation.TickDeltaTime";
            float? original, last;

            internal static int? Parse(string input)
            {
                if (input == "60") return 60;
                if (input == "0") return 0;
                return null;
            }

            internal static string Label(int? mode)
            {
                return mode.HasValue ? mode.Value.ToString(CultureInfo.InvariantCulture) : "off";
            }

            internal static string Snapshot(Func<string,string> read)
            {
                return "interval=" + read(Interval) +
                    " optimize=" + read("Kuro.Niagara.SystemSimulation.TickOptimizeEnable") +
                    " alignment=" + read("Kuro.Niagara.SystemSimulation.SpawnAlignment");
            }

            internal void Apply(int? mode, string current, Action<float> write)
            {
                float actual;
                if (!Single.TryParse(current, NumberStyles.Float, CultureInfo.InvariantCulture, out actual) ||
                    Single.IsNaN(actual) || Single.IsInfinity(actual)) return;
                bool owned = last.HasValue && Math.Abs(actual - last.Value) < 0.000001f;
                if (!mode.HasValue)
                {
                    if (owned && original.HasValue) write(original.Value);
                    original = last = null;
                    return;
                }
                if (mode.Value != 0 && mode.Value != 60) return;
                if (!owned) original = actual;
                float target = mode.Value == 60 ? 1f / 60f : -1f;
                if (Math.Abs(actual - target) >= 0.000001f) write(target);
                last = target;
            }
        }
    }
}
