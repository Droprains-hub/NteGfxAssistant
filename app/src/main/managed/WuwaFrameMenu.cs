using System;
using System.Collections;
using System.Reflection;
using System.Text;
using System.Runtime.InteropServices;

namespace NteGfx {
    public static partial class LoginRoles {
        public static void ReportFrameRate() { WuwaFrameMenu.Report(); }
    }
}

// Only replace the managed menu row in this session. Stock buffers remain immutable.
public static class WuwaFrameMenu {
    const BindingFlags All = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance | BindingFlags.Static;
    static FieldInfo Field(Type t, string n) {
        var field=t.GetField(n,All);
        if (field==null) throw new MissingFieldException(n);
        return field;
    }
    static object Call(object o, string n, params object[] args) {
        return o.GetType().InvokeMember(n, All | BindingFlags.InvokeMethod, null, o, args);
    }
    static Assembly Find(string name) {
        return Array.Find(AppDomain.CurrentDomain.GetAssemblies(), a => a.GetName().Name == name);
    }
    [DllImport("liblog.so",EntryPoint="__android_log_write")]
    static extern int WriteLog(int priority, string tag, string message);
    static void Log(string text) {
        try { WriteLog(4,"WuwaFrameMenu",text); } catch (DllNotFoundException) {}
        catch (EntryPointNotFoundException) {}
    }
    static readonly Guid GameId = new Guid("246e00e1-1898-45f8-80c4-3ba6b98ac287");
    static readonly Guid GameIdDec23 = new Guid("c125f0dc-21f9-42ed-8474-5c215e81741d");
    static readonly Guid GameIdDec24 = new Guid("5ae5c7dd-96a0-4771-8b27-1cb31697cac4");
    static readonly Guid GameId408 = new Guid("859e9df0-1e25-493f-a5b5-26bde1118ced");
    // The first release stored 120 at index 4. Keep all saved indices stable
    // while the UI presents the expanded options in ascending order.
    static readonly int[] Rates = { 24, 30, 45, 60, 120, 90, 165, 0 };
    static readonly int[] Choices = { 0, 1, 2, 3, 5, 4, 6, 7 };
    public static bool Enabled = true;
    public static bool Active { get { return Enabled && expanded != null; } }
    public static string CustomLabel(int index) {
        if (index == 4) return "90fps";
        if (index == 6) return "165fps";
        if (index == 7) return "\u4e0d\u9650\u5236";
        return null;
    }
    internal static Assembly AutomaticGame = null;
    internal static bool AutomaticFrames = false;
    static Assembly game;
    static int state;
    static bool updating;
    static bool Ready() {
        if (game==null) game=Find("Aki.Game");
        if (game==null) return false;
        var id=game.ManifestModule.ModuleVersionId;
        return id==GameId || id==GameId408 || id==GameIdDec23 || id==GameIdDec24 || (game==AutomaticGame && AutomaticFrames);
    }
    // Both callbacks run on the game's settings thread, before storage validation
    // and after the menu model has created its local copies.
    public static void Update(bool menuReady) {
        if (!Enabled || updating) return;
        updating=true;
        try {
            if (!Ready()) { Log("Unrecognized game assembly"); return; }
            state=Refresh(menuReady);
            Log((menuReady?"menu":"init")+" stage="+state);
        } catch(Exception error) {
            Log("stage="+state+" "+error.GetBaseException().Message);
        } finally { updating=false; }
    }
    static bool reporting;
    static int CurrentChoice() {
        var id=Enum.ToObject(game.GetType("EFunction",true),11);
        var model=Field(game.GetType("MenuModel",true),"_Instance").GetValue(null);
        object value=model==null ? null : Call(model,"GetDataCacheOrCurValue",id);
        if (value==null) {
            var manager=Field(game.GetType("GameSettingsManager",true),"_instance").GetValue(null);
            if (manager!=null) value=Call(manager,"GetCurrentValue",id,false,false);
        }
        return value is int ? (int)value : -1;
    }
    public static void Report() {
        if (reporting) return;
        reporting=true;
        try {
            if (!Ready()) return;
            var render=game.GetType("GameSettingsDeviceRender",true);
            var instance=Field(render,"_instance").GetValue(null);
            if (instance==null) return;
            var settings=Find("UnrealEngine").GetType("UnrealEngine.UGameUserSettings",true)
                .GetMethod("GetGameUserSettings",All).Invoke(null,null);
            int choice=Active ? CurrentChoice() : -1;
            int target=(int)Field(render,"FrameRateInternal").GetValue(instance);
            // Android clamps positive rates to 120 internally. Use the public
            // engine settings for 165. Zero is the game's own unlimited mode.
            // Respect any temporary rate requested by a cutscene or loading screen.
            if (choice>=6 && choice<Rates.Length && !(bool)Call(instance,"get_IsFrameRateTemporaryLocked")) {
                target=Rates[choice];
                if (Convert.ToSingle(Call(settings,"GetFrameRateLimit"))!=target ||
                    (int)Call(settings,"get_FramePace")!=target) {
                    Call(settings,"SetFrameRateLimit",(float)target);
                    Call(settings,"SetFramePace",target);
                    Call(settings,"ApplySettings",false);
                }
            }
            Log("choice="+choice+" requested="+target+
                " limit="+Call(settings,"GetFrameRateLimit")+" configured="+Call(settings,"get_FramePace")+
                " pace="+Call(settings,"GetFramePace")+
                " AFME="+Field(render,"AFMERunning").GetValue(instance));
        } catch(Exception error) { Log("frame read: "+error.GetBaseException().Message); }
        finally { reporting=false; }
    }
    static object original, expanded;
    static WeakReference initializedManager;
    // MenuConfig is a struct with lazily populated caches. Its row identity is
    // the buffer and record ID, independent of which caches have been populated.
    static bool SameRow(object a, object b) { return
        ReferenceEquals(Call(a,"get_ByteBuffer"),Call(b,"get_ByteBuffer")) &&
        Call(a,"get_Id").Equals(Call(b,"get_Id")); }

