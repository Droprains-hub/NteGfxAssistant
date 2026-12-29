using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Reflection;

namespace NteGfx
{
    // Only called on the game thread for supported 4.0 builds.
    // Use the game's own settings, camera and HUD objects. No UE object offsets.
    public static partial class LoginRoles
    {
        static GraphicsSession graphics;

        internal static string ChannelDirectory(string process)
        {
            switch (process)
            {
                case "com.kurogame.mingchao":
                case "com.kurogame.mingchao.bilibili":
                case "com.kurogame.wutheringwaves.global":
                    return "/sdcard/Android/data/" + process + "/files/";
                default: return null;
            }
        }

        static string ResolveFiles()
        {
            try
            {
                using (var stream = File.OpenRead("/proc/self/cmdline"))
                {
                    var bytes = new byte[128];
                    int count = stream.Read(bytes, 0, bytes.Length);
                    int end = Array.IndexOf(bytes, (byte)0, 0, count);
                    if (end > 0) return ChannelDirectory(System.Text.Encoding.ASCII.GetString(bytes, 0, end));
                }
            }
            catch (IOException) {}
            catch (UnauthorizedAccessException) {}
            return null;
        }

        static readonly string ChannelFiles = ResolveFiles();

        public static void StartGraphics(int pid, int maxHz)
        {
            if (ChannelFiles == null || !File.Exists(ChannelFiles + "wuwa_hook/ntegfx_active"))
            {
                WuwaFrameMenu.Enabled = false;
                return;
            }
            try { graphics = new GraphicsSession(pid, maxHz); }
            catch (Exception e) { Log("Graphics init failed: " + e.GetBaseException().Message); }
        }

        public static void ApplyGraphics() { SetMenuScore(); if (graphics != null) graphics.Apply("settings"); }
        public static void EnterWorld()
        {
            if (graphics == null) return;
            graphics.Apply("world");
            if (WuwaCompatibility.Hud) graphics.Watermark();
        }
        public static void UpdateWatermark() { if (graphics != null) graphics.Watermark(); }
        public static void FollowCharacter() { if (graphics != null) graphics.Follow(); }
        public static void BeginPlotFrameRate() { if (graphics != null) graphics.SetPlot(true); }
        public static void ApplyPlotFrameRate()
        {
            if (graphics != null && graphics.PlotActive) graphics.ApplyFrameRate();
        }
        public static void EndPlotFrameRate() { if (graphics != null) graphics.SetPlot(false); }
        public static void UpdateFrameRate()
        {
            if (graphics != null)
            {
                graphics.ApplyFrameRate();
                if (graphics.PlotActive) return;
            }
            WuwaFrameMenu.Report();
        }

        sealed partial class GraphicsSession
        {
            static readonly string Files = ChannelFiles;
            static readonly string Folder = Files + "wuwa_hook/";
            // Root publishes switches under wuwa_hook, which may be read-only to
            // the game. Keep runtime output in the game's own writable directory.
            static readonly string Output = Files + "ntegfx_wuwa/";
            const string Caption = "\u534e\u98ce\u590f\u97f5\uff0c\u6d1b\u6c34\u5929\u4f9d\uff0c\u613f\u541b\u5c81\u5c81\u957f\u5b89";
            const string Reason = "NteGfx.Camera";
            readonly Assembly game = FindAssembly("Aki.Game");
            readonly Assembly engine = FindAssembly("UnrealEngine");
            readonly Dictionary<string, string> values = new Dictionary<string, string>();
            readonly int fps;
            readonly int? plotFps;
            internal bool PlotActive { get; private set; }
            readonly bool global, single, menu;
            readonly string selected;
            readonly List<string> characters = new List<string>();
            readonly List<string> warnings = new List<string>();
            readonly string stateHeader;
            bool settingFrameRate, applying;
            int lastFollow, lastHud;
            bool followed, hudChecked;
            WeakReference owner, subject, lastWidget;
            string originalText, replacementText;

