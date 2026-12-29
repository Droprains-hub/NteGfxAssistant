using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Reflection;
using System.Runtime.InteropServices;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        const BindingFlags Members = BindingFlags.Public | BindingFlags.NonPublic
            | BindingFlags.Instance | BindingFlags.Static;

        static Session current;

        [DllImport("liblog.so", EntryPoint = "__android_log_write")]
        static extern int WriteLog(int priority, string tag, string message);

        static void Log(string message)
        {
            try { WriteLog(4, "NteGfxLoginRoles", message); }
            catch (DllNotFoundException) { }
            catch (EntryPointNotFoundException) { }
        }

        // Only the ordinary loading view uses these background and tip components.
        static WeakReference styledView;

        static bool ApplyBackground(object view, Assembly engine)
        {
            var saved = (string)engine.GetType("UnrealEngine.UKuroLauncherLibrary", true)
                .GetMethod("GameSavedDir", Members).Invoke(null, null);
            var exists = engine.GetType("UnrealEngine.UKuroStaticLibrary", true).GetMethod("FileExists", Members);
            var load = engine.GetType("UnrealEngine.ULGUIBPLibrary", true).GetMethod("CreateTexture2DFromPath", Members);
            var path = saved + "NteLoadingBackground.png";
            if (!(bool)exists.Invoke(null, new object[] { path })) return false;
            var texture = load.Invoke(null, new object[] { path, "NteLoadingBackground", 0 });
            if (texture == null || !(bool)Call(texture, "IsValid"))
                throw new InvalidOperationException("PNG decode failed");
            var background = Call(view, "GetTexture", 3);
            int pixelsX = (int)Call(texture, "Blueprint_GetSizeX");
            int pixelsY = (int)Call(texture, "Blueprint_GetSizeY");
            if (pixelsX <= 0 || pixelsY <= 0) return false;
            // Center-fill according to the decoded image and the actual game widget.
            float width = (float)Call(background, "GetWidth");
            float height = (float)Call(background, "GetHeight");
            Call(background, "SetTexture", texture);
            if (width > 0 && height > 0)
            {
                float ratio = width * pixelsY / (height * pixelsX);
                float u = Math.Min(1f, ratio);
                float v = Math.Min(1f, 1f / ratio);
                var rect = Activator.CreateInstance(engine.GetType("UnrealEngine.FVector4", true),
                    new object[] { (1f - u) * 0.5f, (1f - v) * 0.5f, u, v });
                Call(background, "SetUVRect", rect);
            }
            Log("Loading external texture applied, " + pixelsX + "x" + pixelsY);
            return true;
        }

        static object LoadingView()
        {
            var game = FindAssembly("Aki.Game");
            var manager = Singleton(game, "CSharpScript.Game.Ui.UiManager");
            var key = game.GetType("CSharpScript.Game.Ui.EUiViewName", true)
                .GetField("LoadingView", Members).GetValue(null);
            return Call(manager, "GetViewByName", key);
        }

        static void ApplyTips(object view)
        {
            var text = Call(view, "GetText", 1);
            Call(Call(view, "GetText", 2), "SetText", "\u6e29\u99a8\u63d0\u793a", true);
            Call(text, "SetWidth", 1440f);
            Call(text, "SetFontSize", 26f);
            Call(text, "SetText", "\u5c81\u6708\u5189\u5189\u4e0d\u8fc7\u71d5\uff0c\u7ea2\u5c18\u5954\u8d70\u53c8\u7ecf\u5e74\n" +
                "\u6b64\u9875\u9762\u7531\u975e\u5b98\u65b9\u5de5\u5177\u4fee\u6539\uff0c\u4e0d\u4ee3\u8868\u9e23\u6f6e\u5b98\u65b9\u7acb\u573a\u548c\u89c2\u70b9\uff0c\u4ec5\u4f9b\u5b66\u4e60\u4ea4\u6d41\u4f7f\u7528\uff0c\u8bf7\u52ff\u7528\u4e8e\u975e\u6cd5\u7528\u9014\u3002", true);
        }

        public static void RefreshTips()
        {
            try
            {
                var view = styledView == null ? null : styledView.Target;
                if (view != null && Object.ReferenceEquals(view, LoadingView())) ApplyTips(view);
            }
            catch (Exception error) { Log("Loading tips: " + error.GetBaseException().Message); }
        }

        public static void StyleLoading()
        {
            styledView = null;
            try
            {
                var view = LoadingView();
                if (view == null || view.GetType().Name != "LoadingView")
                    throw new InvalidOperationException("Normal loading view unavailable");
                var engine = FindAssembly("UnrealEngine");
                if (!ApplyBackground(view, engine)) return;
                styledView = new WeakReference(view);
                ApplyTips(view);
                Log("Loading text applied");
            }
            catch (Exception error) { Log("Loading background: " + error.GetBaseException().Message); }
        }

        static bool LoginSceneEnabled()
        {
            if (ChannelFiles == null) return false;
            string flag = ChannelFiles + "wuwa_hook/login_roles";
            try { return System.IO.File.Exists(flag) && System.IO.File.ReadAllText(flag) == "1"; }
            catch (Exception) { return false; }
        }

        public static void Prepare()
        {
            IunoColors.Stop();
            if (!LoginSceneEnabled()) return;
            try
            {
                var game = FindAssembly("Aki.Game");
                var manager = Singleton(game, "UiLoginSceneManager");
                var callback = manager.GetType().GetField("InitRoleFinishDelegate", Members);
                var original = (Action)callback.GetValue(manager);
                if (original == null)
                {
                    Log("Original actors were ready before the preload callback");
                    return;
                }

                var session = new Session(game, manager);
                current = session;
                callback.SetValue(manager, new Action(delegate { session.OriginalReady(original); }));
                session.Begin();
            }
            catch (Exception error)
            {
                if (current != null) current.AllowOriginal();
                Log("Role preparation unavailable: " + error.GetBaseException().Message);
            }
        }

        public static void Exit()
        {
            if (current != null) current.LeaveLogin();
            IunoColors.Start();
        }

        public static void Resume()
        {
            IunoColors.Stop();
            if (current != null) current.ResumeLogin();
        }

        public static void PoseChanged()
        {
            if (current != null) current.PlayConnectionEffect();
            IunoColors.Start();
        }

        public static void Destroy()
        {
            var session = current;
            current = null;
            if (session != null) session.Dispose();
            IunoColors.Start();
        }

        static Assembly FindAssembly(string name)
        {
            foreach (var assembly in AppDomain.CurrentDomain.GetAssemblies())
                if (assembly.GetName().Name == name) return assembly;
            throw new InvalidOperationException("Missing " + name);
        }

        static object Singleton(Assembly assembly, string name)
        {
            return assembly.GetType(name, true).GetProperty("Instance", Members).GetValue(null, null);
        }

        static object Call(object target, string name, params object[] arguments)
        {
            foreach (var method in target.GetType().GetMethods(Members))
                if (method.Name == name && !method.IsGenericMethod &&
                    method.GetParameters().Length == arguments.Length)
                    return method.Invoke(target, arguments);
            throw new MissingMethodException(target.GetType().Name, name);
        }

        static object Get(object target, string name)
        {
            var type = target.GetType();
            var property = type.GetProperty(name, Members);
            if (property != null) return property.GetValue(target, null);
            return type.GetField(name, Members).GetValue(target);
        }

        static void Set(object target, string name, object value)
        {
            var type = target.GetType();
            var property = type.GetProperty(name, Members);
            if (property != null) property.SetValue(target, value, null);
            else type.GetField(name, Members).SetValue(target, value);
        }

        sealed class Session
        {
            const float RevealIntervalMs = 32f;
            const double RevealDurationMs = 420;

            readonly Assembly game;
            readonly object scene;
            readonly object actors;
            readonly object util;
            readonly Role[] replacements = {
                new Role(1304, 100020, "GirlCase"),
                new Role(1205, 100027, "BoyCase"),
            };
            readonly object[] originals = new object[2];
            readonly Stopwatch reveal = new Stopwatch();

            Action continueLogin;
            object clock;
            object timeoutHandle;
            object revealHandle;
            Type timerActionType;
            FieldInfo originalStateField;
            object connectState;
            bool originalsReady;
            bool enabled = true;
            bool displayed;
            bool connectionEffectPlayed;
            bool disposed;

            internal Session(Assembly game, object scene)
            {
                this.game = game;
                this.scene = scene;
                actors = Singleton(game, "UiSceneRoleActorManager");
                util = Singleton(game, "UiModelUtil");
            }

            internal void Begin()
            {
                var core = FindAssembly("Aki.Core");
                clock = core.GetType("TimerSystem", true)
                    .GetProperty("RealTimeInstance", Members).GetValue(null, null);
                timerActionType = core.GetType("TTimerAction", true);
                var timeout = Delegate.CreateDelegate(timerActionType, this, typeof(Session).GetMethod("Timeout", Members));
                timeoutHandle = Call(clock, "Delay", timeout, 2500f, null, "NteGfx login roles", true, 1f);
                if (timeoutHandle == null) throw new InvalidOperationException("Login role timeout scheduling failed");
                var stateMachine = game.GetType("UiRoleStateMachineComponent", true);
                originalStateField = stateMachine.GetField("RoleState", Members);
                if (originalStateField == null) throw new MissingFieldException(stateMachine.Name, "RoleState");
                connectState = Enum.Parse(originalStateField.FieldType, "CreateRole_Login");
                var roleInLogin = Enum.Parse(game.GetType("EUiModelUseWay", true), "RoleInLogin");
                foreach (var role in replacements)
                {
                    if (!enabled) break;
                    role.Actor = Call(actors, "CreateUiSceneRoleActor", roleInLogin);
                    role.Model = Get(role.Actor, "Model");
                    var loader = Component(role.Model, "UiRoleLoadComponent");
                    // Use the original login loader's mode. The streaming-wait mode
                    // makes each actor visible independently after its callbacks.
                    Call(loader, "LoadModelByRoleConfigId", role.Id, -1, false,
                        new Action(delegate { ReplacementReady(role); }));
                }
            }

            object Component(object model, string typeName)
            {
                return model.GetType().GetMethod("CheckGetComponent", Members)
                    .MakeGenericMethod(game.GetType(typeName, true)).Invoke(model, null);
            }

            void ReplacementReady(Role role)
            {
                if (!enabled || disposed) return;
                try
                {
                    var actorComponent = Component(role.Model, "UiModelActorComponent");
                    role.Mesh = Get(actorComponent, "MainMeshComponent");
                    role.Data = Component(role.Model, "UiModelDataComponent");
                    var modelId = (int)Get(role.Data, "ModelConfigId");
                    if (modelId != role.ExpectedModel || role.Mesh == null ||
                        Call(actorComponent, "GetAnimInstanceFromSkeletalMesh", role.Mesh) == null)
                        throw new InvalidOperationException("Missing expected mesh or animation instance for " + role.Id);

                    Call(actorComponent, "SetTransformByTag", role.Tag);
                    role.Effects = Component(role.Model, "UiModelEffectComponent");
                    Set(role.Mesh, "KuroLodMask", 1);
                    Set(role.Mesh, "KuroAnimInstanceLod", 1);
                    Call(util, "SetVisible", role.Model, false);
                    ApplyLoginTextures(role);
                    role.Ready = true;
                    Log("Default display ready: " + role.Id + " mesh " + modelId);
                    Proceed();
                }
                catch (Exception error)
                {
                    Log("Role " + role.Id + " unavailable: " + error.GetBaseException().Message);
                    AllowOriginal();
                }
            }

            // Only the two disposable login actors own these material instances.
            // Never change the shared material, outlines or the active player's mesh.
            void ApplyLoginTextures(Role role)
            {
                try
                {
                    var engine = FindAssembly("UnrealEngine");
                    var saved = (string)engine.GetType("UnrealEngine.UKuroLauncherLibrary", true)
                        .GetMethod("GameSavedDir", Members).Invoke(null, null);
                    var exists = engine.GetType("UnrealEngine.UKuroStaticLibrary", true)
                        .GetMethod("FileExists", Members);
                    var load = engine.GetType("UnrealEngine.ULGUIBPLibrary", true)
                        .GetMethod("CreateTexture2DFromPath", Members);
                    var key = Activator.CreateInstance(engine.GetType("UnrealEngine.FName", true),
                        new object[] { "MainTex" });
                    var prefix = role.Id == 1304 ? "R2T1JinxiMd10011" : "R2T1ChangLiMd10011";
                    var count = (int)Call(role.Mesh, "GetNumMaterials");
                    for (int index = 0; index < count; index++)
                    {
                        var original = Call(role.Mesh, "GetMaterial", index);
                        if (original == null) continue;
                        var name = (string)Call(original, "GetName");
                        if (!name.StartsWith("MI_" + prefix, StringComparison.Ordinal)) continue;
                        var part = name.Substring(prefix.Length + 3);
                        if (part != "Hair" && part != "Bangs" &&
                            !(role.Id == 1304 && part == "Skirt") &&
                            !(role.Id == 1205 && (part == "Cloth" || part == "Up"))) continue;
                        var asset = "NteLogin_" + role.Id + "_" + part;
                        var path = saved + asset + ".png";
                        if (!(bool)exists.Invoke(null, new object[] { path })) continue;
                        try
                        {
                            var material = Call(role.Mesh, "CreateAndSetMaterialInstanceDynamic", index);
                            var source = Call(material, "K2_GetTextureParameterValue", key);
                            if (source == null || !Equals(Call(source, "GetName"), "T_" + prefix + part + "_D"))
                                throw new InvalidOperationException("Unexpected base texture");
                            var texture = load.Invoke(null, new object[] { path, asset, 0 });
                            if (texture == null || !(bool)Call(texture, "IsValid"))
                                throw new InvalidOperationException("Texture decode failed");
                            Call(material, "SetTextureParameterValue", key, texture);
                            var applied = Call(material, "K2_GetTextureParameterValue", key);
                            if (applied == null || !Equals(Call(applied, "GetName"), Call(texture, "GetName")))
                                throw new InvalidOperationException("Texture assignment failed");
                            Log("Login texture applied: " + asset);
                        }
                        catch (Exception error)
                        {
                            Call(role.Mesh, "SetMaterial", index, original);
                            Log("Login texture skipped: " + asset + " " + error.GetBaseException().Message);
                        }
                    }
                }
                catch (Exception error) { Log("Login texture unavailable: " + error.GetBaseException().Message); }
            }

            internal void OriginalReady(Action continuation)
            {
                if (disposed) return;
                continueLogin = continuation;
                originalsReady = true;
                try
                {
                    if (enabled)
                    {
                        var config = Singleton(game, "CreateCharacterConfig");
                        var originalIds = (IReadOnlyList<int>)Call(config, "GetInitialRoles");
                        for (var index = 0; index < originals.Length; index++)
                        {
                            originals[index] = Get(Call(scene, "GetRoleObserver", originalIds[index]), "Model");
                            replacements[index].OriginalStateMachine =
                                Component(originals[index], "UiRoleStateMachineComponent");
                        }
                    }
                }
                catch (Exception error)
                {
                    Log("Could not identify original models: " + error.GetBaseException().Message);
                    AllowOriginal();
                    return;
                }
                Proceed();
            }

            void Proceed()
            {
                if (!originalsReady) return;
                if (enabled && (!replacements[0].Ready || !replacements[1].Ready)) return;
                StopTimeout();
                if (enabled) ResumeLogin();
                ContinueOriginal();
            }

            void ContinueOriginal()
            {
                var continuation = continueLogin;
                continueLogin = null;
                if (continuation != null) continuation();
            }

            void StopTimeout()
            {
                if (timeoutHandle == null) return;
                Call(clock, "Remove", timeoutHandle);
                timeoutHandle = null;
            }

            public void Timeout(float elapsed)
            {
                timeoutHandle = null;
                if (!disposed && enabled && (!replacements[0].Ready || !replacements[1].Ready))
                {
                    Log("Default display load timed out");
                    AllowOriginal();
                }
            }

            void FollowOriginalPose(object model, Role role)
            {
                var source = Get(Component(model, "UiModelActorComponent"), "MainMeshComponent");
                var type = source.GetType();
                var tickMode = type.GetProperty("VisibilityBasedAnimTickOption", Members)
                    ?? type.GetProperty("MeshComponentUpdateFlag", Members);
                if (tickMode == null)
                    throw new InvalidOperationException("Missing visibility-based animation tick mode");

                role.SourceTickMode = tickMode;
                role.PreviousSourceTickMode = tickMode.GetValue(source, null);
                role.PoseSource = source;
                var alwaysTick = Enum.Parse(tickMode.PropertyType, "AlwaysTickPoseAndRefreshBones");
                tickMode.SetValue(source, alwaysTick, null);
                // SetVisible also disables ticking. Keep the hidden Rover's animation running.
                Call(source, "SetComponentTickEnabled", true);
                Call(role.Mesh, "SetMasterPoseComponent", source, true);
            }

            void ReleaseOriginalPose(Role role)
            {
                var source = role.PoseSource;
                if (source == null) return;
                role.PoseSource = null;
                try
                {
                    Call(role.Mesh, "SetMasterPoseComponent", null, true);
                }
                finally
                {
                    role.SourceTickMode.SetValue(source, role.PreviousSourceTickMode, null);
                }
            }

            internal void PlayConnectionEffect()
            {
                if (!displayed || disposed || connectionEffectPlayed) return;
                try
                {
                    foreach (var role in replacements)
                    {
                        if (!Equals(originalStateField.GetValue(role.OriginalStateMachine), connectState)) continue;
                        connectionEffectPlayed = true;
                        Call(util, "PlayEffectAtRootComponent", role.Model, "CreateCharacterClickRole");
                        Log("Playing connection effect for " + role.Id);
                        break;
                    }
                }
                catch (Exception error)
                {
                    Log("Optional login effect unavailable: " + error.GetBaseException().Message);
                }
            }

            public void UpdateReveal(float elapsed)
            {
                if (!displayed || disposed) return;
                try
                {
                    var progress = Math.Min(1, reveal.Elapsed.TotalMilliseconds / RevealDurationMs);
                    var eased = progress * progress * (3 - 2 * progress);
                    foreach (var role in replacements)
                        Call(role.Data, "SetDitherEffect", (float)(1 - eased));
                    if (progress == 1) StopReveal();
                }
                catch (Exception error)
                {
                    Log("Login reveal unavailable: " + error.GetBaseException().Message);
                    AllowOriginal();
                }
            }

            void StopReveal()
            {
                reveal.Stop();
                if (revealHandle == null) return;
                Call(clock, "Remove", revealHandle);
                revealHandle = null;
            }

            internal void ResumeLogin()
            {
                if (displayed || disposed || !enabled || !originalsReady ||
                    !replacements[0].Ready || !replacements[1].Ready) return;
                try
                {
                    // Bind through the same cinematic actor the original LevelSequence uses.
                    var tick = Get(scene, "CinematicTick");
                    displayed = true;
                    connectionEffectPlayed = false;
                    Set(tick, "UISceneRole", replacements[0].Mesh);
                    Set(tick, "UISceneRole_2", replacements[1].Mesh);
                    for (int index = 0; index < replacements.Length; ++index)
                    {
                        var role = replacements[index];
                        Call(util, "SetVisible", originals[index], false);
                        FollowOriginalPose(originals[index], role);
                        Call(role.Data, "SetDitherEffect", 1f);
                        Call(util, "SetVisible", role.Model, true);
                    }
                    reveal.Restart();
                    var update = Delegate.CreateDelegate(timerActionType, this,
                        typeof(Session).GetMethod("UpdateReveal", Members));
                    revealHandle = Call(clock, "Forever", update, RevealIntervalMs,
                        1f, null, "NteGfx login reveal", true);
                    if (revealHandle == null)
                        throw new InvalidOperationException("Login reveal scheduling failed");
                    Log("Displaying Jinhsi standing and Changli seated with the original Rover poses");
                }
                catch (Exception error)
                {
                    Log("Restoring original display: " + error.GetBaseException().Message);
                    AllowOriginal();
                }
            }

            internal void LeaveLogin()
            {
                if (!displayed) return;
                displayed = false;
                try
                {
                    StopReveal();
                    foreach (var role in replacements)
                    {
                        try { ReleaseOriginalPose(role); }
                        catch (Exception error) { Log("Pose cleanup: " + error.GetBaseException().Message); }
                        Call(util, "SetVisible", role.Model, false);
                        Call(role.Data, "SetDitherEffect", 0f);
                        if (role.Effects != null) Call(role.Effects, "DestroyAllEffect");
                    }
                }
                finally
                {
                    foreach (var original in originals) Call(util, "SetVisible", original, true);
                    Call(scene, "BindCinematicTick");
                }
                Log("Original login display restored");
            }

            internal void AllowOriginal()
            {
                enabled = false;
                try { LeaveLogin(); }
                catch (Exception error) { Log("Original display restore: " + error.GetBaseException().Message); }
                finally { ContinueOriginal(); }
            }

            internal void Dispose()
            {
                if (disposed) return;
                disposed = true;
                StopTimeout();
                continueLogin = null;
                try { LeaveLogin(); }
                finally
                {
                    foreach (var role in replacements)
                    {
                        if (role.Actor != null)
                            Call(actors, "DestroyUiSceneRoleActor", Call(role.Actor, "GetRoleActorIndex"));
                    }
                }
            }
        }

        sealed class Role
        {
            internal readonly int Id;
            internal readonly int ExpectedModel;
            internal readonly string Tag;
            internal object Actor;
            internal object Model;
            internal object Mesh;
            internal object Data;
            internal object Effects;
            internal object OriginalStateMachine;
            internal bool Ready;
            internal object PoseSource;
            internal PropertyInfo SourceTickMode;
            internal object PreviousSourceTickMode;

            internal Role(int id, int expectedModel, string tag)
            {
                Id = id;
                ExpectedModel = expectedModel;
                Tag = tag;
            }
        }
    }
}