    static int Refresh(bool menuReady) {
        var manager = game.GetType("GameSettingsManager",true);
        var instance = Field(manager,"_instance").GetValue(null);
        if (instance == null) return 1;
        var map = (IDictionary)Field(manager,"ValidApplyConfigMapInternal").GetValue(instance);
        var id = Enum.ToObject(game.GetType("EFunction",true),11);
        if (map == null || !map.Contains(id)) return 2;
        var row = map[id];
        if (expanded == null || !SameRow(expanded,row)) {
            state = 3;
            var rates = Field(game.GetType("GameSettingsDeviceRenderDefine",true),"FrameRateListAndroid");
            var list = (int[])rates.GetValue(null);
            if (list == null) return 3;
            var currentList = string.Join(",",list);
            if ((currentList!="24,30,45,60" && !(expanded!=null && currentList==string.Join(",",Rates))) ||
                (string)Call(row,"get_Device")!="isNotRedMagic" ||
                string.Join(",",(int[])Call(row,"OptionsValue"))!="0,1,2,3") return -4;
            state = 4;
            var config = game.GetType("MenuBaseConfig",true);
            var source = config.GetMethod("get_Instance",All).Invoke(null,null);
            if (source == null) return 4;
            string label = null;
            foreach(var option in (IEnumerable)Call(source,"GetMenuConfigListByFunctionId",11)) {
                if ((string)Call(option,"get_Device")!="isRedMagicHigh") continue;
                var highNames = (string[])Call(option,"OptionsName");
                if (highNames.Length==3) label = highNames[2];
            }
            if (label != "MenuConfig_6_OptionsName_4") return -5;
            state = 5;
            var names = (string[])Call(row,"OptionsName");
            if (names.Length!=4) return -7;
            Array.Resize(ref names,Choices.Length);
            // ShowTextNew expects existing localization keys. Non-stock labels
            // are painted on the visible widget after native localization.
            for (int i=4;i<names.Length;i++) names[i]=label;
            var clone=CloneOptions(row,names,Choices);
            original = row;
            expanded = clone;
            rates.SetValue(null,(int[])Rates.Clone());
            map[id]=clone;
        }
        if (!menuReady) {
            // This manager will validate and apply the saved index itself.
            initializedManager = new WeakReference(instance);
            return 6;
        }
        state = 6;
        var model = Field(game.GetType("MenuModel",true),"_Instance").GetValue(null);
        if (model == null) return 6;
        var items = (IDictionary)Field(model.GetType(),"MenuDataFunctionMap").GetValue(model);
        var item = items == null ? null : items[id];
        if (item == null) return 6;
        var field = Field(item.GetType(),"MetaConfig");
        var current = field.GetValue(item);
        if (SameRow(original,current)) field.SetValue(item,expanded);
        if (!SameRow(expanded,field.GetValue(item))) return -9;
        // Fallback for a late menu build when the storage callback was missed.
        if (initializedManager == null || !ReferenceEquals(initializedManager.Target,instance)) {
            state = 8;
            var saved = Call(instance,"GetCurrentValue",id,false,false);
            if (saved is int && (int)saved >= 4 && (int)saved < Rates.Length) {
                var reason = Enum.Parse(game.GetType("EGameSettingsApplyReason",true),"WhenGameStart");
                if (!(bool)Call(instance,"ApplyValue",id,saved,reason)) return -19;
            }
            initializedManager = new WeakReference(instance);
        }
        return 7;
    }
    // Clone a single row using its own buffer. Do not edit a shared game table.
    public static object CloneOptions(object row, string[] names, int[] values) {
        var table=Field(row.GetType(),"__p").GetValue(row);
        var buffer=Call(row,"get_ByteBuffer");
        // FlatBuffers 4.0 exposes bb_pos as a field. 3.8 uses a property.
        var position=table.GetType().GetField("bb_pos",All);
        int pos=(int)(position!=null ? position.GetValue(table) : Call(table,"get_bb_pos"));
        int namesAt=(int)Call(table,"__offset",44);
        int valuesAt=(int)Call(table,"__offset",46);
        if (namesAt<=0 || valuesAt<=0 || (int)Call(buffer,"get_Length")>16777216)
            throw new ArgumentException("Unsupported settings layout");
        var data=Extend((byte[])Call(buffer,"ToFullArray"),pos+namesAt,pos+valuesAt,names,values);
        var clone=Activator.CreateInstance(row.GetType());
        Call(clone,"__init",pos,Activator.CreateInstance(buffer.GetType(),new object[]{data}));
        var copied=(string[])Call(clone,"OptionsName");
        if (copied.Length!=names.Length ||
            string.Join(",",(int[])Call(clone,"GetOptionsValueArray"))!=string.Join(",",values) ||
            !Call(row,"get_Id").Equals(Call(clone,"get_Id"))) throw new InvalidOperationException("Invalid settings clone");
        for(int i=0;i<names.Length;i++)
            if (copied[i]!=names[i]) throw new InvalidOperationException("Invalid option label");
        return clone;
    }