            static string Read(string name, int limit, string directory = null)
            {
                try
                {
                    var file = new FileInfo((directory ?? Folder) + name);
                    if (file.Exists && file.Length > 0 && file.Length <= limit)
                        return File.ReadAllText(file.FullName).Trim();
                }
                catch (IOException) {}
                catch (UnauthorizedAccessException) {}
                return "";
            }
            static bool Flag(string name) { return Read(name, 1) == "1"; }
            void Warn(string area, Exception e)
            {
                if (warnings.Contains(area)) return;
                warnings.Add(area);
                Log("Graphics " + area + ": " + e.GetBaseException().Message);
            }

            internal GraphicsSession(int pid, int maxHz)
            {
                stateHeader = "worker start pid=" + pid + "\n";
                menu = (WuwaFrameMenu.AutomaticGame == null || WuwaFrameMenu.AutomaticFrames) && Flag("menu120") && maxHz >= 90 && !Flag("native120");
                WuwaFrameMenu.Enabled = menu;
                QualityMenu.Enabled = WuwaCompatibility.Quality && Flag("menu_quality");
                plotFps = ParsePlotFps(Read("plot_fps", 3));
                effectFps = EffectRate.Parse(Read("effect_fps", 3));
                int target;
                if (WuwaCompatibility.FrameRate && !menu && Flag("native120") && Int32.TryParse(Read("targetfps", 3), out target)
                    && target >= 30 && target <= 360) fps = Math.Min(maxHz, target);
                bool camera = Flag("first_person");
                global = !camera && Flag("anti_fade_global");
                single = !camera && Flag("anti_fade");
                selected = Read("anti_fade_char", 63);
                try { Directory.CreateDirectory(Output); }
                catch (Exception e) { Warn("output", e); }
                foreach (var item in Read("char_list", 16384, Output).Split('\n'))
                    if (item.StartsWith("BP_", StringComparison.Ordinal)) characters.Add(item.Trim());
                // Confirmation covers all three groups. Only the advanced section owns
                // the detail record, distance menu and reflection overrides.
                var active = ConfirmedFeatures(Read("active.conf", 8192));
                if (active != null)
                {
                    bool advanced = Flag("enabled");
                    int tier;
                    DetailBoost selectedDetail;
                    int mode = ParseProfile(active, Read("params.txt", 8192), values, advanced,
                        out tier, out selectedDetail);
                    if (advanced)
                    {
                        detail = selectedDetail ?? new DetailBoost();
                        string shared = ReadDetails();
                        if (shared != null) detail.Load(shared);
                    }
                    if (tier > 0) reflections = new ReflectionBoost(tier);
                    if (mode > 0)
                        distance = new DistanceBoost(DistanceBoost.InitialLevels(mode, Read(DistanceFile, 8, Output)));
                    GuardPrecision(Read("UE4Game/Client/UE4CommandLine.txt", 128, Files), values);
                }
                Log("Graphics 4.0: parameters=" + values.Count + " target=" + fps + " menu=" + menu +
                    " plot=" + (plotFps.HasValue ? plotFps.Value.ToString() : "off"));
            }

            // Previous versions published a second MCSF with the slider. Do not let a stale
            // params.txt change the startup resolution or reenable precision after deletion.
            internal static void GuardPrecision(string command, Dictionary<string,string> settings)
            {
                settings.Remove("r.MobileContentScaleFactor");
                // Keep the exact three startup commands emitted by ConfigRepository.resolutionCommand.
                const string prefix = "../../../Client/Client.uproject -mcsf=";
                if (command != prefix + "1.5" && command != prefix + "2.0" && command != prefix + "3.0")
                    settings.Remove("r.ScreenPercentage");
            }

