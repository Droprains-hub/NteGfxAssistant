using System;

namespace NteGfx
{
    // Pure-math port of the PeachGeometry.h/PeachReference.h reference-pose
    // pipeline. The host component faces +Y in PeachBodyProbe, so the garment
    // base frame is yawed by +90 degrees relative to the original +X-host
    // convention used by the C++ prototype.
    public sealed class WeaponTrail
    {
        readonly int offset;
        readonly float[] history=new float[24];
        readonly float[] uv;
        readonly float[] original;
        double last=-1, until;
        public bool Tinted { get; private set; }
        public int Pulses { get; private set; }
        public WeaponTrail(PeachBodyMesh m)
        {
            offset=m.VertexCount-16;
            if (offset<3 || m.GameMaterials || !m.HasUv || m.IndexCount<87)
                throw new ArgumentException("weapon layout");
            uv=m.UVs;
            original=new float[offset];
            for (int i=0;i<m.VertexCount;i++) {
                if (m.AnchorIds[4*i]!=6 || m.Weights[4*i]!=255)
                    throw new ArgumentException("weapon grip");
                if (i<offset) original[i]=uv[2*i+1];
            }
        }
        public void Step(float[] p,float[] pose,double now)
        {
            // Each of the 16 spare vertices starts at the skinned tip.
            int tip=offset*3;
            double dt=now-last;
            float d2=0;
            for(int k=0;k<3;k++) {
                float delta=p[tip+k]-history[k];
                d2+=delta*delta;
            }
            bool reset=last<0 || dt<=0 || dt>.15 || d2>10000;
            if (reset) {
                until=0;
                for(int j=0;j<8;j++) Array.Copy(p,tip,history,3*j,3);
            } else {
                Array.Copy(history,0,history,3,21);
                Array.Copy(p,tip,history,0,3);
                if (d2>dt*dt*160*160) until=now+.18;
            }
            last=now;
            if (Tinted!=(now<until)) {
                Tinted=now<until;
                if (Tinted) Pulses++;
                for(int i=0;i<offset;i++) uv[2*i+1]=original[i]+(Tinted ? .5f : 0f);
            }
            for(int j=0;j<8;j++) for(int k=0;k<3;k++) {
                float v=history[3*j+k];
                float width=Tinted ? .085f*(1f-j/7f) : 0;
                p[tip+j*6+k]=v;
                p[tip+j*6+k+3]=v+(pose[18+k]-v)*width;
            }
        }
    }

    public static class PeachBodyMath
    {
        public static readonly string[] AnchorBones =
        {
            "Bip001", "Bip001Pelvis", "Bip001Spine", "Bip001Spine2",
            "Bip001RUpperArm", "Bip001RForearm", "Bip001RHand",
            "Bip001RThigh", "Bip001RCalf", "Bip001RFoot",
            "Bip001LUpperArm", "Bip001LForearm", "Bip001LHand",
            "Bip001LThigh", "Bip001LCalf", "Bip001LFoot"
        };

        // Match whole names only. Never confuse helpers or twist bones with a joint.
        static string BoneKey(string name) {
            return name.Replace(" ","").Replace("_","").Replace("-","");
        }
        public static int[] ResolveBones(string[] names,bool wings,bool head) {
            var result=new int[AnchorBones.Length];
            var keys=Array.ConvertAll(names,n=>n==null ? "" : BoneKey(n));
            for(int a=0;a<result.Length;a++) {
                result[a]=-1;
                if(wings && !WingAnchor(a)) continue;
                string expected=head && a==0 ? "Bip001Head" : AnchorBones[a];
                int best=0;
                for(int i=0;i<names.Length;i++) {
                    int rank=names[i]==expected ? 2 :
                        String.Equals(keys[i],expected,StringComparison.OrdinalIgnoreCase) ? 1 : 0;
                    if(rank==0 || rank<best) continue;
                    result[a]=rank==best ? -1 : i;
                    best=rank;
                }
                if(result[a]<0) throw new InvalidOperationException((best==0 ? "missing" : "ambiguous")+" anchor "+expected);
            }
            return result;
        }

        static readonly float[] Pivots =
        {
            0f, 0f, 0f, 0f, -0.08f, 0f, 0f, 0.018f, 0f, 0f, 0.26f, 0f,
            -0.18f, 0.419f, 0f, -0.344f, 0.198f, 0.064f, -0.509f, -0.048f, 0.16f,
            -0.083f, -0.089f, 0f, -0.098f, -0.586f, 0.017f, -0.113f, -1.045f, 0f,
            0.18f, 0.419f, 0f, 0.344f, 0.198f, 0.064f, 0.509f, -0.048f, 0.16f,
            0.083f, -0.089f, 0f, 0.098f, -0.586f, 0.017f, 0.113f, -1.045f, 0f
        };

        // Source glTF (left +X, up +Y, front +Z) to UE's old +X-forward
        // convention: target right = -Y, right column of the plugin's
        // FMatrix is -right, so the source X column maps to -Y.
        static readonly float[] M0 =
        {
            0f, 0f, 1f,
            -1f, 0f, 0f,
            0f, 1f, 0f
        };

        internal static void QuatMatrix(float x, float y, float z, float w, float[] m, int o)
        {
            float xx = x * x, yy = y * y, zz = z * z;
            float xy = x * y, xz = x * z, yz = y * z;
            float wx = w * x, wy = w * y, wz = w * z;
            m[o] = 1f - 2f * (yy + zz); m[o + 1] = 2f * (xy - wz); m[o + 2] = 2f * (xz + wy);
            m[o + 3] = 2f * (xy + wz); m[o + 4] = 1f - 2f * (xx + zz); m[o + 5] = 2f * (yz - wx);
            m[o + 6] = 2f * (xz - wy); m[o + 7] = 2f * (yz + wx); m[o + 8] = 1f - 2f * (xx + yy);
        }

        static void Multiply3(float[] a, int ao, float[] b, int bo, float[] r, int ro)
        {
            for (int r0 = 0; r0 < 3; r0++)
            for (int c0 = 0; c0 < 3; c0++)
                r[ro + r0 * 3 + c0] = a[ao + r0 * 3] * b[bo + c0] +
                                      a[ao + r0 * 3 + 1] * b[bo + 3 + c0] +
                                      a[ao + r0 * 3 + 2] * b[bo + 6 + c0];
        }

