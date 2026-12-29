using System;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        // Stage-two prototype. It is inert unless NtePeachProbe.enable exists in the
        // game's Saved directory. The native drawing path is the same one used by
        // the shipping client; the probe only publishes external vertex data to it.
        static class PeachMeshProbe
        {
            const string MoonFile = "NtePeachMoon.bin";
            static readonly string ExternalSaved =
                ChannelFiles + "UE4Game/Client/Client/Saved/";

            [StructLayout(LayoutKind.Sequential)]
            struct Array16
            {
                public IntPtr Data;
                public int Num;
                public int Max;
            }

            [DllImport("libUE4.so", EntryPoint = "_ZN24UProceduralMeshComponent11StaticClassEv",
                CallingConvention = CallingConvention.Cdecl)]
            static extern IntPtr ProcMeshStaticClass();

            [DllImport("libUE4.so", EntryPoint =
                "_ZN24UProceduralMeshComponent17CreateMeshSectionEiRK6TArrayI7FVector22TSizedDefaultAllocatorILi32EEERKS0_IiS3_ES6_RKS0_I9FVector2DS3_ESD_SD_SD_SD_SD_SD_SD_RKS0_I6FColorS3_ERKS0_I16FProcMeshTangentS3_Eb",
                CallingConvention = CallingConvention.Cdecl)]
            static extern void NativeCreateMeshSection(IntPtr self, int sectionIndex,
                ref Array16 vertices, ref Array16 triangles, ref Array16 normals,
                ref Array16 uv0, ref Array16 uv1, ref Array16 uv2, ref Array16 uv3,
                ref Array16 uv4, ref Array16 uv5, ref Array16 uv6, ref Array16 uv7,
                ref Array16 colors, ref Array16 tangents, [MarshalAs(UnmanagedType.I1)] bool createCollision);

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

            static readonly List<string> notes = new List<string>();
            static bool attempted;
            static bool fileLogFailed;
            static object component;
            static object actor;
            static IntPtr componentPtr;
            static IntPtr actorPtr;

            static void Note(string text)
            {
                string line = DateTime.UtcNow.ToString("HH:mm:ss.fff") + " " + text;
                notes.Add(line);
                Flush();
                Log("Peach " + text);
            }

            [System.Diagnostics.Conditional("HANFU_DIAGNOSTICS")]
            static void Flush()
            {
                if (fileLogFailed) return;
                try
                {
                    File.WriteAllLines(ExternalSaved + "NtePeachProbe.txt", notes.ToArray());
                }
                catch (Exception error)
                {
                    fileLogFailed = true;
                    Log("Peach log " + error.GetBaseException().Message);
                }
            }

            static MethodInfo FindMethod(Type type, string name, int count, Type first = null)
            {
                foreach (var method in type.GetMethods(Members))
                {
                    if (method.Name != name || method.IsGenericMethod) continue;
                    var parameters = method.GetParameters();
                    if (parameters.Length != count) continue;
                    if (first != null && parameters[0].ParameterType != first) continue;
                    return method;
                }
                return null;
            }

            static float VectorPart(object vector, string name)
            {
                return Convert.ToSingle(Get(vector, name));
            }

            static string VectorText(object vector)
            {
                return "(" + VectorPart(vector, "X").ToString("F1") + "," +
                       VectorPart(vector, "Y").ToString("F1") + "," +
                       VectorPart(vector, "Z").ToString("F1") + ")";
            }

            public static void TryStart(object mesh, object material)
            {
                if (attempted) return;
                try
                {
                    var engine = FindAssembly("UnrealEngine");
                    attempted = true;
                    notes.Clear();
                    fileLogFailed = false;
                    Note("begin");

                    if (mesh == null || material == null)
                        throw new InvalidOperationException("mesh or material unavailable");
                    if (!(bool)Call(mesh, "IsValid"))
                        throw new InvalidOperationException("mesh invalid");
                    object owner = Call(mesh, "GetOwner");
                    if (owner == null || !(bool)Call(owner, "IsValid"))
                        throw new InvalidOperationException("owner unavailable");
                    Note("mesh=" + Call(mesh, "GetName") + " material=" + Call(material, "GetName") +
                         " owner=" + Call(owner, "GetName"));

                    object meshLoc = Call(mesh, "K2_GetComponentLocation");
                    object meshScale = Call(mesh, "K2_GetComponentScale");
                    object meshAsset = Get(mesh, "SkeletalMesh");
                    if (meshAsset == null || !(bool)Call(meshAsset, "IsValid"))
                        throw new InvalidOperationException("skeletal mesh asset unavailable");
                    object bounds = Call(meshAsset, "GetBounds");
                    object boundOrigin = Get(bounds, "Origin");
                    object boundExtent = Get(bounds, "BoxExtent");
                    object actorLoc = Call(owner, "K2_GetActorLocation");
                    object meshRot = Call(mesh, "K2_GetComponentRotation");
                    float actorZ = VectorPart(actorLoc, "Z");
                    float meshZ = VectorPart(meshLoc, "Z");
                    float meshScaleZ = VectorPart(meshScale, "Z");
                    float topZ = VectorPart(boundOrigin, "Z") + VectorPart(boundExtent, "Z");
                    float extentZ = VectorPart(boundExtent, "Z");
                    float worldTop = meshZ + topZ * meshScaleZ;
                    float targetLocalZ = worldTop - 30f - actorZ;
                    if (float.IsNaN(targetLocalZ) || float.IsInfinity(targetLocalZ) ||
                        extentZ < 30f || extentZ > 300f)
                    {
                        Note("asset bounds outside expected range, fallback to 140");
                        targetLocalZ = 140f;
                    }
                    Note("actorLoc=" + VectorText(actorLoc) + " rot=(" + VectorPart(meshRot, "Pitch").ToString("F1") +
                         "," + VectorPart(meshRot, "Yaw").ToString("F1") + "," + VectorPart(meshRot, "Roll").ToString("F1") +
                         ") meshLoc=" + VectorText(meshLoc) + " meshScale=" + VectorText(meshScale) +
                         " boundOrigin=" + VectorText(boundOrigin) + " boundExtent=" + VectorText(boundExtent));
                    Note("assetTopZ=" + topZ.ToString("F1") + " worldTop=" + worldTop.ToString("F1") +
                         " targetLocalX=-35 targetLocalZ=" + targetLocalZ.ToString("F1"));

#if HANFU_DIAGNOSTICS
                    DumpSkeleton(mesh, owner, engine);
                    DumpBones(mesh);
#endif

                    Type compType = engine.GetType("UnrealEngine.UProceduralMeshComponent", true);
                    object flags = Enum.ToObject(engine.GetType("UnrealEngine.EObjectFlags", true), 0);
                    object comp = null;
                    string via = null;
                    try
                    {
                        var ue = engine.GetType("UnrealEngine.UE", true);
                        MethodInfo newObject = null;
                        foreach (var method in ue.GetMethods(Members))
                            if (method.Name == "NewObject" && method.IsGenericMethodDefinition &&
                                method.GetParameters().Length == 3) { newObject = method; break; }
                        if (newObject == null) throw new MissingMethodException("UnrealEngine.UE", "NewObject");
                        via = "UE.NewObject";
                        comp = newObject.MakeGenericMethod(compType).Invoke(null, new object[] { owner, null, flags });
                    }
                    catch (Exception error)
                    {
                        Note("UE.NewObject failed: " + error.GetBaseException().Message);
                        ConstructorInfo constructor = null;
                        foreach (var item in compType.GetConstructors(Members))
                            if (item.GetParameters().Length == 3) { constructor = item; break; }
                        if (constructor == null) throw new MissingMethodException(compType.FullName, ".ctor");
                        via = "constructor";
                        comp = constructor.Invoke(new object[] { owner, "NtePeachProbeMesh", flags });
                    }
                    if (comp == null || !(bool)Call(comp, "IsValid"))
                        throw new InvalidOperationException("component allocation failed");
                    component = comp;
                    actor = owner;
                    componentPtr = (IntPtr)Call(comp, "GetNativePtr_Unchecked");
                    actorPtr = (IntPtr)Call(owner, "GetNativePtr_Unchecked");
                    Note("created via " + via + " comp=0x" + componentPtr.ToInt64().ToString("X") +
                         " actor=0x" + actorPtr.ToInt64().ToString("X"));

                    IntPtr nativeClass = ProcMeshStaticClass();
                    if (nativeClass == IntPtr.Zero) throw new InvalidOperationException("native class unavailable");
                    NativeAddInstance(actorPtr, componentPtr);
                    NativeRegister(componentPtr);
                    Note("registered native class=0x" + nativeClass.ToInt64().ToString("X"));

                    var attach = FindMethod(comp.GetType(), "K2_AttachToComponent", 7);
                    if (attach == null) throw new MissingMethodException(comp.GetType().Name, "K2_AttachToComponent");
                    object root = Get(owner, "RootComponent");
                    if (root == null) root = Call(owner, "K2_GetRootComponent");
                    if (root == null) throw new InvalidOperationException("root component unavailable");
                    object fname = Activator.CreateInstance(engine.GetType("UnrealEngine.FName", true));
                    Type ruleType = engine.GetType("UnrealEngine.EAttachmentRule", true);
                    object snap = Enum.ToObject(ruleType, 2);
                    object attached = attach.Invoke(comp, new object[] { root, fname, snap, snap, snap, false, true });
                    Note("attached=" + attached + " compLoc=" +
                         VectorText(Call(comp, "K2_GetComponentLocation")) + " rootLoc=" +
                         VectorText(Call(root, "K2_GetComponentLocation")));
                    if (!(bool)attached) throw new InvalidOperationException("attach failed");

                    var setMaterial = FindMethod(comp.GetType(), "SetMaterial", 2, typeof(int));
                    if (setMaterial == null) throw new MissingMethodException(comp.GetType().Name, "SetMaterial");
                    setMaterial.Invoke(comp, new object[] { 0, material });
                    Note("material assigned");

                    float[] vertices, normals, uvs;
                    int[] triangles;
                    LoadMoon(-35f, 0f, targetLocalZ, out vertices, out normals, out uvs, out triangles);
                    Note("geometry vertices=" + (vertices.Length / 3) + " triangles=" + (triangles.Length / 3));
                    CreateSection(vertices, normals, uvs, triangles);
                    Note("section call returned");
                    object sections = Call(comp, "GetNumSections");
                    Note("sections=" + sections);
                    setMaterial.Invoke(comp, new object[] { 0, material });
                    Call(comp, "SetVisibility", true, true);
                    Note("done");
                }
                catch (Exception error)
                {
                    Note("failed: " + error.GetBaseException());
                }
            }

            public static void Sync(object mesh, object material)
            {
                if (!attempted) TryStart(mesh, material);
            }

            static void DumpBones(object mesh)
            {
                try
                {
                    int count = (int)Call(mesh, "GetNumBones");
                    Note("bones=" + count);
                    int logged = 0;
                    for (int i = 0; i < count && i < 512; i++)
                    {
                        object name = Call(mesh, "GetBoneName", i);
                        string text = name == null ? "" : name.ToString();
                        if (text.IndexOf("chest", StringComparison.OrdinalIgnoreCase) >= 0 ||
                            text.IndexOf("spine", StringComparison.OrdinalIgnoreCase) >= 0 ||
                            text.IndexOf("head", StringComparison.OrdinalIgnoreCase) >= 0 ||
                            text.IndexOf("neck", StringComparison.OrdinalIgnoreCase) >= 0 ||
                            text.IndexOf("hip", StringComparison.OrdinalIgnoreCase) >= 0 ||
                            text.IndexOf("root", StringComparison.OrdinalIgnoreCase) >= 0)
                        {
                            Note("bone[" + i + "]=" + text);
                            logged++;
                            if (logged >= 32) break;
                        }
                    }
                }
                catch (Exception error)
                {
                    Note("bone query failed: " + error.GetBaseException().Message);
                }
            }

            static void DumpSkeleton(object mesh, object owner, Assembly engine)
            {
                try
                {
                    if (!File.Exists(ExternalSaved + "NtePeachBones.enable")) return;
                    int count = (int)Call(mesh, "GetNumBones");
                    object componentSpace = Enum.Parse(
                        engine.GetType("UnrealEngine.ERelativeTransformSpace", true), "RTS_Component");
                    object actorLoc = Call(owner, "K2_GetActorLocation");
                    object meshLoc = Call(mesh, "K2_GetComponentLocation");
                    var text = new StringBuilder();
                    text.AppendLine("actorLoc\t" + VectorText(actorLoc));
                    text.AppendLine("meshLoc\t" + VectorText(meshLoc));
                    text.AppendLine("index\tname\ttx\tty\ttz\tqx\tqy\tqz\tqw");
                    for (int i = 0; i < count; i++)
                    {
                        object fname = Call(mesh, "GetBoneName", i);
                        object transform = Call(mesh, "GetSocketTransform", fname, componentSpace);
                        object translation = Get(transform, "Translation");
                        object rotation = Get(transform, "Rotation");
                        text.Append(i).Append('\t').Append(fname.ToString()).Append('\t')
                            .Append(Convert.ToSingle(Get(translation, "X")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(translation, "Y")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(translation, "Z")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(rotation, "X")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(rotation, "Y")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(rotation, "Z")).ToString("R")).Append('\t')
                            .Append(Convert.ToSingle(Get(rotation, "W")).ToString("R")).AppendLine();
                    }
                    File.WriteAllText(ExternalSaved + "NtePeachBones.txt", text.ToString());
                    Note("skeleton dump written=" + count);
                    DumpReferencePose(mesh, asset: Get(mesh, "SkeletalMesh"), count: count);
                    DumpMaterials(mesh);
                }
                catch (Exception error)
                {
                    Note("skeleton dump failed: " + error.GetBaseException());
                }
            }

            static void DumpReferencePose(object mesh, object asset, int count)
            {
                try
                {
                    if (asset == null || !(bool)Call(asset, "IsValid"))
                        throw new InvalidOperationException("skeletal mesh asset unavailable");
                    string assetName = Call(asset, "GetName") == null ? "" : Call(asset, "GetName").ToString();
                    if (assetName != "R2T1YounuoMd10011")
                    {
                        Note("refpose skipped asset=" + assetName);
                        return;
                    }
                    IntPtr assetPtr = (IntPtr)Call(asset, "GetNativePtr_Unchecked");
                    if (assetPtr == IntPtr.Zero) throw new InvalidOperationException("asset pointer unavailable");
                    var text = new StringBuilder();
                    text.AppendLine("asset\t" + assetName);
                    text.AppendLine("index\tname\tm00\tm01\tm02\tm03\tm10\tm11\tm12\tm13\tm20\tm21\tm22\tm23\tm30\tm31\tm32\tm33");
                    for (int i = 0; i < count; i++)
                    {
                        float[] matrix = RefPoseReader.Read(assetPtr, i, count);
                        for (int j = 0; j < matrix.Length; j++)
                        {
                            if (float.IsNaN(matrix[j]) || float.IsInfinity(matrix[j]))
                                throw new InvalidOperationException("non-finite reference matrix at bone " + i);
                        }
                        object name = Call(mesh, "GetBoneName", i);
                        text.Append(i).Append('\t').Append(name == null ? "" : name.ToString());
                        for (int j = 0; j < matrix.Length; j++)
                            text.Append('\t').Append(matrix[j].ToString("R"));
                        text.AppendLine();
                    }
                    File.WriteAllText(ExternalSaved + "NtePeachRefPose.txt", text.ToString());
                    Note("refpose dump written=" + count + " assetPtr=0x" +
                         assetPtr.ToInt64().ToString("X") + " offset=0x578");
                }
                catch (Exception error)
                {
                    Note("refpose dump failed: " + error.GetBaseException());
                }
            }

            static void DumpMaterials(object mesh)
            {
                try
                {
                    int count = (int)Call(mesh, "GetNumMaterials");
                    var text = new StringBuilder();
                    text.AppendLine("index\tname");
                    for (int i = 0; i < count; i++)
                    {
                        object material = Call(mesh, "GetMaterial", i);
                        string name = material == null ? "-" : Call(material, "GetName").ToString();
                        text.Append(i).Append('\t').AppendLine(name);
                    }
                    File.WriteAllText(ExternalSaved + "NtePeachMaterials.txt", text.ToString());
                    Note("materials dump written=" + count);
                }
                catch (Exception error)
                {
                    Note("materials dump failed: " + error.GetBaseException());
                }
            }

            static int ReadInt(byte[] bytes, int offset)
            {
                return bytes[offset] | (bytes[offset + 1] << 8) | (bytes[offset + 2] << 16) |
                       (bytes[offset + 3] << 24);
            }

            static float ReadFloat(byte[] bytes, int offset)
            {
                return BitConverter.ToSingle(bytes, offset);
            }

            static void LoadMoon(float localX, float localY, float localZ,
                out float[] vertices, out float[] normals, out float[] uvs, out int[] triangles)
            {
                string path = ExternalSaved + MoonFile;
                byte[] bytes;
                try { bytes = File.ReadAllBytes(path); }
                catch (Exception error)
                {
                    throw new InvalidOperationException("moon data unavailable at " + path + ": " +
                                                        error.GetBaseException().Message);
                }
                if (bytes.Length < 16 || bytes[0] != 'P' || bytes[1] != 'M' || bytes[2] != 'N' ||
                    bytes[3] != '1')
                    throw new InvalidOperationException("moon data header invalid size=" + bytes.Length);
                int count = ReadInt(bytes, 4);
                int indexCount = ReadInt(bytes, 8);
                if (count <= 0 || count > 200000 || indexCount <= 0 || indexCount % 3 != 0)
                    throw new InvalidOperationException("moon data counts invalid");
                int expected = 16 + count * 12 + count * 12 + count * 4 + indexCount * 4;
                if (bytes.Length != expected)
                    throw new InvalidOperationException("moon data length invalid got=" + bytes.Length +
                                                        " expected=" + expected);
                int posBase = 16;
                int normalBase = posBase + count * 12;
                int colorBase = normalBase + count * 12;
                int indexBase = colorBase + count * 4;

                float minX = float.MaxValue, minY = float.MaxValue, minZ = float.MaxValue;
                float maxX = float.MinValue, maxY = float.MinValue, maxZ = float.MinValue;
                for (int i = 0; i < count; i++)
                {
                    float px = ReadFloat(bytes, posBase + i * 12);
                    float py = ReadFloat(bytes, posBase + i * 12 + 4);
                    float pz = ReadFloat(bytes, posBase + i * 12 + 8);
                    if (float.IsNaN(px) || float.IsNaN(py) || float.IsNaN(pz) ||
                        float.IsInfinity(px) || float.IsInfinity(py) || float.IsInfinity(pz))
                        throw new InvalidOperationException("moon data contains non-finite position");
                    if (px < minX) minX = px;
                    if (px > maxX) maxX = px;
                    if (py < minY) minY = py;
                    if (py > maxY) maxY = py;
                    if (pz < minZ) minZ = pz;
                    if (pz > maxZ) maxZ = pz;
                }
                float centerX = (minZ + maxZ) * 0.5f * 100f;
                float centerY = -(minX + maxX) * 0.5f * 100f;
                float centerZ = (minY + maxY) * 0.5f * 100f;
                float rangeX = Math.Max(0.0001f, maxX - minX);
                float rangeY = Math.Max(0.0001f, maxY - minY);

                vertices = new float[count * 3];
                normals = new float[count * 3];
                uvs = new float[count * 2];
                for (int i = 0; i < count; i++)
                {
                    float px = ReadFloat(bytes, posBase + i * 12);
                    float py = ReadFloat(bytes, posBase + i * 12 + 4);
                    float pz = ReadFloat(bytes, posBase + i * 12 + 8);
                    float nx = ReadFloat(bytes, normalBase + i * 12);
                    float ny = ReadFloat(bytes, normalBase + i * 12 + 4);
                    float nz = ReadFloat(bytes, normalBase + i * 12 + 8);
                    vertices[i * 3] = pz * 100f - centerX + localX;
                    vertices[i * 3 + 1] = -px * 100f - centerY + localY;
                    vertices[i * 3 + 2] = py * 100f - centerZ + localZ;
                    normals[i * 3] = nz;
                    normals[i * 3 + 1] = -nx;
                    normals[i * 3 + 2] = ny;
                    uvs[i * 2] = (px - minX) / rangeX;
                    uvs[i * 2 + 1] = (maxY - py) / rangeY;
                }
                triangles = new int[indexCount * 2];
                for (int i = 0; i < indexCount; i++)
                {
                    int index = ReadInt(bytes, indexBase + i * 4);
                    if (index < 0 || index >= count)
                        throw new InvalidOperationException("moon data index invalid");
                    triangles[i] = index;
                }
                for (int i = 0; i < indexCount; i += 3)
                {
                    triangles[indexCount + i] = triangles[i];
                    triangles[indexCount + i + 1] = triangles[i + 2];
                    triangles[indexCount + i + 2] = triangles[i + 1];
                }
                Note("moon data bytes=" + bytes.Length + " gltf bbox=" + minX.ToString("F3") + "," +
                     minY.ToString("F3") + "," + minZ.ToString("F3") + ".." + maxX.ToString("F3") + "," +
                     maxY.ToString("F3") + "," + maxZ.ToString("F3") + " centerUe=(" +
                     centerX.ToString("F1") + "," + centerY.ToString("F1") + "," + centerZ.ToString("F1") + ")");
            }

            static void CreateSection(float[] vertices, float[] normals, float[] uvs, int[] triangles)
            {
                IntPtr pv, pn, pu0, pt;
                Array16 v = MakeFloatArray(vertices, 3, out pv);
                Array16 n = MakeFloatArray(normals, 3, out pn);
                Array16 u0 = MakeFloatArray(uvs, 2, out pu0);
                Array16 t = MakeIndexArray(triangles, out pt);
                Array16 u1 = new Array16();
                Array16 u2 = new Array16();
                Array16 u3 = new Array16();
                Array16 u4 = new Array16();
                Array16 u5 = new Array16();
                Array16 u6 = new Array16();
                Array16 u7 = new Array16();
                Array16 colors = new Array16();
                Array16 tangents = new Array16();
                try
                {
                    Note("calling native CreateMeshSection");
                    NativeCreateMeshSection(componentPtr, 0, ref v, ref t, ref n, ref u0,
                        ref u1, ref u2, ref u3, ref u4, ref u5, ref u6, ref u7,
                        ref colors, ref tangents, false);
                }
                finally
                {
                    if (pv != IntPtr.Zero) Marshal.FreeHGlobal(pv);
                    if (pn != IntPtr.Zero) Marshal.FreeHGlobal(pn);
                    if (pu0 != IntPtr.Zero) Marshal.FreeHGlobal(pu0);
                    if (pt != IntPtr.Zero) Marshal.FreeHGlobal(pt);
                }
            }

            static Array16 MakeFloatArray(float[] values, int components, out IntPtr memory)
            {
                memory = IntPtr.Zero;
                var result = new Array16();
                if (values == null || values.Length == 0) return result;
                memory = Marshal.AllocHGlobal(values.Length * sizeof(float));
                Marshal.Copy(values, 0, memory, values.Length);
                result.Data = memory;
                result.Num = values.Length / components;
                result.Max = result.Num;
                return result;
            }

            static Array16 MakeIndexArray(int[] values, out IntPtr memory)
            {
                memory = IntPtr.Zero;
                var result = new Array16();
                if (values == null || values.Length == 0) return result;
                memory = Marshal.AllocHGlobal(values.Length * sizeof(int));
                Marshal.Copy(values, 0, memory, values.Length);
                result.Data = memory;
                result.Num = values.Length;
                result.Max = values.Length;
                return result;
            }

            public static void Stop()
            {
                if (component == null && componentPtr == IntPtr.Zero) return;
                var oldComponent = component;
                var oldComponentPtr = componentPtr;
                var oldActorPtr = actorPtr;
                component = null;
                actor = null;
                componentPtr = IntPtr.Zero;
                actorPtr = IntPtr.Zero;
                attempted = false;
                try
                {
                    if (oldComponent != null && !(bool)Call(oldComponent, "IsValid"))
                    {
                        Note("component already gone");
                        return;
                    }
                    if (oldActorPtr != IntPtr.Zero && oldComponentPtr != IntPtr.Zero)
                        NativeRemoveInstance(oldActorPtr, oldComponentPtr);
                    if (oldComponentPtr != IntPtr.Zero)
                    {
                        NativeClearAll(oldComponentPtr);
                        NativeDestroy(oldComponentPtr, true);
                    }
                    Note("removed");
                }
                catch (Exception error)
                {
                    Note("stop failed: " + error.GetBaseException());
                }
            }
        }
    }
}
