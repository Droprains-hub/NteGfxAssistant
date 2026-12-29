using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        // Body-only prototype of the PeachMoon outfit. It is gated by
        // Saved/NtePeachBody.enable, so normal PEACH use still shows only the
        // moon. The compact PBD1 body data is written to Saved by the retarget
        // script; anchor bones/rest matrices are read from the live Yuno mesh.
        static class PeachBodyProbe
        {
            const string BodyFile = "NtePeachBody.bin";
            const string ExtrasFile = "NtePeachExtras.bin";
            const string EnableFile = "NtePeachBody.enable";
            const string TickFile = "NtePeachBody.tick";
            const string HideFile = "NtePeachHide.txt";
            const string MaterialModeFile = "NtePeachMatMode.txt";
            const string WhiteTextureFile = "NtePeachWhite.png";
            const string BodyTextureFile = "NtePeachBodyTex.png";
            const string ExtrasTextureFile = "NtePeachExtrasTex.png";
            const string ParentSlotFile = "NtePeachParentSlot.txt";
            const string ExtraModeFile = "NtePeachExtraMode.txt";
            const string LogFile = "NtePeachBodyProbe.txt";
            static readonly string ExternalSaved =
                ChannelFiles + "UE4Game/Client/Client/Saved/";
            const float SizeMultiplier = 0.76f;
            const float BaseYaw = 90f;
            const float UpdateIntervalMs = 50f;

            [StructLayout(LayoutKind.Sequential)]
            struct Array16
            {
                public IntPtr Data;
                public int Num;
                public int Max;
            }

            [DllImport("libUE4.so", EntryPoint =
                "_ZN24UProceduralMeshComponent17CreateMeshSectionEiRK6TArrayI7FVector22TSizedDefaultAllocatorILi32EEERKS0_IiS3_ES6_RKS0_I9FVector2DS3_ESD_SD_SD_SD_SD_SD_SD_RKS0_I6FColorS3_ERKS0_I16FProcMeshTangentS3_Eb",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeCreateMeshSection(IntPtr self, int sectionIndex,
                ref Array16 vertices, ref Array16 triangles, ref Array16 normals,
                ref Array16 uv0, ref Array16 uv1, ref Array16 uv2, ref Array16 uv3,
                ref Array16 uv4, ref Array16 uv5, ref Array16 uv6, ref Array16 uv7,
                ref Array16 colors, ref Array16 tangents, [MarshalAs(UnmanagedType.I1)] bool createCollision);

            [DllImport("libUE4.so", EntryPoint =
                "_ZN24UProceduralMeshComponent17UpdateMeshSectionEiRK6TArrayI7FVector22TSizedDefaultAllocatorILi32EEES6_RKS0_I9FVector2DS3_ESA_SA_SA_SA_SA_SA_SA_RKS0_I6FColorS3_ERKS0_I16FProcMeshTangentS3_E",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeUpdateMeshSection(IntPtr self, int sectionIndex,
                ref Array16 vertices, ref Array16 normals,
                ref Array16 uv0, ref Array16 uv1, ref Array16 uv2, ref Array16 uv3,
                ref Array16 uv4, ref Array16 uv5, ref Array16 uv6, ref Array16 uv7,
                ref Array16 colors, ref Array16 tangents);

            [DllImport("libUE4.so", EntryPoint = "_ZN6AActor20AddInstanceComponentEP15UActorComponent",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeAddInstance(IntPtr self, IntPtr component);

            [DllImport("libUE4.so", EntryPoint = "_ZN15UActorComponent17RegisterComponentEv",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeRegister(IntPtr self);

            [DllImport("libUE4.so", EntryPoint = "_ZN24UProceduralMeshComponent20ClearAllMeshSectionsEv",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeClearAll(IntPtr self);

            [DllImport("libUE4.so", EntryPoint = "_ZN15UActorComponent16DestroyComponentEb",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeDestroy(IntPtr self, [MarshalAs(UnmanagedType.I1)] bool promoteChildren);

            [DllImport("libUE4.so", EntryPoint = "_ZN6AActor23RemoveInstanceComponentEP15UActorComponent",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeRemoveInstance(IntPtr self, IntPtr component);

            static bool attempted;
            static bool pendingHide;
            static long retryAfter, lastFrame;
            static int failures;
            static object boundAsset;
            static MethodInfo visible;
            public static bool Ready { get { return active && !pendingHide; } }

            static void Failed()
            {
                if(frost!=null) ClearFrostCache();
                runner=null;
                timerSystem=null;
                active=false;
                Shutdown();
                attempted=true;
                failures=Math.Min(5,failures+1);
                int delay=250 << failures;
                retryAfter=Stopwatch.GetTimestamp()+Stopwatch.Frequency*delay/1000;
                Note("retry in "+delay+" ms");
            }

            static bool Healthy()
            {
                if (component==null || !(bool)Call(component,"IsValid") ||
                    !ReferenceEquals(boundAsset,Get(mesh,"SkeletalMesh")) ||
                    !ReferenceEquals(actor,Call(mesh,"GetOwner"))) return false;
                if (lynaeCutSince==0 && visible!=null && !(bool)visible.Invoke(component,null)) return false;
                bool current=runner!=null && Stopwatch.GetTimestamp()-lastFrame<Stopwatch.Frequency*3;
                if(!current && poseSystem!=null) {
                    preferLatePose=false;
                    Note("winter post-update timeout, resuming normal timer");
                }
                return current;
            }
            static bool active;
            static object mesh;
            static object actor;
            static object component;
            static object material;
            static IntPtr componentPtr;
            static IntPtr actorPtr;
            static PeachBodyMesh body;
            static float[] outPositions;
            static float[] outNormals;
            static GCHandle positionPin;
            static GCHandle normalPin;
            static GCHandle indexPin;
            static float[] currentPositions = new float[48];
            static float[] currentQuats = new float[64];
            static float[] restRotations = new float[144];
            static float[] linear = new float[144];
            static float[] translation = new float[48];
            static object[] anchorNames = new object[16];
            static int[] boneIndices = new int[16];
            static object[] socketArguments = new object[2];
            static MethodInfo socketMethod;
            static FieldInfo translationField;
            static FieldInfo rotationField;
            static FieldInfo vectorXField, vectorYField, vectorZField;
            static FieldInfo quatXField, quatYField, quatZField, quatWField;
            static object componentSpace;
            static Assembly engineAssembly;
            static object timerSystem;
            static object scheduledDelegate;
            static BodyRunner runner;
            static int updateCount;
            static long lastPerformanceLog;
            static float lastUpdateMilliseconds;
            static int[] routedSections;
            static bool iunoBaseSlots;
            static WeaponTrail trail;
            static AngelMotion wings;
            // Each LOD keeps its own section mask. Never mark an already hidden
            // section as ours, or reveal it on a different character.
            static readonly bool[,] hiddenByUs = new bool[8,64];
            static int[] slotsToHide;
            static int lastLod=-1;
            static PeachExtraMesh extras;
            static bool extrasActive;
            static bool extrasRegistered;
            static object extraComponent;
            static IntPtr extraComponentPtr;
            static float[] extraOutPositions;
            static float[] extraOutNormals;
            static GCHandle extraPositionPin;
            static GCHandle extraNormalPin;
            static GCHandle extraIndexPin;
            static readonly float[] paletteLinear = new float[42 * 9];
            static readonly float[] paletteTranslation = new float[42 * 3];
            static float extraSeconds;
            static PeachDynamics dynamics;
            static long motionStamp;
            static string materialMode = "orig";
            static bool useVertexColors;
            static bool useWhiteTexture;
            static bool useSeparateMaterial;
            static bool useAtlas;
            static bool bodyAtlas;
            static bool extraAtlas;
            static object whiteTexture;
            static object bodyTexture;
            static object extrasTexture;
            static object bodyDressMaterial;
            static object extraDressMaterial;
            static byte[] bodyColorBytes;
            static byte[] extraColorBytes;
            static GCHandle bodyColorPin;
            static GCHandle extraColorPin;
            static GCHandle bodyUvPin;
            static GCHandle extraUvPin;
            static int parentSlot = 5;
            static string extraMode = "on";
            static float extraSpeed = 1f;

            // Sample after the engine's skeletal pose has been finalized. The normal
            // timer can still see the previous pose on takeoff and landing.
            static object poseSystem;
            static int poseTickerId;
            static bool preferLatePose=true;

            static bool StartPoseTick(BodyRunner target)
            {
                if(!preferLatePose || !winter || winterRig==null || winterRig.Style==0) return false;
                try {
                    var systemType=FindAssembly("Aki.Core").GetType("TickSystem",true);
                    object system=systemType.GetProperty("Instance",Members).GetValue(null,null);
                    if(system==null) return false;
                    var add=FindMethod(systemType,"Add",6);
                    if(add==null || FindMethod(systemType,"Remove",1)==null) return false;
                    var arg=add.GetParameters();
                    var id=add.ReturnType.GetField("Id",Members);
                    if(id==null || id.FieldType!=typeof(int) || arg[0].ParameterType!=typeof(Action<float>) ||
                       !arg[2].ParameterType.IsEnum) return false;
                    var phase=Enum.Parse(arg[2].ParameterType,"TG_PostUpdateWork");
                    var callback=new Action<float>(target.Tick);
                    var handle=add.Invoke(system,new object[]{callback,"NteGfx winter pose",phase,false,0,false});
                    if(handle==null) return false;
                    poseTickerId=(int)id.GetValue(handle);
                    poseSystem=system;
                    Note("winter pose post-update registered "+poseTickerId);
                    return true;
                } catch(Exception ex) {
                    DropPoseTick();
                    preferLatePose=false;
                    Note("winter post-update unavailable: "+ex.GetBaseException().Message);
                    return false;
                }
            }

            static void DropPoseTick()
            {
                var system=poseSystem;
                if(system==null)return;
                int id=poseTickerId;
                poseSystem=null;
                poseTickerId=0;
                try {
                    object result=Call(system,"Remove",id);
                    Note("winter pose post-update removed "+id+" ok="+result);
                } catch(Exception ex) {
                    Note("winter post-update cleanup: "+ex.GetBaseException().Message);
                }
            }


            sealed class BodyRunner
            {
                public void Tick(float elapsed)
                {
                    if (runner != this) return;
                    if (!File.Exists(ExternalSaved + TickFile)) { Stop(); return; }
                    try
                    {
                        UpdateFrame(elapsed);
                        if (PeachBodyProbe.runner == this && poseSystem==null) Schedule();
                    }
                    catch (Exception error)
                    {
                        Note("update failed: " + error.GetBaseException().Message);
                        Failed();
                    }
                }
            }

            static void Note(string message)
            {
                Log("PeachBody " + message);
#if HANFU_DIAGNOSTICS
                try
                {
                    File.AppendAllText(ExternalSaved + LogFile,
                        DateTime.Now.ToString("HH:mm:ss.fff") + " " + message + "\n");
                }
                catch (Exception) { }
#endif
            }

            static object Key(string name)
            {
                return Activator.CreateInstance(
                    engineAssembly.GetType("UnrealEngine.FName", true), new object[] { name });
            }

            static MethodInfo FindMethod(Type type, string name, int count)
            {
                foreach (var method in type.GetMethods(Members))
                {
                    if (method.Name != name || method.IsGenericMethod) continue;
                    if (method.GetParameters().Length == count) return method;
                }
                return null;
            }

            static MethodInfo FindNumericMethod(Type type, string name)
            {
                foreach (var method in type.GetMethods(Members))
                {
                    if (method.Name != name || method.IsGenericMethod) continue;
                    var parameters = method.GetParameters();
                    if (parameters.Length == 2 && parameters[0].ParameterType == typeof(int))
                        return method;
                }
                return null;
            }

            static bool wingOnly,sea,seaWings,secondRoute;
            static object Call(object target,string name,params object[] args) {
                return WardrobeMethods.Invoke(target,name,args);
            }
            // Exactly one reusable outfit. Component instances, dynamic materials and
            // owner references never survive a switch in this cache.
            sealed class FrostCache {
                public string path;
                public long bytes,stamp,textureStamp,textureBytes;
                public PeachBodyMesh layout;
                public PeachBodyMath.FrostMotion motion;
                public float[] positions,normals;
                public WeakReference asset;
                public int boneCount;
                public object[] anchors,digits;
                public int[] indices;
                public object mask;
            }
            static FrostCache frostCache;
            static long suspendStamp;
            // The native mesh fades independently of its child components during
            // a player change. Mirror only the fade parameters onto our own material.
            sealed class FrostFade {
                readonly string[] labels={"UseDitherEffect","DitherValue","DitherValueMainPass","UseDitherEffect2","DitherValue2"};
                readonly object[] keys=new object[5];
                readonly float[] applied=new float[5],original=new float[5];
                readonly object source,target;
                long fastUntil,next;
                bool valid;
                int samples;
                public FrostFade(object from,object to) {
                    source=from;
                    target=to;
                    try {
                        var config=FindAssembly("Aki.Game").GetType("CSharpScript.Game.Render.RenderConfig",false);
                        for(int j=0;j<keys.Length;j++) {
                            var field=config==null ? null : config.GetField(labels[j],BindingFlags.Public|BindingFlags.Static);
                            keys[j]=field!=null ? field.GetValue(null) : Key(labels[j]);
                            original[j]=applied[j]=(float)Call(target,"K2_GetScalarParameterValue",keys[j]);
                        }
                        valid=true;
                        Begin();
                    } catch(Exception e) { Note("frost fade unavailable "+e.GetBaseException().Message); }
                }
                public void Begin() {
                    fastUntil=Stopwatch.GetTimestamp()+Stopwatch.Frequency;
                    next=0;
                    Sample();
                }
                public void Sample() {
                    long now=Stopwatch.GetTimestamp();
                    if(!valid || now<next)return;
                    next=now<fastUntil ? now : now+Stopwatch.Frequency/6;
                    try {
                        if(!(bool)Call(source,"IsValid") || !(bool)Call(target,"IsValid"))return;
                        bool changed=false;
                        for(int j=0;j<keys.Length;j++) {
                            float value=(float)Call(source,"K2_GetScalarParameterValue",keys[j]);
                            if(!(Math.Abs(value)<=8f) || Math.Abs(value-applied[j])<.0001f)continue;
                            Call(target,"SetScalarParameterValue",keys[j],value);
                            applied[j]=value;
                            changed=true;
                        }
                        if(changed)fastUntil=now+Stopwatch.Frequency/2;
                        if((changed || samples==0) && samples<14) {
                            Note("frost fade "+string.Join(",",Array.ConvertAll(applied,x=>x.ToString("F3",System.Globalization.CultureInfo.InvariantCulture))));
                            samples++;
                        }
                    } catch(Exception e) {
                        valid=false;
                        try {
                            if((bool)Call(target,"IsValid"))
                                for(int j=0;j<keys.Length;j++)Call(target,"SetScalarParameterValue",keys[j],original[j]);
                        } catch(Exception) {}
                        Note("frost fade unavailable "+e.GetBaseException().Message);
                    }
                }
            }
            static FrostFade frostFade;
            public static bool SuspendFrost(object otherMesh) {
                if(frost==null || !Ready || ReferenceEquals(otherMesh,mesh) ||
                   !(bool)Call(mesh,"IsValid") || !(bool)Call(component,"IsValid") ||
                   !ReferenceEquals(boundAsset,Get(mesh,"SkeletalMesh")) ||
                   !ReferenceEquals(actor,Call(mesh,"GetOwner")) ||
                   ReferenceEquals(actor,Call(otherMesh,"GetOwner")))return false;
                if(suspendStamp==0) {
                    suspendStamp=Stopwatch.GetTimestamp();
                    if(frostFade!=null) frostFade.Begin();
                    Note("frost standby");
                }
                return true;
            }
            static bool SameFrostFiles() {
                var c=frostCache;
                if(c==null)return false;
                var data=new FileInfo(c.path);
                var tex=new FileInfo(ExternalSaved+(secondRoute ? ExtrasTextureFile : BodyTextureFile));
                return data.Exists && tex.Exists && data.Length==c.bytes && data.LastWriteTimeUtc.Ticks==c.stamp &&
                    tex.Length==c.textureBytes && tex.LastWriteTimeUtc.Ticks==c.textureStamp;
            }
            public static void ClearFrostCache() {
                frostCache=null;
                winterAtlas[0]=winterAtlas[1]=null;
                winterMask=null;
                bodyTexture=null;
            }
            static void ReadGarment(object meshObject) {
                string path=ExternalSaved+(secondRoute ? ExtrasFile : BodyFile);
                bool candidate=routedSections!=null && !wingOnly && !sea &&
                    NameText(Get(meshObject,"SkeletalMesh"))==PcWardrobe.FrostMesh;
                if(!candidate) {
                    body=PeachBodyMesh.Load(path);
                    return;
                }
                var file=new FileInfo(path);
                var tex=new FileInfo(ExternalSaved+(secondRoute ? ExtrasTextureFile : BodyTextureFile));
                var c=frostCache;
                if(c!=null && path==c.path && file.Length==c.bytes && file.LastWriteTimeUtc.Ticks==c.stamp &&
                    tex.Length==c.textureBytes && tex.LastWriteTimeUtc.Ticks==c.textureStamp) {
                    body=c.layout;
                    frost=c.motion;
                    frost.ResetForSwitch();
                    Note("frost mesh cached");
                    return;
                }
                ClearFrostCache();
                body=PeachBodyMesh.Load(path);
                if(body.GameMaterials || body.AnchorIds[2]!=11 || body.AnchorIds[3]!=12 ||
                   body.Weights[2]!=0 || body.Weights[3]!=0)return;
                frost=new PeachBodyMath.FrostMotion(body);
                frostCache=new FrostCache { path=path,bytes=file.Length,stamp=file.LastWriteTimeUtc.Ticks,
                    textureStamp=tex.LastWriteTimeUtc.Ticks,textureBytes=tex.Length,layout=body,motion=frost,
                    positions=new float[body.VertexCount*3], normals=new float[body.VertexCount*3] };
            }
            static bool winter;
            static WinterMotion winterRig;
            static object[] winterDigits;
            static int[] SilverHairSlots(object component, int[] clothing)
            {
                string name=NameText(Get(component,"SkeletalMesh"));
                if(name!="R2T1PlayerFemaleMd20011" && name!="R2T1PlayerFemaleMd10011")
                    throw new InvalidOperationException("silver hair target");
                // Preserve native face, eyes and facial animation. Clear only sections
                // belonging to the original hair and the attached hair accessories.
                var hide=new List<int>(clothing);
                bool fringe=false,hair=false;
                int count=Math.Min(16,(int)Call(component,"GetNumMaterials"));
                string prefix="MI_"+name;
                for(int i=0;i<count;i++) {
                    string material=NameText(Call(component,"GetMaterial",i));
                    if(!material.StartsWith(prefix,StringComparison.Ordinal)) continue;
                    string part=material.Substring(prefix.Length);
                    if(part.EndsWith("_Dyn_MC",StringComparison.Ordinal)) part=part.Substring(0,part.Length-7);
                    if(part=="Bangs") fringe=true;
                    else if(part=="Hair") hair=true;
                    else if(part!="Bangs_OL" && part!="Hair_OL" && part!="Bangs_HETA" && part!="Hair_HETA") continue;
                    if(!hide.Contains(i)) hide.Add(i);
                }
                if(!fringe || !hair) throw new InvalidOperationException("silver hair materials unavailable");
                return hide.ToArray();
            }
            static bool useNextFrame=true;
            // Only immutable textures survive a party switch. Never reuse a component or its material.
            sealed class AtlasCache {
                public long stamp,size;
                public object value;
            }
            static readonly AtlasCache[] winterAtlas=new AtlasCache[2];
            static object winterMask;

            static object WinterTexture() {
                int slot=secondRoute ? 1 : 0;
                string file=secondRoute ? ExtrasTextureFile : BodyTextureFile;
                var info=new FileInfo(ExternalSaved+file);
                var entry=winterAtlas[slot];
                if (entry!=null && entry.size==info.Length && entry.stamp==info.LastWriteTimeUtc.Ticks &&
                    entry.value!=null && (bool)Call(entry.value,"IsValid")) return entry.value;
                var result=EnsureTexture(file,secondRoute ? "NteSecondBodyTex" : "NtePeachBodyTex","winter");
                winterAtlas[slot]=new AtlasCache { size=info.Length, stamp=info.LastWriteTimeUtc.Ticks, value=result };
                return result;
            }
            static PeachBodyMath.FrostMotion frost;
            static object[] frostJoints;
            public static void Sync(object meshObject, object materialObject, int[] sections=null, int parent=-1, bool accessory=false, bool shoreSea=false, bool withWings=false,bool secondary=false)
            {
                if (!File.Exists(ExternalSaved + EnableFile))
                {
                    if (active || attempted) Stop();
                    return;
                }
                if (meshObject == null || materialObject == null)
                {
                    if (active || attempted) Stop();
                    return;
                }
                if (active)
                {
                    if (!ReferenceEquals(mesh, meshObject) || !ReferenceEquals(material, materialObject))
                        Stop();
                    else if(suspendStamp!=0) {
                        suspendStamp=0;
                        if(frost!=null && SameFrostFiles() && Healthy()) {
                            bool neck=frost.HasNeck, digits=frost.HasDigits;
                            frost.ResetForSwitch();
                            frost.HasNeck=neck;
                            frost.HasDigits=digits;
                            if(frostFade!=null) frostFade.Begin();
                            UpdateFrame(0);
                            if(active && slotsToHide!=null) {
                                ApplyHideList();
                                Note("frost resumed");
                                return;
                            }
                        }
                        Stop();
                    }
                    else if (Healthy()) {
                        if (!pendingHide && slotsToHide!=null && slotsToHide.Length!=0) ApplyHideList();
                        return;
                    }
                    else {
                        Note("attachment lost");
                        Failed();
                        return;
                    }
                }
                if (attempted) {
                    if (!ReferenceEquals(mesh,meshObject) || !ReferenceEquals(material,materialObject)) Stop();
                    else if (Stopwatch.GetTimestamp()<retryAfter) return;
                }
                if (!File.Exists(ExternalSaved + TickFile)) return;
                if (accessory && (sections==null || sections.Length!=0)) return;
                if (shoreSea && (accessory || sections==null || sections.Length==0)) return;
                sea=shoreSea;
                seaWings=withWings;
                if (secondRoute!=secondary) {
                    secondRoute=secondary;
                    bodyTexture=null;
                }
                wingOnly=accessory;
                routedSections=sections;
                Start(meshObject, materialObject,parent);
            }

            public static bool GameMaterials { get { return body != null && body.GameMaterials; } }

            public static bool UsesMakeup { get { return GameMaterials && !body.AngelTextures; } }
            public static object OutfitFace()
            {
                if (!UsesMakeup) return null;
                return EnsureTexture(BodyTextureFile,"NteCrossFace","outfit face");
            }

            static Array16 SectionData(GCHandle pin,int start,int count,int stride)
            {
                return new Array16 { Data=IntPtr.Add(pin.AddrOfPinnedObject(),checked(start*stride)),
                    Num=count, Max=count };
            }

            static void DrawBody(bool create)
            {
                var empty=new Array16();
                for(int s=0;s<body.Draws.Length;s++)
                {
                    var d=body.Draws[s];
                    var v=SectionData(positionPin,d.FirstVertex,d.VertexCount,12);
                    var n=SectionData(normalPin,d.FirstVertex,d.VertexCount,12);
                    var uv=bodyAtlas ? SectionData(bodyUvPin,d.FirstVertex,d.VertexCount,8) : empty;
                    var colors=useVertexColors ? SectionData(bodyColorPin,d.FirstVertex,d.VertexCount,4) : empty;
                    if(create)
                    {
                        var i=SectionData(indexPin,d.FirstIndex,d.IndexCount,4);
                        NativeCreateMeshSection(componentPtr,s,ref v,ref i,ref n,
                            ref uv,ref empty,ref empty,ref empty,ref empty,ref empty,ref empty,ref empty,
                            ref colors,ref empty,false);
                    }
                    else NativeUpdateMeshSection(componentPtr,s,ref v,ref n,
                        ref uv,ref empty,ref empty,ref empty,ref empty,ref empty,ref empty,ref empty,
                        ref colors,ref empty);
                }
            }

            static object angelUpper, angelLower;
            static object OutfitSurface(int section, int slot, object source)
            {
                if (slot!=3 && slot!=4 && !(body.AngelTextures && slot==7)) return source;
                object tex;
                string expected;
                if (body.AngelTextures) {
                    expected=slot==3 ? "NteAngelUpper" : "NteAngelLower";
                    tex=slot==3 ? angelUpper : angelLower;
                    if (tex==null || !(bool)Call(tex,"IsValid")) {
                        tex=EnsureTexture(slot==3 ? BodyTextureFile : ExtrasTextureFile,expected,"outfit");
                        if (tex==null) throw new InvalidDataException("angel texture unavailable");
                        if(slot==3) angelUpper=tex; else angelLower=tex;
                    }
                } else {
                    tex=Call(source,"K2_GetTextureParameterValue",Key("MainTex"));
                    expected=slot==3 ? "T_R2T1YounuoMd10011Up_D" : "T_R2T1YounuoMd10011Down_D";
                    if (NameText(tex)!=expected) return source;
                }
                // Keep the character's diffuse texture but use the same surface
                // as procedural garments, independent of the skeleton's shading passes.
                object optionalName=Activator.CreateInstance(engineAssembly.GetType("UnrealEngine.FName",true));
                object mid=Call(component,"CreateDynamicMaterialInstance",section,ResolveDressParent(),optionalName);
                if (mid==null || !(bool)Call(mid,"IsValid")) {
                    if (body.AngelTextures) throw new InvalidOperationException("angel material unavailable");
                    return source;
                }
                Call(mid,"SetTextureParameterValue",Key("MainTex"),tex);
                if (!Object.ReferenceEquals(Call(mid,"K2_GetTextureParameterValue",Key("MainTex")),tex)) {
                    if (body.AngelTextures) throw new InvalidOperationException("angel texture readback");
                    return source;
                }
                var white=MakeWhiteColor(mid);
                Call(mid,"SetVectorParameterValue",Key("BaseColorTint"),white);
                Call(mid,"SetVectorParameterValue",Key("SkinColor"),white);
                Note("outfit surface slot="+slot+" tex="+expected);
                return mid;
            }

            static void Start(object meshObject, object materialObject,int parent)
            {
                attempted = true;
                mesh = meshObject;
                material = materialObject;
                try
                {
#if HANFU_DIAGNOSTICS
                    try { File.WriteAllText(ExternalSaved + LogFile, ""); }
                    catch (Exception) { }
#endif
                    Note("begin");
                    ReadMaterialMode();
                    ReadTweaks();
                    ReadGarment(meshObject);
                    winter = routedSections!=null && !wingOnly && !sea && !seaWings &&
                        WinterMotion.Variant(body)>=0;
                    if (winter) {
                        winterRig=new WinterMotion(body);
                        if(winterRig.Style==WinterMotion.Detective)
                            routedSections=SilverHairSlots(meshObject,routedSections);
                        // The atlas profiles reserve vertex colours for joint metadata.
                        useVertexColors=false;
                        Note("winter outfit "+NameText(Get(meshObject,"SkeletalMesh"))+
                            " style="+winterRig.Style+" blends="+winterRig.Blends+" cloth="+winterRig.FlexCount);
                    }
                    if (body.AngelTextures && extraMode=="reactive") {
                        wings=new AngelMotion(body);
                        Note("moving wings vertices="+wings.Count);
                    }
                    if (routedSections!=null) {
                        if (!useAtlas || !body.HasUv || parent<0 || parent>=64 || body.AngelTextures ||
                            (body.GameMaterials && (routedSections.Length==0 ||
                            NameText(Get(meshObject,"SkeletalMesh"))!="R2T1AogusitaMd10011")))
                            throw new InvalidOperationException("incompatible body");
                        parentSlot=parent;
                        if (sea) {
                            PeachBodyMath.OrientSea(body,seaWings);
                            if (seaWings) {
                                wings=new AngelMotion(body,true,PeachBodyMath.SeaVertices);
                                Note("Shorekeeper pearl wings vertices="+wings.Count);
                            }
                            Note("Shorekeeper Sea mesh="+NameText(Get(meshObject,"SkeletalMesh")));
                        } else if (seaWings) {
                            if (body.VertexCount<=20548 || routedSections.Length==0) throw new InvalidOperationException("wing outfit");
                            wings=new AngelMotion(body,true,body.VertexCount-20548);
                        } else if (wingOnly) {
                            wings=new AngelMotion(body,true);
                            Note("universal wings mesh="+NameText(Get(meshObject,"SkeletalMesh"))+" vertices="+wings.Count);
                        } else if (routedSections.Length==0) trail=new WeaponTrail(body);
                    }
                    Note("data verts=" + body.VertexCount + " tris=" + (body.IndexCount / 3) +
                         " anchors=" + body.AnchorCount);
                    PrepareSkeleton(meshObject);
                    outPositions = frost!=null ? frostCache.positions : new float[body.VertexCount * 3];
                    outNormals = frost!=null ? frostCache.normals : new float[body.VertexCount * 3];
                    positionPin = GCHandle.Alloc(outPositions, GCHandleType.Pinned);
                    normalPin = GCHandle.Alloc(outNormals, GCHandleType.Pinned);
                    indexPin = GCHandle.Alloc(body.Indices, GCHandleType.Pinned);
                    if (useAtlas && !body.HasUv)
                    {
                        Note("body uv missing; atlas disabled");
                        useAtlas = false;
                        useWhiteTexture = false;
                        useVertexColors = false;
                        useSeparateMaterial = false;
                    }
                    if (GameMaterials) { useVertexColors=true; useAtlas=true; }
                    bodyAtlas = useAtlas;
                    if (bodyAtlas) bodyUvPin = GCHandle.Alloc(body.UVs, GCHandleType.Pinned);
                    if (useVertexColors) BuildBodyColors();
                    ComputeFrame();
                    Note("first frame prepared");
                    object owner = Call(meshObject, "GetOwner");
                    if (owner == null || !(bool)Call(owner, "IsValid"))
                        throw new InvalidOperationException("owner unavailable");
                    actor = owner;
                    object flags = Enum.ToObject(engineAssembly.GetType("UnrealEngine.EObjectFlags", true), 0);
                    Type componentType = engineAssembly.GetType("UnrealEngine.UProceduralMeshComponent", true);
                    object newComponent = null;
                    var ue = engineAssembly.GetType("UnrealEngine.UE", true);
                    MethodInfo newObject = null;
                    foreach (var method in ue.GetMethods(Members))
                    {
                        if (method.Name == "NewObject" && method.IsGenericMethodDefinition &&
                            method.GetParameters().Length == 3)
                        {
                            newObject = method;
                            break;
                        }
                    }
                    if (newObject == null) throw new MissingMethodException("UnrealEngine.UE", "NewObject");
                    newComponent = newObject.MakeGenericMethod(componentType).Invoke(null,
                        new object[] { owner, null, flags });
                    if (newComponent == null || !(bool)Call(newComponent, "IsValid"))
                        throw new InvalidOperationException("component allocation failed");
                    component = newComponent;
                    componentPtr = (IntPtr)Call(component, "GetNativePtr_Unchecked");
                    actorPtr = (IntPtr)Call(actor, "GetNativePtr_Unchecked");
                    if (componentPtr == IntPtr.Zero || actorPtr == IntPtr.Zero)
                        throw new InvalidOperationException("component or actor pointer unavailable");
                    NativeAddInstance(actorPtr, componentPtr);
                    NativeRegister(componentPtr);
                    Note("component created and registered");
                    var attach = FindMethod(component.GetType(), "K2_AttachToComponent", 7);
                    if (attach == null) throw new MissingMethodException("K2_AttachToComponent");
                    object socketName = Activator.CreateInstance(engineAssembly.GetType("UnrealEngine.FName", true));
                    Type ruleType = engineAssembly.GetType("UnrealEngine.EAttachmentRule", true);
                    object snap = Enum.ToObject(ruleType, 2);
                    object attached = attach.Invoke(component,
                        new object[] { meshObject, socketName, snap, snap, snap, false, true });
                    Note("attached=" + attached + " componentLoc=" + VectorText(Call(component, "K2_GetComponentLocation")) +
                         " meshLoc=" + VectorText(Call(meshObject, "K2_GetComponentLocation")));
                    if (!(bool)attached) throw new InvalidOperationException("attach failed");
                    var setMaterial = FindNumericMethod(component.GetType(), "SetMaterial");
                    if (setMaterial == null) throw new MissingMethodException("SetMaterial");
                    if (GameMaterials) {
                        for (int s=0;s<body.Draws.Length;s++) {
                            int slot=body.Draws[s].Slot;
                            if (routedSections!=null) {
                                slot=3+s;
                                string expected=new[]{"Up","Down","Cloth","Alpha"}[s];
                                string name=NameText(Call(meshObject,"GetMaterial",slot));
                                if (PcWardrobe.Section("R2T1AogusitaMd10011",name)!=expected)
                                    throw new InvalidOperationException("unexpected clothing material");
                            }
                            object source=Call(meshObject,"GetMaterial",slot);
                            if (source==null || !(bool)Call(source,"IsValid"))
                                throw new InvalidOperationException("outfit material unavailable");
                            if (routedSections==null) source=OutfitSurface(s,slot,source);
                            setMaterial.Invoke(component,new object[]{s,source});
                            if (!Object.ReferenceEquals(Call(component,"GetMaterial",s),source))
                                throw new InvalidOperationException("outfit material readback failed");
                            Note("outfit section="+s+" slot="+slot+" verts="+body.Draws[s].VertexCount+
                                 " tris="+body.Draws[s].IndexCount/3+" material="+NameText(source));
                        }
                    } else {
                        setMaterial.Invoke(component, new object[] { 0, materialObject });
                        bodyDressMaterial = SetupDressMaterial(component, false, bodyAtlas);
                        if (routedSections!=null && (bodyDressMaterial==null || bodyTexture==null ||
                            !Object.Equals(Call(bodyDressMaterial,"K2_GetTextureParameterValue",Key("MainTex")),bodyTexture)))
                            throw new InvalidOperationException("outfit material not ready");
                    }
                    if(frost!=null && bodyDressMaterial!=null)
                        frostFade=new FrostFade(materialObject,bodyDressMaterial);
                    DrawBody(true);
                    Call(component, "SetVisibility", true, true);
                    if (!GameMaterials && routedSections==null) StartExtras(owner, materialObject);
                    visible=FindMethod(component.GetType(),"IsVisible",0);
                    if (visible!=null && visible.ReturnType!=typeof(bool)) visible=null;
                    pendingHide=true;
                    lastFrame=Stopwatch.GetTimestamp();
                    Note("section created; update symbol ready");
                    active = true;
                    lastUpdateMilliseconds=0f;
                    EnsureTimer();
                    // A valid first draw, texture readback, timer and owner must all agree.
                    // The original sections stay visible until these checks pass.
                    if((winter || frost!=null) && Healthy()) VerifyAttachment();
                }
                catch (Exception error)
                {
                    Note("start failed: " + error.GetBaseException());
                    Failed();
                }
            }

            static void PrepareSkeleton(object meshObject)
            {
                engineAssembly = FindAssembly("UnrealEngine");
                object asset = Get(meshObject, "SkeletalMesh");
                if (asset == null || !(bool)Call(asset, "IsValid"))
                    throw new InvalidOperationException("skeletal mesh asset unavailable");
                boundAsset=asset;
                int count = (int)Call(meshObject, "GetNumBones");
                Array.Clear(currentPositions,0,currentPositions.Length);
                var cache=frost==null ? null : frostCache;
                if(cache!=null && cache.asset!=null && ReferenceEquals(cache.asset.Target,asset) && cache.boneCount==count) {
                    Array.Copy(cache.anchors,anchorNames,16);
                    boneIndices=cache.indices;
                    frostJoints=cache.digits;
                    Note("frost bones cached");
                } else {
                    var names=FindMethod(meshObject.GetType(),"GetBoneName",1);
                    if(names==null)throw new MissingMethodException("GetBoneName");
                    var bones=new object[count];
                    var args=new object[1];
                    for(int i=0;i<count;i++){
                        args[0]=i;
                        bones[i]=names.Invoke(meshObject,args);
                    }
                    var labels=Array.ConvertAll(bones,b=>b==null ? null : b.ToString());
                    boneIndices=PeachBodyMath.ResolveBones(labels,wingOnly,sea || frost!=null || winter);
                    for(int a=0;a<boneIndices.Length;a++)
                        anchorNames[a]=boneIndices[a]<0 ? null : bones[boneIndices[a]];
                    if(winter && winterRig.Style>0) {
                        winterDigits=new object[30];
                        for(int i=0;i<labels.Length;i++) {
                            string bone=(labels[i]??"").Replace(" ","").Replace("_","").Replace("-","");
                            if(bone.IndexOf("finger",StringComparison.OrdinalIgnoreCase)<0) continue;
                            for(int j=0;j<30;j++)
                                if(String.Equals(bone,WinterMotion.DigitName(j),StringComparison.OrdinalIgnoreCase))
                                    winterDigits[j]=bones[i];
                        }
                        winterRig.UseFingers=Array.IndexOf(winterDigits,null)<0;
                        Note("winter fingers="+winterRig.UseFingers);
                    }
                    if(cache!=null) {
                        frostJoints=new object[31];
                        for(int i=0;i<labels.Length;i++)
                            labels[i]=(labels[i]??"").Replace(" ","").Replace("_","");
                        for(int i=0;i<frostJoints.Length;i++) {
                            int j=i-1;
                            string key=i==0 ? "Bip001Neck" : "Bip001"+(j<15?"R":"L")+"Finger"+(j/3%5)+(j%3==0?"":(j%3).ToString());
                            int index=Array.FindIndex(labels,x=>String.Equals(x,key,StringComparison.OrdinalIgnoreCase));
                            if(index>=0) frostJoints[i]=bones[index];
                        }
                        cache.boneCount=count;
                        cache.anchors=(object[])anchorNames.Clone();
                        cache.digits=frostJoints;
                        cache.indices=boneIndices;
                        cache.asset=new WeakReference(asset);
                    }
                }
                if(frost!=null) {
                    frost.HasNeck=frostJoints[0]!=null;
                    frost.HasDigits=Array.IndexOf(frostJoints,null,1)<0 && frost.HandsMapped;
                    Note("frost neck="+frost.HasNeck+" digits="+frost.HasDigits);
                }
                Type ftransform = engineAssembly.GetType("UnrealEngine.FTransform", true);
                Type fvector = engineAssembly.GetType("UnrealEngine.FVector", true);
                Type fquat = engineAssembly.GetType("UnrealEngine.FQuat", true);
                translationField = ftransform.GetField("Translation", Members);
                rotationField = ftransform.GetField("Rotation", Members);
                vectorXField = fvector.GetField("X", Members);
                vectorYField = fvector.GetField("Y", Members);
                vectorZField = fvector.GetField("Z", Members);
                quatXField = fquat.GetField("X", Members);
                quatYField = fquat.GetField("Y", Members);
                quatZField = fquat.GetField("Z", Members);
                quatWField = fquat.GetField("W", Members);
                if (translationField == null || rotationField == null || vectorXField == null ||
                    quatWField == null) throw new MissingFieldException("transform binding fields");
                socketMethod = null;
                foreach (var method in meshObject.GetType().GetMethods(Members))
                {
                    if (method.Name != "GetSocketTransform" || method.IsGenericMethod) continue;
                    var parameters = method.GetParameters();
                    if (parameters.Length == 2)
                    {
                        socketMethod = method;
                        break;
                    }
                }
                if (socketMethod == null) throw new MissingMethodException("GetSocketTransform");
                componentSpace = Enum.Parse(
                    engineAssembly.GetType("UnrealEngine.ERelativeTransformSpace", true), "RTS_Component");
                socketArguments[0] = anchorNames[0];
                socketArguments[1] = componentSpace;
                if (routedSections!=null) return;
                IntPtr assetPtr = (IntPtr)Call(asset, "GetNativePtr_Unchecked");
                if (assetPtr == IntPtr.Zero) throw new InvalidOperationException("asset pointer unavailable");
                for (int a = 0; a < 16; a++)
                {
                    float[] matrix = RefPoseReader.Read(assetPtr, boneIndices[a], count);
                    for (int r = 0; r < 3; r++)
                    for (int c = 0; c < 3; c++)
                    {
                        float value = matrix[c * 4 + r];
                        if (float.IsNaN(value) || float.IsInfinity(value))
                            throw new InvalidOperationException("non-finite reference rotation");
                        restRotations[a * 9 + r * 3 + c] = value;
                    }
                }
                Note("skeleton anchors=" + count);
            }

            static void ReadPose()
            {
                for (int a = 0; a < 16; a++)
                {
                    if (wingOnly && !PeachBodyMath.WingAnchor(a)) continue;
                    socketArguments[0] = anchorNames[a];
                    object transform = socketMethod.Invoke(mesh, socketArguments);
                    if (transform == null) throw new InvalidOperationException("missing bone transform " + a);
                    object pos = translationField.GetValue(transform);
                    object quat = rotationField.GetValue(transform);
                    currentPositions[a * 3] = (float)vectorXField.GetValue(pos);
                    currentPositions[a * 3 + 1] = (float)vectorYField.GetValue(pos);
                    currentPositions[a * 3 + 2] = (float)vectorZField.GetValue(pos);
                    currentQuats[a * 4] = (float)quatXField.GetValue(quat);
                    currentQuats[a * 4 + 1] = (float)quatYField.GetValue(quat);
                    currentQuats[a * 4 + 2] = (float)quatZField.GetValue(quat);
                    currentQuats[a * 4 + 3] = (float)quatWField.GetValue(quat);
                }
                if(winter && winterRig.UseFingers) {
                    float[] p=winterRig.DigitPositions,q=winterRig.DigitQuats;
                    try {
                        for(int j=0;j<30;j++) {
                            socketArguments[0]=winterDigits[j];
                            object bone=socketMethod.Invoke(mesh,socketArguments);
                            object pos=translationField.GetValue(bone);
                            object quat=rotationField.GetValue(bone);
                            p[j*3]=(float)vectorXField.GetValue(pos);
                            p[j*3+1]=(float)vectorYField.GetValue(pos);
                            p[j*3+2]=(float)vectorZField.GetValue(pos);
                            q[j*4]=(float)quatXField.GetValue(quat);
                            q[j*4+1]=(float)quatYField.GetValue(quat);
                            q[j*4+2]=(float)quatZField.GetValue(quat);
                            q[j*4+3]=(float)quatWField.GetValue(quat);
                        }
                    } catch(Exception e) {
                        winterRig.UseFingers=false;
                        Note("winter wrist fallback "+e.GetBaseException().GetType().Name);
                    }
                }
                if(frost!=null) {
                    int count=frost.HasDigits ? frostJoints.Length : 1;
                    for(int i=0;i<count;i++) {
                        if(frostJoints[i]==null) continue;
                        socketArguments[0]=frostJoints[i];
                        object bone=socketMethod.Invoke(mesh,socketArguments);
                        object pos=translationField.GetValue(bone);
                        frost.Joints[i*3]=(float)vectorXField.GetValue(pos);
                        frost.Joints[i*3+1]=(float)vectorYField.GetValue(pos);
                        frost.Joints[i*3+2]=(float)vectorZField.GetValue(pos);
                    }
                }
            }

            static void ComputeFrame()
            {
                ReadPose();
                if (winter) {
                    PeachBodyMath.FitWinter(currentPositions,currentQuats,linear,translation);
                    if(winterRig.IsRover) PeachBodyMath.FitDetectiveLegs(currentPositions,linear,translation);
                    winterRig.Skin(currentPositions,linear,translation,outPositions,outNormals);
                    winterRig.Drape(currentPositions,linear,outPositions,Stopwatch.GetTimestamp()/(double)Stopwatch.Frequency);
                    return;
                }
                else if (wingOnly) PeachBodyMath.FitWings(currentPositions,linear,translation);
                else if (routedSections!=null) PeachBodyMath.FitBody(currentPositions,linear,translation);
                else PeachBodyMath.BuildHosts(currentPositions, currentQuats, restRotations,
                    SizeMultiplier, BaseYaw, linear, translation);
                if (sea) PeachBodyMath.FitSeaHead(currentPositions,currentQuats,linear,translation);
                if (frost!=null) frost.Fit(currentPositions,currentQuats,linear,translation);
                if (wings!=null) {
                    int prior=wings.Bursts;
                    wings.Step(Stopwatch.GetTimestamp()/(double)Stopwatch.Frequency,currentPositions);
                    if(prior!=wings.Bursts) Note("wing ground-cast pulse="+wings.Bursts);
                }
                if (seaWings) PeachBodyMath.SkinSeaWings(body,currentPositions,linear,translation,outPositions,outNormals);
                else PeachBodyMath.Skin(body, linear, translation, outPositions, outNormals,unitRig:winter);
                if (frost!=null) frost.Drape(body,currentPositions,linear,translation,outPositions,
                    Stopwatch.GetTimestamp()/(double)Stopwatch.Frequency,outNormals);
                if (trail!=null) trail.Step(outPositions,currentPositions,Stopwatch.GetTimestamp()/(double)Stopwatch.Frequency);
            }

            static void ComputeExtrasFrame(float dt)
            {
                if (extras == null) return;
                float phase = extraSeconds % 4.8f;
                if (phase < 0f) phase += 4.8f;
                int frame = (int)(phase * 144f / 4.8f);
                if (frame < 0) frame = 0;
                if (frame > 143) frame = 143;
                PeachExtraMath.BuildPalette(linear, translation, extras.Links, extras.Moves,
                    frame, extras.ExtraCount, paletteLinear, paletteTranslation);
                int before = dynamics == null ? 0 : dynamics.Bursts;
                bool simulate = dynamics != null && dynamics.Prepare(dt,currentPositions,paletteLinear,paletteTranslation);
                if (dynamics != null && before != dynamics.Bursts)
                    Note("skill pose=ground-cast pulse=" + dynamics.Bursts + " tint=" + dynamics.TintActive);
                PeachExtraMath.Skin(extras, paletteLinear, paletteTranslation,
                    extraOutPositions, extraOutNormals);
                if (dynamics != null) dynamics.Drape(dt,simulate,extraOutPositions);
            }

            static void StartExtras(object owner, object materialObject)
            {
                string path = ExternalSaved + ExtrasFile;
                if (!File.Exists(path))
                {
                    Note("extras absent");
                    return;
                }
                try
                {
                    extras = PeachExtraMesh.Load(path);
                    Note("extras data verts=" + extras.VertexCount + " tris=" + (extras.IndexCount / 3) +
                         " palette=" + extras.PaletteCount + " frames=" + extras.FrameCount);
                    extraOutPositions = new float[extras.VertexCount * 3];
                    extraOutNormals = new float[extras.VertexCount * 3];
                    extraPositionPin = GCHandle.Alloc(extraOutPositions, GCHandleType.Pinned);
                    extraNormalPin = GCHandle.Alloc(extraOutNormals, GCHandleType.Pinned);
                    extraIndexPin = GCHandle.Alloc(extras.Indices, GCHandleType.Pinned);
                    extraAtlas = useAtlas && extras.HasUv;
                    if (useAtlas && !extraAtlas)
                        Note("extras uv missing; extras atlas disabled");
                    if (extraAtlas) extraUvPin = GCHandle.Alloc(extras.UVs, GCHandleType.Pinned);
                    if (useVertexColors) BuildExtraColors();
                    extraSeconds = 0f;
                    dynamics = extraMode == "reactive" ? new PeachDynamics(extras) : null;
                    motionStamp = Stopwatch.GetTimestamp();
                    ComputeExtrasFrame(0f);
                    Note("extras first frame prepared");
                    if (owner == null || !(bool)Call(owner, "IsValid"))
                        throw new InvalidOperationException("extra owner unavailable");
                    object flags = Enum.ToObject(engineAssembly.GetType("UnrealEngine.EObjectFlags", true), 0);
                    Type componentType = engineAssembly.GetType("UnrealEngine.UProceduralMeshComponent", true);
                    var ue = engineAssembly.GetType("UnrealEngine.UE", true);
                    MethodInfo newObject = null;
                    foreach (var method in ue.GetMethods(Members))
                    {
                        if (method.Name == "NewObject" && method.IsGenericMethodDefinition &&
                            method.GetParameters().Length == 3)
                        {
                            newObject = method;
                            break;
                        }
                    }
                    if (newObject == null) throw new MissingMethodException("UnrealEngine.UE", "NewObject");
                    object newComponent = newObject.MakeGenericMethod(componentType).Invoke(null,
                        new object[] { owner, null, flags });
                    if (newComponent == null || !(bool)Call(newComponent, "IsValid"))
                        throw new InvalidOperationException("extra component allocation failed");
                    extraComponent = newComponent;
                    extraComponentPtr = (IntPtr)Call(extraComponent, "GetNativePtr_Unchecked");
                    if (extraComponentPtr == IntPtr.Zero || actorPtr == IntPtr.Zero)
                        throw new InvalidOperationException("extra component pointer unavailable");
                    NativeAddInstance(actorPtr, extraComponentPtr);
                    extrasRegistered = true;
                    NativeRegister(extraComponentPtr);
                    var attach = FindMethod(extraComponent.GetType(), "K2_AttachToComponent", 7);
                    if (attach == null) throw new MissingMethodException("K2_AttachToComponent");
                    object socketName = Activator.CreateInstance(engineAssembly.GetType("UnrealEngine.FName", true));
                    Type ruleType = engineAssembly.GetType("UnrealEngine.EAttachmentRule", true);
                    object snap = Enum.ToObject(ruleType, 2);
                    object attached = attach.Invoke(extraComponent,
                        new object[] { mesh, socketName, snap, snap, snap, false, true });
                    if (!(bool)attached) throw new InvalidOperationException("extra attach failed");
                    var setMaterial = FindNumericMethod(extraComponent.GetType(), "SetMaterial");
                    if (setMaterial == null) throw new MissingMethodException("SetMaterial");
                    setMaterial.Invoke(extraComponent, new object[] { 0, materialObject });
                    extraDressMaterial = SetupDressMaterial(extraComponent, true, extraAtlas);
                    var ev = new Array16
                    {
                        Data = extraPositionPin.AddrOfPinnedObject(),
                        Num = extras.VertexCount, Max = extras.VertexCount
                    };
                    var en = new Array16
                    {
                        Data = extraNormalPin.AddrOfPinnedObject(),
                        Num = extras.VertexCount, Max = extras.VertexCount
                    };
                    var ei = new Array16
                    {
                        Data = extraIndexPin.AddrOfPinnedObject(),
                        Num = extras.IndexCount, Max = extras.IndexCount
                    };
                    var empty = new Array16();
                    var colors = new Array16();
                    if (useVertexColors)
                        colors = new Array16
                        {
                            Data = extraColorPin.AddrOfPinnedObject(),
                            Num = extras.VertexCount, Max = extras.VertexCount
                        };
                    var uv = new Array16();
                    if (extraAtlas)
                        uv = new Array16
                        {
                            Data = extraUvPin.AddrOfPinnedObject(),
                            Num = extras.VertexCount, Max = extras.VertexCount
                        };
                    NativeCreateMeshSection(extraComponentPtr, 0, ref ev, ref ei, ref en,
                        ref uv, ref empty, ref empty, ref empty,
                        ref empty, ref empty, ref empty, ref empty,
                        ref colors, ref empty, false);
                    Call(extraComponent, "SetVisibility", true, true);
                    extrasActive = true;
                    Note("extras section created");
                }
                catch (Exception error)
                {
                    Note("extras failed: " + error.GetBaseException());
                    ReleaseExtras();
                }
            }

            static void ReleaseExtras()
            {
                dynamics = null;
                motionStamp = 0;

                try
                {
                    if (extraComponent != null && (bool)Call(extraComponent, "IsValid"))
                    {
                        if (extrasRegistered && actorPtr != IntPtr.Zero && extraComponentPtr != IntPtr.Zero)
                            NativeRemoveInstance(actorPtr, extraComponentPtr);
                        if (extraComponentPtr != IntPtr.Zero)
                        {
                            NativeClearAll(extraComponentPtr);
                            NativeDestroy(extraComponentPtr, true);
                        }
                        Note("extras removed");
                    }
                }
                catch (Exception error)
                {
                    Note("extras cleanup failed: " + error.GetBaseException().Message);
                }
                if (extraPositionPin.IsAllocated) extraPositionPin.Free();
                if (extraNormalPin.IsAllocated) extraNormalPin.Free();
                if (extraIndexPin.IsAllocated) extraIndexPin.Free();
                if (extraColorPin.IsAllocated) extraColorPin.Free();
                if (extraUvPin.IsAllocated) extraUvPin.Free();
                extraPositionPin = new GCHandle();
                extraNormalPin = new GCHandle();
                extraIndexPin = new GCHandle();
                extraColorPin = new GCHandle();
                extraUvPin = new GCHandle();
                extraComponent = null;
                extraComponentPtr = IntPtr.Zero;
                extraOutPositions = null;
                extraOutNormals = null;
                extraColorBytes = null;
                extraDressMaterial = null;
                extraAtlas = false;
                extras = null;
                extrasActive = false;
                extrasRegistered = false;
            }

            static void VerifyAttachment() {
                if (pendingHide) {
                    if (!Healthy()) throw new InvalidOperationException("attachment not visible");
                    iunoBaseSlots = routedSections!=null && routedSections.Length>0 &&
                        NameText(Get(mesh,"SkeletalMesh"))=="R2T1YounuoMd10011" &&
                        BaseMaterialCount(mesh,(int)Call(mesh,"GetNumMaterials"))==23;
                    slotsToHide=iunoBaseSlots ? new[]{3,4,5,7,11,12,18,20} : (routedSections ?? ReadHideList());
                    ApplyHideList();
                    pendingHide=false;
                    failures=0;
                    Note("attachment verified");
                }
            }

            static void UpdateFrame(float elapsed)
            {
                if (!active) return;
                if (!File.Exists(ExternalSaved + EnableFile))
                {
                    Stop();
                    return;
                }
                if (!(bool)Call(component, "IsValid") || !(bool)Call(mesh, "IsValid"))
                {
                    Note("mesh or component invalid");
                    Stop();
                    return;
                }
                if(frost!=null) {
                    if(!ReferenceEquals(boundAsset,Get(mesh,"SkeletalMesh")) ||
                       !ReferenceEquals(actor,Call(mesh,"GetOwner"))) { Stop();return; }
                    if(suspendStamp!=0) {
                        long sampleTime=Stopwatch.GetTimestamp();
                        // Let the outgoing pose finish, then skip skinning and cloth.
                        if(sampleTime-suspendStamp>Stopwatch.Frequency/5) {
                            lastFrame=sampleTime;
                            return;
                        }
                    }
                }
                if (extrasActive && (extraComponent == null || !(bool)Call(extraComponent, "IsValid")))
                {
                    Note("extras component invalid");
                    ReleaseExtras();
                }
                if (winterRig!=null && !winterRig.IsRover && !pendingHide) SyncLynaeCut();
                var watch = Stopwatch.StartNew();
                ComputeFrame();
                if (extrasActive)
                {
                    long stamp = Stopwatch.GetTimestamp();
                    float dt = (float)(stamp-motionStamp) / Stopwatch.Frequency;
                    motionStamp = stamp;
                    float advance = dynamics == null ? elapsed : (dt <= .125f ? dt : 0f);
                    extraSeconds = (extraSeconds + (advance > 0f ? advance : 0f)*extraSpeed) % 4.8f;
                    ComputeExtrasFrame(dt);
                }
                if(frostFade!=null) frostFade.Sample();
                DrawBody(false);
                lastFrame=Stopwatch.GetTimestamp();
                VerifyAttachment();
                var empty = new Array16();
                if (extrasActive)
                {
                    var ev = new Array16
                    {
                        Data = extraPositionPin.AddrOfPinnedObject(),
                        Num = extras.VertexCount, Max = extras.VertexCount
                    };
                    var en = new Array16
                    {
                        Data = extraNormalPin.AddrOfPinnedObject(),
                        Num = extras.VertexCount, Max = extras.VertexCount
                    };
                    var extraColors = new Array16();
                    if (useVertexColors)
                        extraColors = new Array16
                        {
                            Data = extraColorPin.AddrOfPinnedObject(),
                            Num = extras.VertexCount, Max = extras.VertexCount
                        };
                    var extraUv = new Array16();
                    if (extraAtlas)
                        extraUv = new Array16
                        {
                            Data = extraUvPin.AddrOfPinnedObject(),
                            Num = extras.VertexCount, Max = extras.VertexCount
                        };
                    NativeUpdateMeshSection(extraComponentPtr, 0, ref ev, ref en,
                        ref extraUv, ref empty, ref empty, ref empty,
                        ref empty, ref empty, ref empty, ref empty,
                        ref extraColors, ref empty);
                }
                watch.Stop();
                updateCount++;
                lastUpdateMilliseconds = (float)watch.Elapsed.TotalMilliseconds;
                long now = DateTime.UtcNow.Ticks;
                if (now - lastPerformanceLog > TimeSpan.TicksPerSecond * 2)
                {
                    lastPerformanceLog = now;
                    Note("updates=" + updateCount + " ms=" + lastUpdateMilliseconds.ToString("F2") +
                         " verts=" + body.VertexCount + (extrasActive ? "+" + extras.VertexCount : "") +
                         (winterRig==null ? "" : " contacts="+winterRig.ContactCount+
                            " correctionCm="+winterRig.PeakCorrection.ToString("F2")) +
                         (wings==null ? "" : " angelRad="+wings.Angle.ToString("F3")+" casts="+wings.Bursts) +
                         (trail==null ? "" : " weaponPulses="+trail.Pulses) +
                         (dynamics == null ? "" : " cloth=" + dynamics.ClothVertices +
                          " maxCm=" + dynamics.MaxCloth.ToString("F2") + " wingRad=" + dynamics.MaxWing.ToString("F3") +
                          " casts=" + dynamics.Bursts + " resets=" + dynamics.Resets +
                          " shifts=" + dynamics.Reanchors + " tint=" + dynamics.TintActive));
                }
            }

            static void Schedule()
            {
                if (runner == null) return;
                try
                {
                    if(scheduledDelegate==null) {
                        var core = FindAssembly("Aki.Core");
                        timerSystem = core.GetType("TimerSystem", true)
                            .GetProperty("RealTimeInstance", Members).GetValue(null, null);
                        scheduledDelegate=Delegate.CreateDelegate(core.GetType("TTimerAction", true),runner,
                            typeof(BodyRunner).GetMethod("Tick", Members));
                    }
                    // Delay rejects sub-interval requests on the 4.0 timer. Next samples a new
                    // skeletal pose on the game thread. Retain the tested slower path for heavy frames.
                    if (winter && useNextFrame && lastUpdateMilliseconds<11f) {
                        try {
                            var next=Call(timerSystem,"Next",scheduledDelegate,null,"NteGfx winter outfit");
                            if (next!=null) return;
                        } catch (MissingMethodException) { }
                        useNextFrame=false;
                        Note("using 28 ms outfit timer");
                    }
                    float interval=winter || frost!=null ? 28f : UpdateIntervalMs;
                    if(suspendStamp!=0 && Stopwatch.GetTimestamp()-suspendStamp>Stopwatch.Frequency/5)interval=125f;
                    var handle=Call(timerSystem, "Delay", scheduledDelegate, interval, null,
                        "NteGfx Peach body", true, 1f);
                    if (handle==null) throw new InvalidOperationException("outfit timer unavailable");
                }
                catch (Exception error)
                {
                    Note("timer failed: " + error.GetBaseException().Message);
                    throw;
                }
            }

            static int[] ReadHideList()
            {
                string path = ExternalSaved + HideFile;
                if (!File.Exists(path)) return new int[0];
                string text;
                try { text = File.ReadAllText(path); }
                catch (Exception error)
                {
                    Note("hide file unreadable: " + error.GetBaseException().Message);
                    return new int[0];
                }
                string[] pieces = text.Split(new char[] { ',', ' ', '\r', '\n', '\t', ';' },
                    StringSplitOptions.RemoveEmptyEntries);
                var result = new List<int>();
                foreach (string piece in pieces)
                {
                    int value;
                    if (!int.TryParse(piece, out value)) continue;
                    if (value < 0 || value > 22)
                    {
                        Note("hide slot out of range " + value);
                        continue;
                    }
                    if (!result.Contains(value)) result.Add(value);
                }
                return result.ToArray();
            }

            static int ClothingSection(int slot)
            {
                return sea || winter || NameText(boundAsset)==PcWardrobe.FrostMesh ? slot : 0;
            }

            // The mobile Lynae mesh carries the original neckline on a separate
            // child, outside the normal clothing slots. Keep the face, hair,
            // SMM child, equipped props and children of this child untouched.
            const string LynaeBase = "R2T1LinnaeaMd10011";
            const string LynaeBacking = LynaeBase + "_BKM";
            static object coveredChild, coveredAsset;
            static long nextBackingCheck;
            static bool backingNotice;

            // A fresh surface instance on the same verified actor is a new tracking
            // token, not a new outfit. Preserve the mesh, atlas, cloth and pose history.
            public static bool RefreshLynaeToken(object source,object token,bool secondary)
            {
                if (!active || !winter || winterRig==null || winterRig.IsRover || secondRoute!=secondary ||
                    !ReferenceEquals(mesh,source) || NameText(boundAsset)!=LynaeBase ||
                    token==null || !(bool)Call(token,"IsValid") ||
                    bodyDressMaterial==null || !(bool)Call(bodyDressMaterial,"IsValid") ||
                    !Healthy() || !ReferenceEquals(Call(component,"GetMaterial",0),bodyDressMaterial)) return false;
                material=token;
                nextBackingCheck=0;
                Note("Lynae surface refreshed in place");
                return true;
            }

            static long lynaeCutSince;
            static object lynaeCutToken;

            static bool SameLynaeMesh()
            {
                return active && winter && winterRig!=null && !winterRig.IsRover &&
                    ReferenceEquals(boundAsset,Get(mesh,"SkeletalMesh")) && NameText(boundAsset)==LynaeBase &&
                    ReferenceEquals(actor,Call(mesh,"GetOwner"));
            }

            public static bool HoldLynaeCut(object source,bool secondary)
            {
                if (!ReferenceEquals(source,mesh) || secondRoute!=secondary || !SameLynaeMesh()) return false;
                SyncLynaeCut();
                return lynaeCutSince!=0 && Stopwatch.GetTimestamp()-lynaeCutSince<Stopwatch.Frequency;
            }

            // Run after the game's animation step, once per material change. Keep the
            // pose callback alive, but do not draw clothes when the entire actor vanishes.
            static void SyncLynaeCut()
            {
                object token=Call(mesh,"GetMaterial",3);
                if (ReferenceEquals(lynaeCutToken,token)) return;
                lynaeCutToken=token;
                if (!SameLynaeMesh()) return;
                string name=NameText(token);
                if (EmptyMaterial(name)) {
                    if (lynaeCutSince!=0) return;
                    for(int i=0;i<23;i++) {
                        if(i!=3 && !EmptyMaterial(NameText(Call(mesh,"GetMaterial",i)))) {
                            // A material batch may still be in progress.
                            lynaeCutToken=null;
                            return;
                        }
                    }
                    Call(component,"SetVisibility",false,false);
                    lynaeCutSince=Stopwatch.GetTimestamp();
                    Note("Lynae skill cut hidden");
                } else if (lynaeCutSince!=0 && PcWardrobe.InstanceOf(name,"MI_"+LynaeBase+"Up")) {
                    if (EmptyMaterial(NameText(Call(mesh,"GetMaterial",2)))) {
                        lynaeCutToken=null;
                        return;
                    }
                    if (slotsToHide!=null) ApplyHideList();
                    Call(component,"SetVisibility",true,false);
                    lynaeCutSince=0;
                    Note("Lynae skill cut resumed");
                }
            }

            static bool SameBacking()
            {
                return coveredChild != null && (bool)Call(coveredChild,"IsValid") &&
                    ReferenceEquals(Get(coveredChild,"SkeletalMesh"),coveredAsset) &&
                    ReferenceEquals(Call(coveredChild,"GetAttachParent"),mesh);
            }

            static void RestoreBacking()
            {
                try {
                    if (SameBacking() && !(bool)Get(coveredChild,"bVisible")) {
                        Call(coveredChild,"SetVisibility",true,false);
                        Note("Lynae backing restored="+Get(coveredChild,"bVisible"));
                    }
                } catch(Exception ex) {
                    Note("Lynae backing restore skipped: "+ex.GetBaseException().Message);
                } finally {
                    coveredChild=coveredAsset=null;
                    nextBackingCheck=0;
                    backingNotice=false;
                }
            }

            static void SyncBacking()
            {
                if (winterRig==null || winterRig.IsRover || mesh==null) return;
                long now=Stopwatch.GetTimestamp();
                if (now<nextBackingCheck) return;
                try {
                    if (coveredChild!=null && !SameBacking()) RestoreBacking();
                    nextBackingCheck=now+Stopwatch.Frequency/3;
                    if (coveredChild!=null) {
                        if ((bool)Get(coveredChild,"bVisible"))
                            Call(coveredChild,"SetVisibility",false,false);
                        return;
                    }
                    // Poll sparingly if attachments are still streaming in.
                    nextBackingCheck=now+Stopwatch.Frequency;
                    if (NameText(boundAsset)!=LynaeBase) return;
                    int count=Math.Min(32,(int)Call(mesh,"GetNumChildrenComponents"));
                    for (int i=0;i<count;i++) {
                        object part=Call(mesh,"GetChildComponent",i);
                        if (part==null || part.GetType().Name!="USkeletalMeshComponent" ||
                            !(bool)Call(part,"IsValid")) continue;
                        object model=Get(part,"SkeletalMesh");
                        if (NameText(model)!=LynaeBacking ||
                            !ReferenceEquals(Call(part,"GetAttachParent"),mesh)) continue;
                        string materialName=NameText(Call(part,"GetMaterial",0));
                        const string expected="MI_"+LynaeBase+"BKM";
                        if (!PcWardrobe.InstanceOf(materialName,expected) ||
                            !(bool)Get(part,"bVisible") || (bool)Get(part,"bHiddenInGame")) continue;
                        // Only claim a visible, positively identified original.
                        coveredChild=part;
                        coveredAsset=model;
                        Call(part,"SetVisibility",false,false);
                        Note("Lynae backing hidden="+(!(bool)Get(part,"bVisible")));
                        nextBackingCheck=now+Stopwatch.Frequency/3;
                        return;
                    }
                } catch(Exception ex) {
                    nextBackingCheck=now+Stopwatch.Frequency*2;
                    if (!backingNotice) Note("Lynae backing unavailable: "+ex.GetBaseException().Message);
                    backingNotice=true;
                }
            }


            static void ApplyHideList()
            {
                if (slotsToHide.Length==0) return;
                SyncBacking();
                // On Shorekeeper the rendered LOD remaps by section index.
                // Passing zero for every section hides the wrong material.
                int lod=routedSections==null || iunoBaseSlots ? 0 : (int)Call(mesh,"GetPredictedLODLevel");
                if (lod<0 || lod>=8) throw new InvalidOperationException("unknown clothing LOD");
                if (lastLod!=lod) { Note("visible lod="+lod); lastLod=lod; }
                foreach (int slot in slotsToHide)
                {
                    try
                    {
                        bool wasShown = (bool)Call(mesh, "IsMaterialSectionShown", slot, lod);
                        if (!wasShown) continue;
                        hiddenByUs[lod,slot] = true;
                        Call(mesh, "ShowMaterialSection", slot, ClothingSection(slot), false, lod);
                        bool nowShown = (bool)Call(mesh, "IsMaterialSectionShown", slot, lod);
                        if (nowShown && (routedSections!=null || GameMaterials)) throw new InvalidOperationException("section still visible");
                        Note("hide slot=" + slot + " before=" + wasShown + " after=" + nowShown);
                    }
                    catch (Exception error)
                    {
                        Note("hide slot=" + slot + " failed: " + error.GetBaseException().Message);
                        if (routedSections!=null || GameMaterials) throw;
                    }
                }
            }

            static void RestoreHides()
            {
                slotsToHide=null;
                lastLod=-1;
                for (int lod=0;lod<8;lod++)
                for (int slot=0;slot<64;slot++)
                {
                    if (!hiddenByUs[lod,slot]) continue;
                    try
                    {
                        if (mesh != null && (bool)Call(mesh, "IsValid") &&
                            ReferenceEquals(boundAsset,Get(mesh,"SkeletalMesh")))
                        {
                            Call(mesh, "ShowMaterialSection", slot, ClothingSection(slot), true, lod);
                            bool shown=(bool)Call(mesh,"IsMaterialSectionShown",slot,lod);
                            if (!shown) Call(mesh,"ShowMaterialSection",slot,ClothingSection(slot),true,lod);
                            Note("restore hide slot="+slot+" lod="+lod+" shown="+(bool)Call(mesh,"IsMaterialSectionShown",slot,lod));
                        }
                    }
                    catch (Exception error)
                    {
                        Note("restore hide slot=" + slot + " failed: " + error.GetBaseException().Message);
                    }
                    hiddenByUs[lod,slot] = false;
                }
            }

            static void ReadMaterialMode()
            {
                materialMode = "orig";
                try
                {
                    if (File.Exists(ExternalSaved + MaterialModeFile))
                        materialMode = File.ReadAllText(ExternalSaved + MaterialModeFile).Trim().ToLowerInvariant();
                }
                catch (Exception error)
                {
                    Note("material mode file unreadable: " + error.GetBaseException().Message);
                }
                if (materialMode.Length == 0) materialMode = "orig";
                useAtlas = materialMode.Contains("atlas");
                useVertexColors = materialMode.Contains("vc");
                useWhiteTexture = materialMode.Contains("white") && !useAtlas;
                useSeparateMaterial = useAtlas || materialMode != "orig";
                Note("material mode=" + materialMode + " vc=" + useVertexColors +
                     " white=" + useWhiteTexture + " atlas=" + useAtlas);
            }

            static void ReadTweaks()
            {
                parentSlot = 5;
                try
                {
                    if (File.Exists(ExternalSaved + ParentSlotFile))
                        int.TryParse(File.ReadAllText(ExternalSaved + ParentSlotFile).Trim(), out parentSlot);
                }
                catch (Exception error)
                {
                    Note("parent slot file unreadable: " + error.GetBaseException().Message);
                }
                if (parentSlot < 0 || parentSlot > 22) parentSlot = 5;
                extraMode = "on";
                try
                {
                    if (File.Exists(ExternalSaved + ExtraModeFile))
                        extraMode = File.ReadAllText(ExternalSaved + ExtraModeFile).Trim().ToLowerInvariant();
                }
                catch (Exception error)
                {
                    Note("extra mode file unreadable: " + error.GetBaseException().Message);
                }
                if (extraMode.Length == 0) extraMode = "on";
                if (extraMode == "off" || extraMode == "freeze") extraSpeed = 0f;
                else if (extraMode == "slow") extraSpeed = 0.2f;
                else if (extraMode == "reactive") extraSpeed = 0.2f;
                else { extraMode = "on"; extraSpeed = 1f; }
                Note("tweaks parentSlot=" + parentSlot + " extraMode=" + extraMode +
                     " extraSpeed=" + extraSpeed);
            }

            static byte[] BuildFColorBytes(byte[] rgba, int vertexCount)
            {
                var bgra = new byte[vertexCount * 4];
                for (int i = 0; i < vertexCount; i++)
                {
                    int o = i * 4;
                    bgra[o] = rgba[o + 2];
                    bgra[o + 1] = rgba[o + 1];
                    bgra[o + 2] = rgba[o];
                    bgra[o + 3] = rgba[o + 3];
                }
                return bgra;
            }

            static void BuildBodyColors()
            {
                if (bodyColorPin.IsAllocated) bodyColorPin.Free();
                bodyColorBytes = BuildFColorBytes(body.Colors, body.VertexCount);
                bodyColorPin = GCHandle.Alloc(bodyColorBytes, GCHandleType.Pinned);
            }

            static void BuildExtraColors()
            {
                if (extraColorPin.IsAllocated) extraColorPin.Free();
                extraColorBytes = BuildFColorBytes(extras.Colors, extras.VertexCount);
                extraColorPin = GCHandle.Alloc(extraColorBytes, GCHandleType.Pinned);
            }

            static string NameText(object item)
            {
                if (item == null) return "-";
                try
                {
                    object name = Call(item, "GetName");
                    return name == null ? "-" : name.ToString();
                }
                catch (Exception) { return "-"; }
            }

            static object EnsureTexture(string file, string name, string label)
            {
                try
                {
                    string path = ExternalSaved + file;
                    if (!File.Exists(path))
                    {
                        Note(label + " texture absent");
                        return null;
                    }
                    object texture = engineAssembly.GetType("UnrealEngine.ULGUIBPLibrary", true)
                        .GetMethod("CreateTexture2DFromPath", Members)
                        .Invoke(null, new object[] { path, name, 0 });
                    if (texture == null || !(bool)Call(texture, "IsValid"))
                    {
                        Note(label + " texture load failed");
                        return null;
                    }
                    Note(label + " texture loaded " + NameText(texture));
                    return texture;
                }
                catch (Exception error)
                {
                    Note(label + " texture failed: " + error.GetBaseException().Message);
                    return null;
                }
            }

            static void LoadWhiteTexture()
            {
                if (whiteTexture != null && (bool)Call(whiteTexture, "IsValid")) return;
                whiteTexture = EnsureTexture(WhiteTextureFile, "NtePeachWhite", "white");
            }

            static object MakeWhiteColor(object source)
            {
                object sample = Call(source, "K2_GetVectorParameterValue", Key("BaseColorTint"));
                object color = sample != null
                    ? Activator.CreateInstance(sample.GetType())
                    : Activator.CreateInstance(engineAssembly.GetType("UnrealEngine.FLinearColor", true));
                Set(color, "R", 1f);
                Set(color, "G", 1f);
                Set(color, "B", 1f);
                Set(color, "A", 1f);
                return color;
            }

            // A skeletal material can accept MainTex yet render the engine's grey
            // checkerboard on a procedural mesh. Use a known compatible parent.
            // Only resolve local game assets on attachment, never per frame.
            const string SeaSurface="MI_R2T1ShouanrenMd10011Up02";
            const string IunoSurface="MI_R2T1YounuoMd10011Alpha";
            static object LoadAtlasSurface(string role,string name)
            {
                try {
                    var globals=engineAssembly.GetType("UnrealEngine.UObjectGlobals",true);
                    string path="/Game/Aki/Character/Role/FemaleM/"+role+"/R2T1"+role+"Md10011/Model/"+name+"."+name;
                    const BindingFlags flags=BindingFlags.Static|BindingFlags.Public;
                    var surfaceType=engineAssembly.GetType("UnrealEngine.UMaterialInterface",true);
                    object cls=surfaceType.GetMethod("StaticClass",flags|BindingFlags.DeclaredOnly).Invoke(null,null);
                    var parent=globals.GetMethod("StaticLoadObject",flags).Invoke(null,new object[]{cls,null,path});
                    Note("WingSurface "+name+" resolved="+NameText(parent)+" type="+(parent==null ? "none" : parent.GetType().Name));
                    if (parent!=null && engineAssembly.GetType("UnrealEngine.UMaterialInterface",true).IsInstanceOfType(parent) &&
                        (bool)Call(parent,"IsValid") && NameText(parent)==name) return parent;
                    Note("WingSurface unavailable "+name);
                } catch(Exception ex) { Note("WingSurface "+name+" "+ex.GetBaseException().Message); }
                return null;
            }

            static object recentAtlasParent;
            static object AtlasSurface(object local)
            {
                if (routedSections==null || GameMaterials || sea) return local;
                if (frost!=null || winter) {
                    // Use an opaque atlas material. The translucent hair material
                    // cannot sort the body, skirt and overlays within a single section.
                    if (NameText(recentAtlasParent)!=SeaSurface || !(bool)Call(recentAtlasParent,"IsValid"))
                        recentAtlasParent=LoadAtlasSurface("Shouanren",SeaSurface);
                    if (recentAtlasParent==null) throw new InvalidOperationException("No compatible dress material");
                    return recentAtlasParent;
                }
                string name=NameText(local);
                if (name==SeaSurface) return recentAtlasParent=local;
                if (!wingOnly && name==IunoSurface) return local;
                if (recentAtlasParent!=null && (bool)Call(recentAtlasParent,"IsValid")) return recentAtlasParent;
                recentAtlasParent=LoadAtlasSurface("Shouanren",SeaSurface) ??
                    (name==IunoSurface ? local : LoadAtlasSurface("Younuo",IunoSurface));
                if (recentAtlasParent==null && wingOnly)
                    throw new InvalidOperationException("No compatible wing material");
                return recentAtlasParent ?? local;
            }

            static object ResolveDressParent()
            {
                try
                {
                    if (mesh != null && parentSlot >= 0 && parentSlot < (routedSections==null ? 23 : 64))
                    {
                        object slotMaterial = Call(mesh, "GetMaterial", parentSlot);
                        if (slotMaterial != null && (bool)Call(slotMaterial, "IsValid"))
                        {
                            object slotParent = Get(slotMaterial, "Parent");
                            if (slotParent != null && (bool)Call(slotParent, "IsValid"))
                                return slotParent;
                        }
                    }
                }
                catch (Exception error)
                {
                    Note("parent slot " + parentSlot + " failed: " + error.GetBaseException().Message);
                }
                object parent = null;
                try { parent = Get(material, "Parent"); }
                catch (Exception) { }
                if (parent != null && (bool)Call(parent, "IsValid")) return parent;
                return material;
            }

            static object SetupDressMaterial(object targetComponent, bool isExtra, bool atlas)
            {
                if (!useSeparateMaterial) return null;
                try
                {
                    object parent = AtlasSurface(ResolveDressParent());
                    object optionalName = Activator.CreateInstance(
                        engineAssembly.GetType("UnrealEngine.FName", true));
                    object mid = Call(targetComponent, "CreateDynamicMaterialInstance", 0, parent, optionalName);
                    if (mid == null || !(bool)Call(mid, "IsValid"))
                    {
                        Note("material mid creation failed");
                        return null;
                    }
                    var setMaterial = FindNumericMethod(targetComponent.GetType(), "SetMaterial");
                    if (setMaterial != null)
                        setMaterial.Invoke(targetComponent, new object[] { 0, mid });
                    object beforeTex = Call(mid, "K2_GetTextureParameterValue", Key("MainTex"));
                    object beforeTypeMask = null;
                    try { beforeTypeMask = Call(mid, "K2_GetTextureParameterValue", Key("TypeMask")); }
                    catch (Exception) { }
                    string label = isExtra ? "extras" : "body";
                    if (atlas)
                    {
                        object texture = isExtra ? extrasTexture : winter ? WinterTexture() : bodyTexture;
                        if (winter && !isExtra) bodyTexture=texture;
                        if (texture == null || !(bool)Call(texture, "IsValid"))
                        {
                            texture = EnsureTexture(isExtra || secondRoute ? ExtrasTextureFile : BodyTextureFile,
                                isExtra ? "NtePeachExtrasTex" : secondRoute ? "NteSecondBodyTex" : "NtePeachBodyTex", label);
                            if (isExtra) extrasTexture = texture; else bodyTexture = texture;
                        }
                        if (texture != null)
                            Call(mid, "SetTextureParameterValue", Key("MainTex"), texture);
                        else
                            Note(label + " atlas texture unavailable");
                        if(winter && !isExtra && beforeTypeMask!=null) {
                            if(winterMask==null || !(bool)Call(winterMask,"IsValid"))
                                winterMask=EnsureTexture("NteFrostID.png","NteWinterSurfaceID","winter surface");
                            if (winterMask!=null) Call(mid,"SetTextureParameterValue",Key("TypeMask"),winterMask);
                        }
                        if(frost!=null && !isExtra && beforeTypeMask!=null) {
                            object mask=frostCache.mask;
                            if(mask==null || !(bool)Call(mask,"IsValid"))
                                frostCache.mask=mask=EnsureTexture("NteFrostID.png","NteFrostSurfaceID","frost material");
                            if(mask!=null) Call(mid,"SetTextureParameterValue",Key("TypeMask"),mask);
                        }
                    }
                    else if (useWhiteTexture)
                    {
                        LoadWhiteTexture();
                        if (whiteTexture != null)
                            Call(mid, "SetTextureParameterValue", Key("MainTex"), whiteTexture);
                    }
                    object white = MakeWhiteColor(mid);
                    Call(mid, "SetVectorParameterValue", Key("BaseColorTint"), white);
                    Call(mid, "SetVectorParameterValue", Key("SkinColor"), white);
                    object afterTex = Call(mid, "K2_GetTextureParameterValue", Key("MainTex"));
                    Note("material mid " + label + " atlas=" + atlas + " slot=" + parentSlot +
                         " parent=" + NameText(parent) + " beforeTex=" + NameText(beforeTex) +
                         " afterTex=" + NameText(afterTex) + " typeMask=" + NameText(beforeTypeMask));
                    return mid;
                }
                catch (Exception error)
                {
                    Note("material mid failed: " + error.GetBaseException().Message);
                    try
                    {
                        var setMaterial = FindNumericMethod(targetComponent.GetType(), "SetMaterial");
                        if (setMaterial != null)
                            setMaterial.Invoke(targetComponent, new object[] { 0, material });
                    }
                    catch (Exception) { }
                    return null;
                }
            }

            static void EnsureTimer()
            {
                if (!active || runner != null) return;
                if (!File.Exists(ExternalSaved + TickFile)) return;
                scheduledDelegate=null;
                runner = new BodyRunner();
                if(StartPoseTick(runner)) return;
                Schedule();
                Note("timer enabled");
            }

            static string VectorText(object vector)
            {
                if (vector == null) return "null";
                return "(" + ((float)Get(vector, "X")).ToString("F1") + "," +
                       ((float)Get(vector, "Y")).ToString("F1") + "," +
                       ((float)Get(vector, "Z")).ToString("F1") + ")";
            }

            public static void Stop()
            {
                runner = null;
                active = false;
                attempted = false;
                failures=0;
                retryAfter=0;
                Shutdown();
                mesh = null;
                material = null;
            }

            static void Shutdown()
            {
                DropPoseTick();
                lynaeCutSince=0;
                lynaeCutToken=null;
                suspendStamp=0;
                frost=null;
                frostJoints=null;
                frostFade=null;
                try
                {
                    RestoreBacking();
                    RestoreHides();
                    ReleaseExtras();
                    if (component != null && (bool)Call(component, "IsValid"))
                    {
                        if (actorPtr != IntPtr.Zero && componentPtr != IntPtr.Zero)
                            NativeRemoveInstance(actorPtr, componentPtr);
                        if (componentPtr != IntPtr.Zero)
                        {
                            NativeClearAll(componentPtr);
                            NativeDestroy(componentPtr, true);
                        }
                        Note("removed");
                    }
                }
                catch (Exception error)
                {
                    Note("shutdown failed: " + error.GetBaseException().Message);
                }
                if (positionPin.IsAllocated) positionPin.Free();
                if (normalPin.IsAllocated) normalPin.Free();
                if (indexPin.IsAllocated) indexPin.Free();
                if (bodyColorPin.IsAllocated) bodyColorPin.Free();
                if (bodyUvPin.IsAllocated) bodyUvPin.Free();
                positionPin = new GCHandle();
                normalPin = new GCHandle();
                indexPin = new GCHandle();
                bodyColorPin = new GCHandle();
                bodyUvPin = new GCHandle();
                component = null;
                actor = null;
                componentPtr = IntPtr.Zero;
                actorPtr = IntPtr.Zero;
                outPositions = null;
                outNormals = null;
                bodyColorBytes = null;
                bodyDressMaterial = null;
                bodyAtlas = false;
                angelUpper=angelLower=null;
                iunoBaseSlots=false;
                winter=sea=seaWings=false;
                winterRig=null;
                winterDigits=null;
                wingOnly=false;
                routedSections=null;
                trail=null;
                wings=null;
                pendingHide=false;
                visible=null;
                boundAsset=null;
                body = null;
            }
        }
    }
}
