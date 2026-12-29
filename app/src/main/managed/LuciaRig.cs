using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace NteGfx
{
    // XLR1 stores the author's original WWMI space. A palette slot is NOT
    // an Unreal bone index. Both the palette and curves must be supplied in
    // the original PC order, separately for each instance.
    public sealed class LuciaRig
    {
        public const int Vertices=75859, Slots=331, Channels=256;
        public const uint Signature=0xefd45ce3;
        const string Digest="122b00bdedf80b9ef5063f15fec24ff95a9e76ece21dd6e322e99b2d5c9ea4f9";
        public sealed class Part
        {
            public int Component, First, Count, Brightness, Interpolate;
            public readonly Dictionary<string,string> Maps=new Dictionary<string,string>();
        }
        public readonly Part[] Parts=new Part[6];
        public readonly int[] Sections=new int[8];
        public readonly int[] Indices=new int[281364];
        public readonly float[] Bind=new float[Vertices*3];
        public readonly byte[] Colors, TexCoords, Vectors;
        readonly ushort[] groups=new ushort[Vertices*8];
        readonly byte[] weights;
        readonly float[] inverse=new float[Vertices];
        readonly int[] offsets=new int[Channels], ids=new int[58226];
        readonly float[] delta=new float[58226*6];

        static void Check(bool valid) { if(!valid) throw new InvalidDataException("XLR1"); }
        static string Name(BinaryReader r) {
            int n=r.ReadInt32(); Check(n>0 && n<=256);
            return Encoding.UTF8.GetString(r.ReadBytes(n));
        }
        public static LuciaRig Read(byte[] bytes)
        {
            Check(bytes!=null && bytes.Length==7612795);
            using(var sha=SHA256.Create())
                Check(BitConverter.ToString(sha.ComputeHash(bytes)).Replace("-","").ToLowerInvariant()==Digest);
            using(var r=new BinaryReader(new MemoryStream(bytes,false))) return new LuciaRig(r);
        }
        LuciaRig(BinaryReader r)
        {
            Check(r.ReadUInt32()==0x31524c58 && r.ReadUInt32()==Signature && r.ReadInt32()==264117);
            Check(r.ReadInt32()==Vertices && r.ReadInt32()==Indices.Length && r.ReadInt32()==ids.Length);
            for(int i=0;i<Sections.Length;i++) Sections[i]=r.ReadInt32();
            Check(Sections[7]==Slots && r.ReadInt32()==0);
            int batch=r.ReadInt32(); Check(batch==42716 && r.ReadInt32()==ids.Length);
            int end=0;
            for(int i=0;i<Parts.Length;i++) {
                var p=Parts[i]=new Part();
                p.Component=r.ReadInt32(); p.First=r.ReadInt32(); p.Count=r.ReadInt32();
                Check(p.First==end && p.Count>0 && p.Count%3==0);
                end+=p.Count;
                int n=r.ReadInt32();
                for(int j=0;j<n;j++) p.Maps.Add(Name(r),Name(r));
                p.Brightness=r.ReadInt32(); p.Interpolate=r.ReadInt32();
            }
            Check(end==Indices.Length);
            for(int i=0;i<end;i++) Indices[i]=r.ReadInt32();
            for(int i=0;i<Bind.Length;i++) Bind[i]=r.ReadSingle();
            Vectors=r.ReadBytes(Vertices*8);
            Colors=r.ReadBytes(Vertices*4);
            TexCoords=r.ReadBytes(Vertices*16);
            for(int i=0;i<groups.Length;i++) groups[i]=r.ReadUInt16();
            weights=r.ReadBytes(groups.Length);
            for(int v=0;v<Vertices;v++) {
                int sum=0;
                for(int j=v*8;j<v*8+8;j++) {
                    if(weights[j]!=0) Check(groups[j]<Slots);
                    sum+=weights[j];
                }
                Check(sum>=253 && sum<=257);
                inverse[v]=1f/sum;
            }
            for(int i=0;i<Channels;i++) offsets[i]=r.ReadInt32()+(i<128?0:batch);
            for(int i=0;i<ids.Length;i++) ids[i]=r.ReadInt32();
            for(int i=0;i<delta.Length;i++) delta[i]=r.ReadSingle();
            Check(r.BaseStream.Position==r.BaseStream.Length);
        }

        // A material section gets local indices and a stable source vertex map.
        // Keep all four packed UV sets and the original vertex colors.
        public sealed class Batch {
            public readonly Part Material;
            public readonly int[] Source, Indices;
            public readonly byte[] TexCoords, Colors;
            public readonly float[] Position, Normal, Tangent;
            internal Batch(LuciaRig model,Part part) {
                Material=part;
                var map=new Dictionary<int,int>();
                var vertices=new List<int>();
                Indices=new int[part.Count];
                for(int n=0;n<Indices.Length;n++) {
                    int id=model.Indices[part.First+n],local;
                    Check(id>=0 && id<Vertices);
                    if(!map.TryGetValue(id,out local)) {
                        local=vertices.Count;
                        vertices.Add(id);
                        map.Add(id,local);
                    }
                    Indices[n]=local;
                }
                Source=vertices.ToArray();
                int size=Source.Length;
                Position=new float[size*3]; Normal=new float[size*3]; Tangent=new float[size*3];
                TexCoords=new byte[size*16]; Colors=new byte[size*4];
                for(int n=0;n<size;n++) {
                    Buffer.BlockCopy(model.TexCoords,Source[n]*16,TexCoords,n*16,16);
                    Buffer.BlockCopy(model.Colors,Source[n]*4,Colors,n*4,4);
                }
            }
            internal void Refresh(Pose pose) {
                for(int n=0;n<Source.Length;n++) {
                    int src=Source[n]*3;
                    for(int j=0;j<3;j++) {
                        Position[n*3+j]=pose.Position[src+j];
                        Normal[n*3+j]=pose.Normal[src+j];
                        Tangent[n*3+j]=pose.Tangent[src+j];
                    }
                }
            }
        }
        public enum Scene { World, Character }
        public sealed class Pose
        {
            readonly LuciaRig rig;
            public readonly Scene View;
            // A consumer can submit these arrays only after a successful Update.
            public readonly float[] Position=new float[Vertices*3], Normal=new float[Vertices*3];
            public readonly float[] Tangent=new float[Vertices*3];
            public bool Ready { get; private set; }
            public Pose(LuciaRig model,Scene view) {
                if(model==null) throw new ArgumentNullException("model");
                rig=model; View=view;
            }
            Batch[] batches;
            public Batch[] DrawBatches() {
                if (!Ready) throw new InvalidOperationException("pose not ready");
                if (batches==null) batches=Array.ConvertAll(rig.Parts,p=>new Batch(rig,p));
                foreach(var batch in batches) batch.Refresh(this);
                return batches;
            }
            public void Clear() { Ready=false; }
            static bool Valid(float[] a,int n) {
                if(a==null || a.Length!=n) return false;
                for(int i=0;i<n;i++) if(!(Math.Abs(a[i])<1e7f)) return false;
                return true;
            }
            static float Snorm(byte n) { return Math.Max(-1f,unchecked((sbyte)n)/127f); }
            static void Unit(float[] a,int i,float x,float y,float z) {
                float s=x*x+y*y+z*z;
                float k=s<1e-16f?0f:(float)(1/Math.Sqrt(s));
                a[i]=x*k; a[i+1]=y*k; a[i+2]=z*k;
            }
            // Row-major 3x4 bind-relative skin matrices, then two 128-slot
            // batches. Slot 127 of each batch is the end sentinel.
            public bool Update(uint signature, float[] palette, float[] curves)
            {
                Clear();
                if(signature!=Signature || !Valid(palette,Slots*12) || !Valid(curves,Channels)) return false;
                Array.Copy(rig.Bind,Position,Position.Length);
                for(int v=0;v<Vertices;v++) {
                    for(int j=0;j<3;j++) {
                        Tangent[3*v+j]=Snorm(rig.Vectors[v*8+j]);
                        Normal[3*v+j]=Snorm(rig.Vectors[v*8+4+j]);
                    }
                }
                for(int c=0;c<Channels;c++) {
                    float value=curves[c];
                    if((c&127)==127 || value==0) continue;
                    for(int j=rig.offsets[c];j<rig.offsets[c+1];j++) {
                        int index=rig.ids[j]*3;
                        for(int k=0;k<3;k++) {
                            Position[index+k]+=rig.delta[j*6+k]*value;
                            Normal[index+k]+=rig.delta[j*6+k+3]*value;
                        }
                    }
                }
                for(int v=0;v<Vertices;v++) Skin(v,palette);
                Ready=true;
                return true;
            }
            void Skin(int v,float[] m)
            {
                float a=0,b=0,c=0,d=0,e=0,f=0,g=0,h=0,i=0,j=0,k=0,l=0;
                for(int n=v*8;n<v*8+8;n++) {
                    if(rig.weights[n]==0) continue;
                    float w=rig.weights[n]*rig.inverse[v];
                    int t=rig.groups[n]*12;
                    a+=w*m[t]; b+=w*m[t+1]; c+=w*m[t+2]; d+=w*m[t+3];
                    e+=w*m[t+4]; f+=w*m[t+5]; g+=w*m[t+6]; h+=w*m[t+7];
                    i+=w*m[t+8]; j+=w*m[t+9]; k+=w*m[t+10]; l+=w*m[t+11];
                }
                int p=3*v;
                float x=Position[p],y=Position[p+1],z=Position[p+2];
                Position[p]=a*x+b*y+c*z+d;
                Position[p+1]=e*x+f*y+g*z+h;
                Position[p+2]=i*x+j*y+k*z+l;
                x=Normal[p]; y=Normal[p+1]; z=Normal[p+2];
                // Inverse transpose of the blended linear transform, up to positive scale.
                float u=f*k-g*j,coY=g*i-e*k,coZ=e*j-f*i,det=a*u+b*coY+c*coZ;
                if(Math.Abs(det)<1e-8f)
                    Unit(Normal,p,a*x+b*y+c*z,e*x+f*y+g*z,i*x+j*y+k*z);
                else {
                    float sign=det<0 ? -1f : 1f;
                    Unit(Normal,p,sign*(u*x+coY*y+coZ*z),sign*((c*j-b*k)*x+(a*k-c*i)*y+(b*i-a*j)*z),
                         sign*((b*g-c*f)*x+(c*e-a*g)*y+(a*f-b*e)*z));
                }
                x=Tangent[p]; y=Tangent[p+1]; z=Tangent[p+2];
                float tx=a*x+b*y+c*z,ty=e*x+f*y+g*z,tz=i*x+j*y+k*z;
                float dot=tx*Normal[p]+ty*Normal[p+1]+tz*Normal[p+2];
                Unit(Tangent,p,tx-dot*Normal[p],ty-dot*Normal[p+1],tz-dot*Normal[p+2]);
            }
        }
    }
}
