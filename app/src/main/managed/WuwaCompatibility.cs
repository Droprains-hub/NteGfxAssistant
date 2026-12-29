using System;
using System.Reflection;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        // Invoked once on the game thread for unfamiliar 4.0 builds only.
        public static void ProbeCompatibility(ref int mask)
        {
            var game = FindAssembly("Aki.Game");
            if (game == null) return;
            var events = WuwaCompatibility.Check(game);
            WuwaFrameMenu.AutomaticGame = game;
            WuwaFrameMenu.AutomaticFrames = WuwaCompatibility.Menu(game, true)
                && (events & WuwaCompatibility.Events.FrameApplied) != 0;
            WuwaCompatibility.Quality = WuwaCompatibility.Menu(game, false);
            WuwaCompatibility.FrameRate = (events & WuwaCompatibility.Events.FrameApplied) != 0;
            Log("Compatibility: " + events + " frames=" + WuwaFrameMenu.AutomaticFrames
                + " quality=" + WuwaCompatibility.Quality);
            WuwaCompatibility.Hud = (events & WuwaCompatibility.Events.Hud) != 0;
            mask = (int)events;
        }
    }

    internal static class WuwaCompatibility
    {
        // Keep these bit positions aligned with wuwa_roles.cpp Event.
        [Flags]
        internal enum Events
        {
            Roles = 31 << 1, Loading = 3 << 6, Camera = 3 << 8, Menus = 3 << 10,
            FrameApplied = 1 << 12, Plot = 7 << 13, Extras = 7 << 16,
            Graphics = 1 << 19, World = 1 << 20, Hud = 1 << 21,
            Follow = 1 << 22, QualityApplied = 1 << 23
        }
        internal static bool Quality = true, FrameRate = true, Hud = true;
        const BindingFlags All = BindingFlags.Public | BindingFlags.NonPublic |
            BindingFlags.Instance | BindingFlags.Static | BindingFlags.DeclaredOnly;

        static bool Match(Assembly game, bool isStatic, string type, string name,
                          string result, params string[] parameters)
        {
            try
            {
                // Ambiguous overloads are unsafe for the native name-based callback.
                var owner = game.GetType(type, true);
                var method = owner.GetMethod(name, All);
                if (owner.Assembly != game || method == null || method.IsStatic != isStatic ||
                    method.IsGenericMethod || method.IsAbstract || method.ReturnType.FullName != result) return false;
                var args = method.GetParameters();
                if (args.Length != parameters.Length) return false;
                for (int i = 0; i < args.Length; ++i)
                    if (args[i].ParameterType.FullName != parameters[i]) return false;
                return true;
            }
            catch (Exception) { return false; }
        }

        internal static bool Menu(Assembly game, bool frames)
        {
            try
            {
                var id = game.GetType("EFunction", true);
                if (!id.IsEnum || Convert.ToInt32(id.GetField(frames ? "HIGHESTFPS" : "IMAGEQUALITY", All).GetRawConstantValue())
                    != (frames ? 11 : 10)) return false;
                var manager = game.GetType("GameSettingsManager", true);
                var map = manager.GetField("ValidApplyConfigMapInternal", All);
                if (map == null || map.IsStatic || !typeof(System.Collections.IDictionary).IsAssignableFrom(map.FieldType)
                    || !map.FieldType.IsGenericType || map.FieldType.GetGenericArguments().Length != 2
                    || map.FieldType.GetGenericArguments()[0] != id
                    || map.FieldType.GetGenericArguments()[1].FullName != "Aki.Config.MenuConfig") return false;
                var render = game.GetType("GameSettingsDeviceRender", true);
                if (!frames) return render.GetField("DeviceScore", All).FieldType == typeof(int);
                var rates = game.GetType("GameSettingsDeviceRenderDefine", true).GetField("FrameRateListAndroid", All);
                return rates.IsStatic && rates.FieldType == typeof(int[]) &&
                    render.GetField("FrameRateInternal", All).FieldType == typeof(int) &&
                    Match(game, false, "GameSettingsDeviceRender", "get_IsFrameRateTemporaryLocked", "System.Boolean");
            }
            catch (Exception) { return false; }
        }

        internal static Events Check(Assembly game)
        {
            Events mask = 0;
            if (
                Match(game, false, "UiLoginSceneManager", "InitRoleObservers", "System.Void", "System.Action") &&
                Match(game, false, "UiLoginSceneManager", "PlayRoleMontage", "System.Void", "System.Int32", "AkiClient.Game.Aki.Character.Role.Common.Data.Enum.EPerformanceRoleState") &&
                Match(game, false, "UiLoginSceneManager", "DestroyCreateCharacterObservers", "System.Void") &&
                Match(game, false, "LoginController", "EnterLoginView", "System.Void") &&
                Match(game, false, "LoginController", "ExitLoginView", "System.Void") &&
                Match(game, false, "CreateCharacterView", "OnStart", "System.Void")) mask |= Events.Roles;
            if (
                Match(game, false, "LoadingView", "OnStart", "System.Void") &&
                Match(game, false, "LoadingView", "UpdateShowTipsUi", "System.Void", "System.String", "System.String")) mask |= Events.Loading;
            if (
                Match(game, false, "CSharpScript.Game.Camera.CameraCollision", "CheckCollision", "Vector", "Vector", "Vector", "System.Single") &&
                Match(game, false, "FightCameraLogicComponent", "SetCharacter", "System.Void", "TsBaseCharacter") &&
                Match(game, false, "FightCameraLogicComponent", "EnterPhotoCamera", "UnrealEngine.ACameraActor", "AkiClient.Game.Aki.Data.Camera.PhotoCamera.PhotoCameraType", "CSharpScript.Game.Camera.FightCameraController.SpecialGameplay.PhotoCameraLensState") &&
                Match(game, false, "FightCameraLogicComponent", "OnClear", "System.Boolean") &&
                Match(game, false, "CSharpScript.Game.Camera.CameraModelInstance", "SetCameraMode", "System.Void", "AkiClient.Game.Aki.Character.BaseCharacter.ECustomCameraMode")) mask |= Events.Camera;
            if (
                Match(game, false, "GameSettingsManager", "CacheInitDataFromLocalStorage", "System.Void") &&
                Match(game, false, "MenuModel", "CreateConfigByBaseConfig", "System.Void")) mask |= Events.Menus;
            if (
                Match(game, false, "GameSettingsDeviceRender", "ApplyFrameRate", "System.Void", "System.Int32")) mask |= Events.FrameApplied;
            if (
                Match(game, false, "GameSettingsDeviceRender", "SetSequenceFrameRateLimit", "System.Void") &&
                Match(game, false, "GameSettingsDeviceRender", "CancleSequenceFrameRateLimit", "System.Void")) mask |= Events.Plot;
            if (
                Match(game, false, "CSharpScript.Game.Module.Menu.MenuView", "GetMenuScrollItemData", "System.Void", "CSharpScript.Game.Module.Menu.MenuData", "CSharpScript.Game.Module.Menu.EMenuScrollItemType") &&
                Match(game, false, "CSharpScript.Game.Module.Menu.MenuView", "OnLateUpdate", "System.Void", "System.Single") &&
                Match(game, false, "CSharpScript.Game.Module.Menu.MenuView", "OnBeforeDestroy", "System.Void") &&
                Match(game, false, "CSharpScript.Game.Module.Menu.Views.MenuScrollSettingContainerItem", "RefreshItem", "System.Void", "CSharpScript.Game.Module.Menu.Views.MenuScrollSettingBaseItem", "CSharpScript.Game.Module.Menu.MenuScrollItemData") &&
                Match(game, false, "CSharpScript.Game.Module.Menu.Views.MenuScrollSettingContainerItem", "RefreshData", "System.Void") &&
                Match(game, false, "CSharpScript.Game.Module.Menu.Views.MenuScrollSettingContainerItem", "GetUsingItem", "UnrealEngine.AUIBaseActor", "CSharpScript.Game.Module.Menu.MenuScrollItemData")) mask |= Events.Extras;
            if (
                Match(game, false, "GameSettingsManager", "Initialize", "System.Void")) mask |= Events.Graphics;
            if (
                Match(game, false, "LoadingController", "OnWorldDone", "System.Void")) mask |= Events.World;
            if (
                Match(game, false, "CSharpScript.Game.Module.UidShow.UidView", "OnStart", "System.Void")) mask |= Events.Hud;
            if (
                Match(game, false, "FightCameraLogicComponent", "UpdateCharacterDitherEffect", "System.Void")) mask |= Events.Follow;
            if (
                Match(game, true, "CSharpScript.Game.GameSettings.GameSettingsUtils", "ApplyImageQualityOnly", "System.Boolean", "System.Int32")) mask |= Events.QualityApplied;
            if ((mask & Events.FrameApplied) == 0) mask &= ~Events.Plot;
            return mask;
        }
    }
}