        public static void BuildBaseMatrix(float yawDegrees, float[] result)
        {
            float a = yawDegrees * (float)(Math.PI / 180.0);
            float c = (float)Math.Cos(a), s = (float)Math.Sin(a);
            // B(yaw) * M0
            float[] b = { c, -s, 0f, s, c, 0f, 0f, 0f, 1f };
            Multiply3(b, 0, M0, 0, result, 0);
        }

        // currentPositions: 16 * XYZ in component space (cm)
        // currentQuats:     16 * XYZW in component space
        // restRotations:    16 * 3x3, the component-space reference rotation
        public static void BuildHosts(float[] currentPositions, float[] currentQuats,
            float[] restRotations, float sizeMultiplier, float yawDegrees,
            float[] linear, float[] translation)
        {
            var baseMatrix = new float[9];
            BuildBaseMatrix(yawDegrees, baseMatrix);
            var current = new float[9];
            var relative = new float[9];
            var lit = new float[9];
            float cm = 100f * sizeMultiplier;
            for (int i = 0; i < 16; i++)
            {
                int ro = i * 9;
                QuatMatrix(currentQuats[i * 4], currentQuats[i * 4 + 1],
                    currentQuats[i * 4 + 2], currentQuats[i * 4 + 3], current, 0);
                // relative = current * transpose(rest)
                for (int r = 0; r < 3; r++)
                for (int c = 0; c < 3; c++)
                    relative[r * 3 + c] = current[r * 3] * restRotations[ro + c * 3] +
                                          current[r * 3 + 1] * restRotations[ro + c * 3 + 1] +
                                          current[r * 3 + 2] * restRotations[ro + c * 3 + 2];
                Multiply3(relative, 0, baseMatrix, 0, lit, 0);
                int lo = i * 9, to = i * 3;
                for (int k = 0; k < 9; k++) linear[lo + k] = lit[k] * cm;
                float px = Pivots[i * 3], py = Pivots[i * 3 + 1], pz = Pivots[i * 3 + 2];
                translation[to] = currentPositions[i * 3] -
                    (linear[lo] * px + linear[lo + 1] * py + linear[lo + 2] * pz);
                translation[to + 1] = currentPositions[i * 3 + 1] -
                    (linear[lo + 3] * px + linear[lo + 4] * py + linear[lo + 5] * pz);
                translation[to + 2] = currentPositions[i * 3 + 2] -
                    (linear[lo + 6] * px + linear[lo + 7] * py + linear[lo + 8] * pz);
            }
        }

        // Alternate rig solver. Fit a torso frame, then swing the rest limbs to
        // the live bone segments. Socket positions cannot recover axial twist.
        struct V
        {
            public float X,Y,Z;
            public V(float x,float y,float z) { X=x; Y=y; Z=z; }
            public static V At(float[] a,int i) { return new V(a[3*i],a[3*i+1],a[3*i+2]); }
            public static V operator +(V a,V b) { return new V(a.X+b.X,a.Y+b.Y,a.Z+b.Z); }
            public static V operator -(V a,V b) { return new V(a.X-b.X,a.Y-b.Y,a.Z-b.Z); }
            public static V operator *(V a,float s) { return new V(a.X*s,a.Y*s,a.Z*s); }
            public float Dot(V b) { return X*b.X+Y*b.Y+Z*b.Z; }
            public V Cross(V b) { return new V(Y*b.Z-Z*b.Y,Z*b.X-X*b.Z,X*b.Y-Y*b.X); }
            public float Length { get { return (float)Math.Sqrt(Dot(this)); } }
            public V Unit() {
                float l=Length;
                if (!(l>0.0001f && l<1000)) throw new InvalidOperationException("invalid bone segment");
                return this*(1f/l);
            }
            public void Put(float[] a,int i,int step) { a[i]=X; a[i+step]=Y; a[i+step*2]=Z; }
        }

        static V Swing(V point,V axis,float cosine,V fallback)
        {
            if (cosine<-.9999f) return fallback*(2f*point.Dot(fallback))-point;
            return point+axis.Cross(point)+axis.Cross(axis.Cross(point))*(1f/(1f+cosine));
        }

        static float LegLength(float[] p,int i)
        {
            return (V.At(p,i)-V.At(p,i+1)).Length+(V.At(p,i+1)-V.At(p,i+2)).Length;
        }

        // The importer shares a reference frame with the Iuno converter.
        // Correct the handedness once per fresh Sea mesh, before pinning.
        public const int SeaVertices=18844, SeaIndices=80178;
        public static void OrientSea(PeachBodyMesh body,bool withWings=false) {
            if (body.GameMaterials || !body.HasUv || body.VertexCount!=SeaVertices+(withWings ? 20548 : 0) ||
                body.IndexCount!=SeaIndices+(withWings ? 70152 : 0))
                throw new ArgumentException("sea layout");
            for(int i=0;i<body.IndexCount;i++)
                if ((i<SeaIndices)!=(body.Indices[i]<SeaVertices)) throw new ArgumentException("sea part indices");
            for(int i=0;i<SeaVertices;i++) {
                body.Positions[3*i]*=-1f;
                body.Normals[3*i]*=-1f;
                for(int j=4*i;j<4*i+4;j++) {
                    int anchor=body.AnchorIds[j];
                    if(anchor>=4) body.AnchorIds[j]=(byte)(anchor<10 ? anchor+6 : anchor-6);
                }
            }
            for(int i=0;i<SeaIndices;i+=3) {
                int tmp=body.Indices[i+1];
                body.Indices[i+1]=body.Indices[i+2];
                body.Indices[i+2]=tmp;
            }
        }

        // Slot zero carries the hood and veil in this profile. The biped head
        // uses local Z for left, X for up and negative Y for forward.
        public static void FitSeaHead(float[] pose,float[] q,float[] linear,float[] translation) {
            float norm=q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3];
            if (!(norm>.95f && norm<1.05f)) throw new InvalidOperationException("invalid head pose");
            QuatMatrix(q[0],q[1],q[2],q[3],linear,0);
            for (int a=0;a<3;a++) {
                int i=a*3;
                float x=linear[i], y=linear[i+1], z=linear[i+2];
                linear[i]=z; linear[i+1]=x; linear[i+2]=-y;
                translation[a]=pose[a];
            }
        }

        public static bool WingAnchor(int i) { return i==1 || i==3 || i==4 || i==10; }