            // Accept only numeric settings exposed by the assistant. A stale or
            // interrupted publish must never feed an arbitrary console command.
            static bool Supported(string key, float value, bool advanced)
            {
                if (Single.IsNaN(value) || Single.IsInfinity(value)) return false;
                switch (key)
                {
                    case "r.ScreenPercentage": return value >= 50 && value <= 350;
                    case "r.MobileContentScaleFactor": return value >= .5f && value <= 3.5f;
                    case "r.Tonemapper.Sharpen": return value >= 0 && value <= .8f;
                    case "r.Color.Min": return value >= 0 && value <= 2;
                    case "r.Color.Max": return value >= .6f && value <= 4.8f;
                    case "r.AFME.Enable": case "r.AFME.Kuro.Enable": case "r.MFRC.Enable":
                    case "r.MFRC.Kuro.Enable": case "r.KuroFI.Enable": case "r.Android.VulkanSetting":
                        return value == 0 || value == 1;
                }
                if (!advanced) return false;
                switch (key)
                {
                    case "r.ReflectionCaptureResolution": return value == 256 || value == 512 || value == 1024;
                    case "r.Kuro.PlanarReflection.MaxCountPerFrame": return value >= 8 && value <= 64;
                    case "r.Mobile.WaterSSRStep": return value >= 8 && value <= 128;
                    // Old active.conf / params.txt pairs can still contain device-owned
                    // RTR, material debug and SSGI overrides. Never replay those keys.
                    case "r.SSR.MaxRoughness": return value >= 0 && value <= 1;
                    case "r.Mobile.SSR": case "r.Mobile.WaterSSR": case "r.Water.SingleLayer.SSR":
                    case "r.SSR.Temporal": case "r.SSR.Stencil":
                    case "r.SSR.HalfResSceneColor":
                    case "r.SkyLight.RealTimeReflectionCapture": case "r.Kuro.PlanarReflection.EnableGaussianPrefilter":
                    case "r.Mobile.UseScreenPassSSR": case "r.Mobile.SceneObjMobileSSR":
                    case "r.Mobile.SSRLowPrecisionDepth": case "r.Mobile.EnableLandscapeSSR":
                        return value == 0 || value == 1;
                    default: return false;
                }
            }

            internal static int ParseOptions(string confirmation, string parameters, Dictionary<string,string> result)
            {
                int tier;
                return ParseGraphics(confirmation, parameters, result, out tier);
            }

            internal static int ParseGraphics(string confirmation, string parameters, Dictionary<string,string> result, out int tier)
            {
                DetailBoost ignored;
                return ParseSettings(confirmation, parameters, result, out tier, out ignored);
            }

            static string[] ConfirmedFeatures(string confirmation)
            {
                var lines = confirmation.Split('\n');
                if (lines.Length != 2 || lines[0] != "confirmed=1" ||
                    !lines[1].StartsWith("features=", StringComparison.Ordinal)) return null;
                return lines[1].Substring(9).Split(',');
            }

            internal static int ParseSettings(string confirmation, string parameters, Dictionary<string,string> result,
                                              out int tier, out DetailBoost selectedDetail)
            {
                return ParseProfile(ConfirmedFeatures(confirmation), parameters, result, true, out tier, out selectedDetail);
            }

            static int ParseProfile(string[] active, string parameters, Dictionary<string,string> result, bool advanced,
                                    out int tier, out DetailBoost selectedDetail)
            {
                tier = 0;
                selectedDetail = null;
                if (active == null) return 0;
                var choices = advanced ? new DetailBoost() : null;
                int distanceMode = 0;
                foreach (var line in parameters.Split('\n'))
                {
                    var pair = line.Split('=');
                    if (Array.IndexOf(active, pair[0]) < 0) continue;
                    if (advanced && choices.Select(pair[0], pair.Length == 2 ? pair[1] : null)) continue;
                    if (pair.Length != 2) continue;
                    if (advanced && pair[0] == "Nte.ReflectionQuality")
                    {
                        // Never pass a selector or a duplicate to the console.
                        tier = tier != 0 ? -1 : pair[1] == "1" ? 1 : pair[1] == "2" ? 2 : pair[1] == "3" ? 3 : -1;
                        continue;
                    }
                    if (advanced && pair[0] == "Nte.RenderDistance")
                    {
                        // A local selection, never passed to the engine. Reject ambiguous input.
                        distanceMode = distanceMode != 0 ? -1 : pair[1] == "1" ? 1 : pair[1] == "2" ? 2 : -1;
                        continue;
                    }
                    float value;
                    if (pair[1].Length <= 16 &&
                        Single.TryParse(pair[1], NumberStyles.AllowLeadingSign | NumberStyles.AllowDecimalPoint,
                            CultureInfo.InvariantCulture, out value) && Supported(pair[0], value, advanced))
                        result[pair[0]] = pair[1];
                }
                tier = Math.Max(0, tier);
                if (advanced && choices.Enabled) selectedDetail = choices;
                if (tier > 0) ReflectionBoost.RemoveOverrides(result);
                return Math.Max(0, distanceMode);
            }

