using System;
using System.Collections.Generic;
using System.Reflection;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        // The legacy "1" marker keeps the original preset. Other markers are
        // exact role + destination pairs, never paths or executable INI text.
        public sealed class PcWardrobe
        {
            public string Role, Part;
            public PcWardrobe Other;
            public bool Secondary;
            public PcWardrobe ForAsset(string asset) {
                if (Matches(asset)) return this;
                return Other!=null && Other.Matches(asset) ? Other : null;
            }
            public string[] TextureParts;
            static readonly string[] Colors={"Bangs","Hair","Face","Up","Down","Alpha","Eye","Shoes","Cloth"};
            public bool Wings { get { return Part=="Wings" && Role=="Universal"; } }
            public bool SeaWings { get { return Part=="SeaWings" && Role=="Shouanren"; } }
            public bool Sea { get { return SeaWings || (Part=="Sea" && Role=="Shouanren"); } }
            public bool Winter { get { return Part=="Body" && (Role=="Linnai" || Role=="PlayerFemale"); } }
            public bool Frost { get { return Part=="Body" && (Role=="Feixue" || Role=="Taidaonv"); } }
            public const string FrostMesh="R2T1TaidaonvMd10011";
            public static bool FrostSection(string name,string part)
            {
                string prefix="MI_"+FrostMesh+part;
                return name==prefix || name==prefix+"_Dyn_MC";
            }
            public bool IsMesh { get { return Part=="Body" || Part=="WingBody" || Part=="Weapon" || Wings || Sea; } }
            public static PcWardrobe Parse(string text)
            {
                if (text=="1") return null;
                if (text.IndexOf(';')>=0) {
                    string[] flags=text.Split(';');
                    if (flags.Length!=2 || text.Length>64 || text.IndexOf('+')>=0) throw new FormatException("Invalid pair");
                    var a=Parse(flags[0]);
                    var b=Parse(flags[1]);
                    if (a==null || b==null || a.Wings || b.Wings || a.Part=="Weapon" || b.Part=="Weapon" ||
                        String.Equals(a.Role,b.Role,StringComparison.OrdinalIgnoreCase)) throw new FormatException("Invalid routes");
                    a.Other=b;
                    b.Secondary=true;
                    return a;
                }
                if (text=="Shouanren|SeaWings") return new PcWardrobe { Role="Shouanren", Part="SeaWings" };
                if (text=="Shouanren|Sea") return new PcWardrobe { Role="Shouanren", Part="Sea" };
                if (text=="Universal|Wings") return new PcWardrobe { Role="Universal", Part="Wings" };
                var pair=text.Split('|');
                if (text.Length>64 || pair.Length!=2 || !System.Text.RegularExpressions.Regex.IsMatch(pair[0],@"\A[A-Za-z][A-Za-z0-9]{1,47}\z"))
                    throw new FormatException("Invalid outfit target");
                var target=new PcWardrobe { Role=pair[0], Part=pair[1] };
                if (pair[1]=="Body" || pair[1]=="WingBody" || pair[1]=="Weapon") return target;
                var parts=pair[1].Split('+');
                if (parts.Length>2 || (parts.Length==2 && parts[0]==parts[1]) ||
                    !Array.TrueForAll(parts,x=>Array.IndexOf(Colors,x)>=0))
                    throw new FormatException("Invalid texture target");
                target.TextureParts=parts;
                return target;
            }
            public bool Matches(string asset)
            {
                if (Frost) return asset==FrostMesh;
                if (Winter && Role=="Linnai" && asset=="R2T1LinnaeaMd10011") return true;
                if (Winter && Role=="PlayerFemale" && asset=="R2T1PlayerFemaleMd20011") return true;
                // Only the built-in accessory follows the active player across roles.
                if (Wings) return System.Text.RegularExpressions.Regex.IsMatch(asset,@"\AR[0-9]+T[0-9]+[A-Za-z][A-Za-z0-9_]*Md[0-9]+(?:_Body)?\z");
                return System.Text.RegularExpressions.Regex.IsMatch(asset,@"\AR[0-9]+T[0-9]+"+Role+@"Md10011\z",
                    System.Text.RegularExpressions.RegexOptions.IgnoreCase | System.Text.RegularExpressions.RegexOptions.CultureInvariant);
            }
            // The game recreates dynamic material instances during Lynae's skills.
            // Accept a UE numeric instance suffix only after the exact material name.
            internal static bool InstanceOf(string name, string expected)
            {
                if (name==expected) return true;
                if (String.IsNullOrEmpty(name) || !name.StartsWith(expected,StringComparison.Ordinal)) return false;
                const string dyn="_Dyn_MC";
                int start=expected.Length+dyn.Length;
                if (name.Length<start || name.Length>start+11 ||
                    String.CompareOrdinal(name,expected.Length,dyn,0,dyn.Length)!=0) return false;
                if (name.Length==start) return true;
                if (name[start]!='_' || name.Length==start+1) return false;
                for(int i=start+1;i<name.Length;++i) if(name[i]<'0' || name[i]>'9') return false;
                return true;
            }
            internal static bool LynaeSection(int slot,string name,string expected)
            {
                if (InstanceOf(name,expected)) return true;
                // These are clothing outlines only. Do not claim other skill effects, eyes or hair.
                if (slot!=11 && slot!=12 && slot!=13 && slot!=19) return false;
                return InstanceOf(name,"MI_Linnai_Stylized_140001_OL") ||
                       InstanceOf(name,"MI_Linnai_Stylized_140002_OL");
            }
            public static string Section(string asset,string name)
            {
                string prefix="MI_"+asset;
                const string suffix="_Dyn_MC";
                if (!name.StartsWith(prefix,StringComparison.Ordinal) || !name.EndsWith(suffix,StringComparison.Ordinal) ||
                    name.Length<=prefix.Length+suffix.Length) return "";
                return name.Substring(prefix.Length,name.Length-prefix.Length-suffix.Length);
            }
            public static bool Clothing(string section)
            {
                switch (section) {
                    case "Up": case "Down": case "Up02": case "Down02": case "Alpha": case "Shoes":
                    case "Cloth": case "Cloth_OL": case "Cloth_HETA": case "Alpha_HETA": case "Up_OL": case "Down_OL": case "Shoes_OL": case "Alpha_OL": return true;
                    default: return false;
                }
            }
        }
        // Some 4.0 meshes reserve unused material slots up to 32. Only trim
        // the known padding after the actual character's complete material set.
        static bool EmptyMaterial(string name)
        {
            if (name == "MI_Empty" || name == "MI_Empty_Dyn_MC") return true;
            const string prefix = "MI_Empty_Dyn_MC_";
            if (name == null || name.Length <= prefix.Length || !name.StartsWith(prefix, StringComparison.Ordinal)) return false;
            for (int i = prefix.Length; i < name.Length; i++)
                if (name[i] < '0' || name[i] > '9') return false;
            return true;
        }
        static int BaseMaterialCount(object mesh, int count)
        {
            if (count != 32) return count;
            var asset = Get(mesh, "SkeletalMesh");
            if (asset == null || !(bool)Call(asset, "IsValid")) return count;
            string name = (string)Call(asset, "GetName");
            int end = name == "R2T1YounuoMd10011" ? 23 :
                (name == "R2T1ShouanrenMd10011" || name == PcWardrobe.FrostMesh ? 18 : count);
            for (int i = end; i < count; ++i)
            {
                var material = Call(mesh, "GetMaterial", i);
                if (material == null || !(bool)Call(material, "IsValid") ||
                    !EmptyMaterial((string)Call(material, "GetName"))) return count;
            }
            return end;
        }

        // The wardrobe callbacks run on the game timer. Cache only the metadata,
        // never the owner or the arguments of a completed call.
        static class WardrobeMethods
        {
            [ThreadStatic] static Dictionary<Type,Dictionary<string,MethodInfo>> methods;
            public static object Invoke(object target,string name,params object[] arguments)
            {
                if (methods==null) methods=new Dictionary<Type,Dictionary<string,MethodInfo>>();
                var type=target.GetType();
                Dictionary<string,MethodInfo> table;
                if(!methods.TryGetValue(type,out table))
                    methods.Add(type,table=new Dictionary<string,MethodInfo>());
                string key=name+"#"+arguments.Length;
                MethodInfo cached;
                if(!table.TryGetValue(key,out cached)) {
                    foreach(var m in type.GetMethods(Members)) {
                        if(m.Name!=name || m.IsGenericMethod || m.GetParameters().Length!=arguments.Length)continue;
                        table.Add(key,m);
                        cached=m;
                        break;
                    }
                    if(cached==null)throw new MissingMethodException(type.Name,name);
                }
                return cached.Invoke(target,arguments);
            }
        }
        sealed class IunoColors
        {
            static IunoColors active;
            static bool checkedLogin;
            readonly Assembly game = FindAssembly("Aki.Game");
            readonly Assembly engine = FindAssembly("UnrealEngine");
            readonly List<Change> changes = new List<Change>();
            readonly object tint, skin;
            string brocadePath;
            object brocade;
            object makeup;
            Change faceChange;
            Change shimmer;
            int phase;
            bool loggedCycle;
            int settlingTicks;
            object[] previous;
            int stable;
            object currentMesh;
            PcWardrobe wardrobe, routes;
            string savedPath;
            int[] clothing;
            int parentIndex;
            string lastWingAsset, lastOutfitAsset;
            int lastLynaeStyle=-1;
            bool WinterRoutes {
                get { return routes!=null && (routes.Winter || routes.Other!=null && routes.Other.Winter); }
            }
            static readonly int[] FrostSlots={3,4,5,10,11,12};
            static readonly string[] FrostParts={"Up01","Down01","Cloth01","Up01_OL","Down01_OL","Cloth01_OL"};
            // The HD 4.0.12 outfits have static material names before the dynamic instances are ready.
            static readonly int[] LynaeSlots={3,4,5,6,11,12,13,19,21};
            static readonly string[] LynaeParts={"Up","Down","Cloth","Alpha","Up_OL","Down_OL","Cloth_OL","Alpha_OL","Up_HETA"};
            static readonly int[] RoverSlots={3,4,9,10};
            static readonly string[] RoverParts={"Up","Down","Down_OL","Up_OL"};
            static readonly int[] NoSections=new int[0];
            readonly object[] customImages=new object[2];

            static object Call(object target,string name,params object[] args) {
                return WardrobeMethods.Invoke(target,name,args);
            }
            bool TracksFrost {
                get {return routes!=null && (routes.Frost || (routes.Other!=null && routes.Other.Frost));}
            }
            object roleTimer;
            Delegate roleTick;
            PropertyInfo baseCharacter;
            object observedActor,observedHandle,otherMesh;
            long nullSince;
            long nextCheck,transitionUntil;
            // Keep the common case cheap: two identities, no mesh, material or file I/O.
            // A new team handle may precede the actual mesh by several frames.
            bool NeedsResolve() {
                if(!TracksFrost && !WinterRoutes)return true;
                if(baseCharacter==null)
                    baseCharacter=game.GetType("CSharpScript.Game.Global",true).GetProperty("BaseCharacter",Members);
                var actor=baseCharacter.GetValue(null,null);
                var team=Singleton(game,"SceneTeamModel");
                var handle=team!=null && (bool)Get(team,"IsTeamReady") ? Get(team,"GetCurrentEntity") : null;
                long now=System.Diagnostics.Stopwatch.GetTimestamp();
                long hz=System.Diagnostics.Stopwatch.Frequency;
                bool changed=!ReferenceEquals(observedActor,actor) || !ReferenceEquals(observedHandle,handle);
                if(changed) {
                    observedActor=actor;
                    observedHandle=handle;
                    transitionUntil=now+hz/2;
                    if(handle!=null && actor!=null) Log("PeachBody controlled role changed");
                }
                if(!changed && now<nextCheck && now>=transitionUntil)return false;
                nextCheck=now+hz/7;
                return true;
            }

            IunoColors()
            {
                tint = Key("BaseColorTint");
                skin = Key("SkinColor");
            }

            // Keep the login scene independent of outfit files from earlier versions.
            [System.Diagnostics.Conditional("WUWA_MODS")]
            public static void Start()
            {
                if (checkedLogin) return;
                checkedLogin = true;
                try
                {
                    var ue = FindAssembly("UnrealEngine");
                    var saved = (string)ue.GetType("UnrealEngine.UKuroLauncherLibrary", true)
                        .GetMethod("GameSavedDir", Members).Invoke(null, null);
                    var exists = ue.GetType("UnrealEngine.UKuroStaticLibrary", true).GetMethod("FileExists", Members);
                    if (!(bool)exists.Invoke(null, new object[]{saved + "NteIuno381_PEACH.png"}) ||
                        !(bool)exists.Invoke(null, new object[]{saved + "NtePeachBody.enable"})) return;
                    string marker=ChannelFiles + "UE4Game/Client/Client/Saved/NtePeachBody.enable";
                    if (new System.IO.FileInfo(marker).Length>64) return;
                    var target=PcWardrobe.Parse(System.IO.File.ReadAllText(marker).Trim());
                    string selected = target==null ? "PEACH" : target.Role+" "+target.Part;
                    active = new IunoColors { wardrobe=target, routes=target, savedPath=saved };
                    {
                        active.brocadePath=saved+"NteIuno381_PEACH.png";
                        // Capabilities of the managed graphics API. Do not instantiate missing components.
                        var mesh=ue.GetType("UnrealEngine.UProceduralMeshComponent",false);
                        bool sections=mesh!=null && Array.Exists(mesh.GetMethods(BindingFlags.Public|BindingFlags.Instance),
                            m=>m.Name=="CreateMeshSection" || m.Name=="CreateMeshSection_LinearColor");
                        Log("Iuno graphics: procedural component="+(mesh!=null)+" create section="+sections+
                            " glTF runtime="+(ue.GetType("UnrealEngine.UglTFRuntimeFunctionLibrary",false)!=null));
                    }
                    active.Schedule();
                    Log("Iuno preset ready " + selected);
                }
                catch (Exception ex) { active = null; Log("Iuno unavailable " + ex.GetBaseException().Message); }
            }

            [System.Diagnostics.Conditional("WUWA_MODS")]
            public static void Stop()
            {
                checkedLogin = false;
                var item = active;
                active = null;
                if (item != null) item.Restore();
                PeachMeshProbe.Stop();
                PeachBodyProbe.Stop();
                PeachBodyProbe.ClearFrostCache();
            }

            void Schedule()
            {
                if (roleTick==null) {
                    var core=FindAssembly("Aki.Core");
                    roleTimer=core.GetType("TimerSystem",true).GetProperty("RealTimeInstance",Members).GetValue(null,null);
                    roleTick=Delegate.CreateDelegate(core.GetType("TTimerAction",true),this,typeof(IunoColors).GetMethod("Tick",Members));
                }
                Call(roleTimer,"Delay",roleTick,NextInterval(),null,"NteGfx Iuno colors",true,1f);
            }

            float NextInterval()
            {
                if ((TracksFrost || WinterRoutes) && shimmer==null) {
                    if (settlingTicks>0) --settlingTicks;
                    return observedHandle==null && observedActor==null ? 64f : 28f;
                }
                if (shimmer!=null) return 160f;
                if (settlingTicks<=0) return wardrobe==null || wardrobe.IsMesh ? 250f : 650f;
                --settlingTicks;
                return 160f;
            }

            public void Tick(float elapsed)
            {
                if (active != this) return;
                try
                {
                    if ((shimmer==null || phase%7==0) && NeedsResolve()) {
                        otherMesh=null;
                        Update(Resolve());
                        if(TracksFrost && previous!=null && PeachBodyProbe.Ready)transitionUntil=0;
                    }
                    if (shimmer!=null) Animate();
                }
                catch (Exception e)
                {
                    Restore();
                    previous=null;
                    PeachBodyProbe.Stop();
                    PeachMeshProbe.Stop();
                    Log("Wardrobe state reset " + e.GetBaseException().Message);
                }
                if (active==this) Schedule();
            }

            bool Valid(object item) { return item != null && (bool)Call(item, "IsValid"); }
            string Name(object item) { return Valid(item) ? (string)Call(item, "GetName") : "-"; }
            object Key(string name) { return Activator.CreateInstance(engine.GetType("UnrealEngine.FName",true),new object[]{name}); }
            static readonly int[] slots = {0,1,5,7,3,4};
            static readonly string[] parts = {"Bangs","Hair","Alpha","Shoes","Up","Down"};

            object[] Resolve()
            {
                var team = Singleton(game, "SceneTeamModel");
                if (team == null || !(bool)Get(team, "IsTeamReady")) return null;
                var handle = Get(team, "GetCurrentEntity");
                if (handle == null || !(bool)Get(handle, "Valid")) return null;
                var global = game.GetType("CSharpScript.Game.Global", true);
                var actor = global.GetProperty("BaseCharacter", Members).GetValue(null, null);
                if (!Valid(actor)) return null;
                var component = Get(actor, "CharacterActorComponent");
                if (component == null || (bool)Get(component, "IsChangingMeshAnim")) return null;
                if (!Object.ReferenceEquals(Get(handle, "Entity"), Call(actor, "GetEntityNoBlueprint"))) return null;
                if (!(bool)Get(component, "IsRoleAndCtrlByMe") ||
                    !(bool)global.GetMethod("IsControlledCharacter", Members).Invoke(null, new object[]{actor})) return null;
                var mesh = Get(component, "SkeletalMesh");
                if (!Valid(mesh)) return null;

                var mid = engine.GetType("UnrealEngine.UMaterialInstanceDynamic", true);
                int count = (int)Call(mesh, "GetNumMaterials");
                count = BaseMaterialCount(mesh, count);
                if (wardrobe!=null) return ResolveTarget(mesh,count,mid);
                var extra = Call(component, "GetExtraSkeletalMeshComponent") as Array;
                var key = Key("MainTex");
                if (Name(Get(mesh,"SkeletalMesh"))!="R2T1YounuoMd10011" || count!=23 || (extra!=null && extra.Length!=0)) return null;
                var mats = new object[6];
                for (int i=0; i<mats.Length; i++)
                {
                    var m = Call(mesh,"GetMaterial",slots[i]);
                    var part = parts[i];
                    if (!Valid(m) || !mid.IsInstanceOfType(m) || Name(m)!="MI_R2T1YounuoMd10011"+part+"_Dyn_MC") return null;
                    string prefix = "T_R2T1YounuoMd10011" + (i==3 ? "Down" : part);
                    var source=Call(m,"K2_GetTextureParameterValue",key);
                    if (Name(source)!=prefix+"_D" && !(i==2 && brocade!=null &&
                        Object.ReferenceEquals(source,brocade) && changes.Exists(c=>c.Texture && Object.ReferenceEquals(c.Material,m)))) return null;
                    if (i>=4 && Name(Call(m,"K2_GetTextureParameterValue",Key("TypeMask"))) != prefix+"_ID") return null;
                    mats[i] = m;
                }
                currentMesh = mesh;
                return mats;
            }

            object[] ResolveTarget(object mesh, int count, Type mid)
            {
                string asset=Name(Get(mesh,"SkeletalMesh"));
                if (WinterRoutes && asset!="-" && asset!=lastOutfitAsset) {
                    lastOutfitAsset=asset;
                    lastLynaeStyle=-1;
                    Log("Outfit target "+asset+" material count="+count);
                }
                if (routes!=null && routes.Other!=null) {
                    var next=routes.ForAsset(asset);
                    if (next==null) {
                        if (asset!="-" && count>0) otherMesh=mesh;
                        return null;
                    }
                    if (next!=wardrobe) {
                        PeachBodyProbe.Stop();
                        Restore();
                        previous=null;
                        wardrobe=next;
                    }
                }
                if (wardrobe.Frost && asset!="-" && !wardrobe.Matches(asset)) {
                    otherMesh=mesh;
                    return null;
                }
                if (wardrobe.Wings) {
                    if (lastWingAsset!=asset) {
                        Log("WingTarget mesh="+asset+" materials="+count);
                        lastWingAsset=asset;
                    }
                    // Resolve() has checked the controlled party member. An accessory
                    // only needs its skeleton and a stable material for tracking.
                    // Skin variants can share slots with a differently named mesh.
                    if (!wardrobe.Matches(asset)) return null;
                    for (int i=0;i<Math.Min(count,64);i++) {
                        var token=Call(mesh,"GetMaterial",i);
                        if (!Valid(token)) continue;
                        currentMesh=mesh;
                        clothing=NoSections;
                        parentIndex=i;
                        return new[]{token};
                    }
                    return null;
                }
                if (count<1 || count>64 || !wardrobe.Matches(asset)) return null;
                if (wardrobe.Winter && (asset=="R2T1LinnaeaMd10011" || asset=="R2T1PlayerFemaleMd20011")) {
                    bool lynae=asset=="R2T1LinnaeaMd10011";
                    int[] ids=lynae ? LynaeSlots : RoverSlots;
                    string[] labels=lynae ? LynaeParts : RoverParts;
                    int expected=lynae ? 23 : 16;
                    if(count!=expected && count!=32) return null;
                    // Full-screen skill cuts put MI_Empty into all 23 slots. Retain only an
                    // existing binding for this actor. Never construct an outfit on empty slots.
                    if (lynae && previous!=null && ReferenceEquals(mesh,currentMesh) &&
                        EmptyMaterial(Name(Call(mesh,"GetMaterial",3))) &&
                        PeachBodyProbe.HoldLynaeCut(mesh,wardrobe.Secondary)) return previous;
                    object first=null;
                    int style=0;
                    for (int i=0;i<ids.Length;i++) {
                        object part=Call(mesh,"GetMaterial",ids[i]);
                        string actual=Name(part), prefix="MI_"+asset+labels[i];
                        if (lynae) {
                            if (!PcWardrobe.LynaeSection(ids[i],actual,prefix)) return null;
                            if (ids[i]==11) {
                                if (actual.StartsWith("MI_Linnai_Stylized_140002_",StringComparison.Ordinal)) style=2;
                                else if (actual.StartsWith("MI_Linnai_Stylized_140001_",StringComparison.Ordinal)) style=1;
                            }
                        } else if (actual!=prefix && actual!=prefix+"_Dyn_MC") return null;
                        if(i==0) first=part;
                    }
                    if (lynae && style!=lastLynaeStyle) {
                        lastLynaeStyle=style;
                        Log("PeachBody Lynae clothing verified style="+style);
                    }
                    currentMesh=mesh;
                    parentIndex=ids[0];
                    clothing=ids;
                    return new[]{first};
                }
                if (wardrobe.Frost) {
                    // Check all six base and outline materials before replacing this outfit.
                    if (count!=18) return null;
                    object first=null;
                    for(int i=0;i<FrostSlots.Length;i++) {
                        object part=Call(mesh,"GetMaterial",FrostSlots[i]);
                        if (!PcWardrobe.FrostSection(Name(part),FrostParts[i])) return null;
                        if (i==0) first=part;
                    }
                    clothing=FrostSlots;
                    currentMesh=mesh;
                    parentIndex=FrostSlots[0];
                    return new[]{first};
                }
                if (wardrobe.Sea && (asset!="R2T1ShouanrenMd10011" || count!=18)) return null;
                object[] matches=wardrobe.IsMesh ? null : new object[wardrobe.TextureParts.Length];
                var hide=new List<int>();
                bool up=false,down=false;
                object parent=null;
                for (int i=0;i<count;i++) {
                    object mat=Call(mesh,"GetMaterial",i);
                    if (!Valid(mat) || !mid.IsInstanceOfType(mat)) continue;
                    string section=PcWardrobe.Section(asset,Name(mat));
                    if (!wardrobe.IsMesh) {
                        int index=Array.IndexOf(wardrobe.TextureParts,section);
                        if (index<0) continue;
                        if (matches[index]!=null) return null;
                        object tex=Call(mat,"K2_GetTextureParameterValue",Key("MainTex"));
                        if (Name(tex)!="T_"+asset+section+"_D" &&
                            !(section=="Shoes" && Name(tex)=="T_"+asset+"Down_D") &&
                            !changes.Exists(c=>Object.ReferenceEquals(c.Material,mat) && c.Owned())) return null;
                        matches[index]=mat;
                        continue;
                    }
                    if (wardrobe.Sea && section=="Up02" && i==7) { parent=mat; parentIndex=i; }
                    if (!PcWardrobe.Clothing(section)) continue;
                    hide.Add(i);
                    up|=section=="Up";
                    down|=section=="Down";
                    if (!wardrobe.Sea && (section=="Alpha" || section=="Up" && parent==null)) { parent=mat; parentIndex=i; }
                }
                if (matches!=null) {
                    if (Array.IndexOf(matches,null)>=0) return null;
                    currentMesh=mesh;
                    return matches;
                }
                if (parent==null || ((wardrobe.Part=="Body" || wardrobe.Part=="WingBody" || wardrobe.Sea) && (!up || !down))) return null;
                if (wardrobe.Sea && (hide.Count!=6 || !hide.Contains(3) || !hide.Contains(4) || !hide.Contains(5) ||
                    !hide.Contains(7) || !hide.Contains(11) || !hide.Contains(12))) return null;
                clothing=wardrobe.Part=="Weapon" ? NoSections : hide.ToArray();
                currentMesh=mesh;
                return new[]{parent};
            }

            void UpdateTarget(object[] mats)
            {
                if (mats==null) {
                    // The game keeps the former party actor alive off screen. Keep its
                    // verified garment attached to that actor only, never to its replacement.
                    if(wardrobe.Frost && previous!=null && PeachBodyProbe.Ready) {
                        if(otherMesh!=null && PeachBodyProbe.SuspendFrost(otherMesh)) {
                            nullSince=0;
                            transitionUntil=0;
                            return;
                        }
                        if(otherMesh==null) {
                            long now=System.Diagnostics.Stopwatch.GetTimestamp();
                            if(nullSince==0)nullSince=now;
                            if(now-nullSince<System.Diagnostics.Stopwatch.Frequency/5)return;
                        }
                    }
                    nullSince=0;
                    PeachBodyProbe.Stop();
                    if (previous!=null || changes.Count!=0) Restore();
                    previous=null;
                    return;
                }
                nullSince=0;
                bool same=previous!=null && previous.Length==mats.Length;
                for (int i=0;same && i<mats.Length;i++) same=Object.ReferenceEquals(previous[i],mats[i]);
                if (!same && previous!=null && wardrobe.Winter && wardrobe.Role=="Linnai" &&
                    Object.ReferenceEquals(clothing,LynaeSlots) && mats.Length==1 &&
                    PeachBodyProbe.RefreshLynaeToken(currentMesh,mats[0],wardrobe.Secondary)) {
                    previous=mats;
                    same=true;
                }
                if (!same) {
                    PeachBodyProbe.Stop();
                    Restore();
                    previous=mats;
                    settlingTicks=2;
                    // These outfits have already passed the matching role and material checks.
                    if (!wardrobe.Frost && !wardrobe.Winter) return;
                }
                if (wardrobe.IsMesh) {
                    PeachBodyProbe.Sync(currentMesh,mats[0],clothing,parentIndex,wardrobe.Wings,wardrobe.Sea,wardrobe.SeaWings || wardrobe.Part=="WingBody",wardrobe.Secondary);
                    return;
                }
                if (changes.Count>0) {
                    if (changes.Count==mats.Length && changes.TrueForAll(c=>c.Owned())) return;
                    Restore();
                    return;
                }
                // Stage every original before writing. Restore only changes still owned by us.
                var pending=new Change[mats.Length];
                for (int i=0;i<mats.Length;i++) {
                    int slot=wardrobe.Secondary ? 1 : i;
                    if (!Valid(customImages[slot])) customImages[slot]=engine.GetType("UnrealEngine.ULGUIBPLibrary",true)
                        .GetMethod("CreateTexture2DFromPath",Members)
                        .Invoke(null,new object[]{savedPath+(slot==0 ? "NtePeachBodyTex.png" : "NtePeachExtrasTex.png"),
                            slot==0 ? "NtePcDiffuse" : "NtePcDiffuseExtra",0});
                    if (!Valid(customImages[slot])) throw new InvalidOperationException("Missing diffuse");
                    var c=new Change { Material=mats[i], Key=Key("MainTex"),Texture=true,After=customImages[slot] };
                    c.Before=c.Read();
                    if (!Valid(c.Before)) return;
                    pending[i]=c;
                }
                foreach (var c in pending) {
                    changes.Add(c);
                    c.Write(c.After);
                    if (!c.Owned()) { Restore(); return; }
                }
                Log("PC texture verified "+wardrobe.Role+" "+wardrobe.Part);
            }

            sealed class Change
            {
                public object Material, Key, Before, After;
                public bool Texture;
                public object Read() { return Call(Material,Texture ? "K2_GetTextureParameterValue" : "K2_GetVectorParameterValue",Key); }
                public void Write(object value) { Call(Material,Texture ? "SetTextureParameterValue" : "SetVectorParameterValue",Key,value); }
                public bool Owned() { return Object.Equals(Read(),After); }
            }

            void Restore()
            {
                // After a material rebuild, recheck promptly without polling other characters at this rate.
                if (shimmer!=null) settlingTicks=6;
                shimmer=null;
                phase=0;
                foreach (var change in changes)
                {
                    try
                    {
                        if (Valid(change.Material) && (!change.Texture || Valid(change.Before)) && change.Owned())
                            change.Write(change.Before);
                    }
                    catch (Exception e) { Log("Iuno restore " + e.GetBaseException().Message); }
                }
                changes.Clear();
                faceChange=null;
            }

            void UpdateOutfitFace()
            {
                var face=Call(currentMesh,"GetMaterial",2);
                if (faceChange!=null && Object.ReferenceEquals(face,faceChange.Material) &&
                    Valid(face) && faceChange.Owned()) return;
                Restore();
                if (Name(face)!="MI_R2T1YounuoMd10011Face_Dyn_MC") return;
                var change=new Change {Material=face,Key=Key("MainTex"),Texture=true};
                change.Before=change.Read();
                if (Name(change.Before)!="T_R2T1YounuoMd10011Face_D") return;
                if (!Valid(makeup)) makeup=PeachBodyProbe.OutfitFace();
                if (!Valid(makeup)) return;
                change.After=makeup;
                changes.Add(change);
                change.Write(makeup);
                if (!change.Owned()) { Restore(); return; }
                faceChange=change;
                Log("Iuno outfit face verified");
            }

            // Only the translucent side panels change. Preserve alpha and never tint the skin slots here.
            void Animate()
            {
                var panel=shimmer;
                var fabric=changes[changes.Count-1];
                if (!Valid(panel.Material) || !panel.Owned() || !fabric.Texture || !fabric.Owned())
                {
                    Restore();
                    stable=0;
                    return;
                }
                float t=(float)(.5-.5*Math.Cos(phase*Math.PI/24));
                object color=Activator.CreateInstance(panel.Before.GetType());
                Set(color,"R",1.16f+.15f*t);
                Set(color,"G",.36f+.77f*t);
                Set(color,"B",.86f-.51f*t);
                Set(color,"A",Get(panel.Before,"A"));
                panel.Write(color);
                panel.After=color;
                if (!panel.Owned()) throw new InvalidOperationException("Panel readback failed");
                if (!loggedCycle && (phase==0 || phase==24))
                    Log("Iuno panel verified "+(phase==0 ? "peach" : "gold"));
                phase=(phase+1)%48;
                if (phase==0) loggedCycle=true;
            }

            bool Plan(object mat, object key, float r, float g, float b)
            {
                var c = new Change { Material=mat, Key=key };
                c.Before = c.Read();
                float x=(float)Get(c.Before,"R"), y=(float)Get(c.Before,"G"), z=(float)Get(c.Before,"B");
                if (key==skin)
                {
                    if (!(Math.Abs(x-.9583f)<.0001f && Math.Abs(y-.9382f)<.0001f && Math.Abs(z-.8899f)<.0001f)) return false;
                    r=x/r; g=y/g; b=z/b;
                }
                else if (x!=1f || y!=1f || z!=1f) return false;
                c.After = Activator.CreateInstance(c.Before.GetType());
                Set(c.After,"R",r); Set(c.After,"G",g); Set(c.After,"B",b); Set(c.After,"A",Get(c.Before,"A"));
                changes.Add(c);
                return true;
            }

            bool PrepareColors(object[] m)
            {
                if (!Plan(m[0],tint,4.7f,1.08f,1.4f) || !Plan(m[1],tint,4.7f,1.08f,1.4f) ||
                    !Plan(m[3],tint,1.58f,.84f,.36f) ||
                    !Plan(m[4],tint,1.36f,.50f,.68f) || !Plan(m[4],skin,1.36f,.50f,.68f) ||
                    !Plan(m[5],tint,1.44f,.85f,.48f) || !Plan(m[5],skin,1.44f,.85f,.48f)) return false;
                var fabric = new Change { Material=m[2], Key=Key("MainTex"), Texture=true };
                fabric.Before=fabric.Read();
                if (Name(fabric.Before)!="T_R2T1YounuoMd10011Alpha_D") return false;
                if (!Valid(brocade))
                    brocade=engine.GetType("UnrealEngine.ULGUIBPLibrary",true)
                        .GetMethod("CreateTexture2DFromPath",Members)
                        .Invoke(null,new object[]{brocadePath,"NtePeachMoon",0});
                if (!Valid(brocade)) throw new InvalidOperationException("Brocade unavailable");
                fabric.After=brocade;
                if (!Plan(m[2],tint,1.16f,.36f,.86f)) return false;
                shimmer=changes[changes.Count-1];
                changes.Add(fabric);
                return true;
            }

            void Update(object[] mats)
            {
                if (wardrobe!=null) { UpdateTarget(mats); return; }
                if (mats == null)
                {
                    PeachMeshProbe.Stop();
                    PeachBodyProbe.Stop();
                }
                else
                {
                    PeachBodyProbe.Sync(currentMesh, mats[2]);
                    if (!PeachBodyProbe.Ready) {
                        PeachMeshProbe.Stop();
                        if (changes.Count!=0) Restore();
                        return;
                    }
                    if (PeachBodyProbe.GameMaterials) {
                        PeachMeshProbe.Stop();
                        if (!PeachBodyProbe.UsesMakeup) {
                            if (changes.Count!=0) Restore();
                            return;
                        }
                        try { UpdateOutfitFace(); }
                        catch (Exception e) {
                            Restore();
                            Log("Iuno outfit face unavailable " + e.GetBaseException().Message);
                        }
                        return;
                    }
                    PeachMeshProbe.Sync(currentMesh, mats[2]);
                }
                bool same = mats!=null && previous!=null && previous.Length==mats.Length;
                for (int i=0;same && i<mats.Length;i++) same=Object.ReferenceEquals(previous[i],mats[i]);
                if (!same)
                {
                    Restore();
                    if (mats!=null && previous==null)
                        settlingTicks=Math.Max(2,settlingTicks);
                    previous=mats;
                    stable=0;
                    return;
                }
                if (changes.Count!=0)
                {
                    foreach (var change in changes)
                        if (!change.Owned()) { Restore(); stable=0; break; }
                    return;
                }
                if (++stable < 2) return;
                if (!PrepareColors(mats)) { changes.Clear(); stable=0; return; }
                settlingTicks=0;
                foreach (var change in changes)
                {
                    change.Write(change.After);
                    if (!change.Owned()) throw new InvalidOperationException("Material readback failed");
                }
                Log("Iuno applied PEACH materials=" + mats.Length);
            }
        }
    }
}