        // Rigid upper-back frame. Derive scale from the trunk, independent of leg
        // length, hand poses and weapon animations. Slot 3 owns every wing vertex.
        public static void FitWings(float[] pose,float[] linear,float[] translation)
        {
            V chest=V.At(pose,3), spine=chest-V.At(pose,1);
            V shoulders=V.At(pose,10)-V.At(pose,4);
            if (!(chest.Length<1000f && spine.Length>8f && spine.Length<65f &&
                  shoulders.Length>5f && shoulders.Length<85f))
                throw new InvalidOperationException("invalid wing pose");
            V y=spine.Unit(), z=y.Cross(shoulders).Unit(), x=z.Cross(y).Unit();
            float scale=Math.Max(52f,Math.Min(92f,spine.Length/.34f));
            (x*scale).Put(linear,27,3);
            (y*scale).Put(linear,28,3);
            (z*scale).Put(linear,29,3);
            (chest-y*(scale*.26f)-z*(scale*.035f)).Put(translation,9,1);
        }

        // The frost preset uses a head anchor and a gravity pass for its open sleeves.
        public sealed class FrostMotion
        {
            readonly int[] cloth, ornaments;
            readonly float[] headBasis=new float[9],headPos=new float[3];
            V lastKnot,lag;
            void Headwear(PeachBodyMesh b,float[] dst,float[] normals,float dt,float k) {
                if(ornaments.Length==0)return;
                V x=Column(headBasis,0), y=Column(headBasis,1), z=Column(headBasis,2);
                V origin=V.At(headPos,0),knot=origin+y*(.197f*k)-z*(.093f*k);
                V delta=lastKnot-knot;
                lastKnot=knot;
                if(dt<=0 || dt>.15f || delta.Length>.21f*k) lag=new V();
                else {
                    lag=(lag+delta*.58f)*(float)Math.Exp(-12*dt);
                    if(lag.Length>.041f*k)lag=lag.Unit()*(.041f*k);
                }
                foreach(int i in ornaments) {
                    V r=V.At(b.Positions,i);
                    int tag=b.AnchorIds[4*i+3];
                    float w=tag==11||tag==12 ? Smooth((.725f-r.Y)/.21f) :
                        tag==13 ? .22f*Smooth((.587f-r.Y)/.08f) : 0;
                    (origin+(x*r.X+y*(r.Y-.54f)+z*r.Z)*k+lag*w).Put(dst,3*i,1);
                    if(normals!=null) {
                        V n=V.At(b.Normals,i);
                        (x*n.X+y*n.Y+z*n.Z).Put(normals,3*i,1);
                    }
                }
            }
            readonly int[] fold;
            readonly V[] correction;
            readonly V[] seam=new V[512], rest=new V[512];
            public readonly float[] Joints=new float[31*3];
            public bool HasNeck, HasDigits;
            public bool HandsMapped { get { return hands.Length>0; } }
            readonly int[] hands;
            readonly V[] ring=new V[16], palms=new V[6], axes=new V[30];
            readonly float[] basis=new float[9];
            double previous;
            // Twelve radial strips share a periodic seam. Two more strips carry
            // the sleeve hems. All motion is in component-space centimetres.
            const int Strips=14, Rows=7;
            readonly V[] shift=new V[Strips*Rows],velocity=new V[Strips*Rows],bend=new V[Strips*Rows];
            readonly V[] anchor=new V[Strips],radial=new V[12];
            readonly FabricPoint[] fabric;
            double air;
            struct FabricPoint {
                public int a,b;
                public float x,y,w;
                public FabricPoint(int strip,int next,float across,float u) {
                    float h=Clamp(u)*(Rows-1);
                    int r=Math.Min((int)h,Rows-2);
                    a=strip*Rows+r;b=next*Rows+r;x=across;y=h-r;
                    w=Smooth(u*2.35f);
                }
                public V Sample(V[] values) {
                    V v=values[a]+(values[a+1]-values[a])*y;
                    if(a==b) return v;
                    return v+(values[b]+(values[b+1]-values[b])*y-v)*x;
                }
            }
            void Sway(float dt,float k,V hip,V right,V front,V up,V ra,V la,float sit) {
                bool reset=dt<=0 || dt>.15f || previous==0;
                if(reset) dt=0;
                air+=dt;
                int steps=Math.Max(1,(int)Math.Ceiling(dt*90f));
                float h=dt/steps;
                for(int i=0;i<Strips;i++) {
                    bool sleeve=i>=12;
                    V r=radial[i%12];
                    V normal=right*r.X+front*r.Y;
                    V origin;
                    if(sleeve) origin=seam[(i-12)*256+182];
                    else {
                        V step=ra*(.5f-.5f*r.X)+la*(.5f+.5f*r.X);
                        origin=hip+normal*(.27f*k)-up*(.33f*k)+step*.23f;
                    }
                    V delta=anchor[i]-origin;
                    anchor[i]=origin;
                    bool jump=reset || delta.Dot(delta)>.19f*k*k;
                    for(int j=1;j<Rows;j++) {
                        int id=i*Rows+j;
                        float u=j/(Rows-1f);
                        float omega=(sleeve?23f:20f)-10f*u;
                        V offset=shift[id],speed=velocity[id];
                        if(jump) offset=speed=new V();
                        else {
                            V drift=delta*((sleeve?.78f:.70f)*u/steps);
                            for(int z=0;z<steps;z++) {
                                offset=offset+drift;
                                speed=speed+((shift[id-1]*.26f-offset)*(omega*omega)-speed*(1.47f*omega))*h;
                                offset=offset+speed*h;
                            }
                            float limit=k*(sleeve?.126f:.108f)*u;
                            if(offset.Dot(offset)>limit*limit) {
                                offset=offset.Unit()*limit;
                                speed=speed*.55f;
                            }
                        }
                        shift[id]=offset;velocity[id]=speed;
                        double phase=air*2.65-2.1*u+1.04719755*i;
                        float flutter=(float)(.008*Math.Sin(phase)+.004*Math.Sin(air*4.3-3.8*u+.5236*i));
                        V wave=sleeve ? front*(flutter*1.22f)+right*(flutter*.48f) : normal*flutter+right*(float)(.011*Math.Sin(air*1.9-2.1*u));
                        V drape=offset+wave*(u*u*k);
                        drape.Z=offset.Z*.26f+(drape.X*drape.X+drape.Y*drape.Y)*(.65f/k);
                        bend[id]=drape*(1-.72f*sit);
                    }
                }
            }
            static float Clamp(float t) { return Math.Max(0f,Math.Min(1f,t)); }
            static float Smooth(float t) { t=Clamp(t);return t*t*(3f-2f*t); }
            static V Column(float[] a,int i) { return new V(a[i],a[i+3],a[i+6]); }
            static V Map(V v,int bone,float[] l,float[] t) {
                int i=9*bone;
                return Column(l,i)*v.X+Column(l,i+1)*v.Y+Column(l,i+2)*v.Z+V.At(t,bone);
            }
            // Reset inertial state on re-entry, preserving only the precomputed fabric layout.
            public void ResetForSwitch() {
                previous=air=0;
                lastKnot=lag=new V();
                Array.Clear(velocity,0,velocity.Length);
                Array.Clear(shift,0,shift.Length);
                Array.Clear(bend,0,bend.Length);
                Array.Clear(anchor,0,anchor.Length);
                Array.Clear(Joints,0,Joints.Length);
                HasNeck=HasDigits=false;
            }
            public FrostMotion(PeachBodyMesh b)
            {
                var list=new System.Collections.Generic.List<int>();
                var decor=new System.Collections.Generic.List<int>();
                var fingers=new System.Collections.Generic.List<int>();
                for(int j=0;j<16;j++) {
                    double a=j*Math.PI*2/15;
                    ring[j]=new V((float)Math.Cos(a),(float)Math.Sin(a),0);
                }
                // Neighbouring trim and cloth share the same collision displacement.
                // Build the fold lookup once in bind space, never in the update loop.
                var cells=new System.Collections.Generic.Dictionary<long,int>();
                fold=new int[b.VertexCount];
                correction=new V[b.VertexCount];
                fabric=new FabricPoint[b.VertexCount];
                for(int j=0;j<12;j++) {
                    double a=j*Math.PI/6;
                    radial[j]=new V((float)Math.Sin(a),(float)Math.Cos(a),0);
                }
                for(int i=0;i<b.VertexCount;i++) {
                    int kind=b.AnchorIds[4*i+3];
                    if(kind>=10 && kind<=14 && b.AnchorIds[4*i]==0 && b.Weights[4*i]==255) decor.Add(i);
                    if(kind>=4 && b.Weights[4*i]==255 && (b.AnchorIds[4*i]==6 || b.AnchorIds[4*i]==12))
                        fingers.Add(i);
                    if (kind<1 || kind>3 || b.Weights[4*i+3]!=0) continue;
                    if (kind==1) {
                        V point=V.At(b.Positions,i);
                        if (point.Y>-.045f) continue;
                        long key=((long)Math.Floor(point.X*52)+100)*1000000L+
                            ((long)Math.Floor(point.Y*52)+100)*1000L+(long)Math.Floor(point.Z*52);
                        int leader;
                        if(!cells.TryGetValue(key,out leader)) cells[key]=leader=i;
                        fold[i]=leader;
                        float angle=(float)(Math.Atan2(point.X,point.Z*1.18)*6/Math.PI);
                        if(angle<0)angle+=12;
                        int strip=(int)angle%12;
                        fabric[i]=new FabricPoint(strip,(strip+1)%12,angle-(int)angle,(-point.Y-.05f)*1.04f);
                    }
                    list.Add(i);
                }
                cloth=list.ToArray(); ornaments=decor.ToArray();
                hands=fingers.ToArray();
                for(int j=0;j<512;j++) {
                    float s=j<256 ? -1 : 1;
                    double u=.26+.538*(j%256)/255.0, a=.66*Math.PI*2;
                    double q=.104+.778*u;
                    double r=.073-.021*u+.006*Math.Cos(7*a+3*u)+.013*Math.Sin(2.5*Math.PI*u);
                    rest[j]=new V((float)(s*(.164+.346*q+.82*r*Math.Cos(a))),
                        (float)(.398-.45*q+.57*r*Math.Cos(a)),(float)(.079*q+.081*q*q+r*Math.Sin(a)));
                }
                foreach(int i in cloth) {
                    int side=b.AnchorIds[i*4+3]-2;
                    if(side<0)continue;
                    int h=256*side+b.Weights[i*4+1];
                    float u=-(V.At(b.Positions,i)-rest[h]).Y/(.684f-.251f*(h%256)/255f);
                    fabric[i]=new FabricPoint(12+side,12+side,0,u);
                }
            }
            // Express the glove and shoe bases in the animated hand/foot frames.
            void Endpoint(int i,float[] q,float[] p,float[] l,float[] t,float scale)
            {
                int a=i*4;
                QuatMatrix(q[a],q[a+1],q[a+2],q[a+3],basis,0);
                V f=Column(basis,0),n=Column(basis,1),b=Column(basis,2);
                V x,y,z;
                if(i==6 || i==12) {
                    float side=i==6 ? -1 : 1;
                    x=f*(.66f*side)+b*.7513f;
                    y=f*(-.7513f)+b*(.66f*side);
                    z=n;
                } else {
                    x=b*(-1f); y=f*(-1f); z=n*(-1f);
                }
                x=x*scale;y=y*scale;z=z*scale;
                x.Put(l,i*9,3);y.Put(l,i*9+1,3);z.Put(l,i*9+2,3);
                V pivot=V.At(Pivots,i);
                (V.At(p,i)-x*pivot.X-y*pivot.Y-z*pivot.Z).Put(t,3*i,1);
            }
            public void Fit(float[] p,float[] q,float[] l,float[] t)
            {
                float k=Column(l,27).Length;
                V up=Column(l,28)*(1f/k),x=Column(l,27)*(1f/k),f=Column(l,29)*(1f/k);
                V head=V.At(p,0),neck=V.At(Joints,0),shoulders=V.At(p,10)-V.At(p,4);
                float len=(head-neck).Length/k;
                if(!HasNeck || !(len>.025f && len<.20f)) neck=head-up*(.096f*k);
                // Drive the collar from the neck socket, not the leg length.
                // The clavicles can roll relative to the lower spine.
                V axis=(head-neck).Unit();
                V root=neck+axis*(.024f*k);
                float width=.83f+.12f*Smooth((shoulders.Length/k-.23f)/.12f);
                V center=(V.At(p,4)+V.At(p,10))*.5f;
                V tilt=(center-root)+up*((root-center).Dot(up));
                V y=up*(.97f*k)-tilt*.85f;
                SetFrame(l,t,3,x*(k*width),y,f*(.89f*k),root-y*.465f);
                V neckY=(head-root+axis*(.032f*k))*(1f/.107f);
                SetFrame(l,t,0,x*(width*k),neckY,f*(.89f*k),root-neckY*.465f);
                if(ornaments.Length>0) FitSeaHead(p,q,headBasis,headPos);
                Endpoint(6,q,p,l,t,k);Endpoint(12,q,p,l,t,k);
                Endpoint(9,q,p,l,t,k);Endpoint(15,q,p,l,t,k);
            }
            static void SetFrame(float[] l,float[] t,int j,V x,V y,V z,V start) {
                x.Put(l,j*9,3);y.Put(l,j*9+1,3);z.Put(l,j*9+2,3);
                start.Put(t,j*3,1);
            }
            static V SafeUnit(V v,V fallback) {
                float n=v.Dot(v);
                return n>.00001f && n<100000 ? v*(1f/(float)Math.Sqrt(n)) : fallback;
            }
            void FitHands(PeachBodyMesh b,float[] p,float[] dst,float k) {
                for(int s=0;s<2;s++) {
                    V wrist=V.At(p,6+s*6),index=V.At(Joints,4+s*15),little=V.At(Joints,13+s*15);
                    V span=index-little,reach=(index+little)*.5f-wrist;
                    if(!(span.Length>1 && span.Length<10 && reach.Length>2 && reach.Length<15)) return;
                    V cross=SafeUnit(span,new V(1,0,0));
                    V normal=SafeUnit(reach.Cross(cross),new V(0,0,1));
                    palms[3*s]=reach;palms[3*s+1]=cross;palms[3*s+2]=normal;
                    for(int j=0;j<5;j++) {
                        int z=15*s+3*j;
                        V a=V.At(Joints,z+1),m=V.At(Joints,z+2),e=V.At(Joints,z+3);
                        if(!((a-wrist).Length<15 && (e-wrist).Length<21)) return;
                        V tangent=SafeUnit(e-a,SafeUnit(reach,cross));
                        axes[z]=SafeUnit(normal.Cross(tangent),cross);
                        axes[z+1]=SafeUnit(tangent.Cross(axes[z]),normal);
                        axes[z+2]=SafeUnit(e-m,tangent);
                    }
                }
                foreach(int i in hands) {
                    int o=i*4,tag=b.AnchorIds[o+3];
                    int side=tag>=14?tag-14:(tag-4)/5;
                    int digit=(tag-4)%5;
                    V uv=ring[b.AnchorIds[o+1]];
                    int row=b.AnchorIds[o+2];
                    V v;
                    if(tag>=14) {
                        float u=1f-row/15f;
                        float taper=1f-.21f*(1-u)-.16f*Smooth((u-.78f)*5);
                        v=V.At(p,6+side*6)+palms[side*3]*(1.08f*u-.035f)+
                            (palms[side*3+1]*(uv.X*.044f)+palms[side*3+2]*(uv.Y*.019f))*(k*taper);
                    } else {
                        int z=15*side+3*digit;
                        V a=V.At(Joints,z+1),m=V.At(Joints,z+2),e=V.At(Joints,z+3);
                        float u=row/11f;
                        V tip=e+axes[z+2]*(k*(digit==4?.014f:.019f));
                        float taper=1f-.24f*u;
                        if(row>11) {
                            float r=(row-11)*.25f;
                            v=tip+axes[z+2]*(r*.005f*k);
                            taper*=1-r*r;
                        } else if(u<.43f) v=a+(m-a)*(u/.43f);
                        else if(u<.75f) v=m+(e-m)*((u-.43f)/.32f);
                        else v=e+(tip-e)*((u-.75f)*4f);
                        if(digit==0) taper*=1-Smooth((u-.85f)/.15f);
                        v=v+(axes[z]*uv.X+axes[z+1]*uv.Y)*(k*taper*(digit==0?.0105f:.0089f));
                    }
                    v.Put(dst,i*3,1);
                }
            }
            static V Push(V p,V a,V ab,float inv,float radius,V fallback)
            {
                float dx=p.X-a.X,dy=p.Y-a.Y,dz=p.Z-a.Z;
                float u=(dx*ab.X+dy*ab.Y+dz*ab.Z)*inv;
                u=u<0?0:u>1?1:u;
                dx-=ab.X*u;dy-=ab.Y*u;dz-=ab.Z*u;
                float d2=dx*dx+dy*dy+dz*dz;
                if(d2>=radius*radius)return p;
                V d=new V(dx,dy,dz);
                // Bias a near-centre contact towards the original side of the panel.
                // A raw nearest-point normal flips when the shin crosses the centre.
                float distance=(float)Math.Sqrt(d2);
                float inwards=d.Dot(fallback);
                V normal=d+fallback*(Math.Max(0,-inwards)+.35f*radius);
                return p+normal*((radius-distance)/Math.Max(.0001f,normal.Length));
            }
            struct LegProfile {
                readonly float knee,ankle,bend,step,height;
                public LegProfile(V thigh,V calf,V up,V f,float k) {
                    height=Math.Max(.26f,-thigh.Dot(up)/k);
                    knee=1/height;
                    ankle=1/Math.Max(.28f,-calf.Dot(up)/k);
                    bend=thigh.Dot(f);
                    step=calf.Dot(f);
                }
                public float Depth(float d) {
                    float t=d*knee;
                    return bend*Clamp(t)+step*Clamp((d-height)*ankle);
                }
            }
            public void Drape(PeachBodyMesh b,float[] p,float[] l,float[] t,float[] dst,double now,float[] normals=null)
            {
                float k=Column(l,9).Length;
                if(HasDigits) FitHands(b,p,dst,k);
                V right=Column(l,27).Unit(),front=Column(l,29).Unit();
                V down=new V(0,0,-1);
                float dt=previous==0?0:(float)(now-previous);
                previous=now;
                Headwear(b,dst,normals,dt,k);
                for(int side=0;side<2;side++) {
                    int joint=4+side*6;
                    for(int j=0;j<256;j++) {
                        int h=side*256+j;
                        V r=rest[h];
                        float weight=Smooth(((Math.Abs(r.X)-.186f)*.99f+(.416f-r.Y)*1.36f-.29f)/.32f);
                        seam[h]=Map(r,joint,l,t)*(1-weight)+Map(r,joint+1,l,t)*weight;
                    }
                }
                V r0=V.At(p,7),r1=V.At(p,8),r2=V.At(p,9),l0=V.At(p,13),l1=V.At(p,14),l2=V.At(p,15);
                V ra=r1-r0,rb=r2-r1,la=l1-l0,lb=l2-l1;
                V up=Column(l,28).Unit();
                var rt=new LegProfile(ra,rb,up,front,k);
                var lt=new LegProfile(la,lb,up,front,k);
                V hip=V.At(p,1);
                // When both shins fold under the body, gravity alone pulls the
                // front pleats through the lap. Derive a horizontal lap frame
                // from the knees, independent of shoulder yaw during an emote.
                float invK=1f/k;
                float floor=Math.Min(Math.Min(r1.Z,l1.Z),Math.Min(r2.Z,l2.Z))-.044f*k;
                float foldDepth=Math.Min(-ra.Dot(rb),-la.Dot(lb))*invK*invK;
                float sit=Smooth((foldDepth-.035f)/.13f)*Smooth((.68f-(hip.Z-floor)*invK)/.30f);
                V along=new V(ra.X+la.X,ra.Y+la.Y,0);
                float reach=along.Length;
                sit*=Smooth((reach/k-.18f)/.18f);
                Sway(dt,k,hip,right,front,up,ra,la,sit);
                along=along*(1f/Math.Max(1,reach));
                V across=down.Cross(along);
                float ar=1/Math.Max(1,ra.Dot(ra)),br=1/Math.Max(1,rb.Dot(rb)),
                      al=1/Math.Max(1,la.Dot(la)),bl=1/Math.Max(1,lb.Dot(lb));
                foreach(int i in cloth) {
                    int group=b.AnchorIds[i*4+3];
                    V src=V.At(b.Positions,i),v;
                    if(group==1) {
                        if(fold[i]!=i) {
                            V offset=correction[fold[i]];
                            dst[i*3]+=offset.X;dst[i*3+1]+=offset.Y;dst[i*3+2]+=offset.Z;
                            continue;
                        }
                        v=V.At(dst,i);
                        V original=v;
                        FabricPoint clothPoint=fabric[i];
                        V motion=clothPoint.Sample(bend);
                        // Keep the high waist fitted. Let long panels hang plumb
                        // rather than rotating the whole train with the spine.
                        float free=clothPoint.w*(1f-.7f*sit);
                        v=v+motion+(up+down)*((-src.Y-.08f)*k*.50f*free)
                            -right*(src.X*.14f*k*free);
                        float sign=src.Z>0?1:-1;
                        V outward=front*sign;
                        float radius=k*(.084f-.024f*Clamp((-src.Y-.2f)*2.8f));
                        // Lift a broad fold before knee/ankle contact; share the fold
                        // across the centreline and fade it out at the side slits.
                        float width=Math.Abs(src.X);
                        if(width<.34f && Math.Abs(src.Z)>.025f) {
                            float d=-src.Y-.083f;
                            float dr=rt.Depth(d)*sign,dl=lt.Depth(d)*sign;
                            float shift=Math.Max(dr,dl);
                            float mix=Smooth(width/.135f);
                            shift+=((src.X>0?dl:dr)-shift)*mix;
                            float depth=(v-hip).Dot(outward);
                            float spread=Smooth((.34f-width)/.16f)*Smooth(d/.095f);
                            v=v+outward*(Math.Max(0,shift+radius*1.35f-depth)*spread);
                        }
                        v=Push(v,r0,ra,ar,radius,outward);
                        v=Push(v,l0,la,al,radius,outward);
                        if(src.Y<-.27f) {
                            v=Push(v,r1,rb,br,k*.061f,outward);
                            v=Push(v,l1,lb,bl,k*.061f,outward);
                        }
                        correction[i]=v-original;
                    } else {
                        int side=group-2,h=side*256+b.Weights[i*4+1];
                        V d=src-rest[h];
                        float fall=Clamp(-d.Y*2.1f);
                        v=seam[h]+(right*(d.X*.63f)+down*(-d.Y*.84f)+front*(d.Z-.036f*fall))*k+fabric[i].Sample(bend);
                        // Keep each sleeve to the outside when a hand crosses the torso.
                        float lateral=(v-hip).Dot(right)*(side==0?-1:1);
                        float depth=Math.Abs((v-hip).Dot(front));
                        float clearance=.183f*k-lateral;
                        if(clearance>0 && depth<.21f*k) v=v+right*((side==0?-1:1)*clearance*fall*Smooth((.21f-depth/k)/.08f));
                    }
                    v.Put(dst,i*3,1);
                }
                if(sit<=0) return;
                // Apply to each vertex after shared fold offsets, so two points
                // in the same cell can settle against the ground independently.
                foreach(int i in cloth) {
                    V src=V.At(b.Positions,i),v=V.At(dst,i);
                    if(b.AnchorIds[i*4+3]==1) {
                        float face=Smooth((src.Z+.012f)/.105f);
                        float travel=Clamp((.04f-src.Y)/.31f);
                        float over=sit*face*Smooth((-.045f-src.Y)/.104f);
                        if(over>0) {
                            float side=Smooth(.5f+src.X*4f);
                            float height=ra.Z+(la.Z-ra.Z)*side;
                            float distance=.07f+.74f*travel+.52f*(src.Z-.125f);
                            V lap=hip+across*(src.X*k*1.07f)+along*(.5f*reach*distance);
                            lap.Z+=height*distance+k*(.144f-.047f*travel+.18f*(src.Z-.14f));
                            v=v+(lap-v)*over;
                        }
                    }
                    float under=(floor-v.Z)*invK;
                    if(under>-.10f) {
                        // Rounded bend at floor contact instead of a hard clamp.
                        float lift=under>.10f?under:(under+.10f)*(under+.10f)*2.5f;
                        float s=sit*lift*k;
                        if(b.AnchorIds[i*4+3]==1) {
                            float side=src.X/(.13f+Math.Abs(src.X));
                            float back=Clamp(.34f-src.Z*2);
                            v=v+(across*(.39f*side)-along*(.48f*back))*s;
                            v.Z+=s*.055f*Smooth((Math.Abs(src.X)-.14f)/.24f);
                        }
                        v.Z+=s*(1f+.04f/(1f+lift*4f));
                    }
                    v.Put(dst,i*3,1);
                }
            }
        }