            // Both settings and world callbacks may see the same render targets.
            // Compare numeric values (e.g. 150 and 150.000) before asking UE to
            // rebuild them. Skip unsupported CVars and retry at the next callback.
            static string ApplyRenderValue(string key, string desired,
                                           Func<string,string> read, Action<string,string> write)
            {
                if (key == "r.ScreenPercentage" || ReflectionBoost.Contains(key))
                {
                    string raw = read(key);
                    float current;
                    if (!Single.TryParse(raw, NumberStyles.Float, CultureInfo.InvariantCulture, out current)
                        || Single.IsNaN(current) || Single.IsInfinity(current)) return "unavailable";
                    if (current == Single.Parse(desired, CultureInfo.InvariantCulture)) return raw;
                }
                write(key, desired);
                return read(key);
            }

            internal void Apply(string stage)
            {
                if (applying) return;
                applying = true;
                try
                {
                    var result = new System.Text.StringBuilder(stateHeader);
                    result.Append("managed=").Append(game.ManifestModule.ModuleVersionId).Append("\nstage=").Append(stage).Append('\n');
                    var render = engine.GetType("UnrealEngine.UKuroRenderingRuntimeBPPluginBPLibrary", true);
                    var get = render.GetMethod("GetCVarString", Members);
                    var set = engine.GetType("UnrealEngine.UKuroStaticLibrary", true)
                        .GetMethod("SetConsoleVariableWithCurrentPriority_String", Members);
                    Func<string,string> read = key => (string)get.Invoke(null, new object[] { key });
                    Action<string,string> write = (key, value) => set.Invoke(null, new object[] { key, value });
                    foreach (var pair in values)
                    {
                        try
                        {
                            var actual = ApplyRenderValue(pair.Key, pair.Value, read, write);
                            result.Append(pair.Key).Append('=').Append(actual).Append('\n');
                        }
                        catch (Exception e) { Warn(pair.Key, e); }
                    }
                    string interpolation;
                    if (values.TryGetValue("r.KuroFI.Enable", out interpolation))
                    {
                        try
                        {
                            var device = Singleton(game, "GameSettingsDeviceRender");
                            if (device != null)
                            {
                                bool enable = interpolation == "1";
                                if ((bool)Get(device, "AFMEEnable") != enable)
                                    Call(device, "EnableAFME", enable ? 1 : 0);
                                result.Append("interpolation=").Append(Get(device, "AFMERunning")).Append('\n');
                            }
                        }
                        catch (Exception e) { Warn("interpolation", e); }
                    }
                    StartChoiceSync();
                    if (detail != null && stage == "world")
                    {
                        var latest = ReadDetails();
                        if (latest != null) ChangeDetails(latest, "assistant");
                    }
                    ApplyDistance(stage, result);
                    ApplyQualityBoosts(stage, result);
                    ApplyEffects(stage, result);
                    ScheduleGraphicsReadback(stage);
                    ApplyFrameRate();
                    // Distinguish a requested CVar from the active rendering API
                    // and output mode. These are diagnostics only.
                    try
                    {
                        var settings = engine.GetType("UnrealEngine.UGameUserSettings", true)
                            .GetMethod("GetGameUserSettings", Members).Invoke(null, null);
                        result.Append("render_api=").Append(render.GetMethod("GetRHIName", Members).Invoke(null, null)).Append('\n');
                        result.Append("quality_level=").Append(Call(settings, "GetMobileGameQualitySettingLevel")).Append('\n');
                        result.Append("frame_limit=").Append(Call(settings, "GetFrameRateLimit")).Append('\n');
                        result.Append("frame_pace=").Append(Call(settings, "get_FramePace")).Append('\n');
                        result.Append("hdr_supported=").Append(Call(settings, "SupportsHDRDisplayOutput")).Append('\n');
                        result.Append("hdr_enabled=").Append(Call(settings, "IsHDREnabled")).Append('\n');
                    }
                    catch (Exception e) { Warn("display readback", e); }
                    result.Append("target_fps=").Append(fps).Append("\nhooks_ready=1\n");
                    File.WriteAllText(Output + "state.txt", result.ToString());
                    Log("Graphics ready: " + stage + ", count=" + values.Count);
                }
                catch (Exception e) { Warn(stage, e); }
                finally { applying = false; }
            }

