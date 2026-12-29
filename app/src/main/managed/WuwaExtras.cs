using System;
using System.Collections;
using System.Collections.Generic;
using System.Reflection;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        // A private MenuData instance keeps our Android controls separate from
        // the game's settings cache, including the PC-only 20611 slider.
        abstract class MenuChoice
        {
            internal readonly object Data;
            readonly string[] options;
            readonly object[] configs;
            int selected;

            protected MenuChoice(object resolution, int id, string title, string[] choices, int initial)
            {
                var meta = Get(resolution, "MetaConfig");
                var builder = Get(meta, "ByteBuffer").GetType().Assembly.GetType("Google.FlatBuffers.FlatBufferBuilder", true);
                options = choices;
                selected = initial;
                configs = new object[options.Length];
                for (int option = 0; option < configs.Length; ++option)
                    configs[option] = BuildConfig(builder, meta.GetType(), (int)Get(meta, "SubType"),
                                                  id, title, options, option);
                Data = Activator.CreateInstance(resolution.GetType(), Members, null, new[] { configs[selected] }, null);
            }

            internal static object BuildConfig(Type builder, Type config, int section, int id,
                                               string title, string[] choices, int option)
            {
                var b = Activator.CreateInstance(builder, new object[] { 512 });
                var name = Get(Call(b, "CreateString", title), "Value");
                var offsets = new object[choices.Length];
                for (int i = 0; i < choices.Length; ++i)
                    offsets[i] = Get(Call(b, "CreateString", choices[i]), "Value");
                Call(b, "StartVector", 4, choices.Length, 4);
                for (int i = choices.Length - 1; i >= 0; --i) Call(b, "AddOffset", offsets[i]);
                var labels = Get(Call(b, "EndVector"), "Value");
                Call(b, "StartVector", 4, choices.Length, 4);
                for (int i = choices.Length - 1; i >= 0; --i) Call(b, "AddInt", i);
                var values = Get(Call(b, "EndVector"), "Value");
                Call(b, "StartTable", 22);
                Call(b, "AddInt", 0, id, 0);
                Call(b, "AddInt", 1, id, 0); // Private FunctionId, outside EFunction
                Call(b, "AddInt", 3, option, 0);
                Call(b, "AddInt", 4, 2, 0); // Graphics
                Call(b, "AddInt", 6, section, 0);
                Call(b, "AddOffset", 10, name, 0);
                Call(b, "AddInt", 11, 3, 0); // Mobile
                Call(b, "AddInt", 15, 2, 0); // Left/right selector
                Call(b, "AddOffset", 20, labels, 0);
                Call(b, "AddOffset", 21, values, 0);
                Call(b, "Finish", Call(b, "EndTable"));
                var buffer = Get(b, "DataBuffer");
                return config.GetMethod("GetRootAsMenuConfig", Members, null, new[] { buffer.GetType() }, null)
                    .Invoke(null, new[] { buffer });
            }

            protected abstract void PaintTitle(object widget);
            protected abstract bool ApplyChoice(int index);

            internal void Paint(object item)
            {
                PaintTitle(Call(item, "GetText", 0));
                Call(Call(item, "GetText", 1), "SetText", options[selected], true);
                Call(item, "RefreshInteractionGroup", selected, true);
            }

            internal void Select(object item, float value)
            {
                if (!(value >= 0 && value < configs.Length) || value != (int)value || selected == (int)value) return;
                if (ApplyChoice((int)value)) SetSelection((int)value);
                Paint(item);
            }

            internal void SetSelection(int index)
            {
                if (index == selected || index < 0 || index >= configs.Length) return;
                Set(Data, "MetaConfig", configs[index]);
                selected = index;
            }
        }

        sealed class DistanceRow : MenuChoice
        {
            static readonly string[] Titles = {
                "\u89c6\u91ce\u8ddd\u79bb",
                "\u8349\u5730\u8ddd\u79bb",
                "\u8fdc\u666f\u690d\u88ab\u8ddd\u79bb",
                "\u690d\u88ab\u7ec6\u8282\u8ddd\u79bb",
                "\u4e16\u754c\u5206\u533a\u52a0\u8f7d\u8ddd\u79bb",
            };
            static readonly string[] Choices = { "\u5f88\u8fdc", "\u6781\u8fdc", "\u6700\u8fdc" };
            readonly Func<int, int, bool> change;
            readonly int slot;

            internal DistanceRow(object resolution, int group, int level, Func<int, int, bool> select)
                : base(resolution, -73504 - group, Titles[group], Choices, level - 1)
            {
                slot = group;
                change = select;
            }

            protected override void PaintTitle(object widget)
            {
                Call(widget, "SetText", Titles[slot], true);
            }

            protected override bool ApplyChoice(int index) { return change(slot, index + 1); }
        }

        sealed class DetailRow : MenuChoice
        {
            static readonly string[] Titles = {
                "\u9759\u6001\u6a21\u578b\u7cbe\u5ea6\u589e\u5f3a\uff08\u6d4b\u8bd5\uff09",
                "\u8fdc\u666f\u8d34\u56fe\u8d28\u91cf\u589e\u5f3a\uff08\u6d4b\u8bd5\uff09",
                "\u690d\u88ab\u6a21\u578b\u7cbe\u5ea6\u589e\u5f3a\uff08\u6d4b\u8bd5\uff09",
                "\u7eb9\u7406\u7f13\u5b58\u5bb9\u91cf\u589e\u5f3a\uff08\u6d4b\u8bd5\uff09",
                "\u6a21\u578b\u7f13\u5b58\u5bb9\u91cf\u589e\u5f3a\uff08\u6d4b\u8bd5\uff09",
            };
            static readonly string[] Choices = { "\u5173", "\u4f4e", "\u4e2d", "\u9ad8" };
            readonly Func<int, int, bool> change;
            readonly int slot;

            internal DetailRow(object resolution, int group, int level, Func<int, int, bool> select)
                : base(resolution, -73509 - group, Titles[group], Choices, level)
            {
                slot = group;
                change = select;
            }

            protected override void PaintTitle(object widget) { Call(widget, "SetText", Titles[slot], true); }
            protected override bool ApplyChoice(int index) { return change(slot, index); }
        }

        sealed class FunRow : MenuChoice
        {
            internal static readonly string[] Titles = { "DLSS", "\u5149\u7ebf\u8ffd\u8e2a", "\u8def\u5f84\u8ffd\u8e2a" };
            static readonly string[] Choices = { "\u5173", "\u55b5\uff1f" };
            internal const string Notice = "\u6b64\u529f\u80fd\u6ca1\u6709\u4efb\u4f55\u7528\u5904\uff0c\u4ec5\u4f5c\u5a31\u4e50";
            readonly string title;

            internal FunRow(object resolution, int index)
                : base(resolution, -73501 - index, Titles[index], Choices, 0)
            {
                title = Titles[index];
            }

            protected override void PaintTitle(object widget) { Call(widget, "SetText", title, true); }
            protected override bool ApplyChoice(int index)
            {
                Log("Extras " + title + "=" + index);
                if (index == 1)
                    Call(Singleton(FindAssembly("Aki.Game"), "ScrollingTipsController"), "ShowTipsByText", Notice);
                return true;
            }
        }

        sealed class FunBinding
        {
            readonly object item;
            readonly Action<float> original;
            object presetSource, presetView;
            int previewStart;
            bool preview;

            internal void PaintPreset(object data)
            {
                if (!ReferenceEquals(data, presetView))
                {
                    presetSource = data;
                    presetView = typeof(object).GetMethod("MemberwiseClone", Members).Invoke(data, null);
                    Set(presetView, "MetaConfig", QualityMenu.DisplayConfig);
                    Set(item, "Data", presetView);
                    preview = false;
                }
                int index = (int)Call(item, "GetIndex");
                if (preview)
                {
                    if (index == 4 && unchecked((uint)(Environment.TickCount - previewStart)) < 1350) return;
                    EndPreview(index);
                }
                if (index == 4 && (bool)Call(presetView, "GetEnable"))
                    Call(item, "RefreshInteractionGroup", index, true);
            }
            void EndPreview(int index)
            {
                preview = false;
                Call(item, "SetOptionsText", index);
                Call(item, "RefreshInteractionGroup", index, true);
            }
            void RestorePreview(float elapsed)
            {
                try
                {
                    FunBinding current;
                    if (preview && funBindings.TryGetValue(item, out current) && ReferenceEquals(this, current) &&
                        ReferenceEquals(Get(item, "Data"), presetView) &&
                        unchecked((uint)(Environment.TickCount - previewStart)) >= 1200)
                        EndPreview((int)Call(item, "GetIndex"));
                }
                catch (Exception error) { FunError("preview timer", error); }
            }
            void SelectPreview()
            {
                // With a custom preset the game's left arrow jumps to the last
                // real level. Preserve that shortcut, even with a preview row.
                if ((bool)Call(item, "NeedImageQualityCustomSpecial"))
                {
                    if (original != null) original(4);
                    return;
                }
                preview = true;
                previewStart = Environment.TickCount;
                Call(Call(item, "GetText", 1), "SetText", QualityMenu.Title, true);
                Call(item, "RefreshInteractionGroup", 5, true);
                Call(Singleton(FindAssembly("Aki.Game"), "ScrollingTipsController"), "ShowTipsByText", QualityMenu.Notice);
                Log("Extreme preview only");
                // The menu does not repaint idle rows. Schedule the restoration
                // on the game's UI thread even if no further input occurs.
                var core = FindAssembly("Aki.Core");
                var clock = core.GetType("TimerSystem", true).GetProperty("RealTimeInstance", Members).GetValue(null, null);
                var restore = Delegate.CreateDelegate(core.GetType("TTimerAction", true), this,
                    typeof(FunBinding).GetMethod("RestorePreview", Members));
                Call(clock, "Delay", restore, 1500f, null, "NteGfx preset preview", true, 1f);
            }
            internal FunBinding(object widget)
            {
                item = widget;
                original = (Action<float>)Get(item, "FireSaveMenuChange");
                Set(item, "FireSaveMenuChange", new Action<float>(Clicked));
            }
            internal void Restore()
            {
                if (presetView != null && ReferenceEquals(presetView, Get(item, "Data")))
                    Set(item, "Data", presetSource);
                if (new Action<float>(Clicked).Equals(Get(item, "FireSaveMenuChange")))
                    Set(item, "FireSaveMenuChange", original);
            }
            void Clicked(float value)
            {
                // A scrolled-off widget can get a different row before repaint.
                var data = Get(item, "Data");
                if (value == QualityMenu.Preview)
                {
                    try { if (QualityMenu.IsPreset(data)) SelectPreview(); }
                    catch (Exception error) { FunError("preview", error); }
                    return;
                }
                if (preview && ReferenceEquals(data, presetView))
                {
                    try { EndPreview((int)Call(item, "GetIndex")); }
                    catch (Exception error) { FunError("preview restore", error); }
                    return;
                }
                var row = FindChoice(data);
                if (row == null)
                {
                    if (data != null && Convert.ToInt32(Get(data, "FunctionId")) >= 0 && original != null)
                        original(value);
                    return;
                }
                try { row.Select(item, value); }
                catch (Exception error) { FunError("select", error); }
            }
        }

        static object funView;
        static MenuChoice[] menuChoices;
        static string displayedDistances, displayedDetails;
        static bool insertingFunRows;
        static int funErrors;
        static readonly Dictionary<object, FunBinding> funBindings = new Dictionary<object, FunBinding>();

        static void FunError(string stage, Exception error)
        {
            if (++funErrors <= 3) Log("Extras " + stage + ": " + error.GetBaseException());
        }
        static MenuChoice FindChoice(object data)
        {
            if (menuChoices != null)
                foreach (var row in menuChoices) if (ReferenceEquals(row.Data, data)) return row;
            return null;
        }
        static MenuChoice[] CreateChoices(object resolution, string levels, Func<int, int, bool> select,
                                          string details, Func<int, int, bool> selectDetail)
        {
            var rows = new List<MenuChoice>();
            string valid = DistanceBoost.Decode(levels);
            if (valid != null && select != null)
                for (int i = 0; i < DistanceBoost.Count; ++i)
                    rows.Add(new DistanceRow(resolution, i, valid[i] - '0', select));
            if (DetailBoost.Decode(details) != null && selectDetail != null)
                for (int i = 0; i < DetailBoost.Count; ++i)
                    rows.Add(new DetailRow(resolution, i, details[i] - '0', selectDetail));
            for (int i = 0; i < FunRow.Titles.Length; ++i) rows.Add(new FunRow(resolution, i));
            return rows.ToArray();
        }
        static void SyncMenuChoices(string levels, string details)
        {
            if (menuChoices == null) return;
            int distanceIndex = 0, detailIndex = 0;
            foreach (var row in menuChoices)
            {
                if (row is DistanceRow && levels != null && distanceIndex < levels.Length)
                    row.SetSelection(levels[distanceIndex++] - '1');
                if (row is DetailRow && details != null && detailIndex < details.Length)
                    row.SetSelection(details[detailIndex++] - '0');
            }
            displayedDistances = levels;
            displayedDetails = details;
        }

        static void SetMenuScore()
        {
            if (!WuwaCompatibility.Quality) return;
            try
            {
                var render = Singleton(FindAssembly("Aki.Game"), "GameSettingsDeviceRender");
                if ((int)Get(render, "DeviceScore") != 3000)
                {
                    Set(render, "DeviceScore", 3000);
                    Log("Menu DeviceScore=" + Get(render, "DeviceScore"));
                }
            }
            catch (Exception e) { FunError("score", e); }
        }

        // Keep the third entry local to this widget. Never send its index to the resource manager.
        sealed class ResourcePreview
        {
            readonly object dropdown;
            readonly Func<int,int,bool> original;
            readonly object[] choices;
            readonly object formatter;
            int selected;
            internal ResourcePreview(object widget, IList source, int current)
            {
                dropdown = widget;
                selected = current;
                original = (Func<int,int,bool>)Get(widget, "OnChangeCall");
                formatter = Get(widget, "GetDataFunction");
                choices = new object[] { source[0], source[1], source[1] };
            }
            bool CanChange(int current, int next)
            {
                if (!Attached || next != 2) return original == null || original(current, next);
                Call(dropdown, "HideDropList");
                Call(Singleton(FindAssembly("Aki.Game"), "ScrollingTipsController"), "ShowTipsByText", QualityMenu.Notice);
                Log("Resource preview only");
                return false;
            }
            internal void Restore()
            {
                if (Equals(Get(dropdown, "OnChangeCall"), new Func<int,int,bool>(CanChange)))
                    Set(dropdown, "OnChangeCall", original);
            }
            internal bool Attached { get { return ReferenceEquals(Get(dropdown, "DataList"), choices); } }
            internal void Install()
            {
                Set(dropdown, "OnChangeCall", new Func<int,int,bool>(CanChange));
                Call(dropdown, "InitScroll", choices, formatter, selected, false);
                Log("Resource preview added");
            }
            internal void Paint()
            {
                var row = Call(Get(dropdown, "Layout"), "GetLayoutItemByIndex", 2);
                if (row == null) return;
                var text = Call(row, "GetText", 1);
                if ((string)Call(text, "GetText") != QualityMenu.Title)
                    Call(text, "SetText", QualityMenu.Title, true);
            }
        }
        static ResourcePreview previewResource;
        static bool updatingResource;
        static void PaintResource(object item)
        {
            if (updatingResource) return;
            updatingResource = true;
            try
            {
                var data = Get(item, "Data");
                if (data == null || Convert.ToInt32(Get(data, "FunctionId")) != 20070) return;
                var widget = Get(item, "DropDown");
                if (widget == null) return;
                var source = Get(widget, "DataList") as IList;
                if (source != null && source.Count == 2)
                {
                    int index = (int)Get(widget, "SelectedIndex");
                    if (index < 0 || index > 1) return;
                    if (previewResource != null) previewResource.Restore();
                    previewResource = new ResourcePreview(widget, source, index);
                    previewResource.Install();
                }
                if (previewResource != null && previewResource.Attached) previewResource.Paint();
            }
            catch (Exception e) { FunError("resource", e); }
            finally { updatingResource = false; }
        }
        static object CurrentMenu()
        {
            var game = FindAssembly("Aki.Game");
            var manager = Singleton(game, "CSharpScript.Game.Ui.UiManager");
            var names = game.GetType("CSharpScript.Game.Ui.EUiViewName", true);
            var view = Call(manager, "GetViewByName", names.GetField("MenuView", Members).GetValue(null));
            return view ?? Call(manager, "GetViewByName", names.GetField("MenuViewPopView", Members).GetValue(null));
        }
        public static void InsertFunRows()
        {
            if (insertingFunRows) return;
            insertingFunRows = true;
            try
            {
                var view = funView ?? CurrentMenu();
                if (view == null) return;
                funView = view;
                if ((int)Get(Get(view, "MenuViewData"), "CurMainType") != 2) return;
                var entries = (IList)Get(view, "MenuInfoDataArray");
                if (entries.Count == 0) return;
                var last = entries[entries.Count - 1];
                var kind = Get(last, "Type");
                if (Convert.ToInt32(kind) != 1) return;
                var data = Get(last, "Data");
                var function = Get(data, "FunctionId");
                if (entries.Count < 9) Log("Extras row " + entries.Count + " " + function);
                if (Convert.ToInt32(function) != 67 && Convert.ToInt32(function) != 6) return;
                if (graphics != null) graphics.SyncChoices(true);
                if (menuChoices != null)
                {
                    foreach (var entry in entries) if (FindChoice(Get(entry, "Data")) != null) return;
                }
                else
                {
                    menuChoices = graphics == null ? CreateChoices(data, null, null, null, null)
                        : CreateChoices(data, graphics.DistanceLevels, graphics.SelectDistance,
                                        graphics.DetailLevels, graphics.SelectDetail);
                }
                if (graphics != null) SyncMenuChoices(graphics.DistanceLevels, graphics.DetailLevels);
                foreach (var row in menuChoices) Call(view, "GetMenuScrollItemData", row.Data, kind);
                Log("Extras inserted after " + function);
            }
            catch (Exception error) { FunError("insert", error); }
            finally { insertingFunRows = false; }
        }
        public static void PaintFunRows()
        {
            if (menuChoices == null || funView == null) return;
            try
            {
                if (graphics != null)
                {
                    graphics.SyncChoices(false);
                    SyncMenuChoices(graphics.DistanceLevels, graphics.DetailLevels);
                }
                var scroll = Get(funView, "ScrollView");
                var map = (IDictionary)Get(scroll, "ScrollItemMap");
                foreach (var container in map.Values)
                {
                    var item = Get(container, "CurrentItem");
                    if (item != null && item.GetType().Name == "MenuScrollSettingDropDown") PaintResource(item);
                    if (item == null || item.GetType().Name != "MenuScrollSettingSwitchItem") continue;
                    var data = Get(item, "Data");
                    var row = FindChoice(data);
                    FunBinding binding;
                    bool bound = funBindings.TryGetValue(item, out binding);
                    if (row != null)
                    {
                        if (!bound) funBindings.Add(item, new FunBinding(item));
                        row.Paint(item);
                    }
                    else if (QualityMenu.IsPreset(data))
                    {
                        if (!bound) funBindings.Add(item, binding = new FunBinding(item));
                        binding.PaintPreset(data);
                    }
                    else
                    {
                        if (bound)
                        {
                            binding.Restore();
                            funBindings.Remove(item);
                        }
                        if (WuwaFrameMenu.Active && data != null && Convert.ToInt32(Get(data, "FunctionId")) == 11)
                        {
                            string label = WuwaFrameMenu.CustomLabel((int)Call(item, "GetIndex"));
                            if (label == null) continue;
                            var widget = Call(item, "GetText", 1);
                            if ((string)Call(widget, "GetText") != label) Call(widget, "SetText", label, true);
                        }
                    }
                }
            }
            catch (Exception error) { FunError("paint", error); }
        }
        public static void ClearFunRows()
        {
            try { foreach (var binding in funBindings.Values) binding.Restore(); }
            catch (Exception error) { FunError("clear", error); }
            if (previewResource != null) previewResource.Restore();
            previewResource = null;
            funBindings.Clear();
            menuChoices = null;
            displayedDistances = null;
            displayedDetails = null;
            funView = null;
            funErrors = 0;
        }
    }
}