        // The two winter profiles use component-space centimetres and slot 0 is the head.
        // Shared R2T1 reference (inverse rotation rows, followed by the joint centre).
        static readonly float[] WinterRest = {
            -1.1089872e-06f, 0.18697429f, 0.9823646f, 1.1831881e-06f, -0.98236454f, 0.18697426f, 0.99999994f, 1.3398724e-06f, 8.6820245e-07f, -7.159955e-05f, -4.2812824f, 135.95776f, // Head
            1.8793855e-12f, 1.3709067e-06f, 1f, -2.7418137e-06f, -0.99999994f, 1.4007092e-06f, 0.99999994f, -2.771616e-06f, 0f, 0f, -0.836605f, 86.252f, // Pelvis
            -1.240313e-06f, 0.10269631f, 0.99471277f, 1.2833334e-06f, -0.9947127f, 0.102696344f, 0.99999994f, 1.3741214e-06f, 1.1019596e-06f, -9.116631e-06f, 0.35154945f, 92.54461f, // Spine
            -1.7455004e-06f, -0.31776887f, 0.9481681f, 1.929503e-06f, -0.94816804f, -0.3177689f, 0.99999994f, 1.2450254e-06f, 2.268162e-06f, -3.489317e-05f, 1.1062768f, 111.8691f, // Spine2
            -0.5388862f, 0.19243482f, -0.8201041f, 0.15561903f, 0.97954255f, 0.12759013f, 0.82787955f, -0.05886741f, -0.5578083f, -9.654771f, -6.4763546f, 124.8635f, // RUpperArm
            -0.49558252f, 0.3890034f, -0.7765788f, 0.2627044f, 0.91935366f, 0.29287446f, 0.82787955f, -0.058867358f, -0.5578083f, -20.619278f, -2.560958f, 108.17716f, // RForearm
            -0.3351827f, 0.35459703f, -0.8728767f, -0.8272476f, 0.33263165f, 0.45278916f, 0.450904f, 0.8738521f, 0.18184736f, -30.829273f, 5.453293f, 92.178085f, // RHand
            -0.026184915f, -0.05483141f, -0.99815214f, 0.0014372076f, -0.9984956f, 0.05481261f, -0.999656f, 7.4070795e-07f, 0.02622433f, -6.9978967f, -0.83659154f, 86.25199f, // RThigh
            -0.026055766f, -0.11368766f, -0.9931748f, 0.0029808092f, -0.99351645f, 0.11364859f, -0.9996559f, 7.6560735e-07f, 0.026225716f, -7.9880233f, -2.9098663f, 48.51101f, // RCalf
            1.4342368e-06f, -1.3537336e-06f, -1f, 0.025161162f, -0.99968326f, 1.3991958e-06f, -0.99968326f, -0.025161136f, -1.4007092e-06f, -8.976621f, -7.22371f, 10.824371f, // RFoot
            0.5388901f, 0.19243918f, -0.8201005f, -0.15561958f, 0.97954196f, 0.12759471f, 0.8278767f, 0.0588644f, 0.5578126f, 9.654644f, -6.476381f, 124.863525f, // LUpperArm
            0.4955862f, 0.38900757f, -0.77657425f, -0.2627057f, 0.9193521f, 0.29287815f, 0.8278767f, 0.058864385f, 0.5578126f, 20.619232f, -2.5608952f, 108.17726f, // LForearm
            0.33518687f, 0.35460174f, -0.8728731f, 0.82724506f, 0.3326293f, 0.4527949f, 0.45090485f, -0.873851f, -0.18184984f, 30.829304f, 5.4534426f, 92.17827f, // LHand
            0.02618736f, -0.054831486f, -0.99815214f, -0.0014400647f, -0.9984956f, 0.05481261f, -0.999656f, 2.0364491e-06f, -0.026226928f, 6.9978967f, -0.836611f, 86.25201f, // LThigh
            0.026055284f, -0.113687724f, -0.9931749f, -0.0029834816f, -0.99351645f, 0.1136486f, -0.999656f, 2.0029274e-06f, -0.026225539f, 7.988011f, -2.909889f, 48.511013f, // LCalf
            1.4286488e-06f, -1.3705359e-06f, -1.0000001f, -0.025163872f, -0.9996832f, 1.3441313e-06f, -0.9996833f, 0.025163902f, -1.4584512e-06f, 8.976799f, -7.223735f, 10.82439f, // LFoot
        };

