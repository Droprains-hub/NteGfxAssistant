using System;
using System.Globalization;
using System.IO;
using System.Text;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        sealed partial class GraphicsSession
        {
            const string DistanceFile = "render_distance";
            readonly DistanceBoost distance;
            internal string DistanceLevels { get { return distance == null ? null : distance.Levels; } }
            int lastChoiceRead, distanceChanged;
            bool checkDistance;
            object choiceClock, choiceTimer;

            // An idle graphics page has no scroll/paint callback, and there is
            // no character update on the login screen. Keep a single game-thread
            // timer for this enabled session, including returns from the assistant.
            void StartChoiceSync()
            {
                if ((distance == null && detail == null) || choiceTimer != null) return;
                try
                {
                    var core = FindAssembly("Aki.Core");
                    choiceClock = core.GetType("TimerSystem", true)
                        .GetProperty("RealTimeInstance", Members).GetValue(null, null);
                    var update = Delegate.CreateDelegate(core.GetType("TTimerAction", true), this,
                        typeof(GraphicsSession).GetMethod("ChoiceTick", Members));
                    choiceTimer = Call(choiceClock, "Forever", update, 800f, 1f, null, "NteGfx graphics choices", true);
                    if (choiceTimer == null) throw new InvalidOperationException("Graphics timer unavailable");
                }
                catch (Exception error) { Warn("graphics timer", error); }
            }

            void ChoiceTick(float elapsed)
            {
                try
                {
                    if (!ReferenceEquals(this, graphics))
                    {
                        if (choiceTimer != null) Call(choiceClock, "Remove", choiceTimer);
                        choiceTimer = null;
                        return;
                    }
                    SyncChoices(false);
                    if (menuChoices != null && funView != null &&
                        (displayedDistances != DistanceLevels || displayedDetails != DetailLevels))
                        PaintFunRows();
                }
                catch (Exception error) { Warn("graphics timer", error); }
            }

            // A game click changes one digit in the same record the assistant reads.
            internal bool SelectDistance(int slot, int level)
            {
                if (distance == null || applying || slot < 0 || slot >= DistanceBoost.Count ||
                    level < 1 || level > 3) return false;
                string previous = distance.Levels;
                applying = true;
                try
                {
                    string stored = DistanceBoost.Decode(Read(DistanceFile, 8, Output)) ?? previous;
                    distance.Levels = DistanceBoost.Change(stored, slot, level);
                    if (ApplyDistance("menu", null))
                    {
                        DistanceBoost.Save(Output + DistanceFile, slot, distance.Levels);
                        lastChoiceRead = Environment.TickCount;
                        return true;
                    }
                }
                catch (Exception error) { Warn("distance selection", error); }
                finally { applying = false; }
                distance.Levels = previous;
                RefreshDistance();
                return false;
            }

            // All callbacks share the same throttle. A resumed game picks up
            // the latest selection without reapplying any unrelated options.
            internal void SyncChoices(bool enteringMenu)
            {
                // Follow() also refreshes the independent effect rate in the world.
                // Keep the menu timer and advanced records inactive when folded.
                if (applying || (!inWorld && distance == null && detail == null)) return;
                int now = Environment.TickCount;
                if (!enteringMenu && unchecked((uint)(now - lastChoiceRead)) < 650) return;
                lastChoiceRead = now;
                applying = true;
                try
                {
                    ReadEffectChoice();
                    if (detail != null) ChangeDetails(ReadDetails(), "assistant");
                    if (distance == null) return;
                    string loaded = DistanceBoost.Decode(Read(DistanceFile, 8, Output));
                    if (loaded != null && loaded != distance.Levels)
                    {
                        string old = distance.Levels;
                        distance.Levels = loaded;
                        if (!ApplyDistance("assistant", null)) distance.Levels = old;
                    }
                    // A second, read-only measurement detects later engine overrides.
                    if (checkDistance && unchecked((uint)(now - distanceChanged)) >= 1500)
                    {
                        checkDistance = false;
                        var get = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true)
                            .GetMethod("GetCVarString", Members);
                        Log("Distance verify " + distance.Snapshot(key => (string)get.Invoke(null, new object[] { key })));
                    }
                }
                catch (Exception error) { Warn("graphics choices refresh", error); }
                finally { applying = false; }
            }

            internal void RefreshDistance()
            {
                if (distance == null || applying) return;
                applying = true;
                try { ApplyDistance("quality", null); }
                finally { applying = false; }
            }

            object DistanceProfile()
            {
                var device = Singleton(game, "GameSettingsDeviceRender");
                var utils = game.GetType("CSharpScript.Game.GameSettings.GameSettingsUtils", true);
                var quality = utils.GetField("AppliedDistanceQuality", Members);
                var level = quality == null ? null : quality.GetValue(null);
                if (level == null) return Call(device, "GetCurrentDeviceRenderFeature");
                var type = game.GetType("EGameQualitySettingLevel", true);
                return Call(device, "GetDeviceRenderFeature", Enum.ToObject(type, Convert.ToInt32(level)));
            }

            bool ApplyDistance(string stage, StringBuilder state)
            {
                if (distance == null) return false;
                try
                {
                    var profile = DistanceProfile();
                    if (profile == null) return false;
                    var read = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true)
                        .GetMethod("GetCVarString", Members);
                    var write = engine.GetType("UnrealEngine.UKuroStaticLibrary", true)
                        .GetMethod("SetConsoleVariableWithCurrentPriority_Float", Members);
                    var report = new StringBuilder();
                    distance.Apply(profile,
                        key => (string)read.Invoke(null, new object[] { key }),
                        (key, value) => write.Invoke(null, new object[] { key, value }), report);
                    if (report.Length == 0) return false;
                    if (state != null) state.Append(report);
                    distanceChanged = Environment.TickCount;
                    checkDistance = true;
                    Log("Distance " + stage + " " + report.ToString().Trim().Replace('\n', ' '));
                    return true;
                }
                catch (Exception error) { Warn("distance", error); return false; }
            }
        }

        sealed class DistanceBoost
        {
            internal const int Count = 5;
            internal const int View = 0, Grass = 1, Far = 2, Detail = 3, World = 4;
            static readonly int[] Multipliers = { 2, 5, 8 };
            static readonly CultureInfo NumberFormat = CultureInfo.InvariantCulture;
            readonly RelativeValue[] scales = Array.ConvertAll(Fields, field => new RelativeValue());
            string levels;

            internal static string Decode(string value)
            {
                if (value == null || (value.Length != Count && value.Length != 1)) return null;
                foreach (char c in value) if (c < '1' || c > '3') return null;
                return value.Length == 1 ? new string(value[0], Count) : value;
            }

            internal static string InitialLevels(int enabled, string saved)
            {
                if (enabled != 1 && enabled != 2) return null;
                return Decode(saved) ?? new string(enabled == 2 ? '3' : '1', Count);
            }

            internal static string Change(string record, int slot, int level)
            {
                if (slot < 0 || slot >= Count || level < 1 || level > 3)
                    throw new ArgumentOutOfRangeException();
                var chars = record.ToCharArray();
                chars[slot] = (char)('0' + level);
                return new string(chars);
            }

            internal static void Save(string path, int slot, string record)
            {
                if (slot < 0 || slot >= Count || Decode(record) == null || record.Length != Count)
                    throw new ArgumentException("Invalid distance choice");
                using (var f = new FileStream(path, FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.ReadWrite))
                {
                    var data = new byte[Count];
                    if (f.Length == Count && f.Read(data, 0, Count) == Count &&
                        Decode(Encoding.ASCII.GetString(data)) != null)
                    {
                        f.Position = slot;
                        f.WriteByte((byte)record[slot]);
                    }
                    else
                    {
                        f.Position = 0;
                        data = Encoding.ASCII.GetBytes(record);
                        f.Write(data, 0, Count);
                        f.SetLength(Count);
                    }
                }
            }

            internal string Levels
            {
                get { return levels; }
                set
                {
                    var next = Decode(value);
                    if (next == null) throw new ArgumentException("Invalid distance levels");
                    levels = next;
                }
            }

            internal DistanceBoost(string initial) { Levels = initial; }
            int Factor(int slot) { return Multipliers[levels[slot] - '1']; }

            // Some settings callbacks restore an earlier enhanced scale. Never
            // multiply any of the values this session has already applied.
            sealed class RelativeValue
            {
                float baseline, previous;
                internal float Base(float current)
                {
                    if (baseline > 0)
                    {
                        if (Math.Abs(current - previous) < .0001f) return baseline;
                        foreach (int factor in Multipliers)
                            if (Math.Abs(current - baseline * factor) < .0001f) return baseline;
                    }
                    // Loading the mobile quality row can lower the engine defaults
                    // after login. Keep the higher unmodified distance for this session.
                    baseline = Math.Max(baseline, current);
                    return baseline;
                }
                internal void Observe(float actual) { previous = actual; }
            }

            static float ReadNumber(Func<string, string> read, string key)
            {
                float value;
                return Single.TryParse(read(key), NumberStyles.Float, NumberFormat, out value)
                    && value > 0 && !Single.IsInfinity(value) ? value : 0;
            }

            internal string Snapshot(Func<string, string> read)
            {
                var text = new StringBuilder("distance_levels=").Append(levels);
                foreach (var field in Fields)
                    text.Append(' ').Append(field.Key).Append('=').Append(read(field.Key));
                return text.ToString();
            }

            internal void Apply(object row, Func<string, string> read, Action<string, float> write, StringBuilder result)
            {
                int device = (int)Get(row, "DeviceId");
                int quality = (int)Get(row, "QualityType");
                if (device < 21 || device > 25 || quality < 0 || quality > 4) return;
                result.Append("distance_levels=").Append(levels).Append('\n')
                      .Append("distance_profile=").Append(Get(row, "Id")).Append('\n')
                      .Append("distance_quality=").Append(quality).Append('\n');

                // All eight keys are distances/ranges. Use the live unmodified value,
                // including device overrides that exceed the Android table defaults.
                // Inverse static-mesh LOD scaling belongs to DetailBoost.
                for (int i = 0; i < Fields.Length; i++)
                {
                    var field = Fields[i];
                    float current = ReadNumber(read, field.Key);
                    if (current <= 0) continue;
                    var scale = scales[i];
                    float original = scale.Base(current);
                    // World partition uses absolute scale values, independent of profile and startup order.
                    float target = field.Slot == World ? Factor(World) : original * Factor(field.Slot);
                    if (Single.IsInfinity(target)) continue;
                    if (Math.Abs(target - current) > .0001f) write(field.Key, target);
                    float actual = ReadNumber(read, field.Key);
                    scale.Observe(actual);
                    result.Append("base.").Append(field.Key).Append('=').Append(original.ToString(NumberFormat)).Append('\n')
                          .Append("before.").Append(field.Key).Append('=').Append(current.ToString(NumberFormat)).Append('\n')
                          .Append(field.Key).Append('=').Append(actual.ToString(NumberFormat)).Append('\n');
                }
            }

            sealed class Field
            {
                internal readonly int Slot;
                internal readonly string Key;
                internal Field(int slot, string key)
                {
                    Slot = slot;
                    Key = key;

                }
            }

            static readonly Field[] Fields = {
                new Field(View, "r.ViewDistanceScale"),
                new Field(Grass, "r.Kuro.Foliage.MobileGrassCullDistanceMax"),
                new Field(Grass, "r.Kuro.Foliage.MobileGrass3_0CullDistanceMax"),
                new Field(Far, "r.Kuro.Foliage.MobileFarCullDistanceMin"),
                new Field(Far, "r.Kuro.Foliage.MobileFarCullDistanceMax"),
                new Field(Detail, "foliage.LODDistanceScale"),
                new Field(World, "wp.Runtime.LoadingRangeScale"),
                new Field(World, "wp.Runtime.PlannedLoadingRangeScale")
            };
        }
    }
}