    // Both vectors use forward offsets relative to their own slots.
    static void Put(byte[] result,int at,int value) { BitConverter.GetBytes(value).CopyTo(result,at); }
    public static byte[] Extend(byte[] src,int names,int values,string[] labels,int[] indices) {
        if (!BitConverter.IsLittleEndian || labels.Length!=indices.Length || labels.Length<1 || labels.Length>32 ||
            names<0 || names>src.Length-4 || values<0 || values>src.Length-4 || Math.Abs(names-values)<4 ||
            src.Length>16777216) throw new ArgumentException();
        int start=(src.Length+3)&~3;
        int vector=(labels.Length+1)*4;
        int length=start+vector*2;
        foreach (var label in labels) {
            if (String.IsNullOrEmpty(label) || label.Length>512) throw new ArgumentException();
            length+=(Encoding.UTF8.GetByteCount(label)+8)&~3;
        }
        var result=new byte[length];
        Array.Copy(src,result,src.Length);
        Put(result,names,start-names);
        Put(result,values,start+vector-values);
        Put(result,start,labels.Length);
        Put(result,start+vector,indices.Length);
        int tail=start+vector*2;
        for(int i=0;i<labels.Length;i++) {
            int slot=start+4+4*i;
            var bytes=Encoding.UTF8.GetBytes(labels[i]);
            Put(result,slot,tail-slot);
            Put(result,tail,bytes.Length);
            bytes.CopyTo(result,tail+4);
            Put(result,slot+vector,indices[i]);
            tail+=(bytes.Length+8)&~3;
        }
        return result;
    }
}