        public static void FitWinter(float[] pose, float[] q, float[] linear, float[] translation)
        {
            for (int bone=0; bone<16; ++bone) {
                int b=bone*4, l=bone*9, t=bone*3, r=bone*12;
                float norm=q[b]*q[b]+q[b+1]*q[b+1]+q[b+2]*q[b+2]+q[b+3]*q[b+3];
                if (!(norm>.95f && norm<1.05f)) throw new InvalidOperationException("invalid outfit rotation");
                QuatMatrix(q[b],q[b+1],q[b+2],q[b+3],linear,l);
                for (int j=0;j<3;j++) {
                    if (!(Math.Abs(pose[t+j])<1000f)) throw new InvalidOperationException("invalid outfit position");
                    int i=l+3*j;
                    float x=linear[i],y=linear[i+1],z=linear[i+2];
                    for (int k=0;k<3;k++)
                        linear[i+k]=x*WinterRest[r+k]+y*WinterRest[r+3+k]+z*WinterRest[r+6+k];
                    translation[t+j]=pose[t+j]-linear[i]*WinterRest[r+9]-
                        linear[i+1]*WinterRest[r+10]-linear[i+2]*WinterRest[r+11];
                }
            }
        }

        static V RestJoint(int joint) {
            int i=12*joint+9;
            return new V { X=WinterRest[i], Y=WinterRest[i+1], Z=WinterRest[i+2] };
        }