            internal static int? ParsePlotFps(string value)
            {
                if (value == "60") return 60;
                if (value == "0") return 0;
                return null;
            }

            // The game owns one temporary rate. Its cancellation always reapplies
            // the current gameplay setting, including changes made during playback.
            internal void SetPlot(bool active)
            {
                if (!plotFps.HasValue) return;
                PlotActive = active;
                Log(active ? "Plot FPS begin: target=" + plotFps.Value : "Plot FPS end");
            }

            bool HasPerformanceLimit()
            {
                var device = Singleton(game, "GameSettingsDeviceRender");
                var limits = (System.Collections.IDictionary)Get(device, "PerformanceLimitRunning");
                foreach (object config in limits.Values)
                    if ((bool)Get(config, "FrameLimit")) return true;
                return false;
            }

            internal void ApplyFrameRate()
            {
                if (settingFrameRate || (!PlotActive && fps == 0)) return;
                settingFrameRate = true;
                try
                {
                    // Loading and other performance limits also request 30. Leave
                    // those intact until the game reapplies the rate on release.
                    if (PlotActive && HasPerformanceLimit()) return;
                    int target = PlotActive ? plotFps.Value : fps;
                    var settings = engine.GetType("UnrealEngine.UGameUserSettings", true)
                        .GetMethod("GetGameUserSettings", Members).Invoke(null, null);
                    if (settings == null) return;
                    if (Convert.ToSingle(Call(settings, "GetFrameRateLimit")) == target &&
                        (int)Call(settings, PlotActive ? "get_FramePace" : "GetFramePace") == target) return;
                    Call(settings, "SetFrameRateLimit", (float)target);
                    Call(settings, "SetFramePace", target);
                    Call(settings, "ApplySettings", false);
                    Log("FPS override: limit=" + Call(settings, "GetFrameRateLimit") +
                        " pace=" + Call(settings, "GetFramePace") + " configured=" + Call(settings, "get_FramePace"));
                }
                catch (Exception e) { Warn("frame rate", e); }
                finally { settingFrameRate = false; }
            }

            // Only touch UidView's first text component. Preserve localization,
            // formatted suffixes and the recall indicator on the same panel.
            internal static string ReplaceNumber(string text)
            {
                if (String.IsNullOrEmpty(text) || text.Length > 256) return null;
                int start = text.IndexOfAny(new[] { ':', '\uff1a' });
                if (start < 0) return null;
                for (int i = start + 1; i < text.Length; i++)
                {
                    if (text[i] < '0' || text[i] > '9') continue;
                    int end = i + 1;
                    while (end < text.Length && text[end] >= '0' && text[end] <= '9') ++end;
                    if (end - i >= 6 && end - i <= 12)
                        return text.Substring(0, i) + Caption + text.Substring(end);
                    i = end - 1;
                }
                return null;
            }

