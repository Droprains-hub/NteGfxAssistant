using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Text;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        sealed partial class GraphicsSession
        {
            const string DetailFile = "detail_levels";
            internal string DetailLevels { get { return detail == null ? null : detail.Record; } }

            string ReadDetails()
            {
                // Legacy records omit the mesh pool, which defaults to off.
                try
                {
                    var file = new FileInfo(Output + DetailFile);
                    if (file.Exists && (file.Length == 4 || file.Length == DetailBoost.Count))
                        return DetailBoost.Decode(File.ReadAllText(file.FullName));
                }
                catch (IOException) {}
                catch (UnauthorizedAccessException) {}
                return null;
            }

            internal bool SelectDetail(int slot, int level)
            {
                if (detail == null || applying) return false;
                applying = true;
                try
                {
                    string next = DetailBoost.Save(Output + DetailFile, slot, level, detail.Record);
                    ChangeDetails(next, "menu");
                    return true;
                }
                catch (Exception error) { Warn("detail selection", error); return false; }
                finally { applying = false; }
            }

            // The login menu can save choices before the world profile exists.
            // Repaint only after a successful save, even for the off position.
            void ChangeDetails(string next, string stage)
            {
                if (detail == null || next == null || next == detail.Record) return;
                string previous = detail.Record;
                detail.Load(next);
                displayedDetails = null;
                Log("Details choice " + stage + " " + previous + " -> " + next);
                if (!inWorld) return;
                ApplyQualityBoosts(stage, null, previous);
                ScheduleGraphicsReadback(stage);
            }
        }

        // Selectors are assistant state, never engine console commands. Each group
        // owns a disjoint set of numeric controls from the 4.0 Android runtime.
        sealed class DetailBoost
        {
            internal const int Count = 5;
            const int StaticMesh = 0, DistantTextures = 1, Vegetation = 2, TexturePool = 3, MeshPool = 4;
            const string Pool = "r.Streaming.PoolSize";
            const string Group = "r.Streaming.GroupBoost.";
            static readonly CultureInfo Invariant = CultureInfo.InvariantCulture;
            static readonly string[] Selectors = {
                "Nte.StaticMeshDetail", "Nte.DistantTextures", "Nte.VegetationDetail", "Nte.TexturePool", "Nte.MeshPool"
            };
            static readonly int[] Factors = { 0, 3, 5, 8 };
            static readonly string[][] Fields = {
                new[] { "r.StaticMeshLODDistanceScale" },
                new[] {
                    Group + "HugeRocTextureFactor", Group + "LargeRocTextureFactor",
                    Group + "HugeBuildingTextureFactor", Group + "LargeBuildingTextureFactor",
                    Group + "CommonHLODTextureFactor", Group + "LandscapeHLODTextureFactor"
                },
                // Impostor transitions and the mobile instance threshold are separate
                // from the existing foliage.LODDistanceScale and culling controls.
                new[] { "r.gpuimp.StartDist", "r.imp.StartDist", "r.Kuro.MobileISMDecideDistance" },
                // This is a streaming budget, not an instruction to load every mip.
                new[] { Pool },
                new[] { "r.Streaming.PoolSizeForMeshes" }
            };

            sealed class Measurement
            {
                internal float Basis, Requested, Actual, Pending;
                internal bool Restored;
            }

            readonly Dictionary<string,Measurement> history = new Dictionary<string,Measurement>();
            readonly int[] tiers = new int[Selectors.Length];
            string record;

            internal static string Decode(string data)
            {
                if (data != null && data.Length == 4) data += "0";
                if (data == null || data.Length != Count) return null;
                foreach (char c in data) if (c < '0' || c > '3') return null;
                return data;
            }

            internal string Record
            {
                get
                {
                    if (record != null) return record;
                    var digits = new char[Count];
                    for (int i = 0; i < Count; ++i) digits[i] = (char)('0' + Math.Max(0, tiers[i]));
                    return record = new string(digits);
                }
            }

            internal void Load(string data)
            {
                data = Decode(data);
                if (data == null) throw new ArgumentException("Invalid detail levels");
                for (int i = 0; i < Count; ++i) tiers[i] = data[i] - '0';
                record = data;
            }

            internal static string Save(string path, int slot, int level, string fallback)
            {
                fallback = Decode(fallback);
                if (slot < 0 || slot >= Count || level < 0 || level > 3 || fallback == null)
                    throw new ArgumentException("Invalid detail selection");
                using (var f = new FileStream(path, FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.ReadWrite))
                {
                    var data = new byte[Count];
                    bool valid = f.Length == Count && f.Read(data, 0, Count) == Count &&
                        Decode(Encoding.ASCII.GetString(data)) != null;
                    if (!valid)
                    {
                        if (f.Length == 4 && f.Read(data, 0, 4) == 4)
                            fallback = Decode(Encoding.ASCII.GetString(data, 0, 4)) ?? fallback;
                        data = Encoding.ASCII.GetBytes(fallback);
                    }
                    data[slot] = (byte)('0' + level);
                    if (valid)
                    {
                        f.Position = slot;
                        f.WriteByte(data[slot]);
                    }
                    else
                    {
                        f.Position = 0;
                        f.Write(data, 0, Count);
                        f.SetLength(Count);
                    }
                    return Encoding.ASCII.GetString(data);
                }
            }

            internal bool Select(string key, string value)
            {
                int slot = Array.IndexOf(Selectors, key);
                if (slot < 0) return false;
                record = null;
                // Once an entry is ambiguous, reject it for this entire launch.
                tiers[slot] = tiers[slot] == 0 && value != null && value.Length == 1 &&
                    value[0] >= '1' && value[0] <= '3' ? value[0] - '0' : -1;
                return true;
            }

            internal bool Enabled
            {
                get
                {
                    foreach (int level in tiers) if (level > 0) return true;
                    return false;
                }
            }

            string Levels { get { return "detail_levels=" + Record; } }

            static bool Positive(string raw, out float number)
            {
                return Single.TryParse(raw, NumberStyles.Float, Invariant, out number)
                    && number > 0 && !Single.IsInfinity(number);
            }

            static bool Same(float a, float b)
            {
                return Math.Abs(a - b) <= .00001f * Math.Max(a, b);
            }

            // A user-selected budget still has to fit in physical memory. Leave
            // automatic (-1), disabled (0) and temporary low-memory values alone.
            static int PhysicalMemoryMB()
            {
                try
                {
                    using (var reader = new StreamReader("/proc/meminfo"))
                    {
                        string line = reader.ReadLine();
                        if (line != null && line.StartsWith("MemTotal:", StringComparison.Ordinal))
                        {
                            int kb;
                            string raw = line.Substring(9).Trim().Split(' ')[0];
                            if (Int32.TryParse(raw, out kb)) return kb / 1024;
                        }
                    }
                }
                catch (IOException) {}
                catch (UnauthorizedAccessException) {}
                return 0;
            }

            static string Format(float value) { return value.ToString("0.########", Invariant); }

            internal void Apply(Func<string,string> read, Action<string,string> write,
                                Action<string,Exception> warn, StringBuilder result)
            {
                ApplyChanged(read, write, warn, result, null);
            }

            internal void ApplyChanged(Func<string,string> read, Action<string,string> write,
                                       Action<string,Exception> warn, StringBuilder result, string previous)
            {
                result.Append(Levels).Append('\n');
                for (int slot = 0; slot < tiers.Length; slot++)
                {
                    if (previous == null ? tiers[slot] <= 0 : previous[slot] == Record[slot]) continue;
                    int factor = Factors[Math.Max(0, tiers[slot])];
                    result.Append(Selectors[slot]).Append(".factor=").Append(factor).Append('\n');
                    foreach (string key in Fields[slot])
                    {
                        try
                        {
                            string raw = read(key);
                            float current;
                            if (!Positive(raw, out current))
                            {
                                result.Append(key).Append("=skipped(").Append(raw).Append(")\n");
                                continue;
                            }

                            // Quality and world callbacks can both fire during map changes.
                            // Reuse our original value only while our own output is live.
                            Measurement last;
                            bool known = history.TryGetValue(key, out last);
                            bool retained = known && (Same(current, last.Actual) || Same(current, last.Requested)
                                || (last.Pending > 0 && Same(current, last.Pending)));
                            if (factor == 0)
                            {
                                // If the engine has taken ownership (e.g. a lower pool
                                // under memory pressure), its newer value wins.
                                if (!retained) { history.Remove(key); continue; }
                                write(key, Format(last.Basis));
                                last.Restored = true;
                                result.Append("restore.").Append(key).Append('=').Append(Format(last.Basis)).Append('\n');
                                continue;
                            }
                            float basis = retained ? last.Basis : current;
                            float target = slot == StaticMesh ? basis / factor : basis * factor;
                            if (Single.IsInfinity(target) || target <= 0) continue;
                            if (slot == TexturePool || slot == MeshPool)
                            {
                                int memory = PhysicalMemoryMB();
                                if (basis != Math.Truncate(basis) || target > Int32.MaxValue ||
                                    (memory > 0 && target >= memory) || (known && current < last.Basis))
                                {
                                    result.Append(key).Append("=preserved(").Append(raw).Append(")\n");
                                    continue;
                                }
                            }
                            var sample = new Measurement { Basis = basis, Requested = target, Actual = target };
                            // The mobile instance threshold can still return the preceding
                            // request while two quick arrow presses are being processed.
                            if (retained && key == "r.Kuro.MobileISMDecideDistance" && !Same(current, last.Requested))
                                sample.Pending = last.Requested;
                            history[key] = sample;
                            if (!Same(current, target) || (retained && (last.Restored || !Same(target, last.Requested))))
                                write(key, Format(target));
                            string actual = read(key);
                            float observed;
                            if (Positive(actual, out observed)) sample.Actual = observed;
                            result.Append("base.").Append(key).Append('=').Append(Format(basis)).Append('\n')
                                  .Append(key).Append('=').Append(actual).Append('\n');
                        }
                        catch (Exception error) { warn(key, error); }
                    }
                }
            }

            internal string Snapshot(Func<string,string> read)
            {
                var log = new StringBuilder(Levels);
                for (int i = 0; i < tiers.Length; i++)
                    foreach (string key in Fields[i])
                    {
                        if (tiers[i] > 0) AppendValue(log, key, read);
                        else if (history.Remove(key)) AppendValue(log, key, read);
                    }
                if (tiers[Vegetation] > 0)
                {
                    AppendValue(log, "foliage.LODDistanceScale", read);
                    AppendValue(log, "r.gpuimp.SS", read);
                    AppendValue(log, "r.gpuimp.SSMbScaleLod0", read);
                    AppendValue(log, "r.gpuimp.SSMbScaleLod1", read);
                    AppendValue(log, "r.gpuimp.ImposterLodBlend", read);
                }
                if (tiers[TexturePool] > 0)
                {
                    if (tiers[MeshPool] <= 0) AppendValue(log, "r.Streaming.PoolSizeForMeshes", read);
                    AppendValue(log, "r.Streaming.UseFixedPoolSize", read);
                    AppendValue(log, "r.TextureStreaming", read);
                }
                return log.ToString();
            }

            static void AppendValue(StringBuilder log, string key, Func<string,string> read)
            {
                log.Append(' ').Append(key).Append('=');
                try { log.Append(read(key)); }
                catch (Exception) { log.Append("unavailable"); }
            }
        }
    }
}