        // The detective outfit uses a different thigh twist convention. Recover the
        // limb frame from the hip, knee and ankle points rather than copying that twist.
        public static void FitDetectiveLegs(float[] p,float[] linear,float[] translation)
        {
            V restAcross=(RestJoint(13)-RestJoint(7)).Unit();
            V across=(V.At(p,13)-V.At(p,7)).Unit();
            V up=(V.At(p,3)-V.At(p,1)).Unit();
            V front=up.Cross(across).Unit();
            for (int joint=1;joint<15;joint++) {
                if (joint!=1 && joint!=7 && joint!=8 && joint!=13 && joint!=14) continue;
                int end=joint==1 ? 3 : joint+1;
                V refZ=(RestJoint(end)-RestJoint(joint)).Unit();
                V z=(V.At(p,end)-V.At(p,joint)).Unit();
                V refY=refZ.Cross(restAcross).Unit(), refX=refY.Cross(refZ);
                V y=z.Cross(across);
                if (y.Length<.2f) y=z.Cross(front.Cross(up));
                if (y.Length<.2f) y=z.Cross(front);
                y=y.Unit();
                V x=y.Cross(z);
                V a=x*refX.X+y*refY.X+z*refZ.X;
                V b=x*refX.Y+y*refY.Y+z*refZ.Y;
                V c=x*refX.Z+y*refY.Z+z*refZ.Z;
                a.Put(linear,joint*9,3); b.Put(linear,joint*9+1,3); c.Put(linear,joint*9+2,3);
                V pivot=RestJoint(joint);
                (V.At(p,joint)-a*pivot.X-b*pivot.Y-c*pivot.Z).Put(translation,joint*3,1);
            }
        }