            internal void Watermark()
            {
                try
                {
                    bool hide = Flag("uid_hide");
                    if (!hide && originalText == null) return;
                    var manager = Singleton(game, "CSharpScript.Game.Ui.UiManager");
                    if (manager == null) return;
                    var key = game.GetType("CSharpScript.Game.Ui.EUiViewName", true)
                        .GetField("UidView", Members).GetValue(null);
                    var view = Call(manager, "GetViewByName", key);
                    if (view == null || view.GetType().Name != "UidView") return;
                    var widget = Call(view, "GetText", 0);
                    if (widget == null) return;
                    var text = (string)Call(widget, "GetText");
                    if (hide)
                    {
                        if (text == replacementText && text != null) return;
                        var change = ReplaceNumber(text);
                        if (change == null) return;
                        originalText = text;
                        replacementText = change;
                        lastWidget = new WeakReference(widget);
                        Call(widget, "SetText", change, true);
                        Log("HUD caption applied");
                    }
                    else
                    {
                        if (lastWidget != null && ReferenceEquals(lastWidget.Target, widget) && text == replacementText)
                            Call(widget, "SetText", originalText, true);
                        lastWidget = null;
                        originalText = replacementText = null;
                    }
                }
                catch (Exception e) { Warn("HUD", e); }
            }

            // Match the controlled actor only. Let the engine render every other
            // dither channel (cutscenes, skills, and other players) normally.
            internal void Follow()
            {
                int now = Environment.TickCount;
                if (followed && unchecked((uint)(now - lastFollow)) < 100) return;
                followed = true;
                lastFollow = now;
                SyncChoices(false);
                if (!hudChecked || unchecked((uint)(now - lastHud)) >= 1000)
                {
                    hudChecked = true;
                    lastHud = now;
                    Watermark();
                }
                try
                {
                    var controller = Singleton(game, "CSharpScript.Game.Camera.CameraController");
                    if (controller == null) return;
                    var model = Get(controller, "MainModel");
                    if (model == null || Convert.ToInt32(Get(model, "CameraMode")) != 0) return;
                    var fight = Get(model, "FightCamera");
                    var logic = fight == null ? null : Get(fight, "LogicComponent");
                    if (logic == null || !(bool)Get(logic, "IsCharacterValid")) return;
                    var actor = Get(logic, "Character");
                    if (actor == null || (owner != null && ReferenceEquals(owner.Target, logic) &&
                        subject != null && ReferenceEquals(subject.Target, actor))) return;
                    string name = (string)Call(actor, "GetName");
                    int suffix = name.LastIndexOf("_C_", StringComparison.Ordinal);
                    if (suffix >= 0) name = name.Substring(0, suffix + 2);
                    if (!name.StartsWith("BP_", StringComparison.Ordinal) || name.Length > 63) return;
                    bool suppress = global || (single && (selected == "-" || selected == "" || selected == name));
                    if (global || single)
                    {
                        if (suppress)
                        {
                            var channel = game.GetType("AkiClient.Game.Aki.Render.RuntimeBP.Character.Manager.ECharacterDitherType", true);
                            Call(actor, "SetDitherEffect", 1f, Enum.Parse(channel, "Fight"));
                            Call(logic, "AddDitherDisableReason", Reason);
                        }
                        else Call(logic, "RemoveDitherDisableReason", Reason);
                    }
                    owner = new WeakReference(logic);
                    subject = new WeakReference(actor);
                    Log("Camera actor=" + name + " anti-fade=" + suppress);
                    File.WriteAllText(Output + "current_char", name);
                    if (characters.Count < 160 && !characters.Contains(name))
                    {
                        File.AppendAllText(Output + "char_list", name + "\n");
                        characters.Add(name);
                    }
                }
                catch (Exception e) { Warn("camera", e); }
            }
        }
    }
}