        public static void FitBody(float[] pose,float[] linear,float[] translation)
        {
            for (int j=0;j<48;j++) if (!(Math.Abs(pose[j])<1000)) throw new InvalidOperationException("pose");
            float scale=(LegLength(pose,7)+LegLength(pose,13))/(LegLength(Pivots,7)+LegLength(Pivots,13));
            if (!(scale>=45f && scale<=115f)) throw new InvalidOperationException("body scale");
            V up=(V.At(pose,3)-V.At(pose,1)).Unit();
            for (int i=0;i<16;i++) {
                bool lower=i<2 || (i>=7 && i<=9) || i>=13;
                int anchor=lower ? 7 : 4;
                V front=up.Cross(V.At(pose,anchor+6)-V.At(pose,anchor)).Unit();
                V x=front.Cross(up).Unit(), y=up, z=front;
                float localScale=scale;
                if (i>=4) {
                    int a=(i-4)%3==2 ? i-1 : i;
                    V rest=V.At(Pivots,a+1)-V.At(Pivots,a);
                    V from=(x*rest.X+y*rest.Y+z*rest.Z).Unit();
                    V segment=V.At(pose,a+1)-V.At(pose,a);
                    V to=segment.Unit();
                    // Limit scale changes on unusually short, stretched or animated limbs.
                    // One uniform factor per segment preserves the normal directions.
                    localScale=Math.Max(.82f*scale,Math.Min(1.18f*scale,segment.Length/rest.Length));
                    V axis=from.Cross(to), fallback=from.Cross(front).Unit();
                    float c=from.Dot(to);
                    x=Swing(x,axis,c,fallback);
                    y=Swing(y,axis,c,fallback);
                    z=Swing(z,axis,c,fallback);
                }
                x=x*localScale; y=y*localScale; z=z*localScale;
                x.Put(linear,9*i,3); y.Put(linear,9*i+1,3); z.Put(linear,9*i+2,3);
                V pivot=V.At(Pivots,i);
                (V.At(pose,i)-x*pivot.X-y*pivot.Y-z*pivot.Z).Put(translation,3*i,1);
            }
        }

        public static void SkinSeaWings(PeachBodyMesh mesh,float[] pose,float[] linear,float[] translation,
            float[] outPositions,float[] outNormals)
        {
            // Finish the outfit first. FitWings replaces only the chest transform,
            // which FitBody rebuilds on the next frame.
            int split=mesh.VertexCount-20548;
            Skin(mesh,linear,translation,outPositions,outNormals,0,split);
            FitWings(pose,linear,translation);
            Skin(mesh,linear,translation,outPositions,outNormals,split);
        }

        public static void Skin(PeachBodyMesh mesh, float[] linear, float[] translation,
            float[] outPositions, float[] outNormals,int first=0,int end=-1,bool unitRig=false)
        {
            float[] sp = mesh.Positions, sn = mesh.Normals;
            byte[] ids = mesh.AnchorIds, weights = mesh.Weights;
            int n = end==-1 ? mesh.VertexCount : end;
            if(first<0 || first>n || n>mesh.VertexCount) throw new ArgumentOutOfRangeException("skin range");
            if (outPositions.Length < n * 3 || outNormals.Length < n * 3)
                throw new ArgumentException("skin output buffer too small");
            const float inv = 1f / 255f;
            for (int i = first; i < n; i++)
            {
                float px = sp[i * 3], py = sp[i * 3 + 1], pz = sp[i * 3 + 2];
                float nx = sn[i * 3], ny = sn[i * 3 + 1], nz = sn[i * 3 + 2];
                if (unitRig && weights[4*i]==255) {
                    // Rigid rotation preserves the unit normals supplied by the winter converter.
                    int joint=ids[4*i], m=9*joint, p=3*i, t=3*joint;
                    outPositions[p]=linear[m]*px+linear[m+1]*py+linear[m+2]*pz+translation[t];
                    outPositions[p+1]=linear[m+3]*px+linear[m+4]*py+linear[m+5]*pz+translation[t+1];
                    outPositions[p+2]=linear[m+6]*px+linear[m+7]*py+linear[m+8]*pz+translation[t+2];
                    outNormals[p]=linear[m]*nx+linear[m+1]*ny+linear[m+2]*nz;
                    outNormals[p+1]=linear[m+3]*nx+linear[m+4]*ny+linear[m+5]*nz;
                    outNormals[p+2]=linear[m+6]*nx+linear[m+7]*ny+linear[m+8]*nz;
                    continue;
                }
                float ox = 0f, oy = 0f, oz = 0f, onx = 0f, ony = 0f, onz = 0f;
                for (int s = 0; s < 4; s++)
                {
                    int byteWeight = weights[i * 4 + s];
                    if (byteWeight == 0) continue;
                    float w = byteWeight * inv;
                    int a = ids[i * 4 + s];
                    int lo = a * 9, to = a * 3;
                    float x = linear[lo] * px + linear[lo + 1] * py + linear[lo + 2] * pz + translation[to];
                    float y = linear[lo + 3] * px + linear[lo + 4] * py + linear[lo + 5] * pz + translation[to + 1];
                    float z = linear[lo + 6] * px + linear[lo + 7] * py + linear[lo + 8] * pz + translation[to + 2];
                    ox += w * x; oy += w * y; oz += w * z;
                    float rnx = linear[lo] * nx + linear[lo + 1] * ny + linear[lo + 2] * nz;
                    float rny = linear[lo + 3] * nx + linear[lo + 4] * ny + linear[lo + 5] * nz;
                    float rnz = linear[lo + 6] * nx + linear[lo + 7] * ny + linear[lo + 8] * nz;
                    onx += w * rnx; ony += w * rny; onz += w * rnz;
                }
                float len = (float)Math.Sqrt(onx * onx + ony * ony + onz * onz);
                if (len > 1e-9f) { onx /= len; ony /= len; onz /= len; }
                else { onx = 0f; ony = 0f; onz = 1f; }
                outPositions[i * 3] = ox; outPositions[i * 3 + 1] = oy; outPositions[i * 3 + 2] = oz;
                outNormals[i * 3] = onx; outNormals[i * 3 + 1] = ony; outNormals[i * 3 + 2] = onz;
            }
        }
    }
}
