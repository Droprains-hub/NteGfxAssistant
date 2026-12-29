using System;
using System.Collections.Generic;

namespace NteGfx
{
    // All inputs are the wardrobe's existing component-space transforms (cm).
    // Instance lifetime is exactly one loaded accessory mesh.
    public sealed class PeachDynamics
    {
        const int N = 16, Rows = 7, Points = Rows * N;
        struct V
        {
            public float X, Y, Z;
            public V(float x, float y, float z) { X=x; Y=y; Z=z; }
            public static V operator +(V a,V b) { return new V(a.X+b.X,a.Y+b.Y,a.Z+b.Z); }
            public static V operator -(V a,V b) { return new V(a.X-b.X,a.Y-b.Y,a.Z-b.Z); }
            public static V operator *(V a,float k) { return new V(a.X*k,a.Y*k,a.Z*k); }
            public float Dot(V v) { return X*v.X+Y*v.Y+Z*v.Z; }
            public float Length { get { return (float)Math.Sqrt(Dot(this)); } }
            public V Limit(float r) {
                float d=Dot(this);
                return d>r*r ? this*(r/(float)Math.Sqrt(d)) : this;
            }
            public void AddTo(float[] p,int o) { p[o]+=X; p[o+1]+=Y; p[o+2]+=Z; }
        }
        struct Binding { public int Vertex, A, B; public float U,T,Free; }
        static V Read(float[] p,int i) { return new V(p[i*3],p[i*3+1],p[i*3+2]); }
        static float Clamp(float v,float a,float b) { return Math.Min(b,Math.Max(a,v)); }
        static V Mix(V a,V b,float t) { return a+(b-a)*t; }

        readonly Binding[] cloth;
        readonly float[] uv, restV;
        readonly int[] tintIndices;
        readonly V[] centers;
        public bool TintActive { get; private set; }

        void Tint(bool active)
        {
            if(uv==null || active==TintActive) return;
            for(int i=0;i<tintIndices.Length;i++)
                uv[tintIndices[i]]=restV[i]+(active ? .5f : 0f);
            TintActive=active;
        }
        readonly int[] sample=new int[Points];
        readonly V[] now=new V[Points], last=new V[Points], rest=new V[Points];
        readonly V[] prevTarget=new V[Points], goal=new V[Points], delta=new V[Points];
        readonly V[] previous=new V[16];
        readonly V[] pose=new V[16];

        readonly float[] wing=new float[2], wingRate=new float[2];
        bool ready;
        float age, anchorTime, previousStep, cooldown, launchWindow, apexWindow;
        float apexX;
        public int Reanchors { get; private set; }
        public int Bursts { get; private set; }
        public float MaxCloth { get; private set; }
        public float MaxWing { get; private set; }
        public int ClothVertices { get { return cloth.Length; } }
        public bool HasWings { get; private set; }
        public int Resets { get; private set; }

        public PeachDynamics(PeachExtraMesh mesh)
        {
            if(mesh.HasPulseAtlas) {
                uv=mesh.UVs;
                var indices=new List<int>();
                centers=new V[10];
                var counts=new int[10];
                for(int i=0;i<mesh.VertexCount;i++) {
                    if(uv[i*2]<=.5f) continue;
                    int flower=mesh.PaletteIds[4*i]-8;
                    indices.Add(i*2+1);
                    centers[flower]+=Read(mesh.Positions,i);
                    counts[flower]++;
                }
                for(int i=0;i<10;i++) if(counts[i]>0) centers[i]=centers[i]*(1f/counts[i]);
                tintIndices=indices.ToArray();
                restV=new float[tintIndices.Length];
                for(int i=0;i<tintIndices.Length;i++) restV[i]=uv[tintIndices[i]];
            }
            var list=new List<Binding>();
            var score=new float[Points];
            for(int j=0;j<Points;j++) score[j]=float.MaxValue;
            for(int i=0;i<mesh.VertexCount;i++) {
                int o=i*4;
                int id=mesh.PaletteIds[o+(mesh.Weights[o]>0?0:1)];
                if(id<4) HasWings=true;
                if(id!=19 && id!=20) continue;
                V p=Read(mesh.Positions,i);
                float h=Clamp((.11f-p.Y)/1.14f,0f,1f);
                float x=(float)(Math.Atan2(p.Z,p.X)*(N/(2*Math.PI)));
                if(x<0) x+=N;
                int a=(int)x%N, row=Math.Min(Rows-2,(int)(h*(Rows-1)));
                list.Add(new Binding {Vertex=i,A=row*N+a,B=row*N+(a+1)%N,U=x-(int)x,
                    T=h*(Rows-1)-row, Free=Clamp((h-.12f)*3f,0f,1f)});
                // Use existing skinned surface points as targets, including on open skirts.
                for(int j=0;j<Points;j++) {
                    float du=Math.Abs(x-j%N);
                    du=Math.Min(du,N-du);
                    float dv=h*(Rows-1)-j/N;
                    float cost=du*du+dv*dv*2;
                    if(cost<score[j]) { score[j]=cost; sample[j]=i; }
                }
            }
            cloth=list.ToArray();
        }

        void Reset()
        {
            for(int i=0;i<16;i++) previous[i]=pose[i];

            wing[0]=wing[1]=wingRate[0]=wingRate[1]=0;
            previousStep=anchorTime=launchWindow=apexWindow=0;
            age=2; ready=true; Resets++;
            Tint(false);
        }

        // Iuno's observed grounded cast in component space (cm). This is a
        // short pose sequence, not a gameplay event or a native ability ID.
        void DetectGroundCast(float dt)
        {
            age+=dt;
            anchorTime+=dt;
            cooldown=Math.Max(0f,cooldown-dt);
            launchWindow-=dt;
            apexWindow-=dt;
            if(anchorTime<1f || cooldown>0) return;
            V hip=pose[1];
            float spine=pose[3].Z-hip.Z;
            if(hip.Z>55 && hip.Z<112 && Math.Abs(hip.X)<46 && spine>14)
                launchWindow=.34f;
            // One knee raised with the other leg down, hands spread along Y.
            if(launchWindow>0 && hip.Z>188 && hip.Z<284 && spine>14 &&
                pose[8].Z-hip.Z>16 && pose[14].Z-hip.Z< -12 &&
                pose[6].Y-pose[12].Y>33) {
                apexX=hip.X;
                apexWindow=.34f;
                launchWindow=0;
            }
            if(apexWindow>0 && hip.X-apexX>64 && hip.Z<178 && spine>10) {
                Bursts++;
                age=launchWindow=apexWindow=0;
                cooldown=2f;
            }
        }

        static void Bend(float[] m,float[] t,int joint,float angle,float pivot)
        {
            float c=(float)Math.Cos(angle), s=(float)Math.Sin(angle);
            for(int r=0;r<3;r++) {
                int i=joint*9+3*r;
                float a=m[i],b=m[i+2],u=a*c-b*s,v=b*c+a*s;
                m[i]=u; m[i+2]=v;
                t[joint*3+r]+=(a-u)*pivot+(b-v)*(-.27f);
            }
        }

        internal PeachDynamics() { cloth=new Binding[0]; }
        internal float Pulse { get { return age<.86f ? (float)Math.Sin(Math.PI*age/.86f) : 0; } }

        internal bool AdvancePose(float seconds,float[] bones)
        {
            if (!BeginPose(seconds,bones)) return false;
            DetectGroundCast(seconds);
            for(int i=0;i<16;i++) previous[i]=pose[i];
            return true;
        }

        bool BeginPose(float seconds,float[] bones)
        {
            for(int i=0;i<16;i++) {
                pose[i]=Read(bones,i);
                if(!(pose[i].Dot(pose[i])<1e8f)) { Tint(false); ready=false; return false; }
            }
            V pelvisStep=pose[1]-previous[1], chestStep=pose[3]-previous[3];
            // A large coherent root translation can be part of a lunge. Broken
            // poses and time discontinuities still discard all simulation state.
            if(!ready || !(seconds>0 && seconds<=.25f) || pelvisStep.Length>300 ||
                chestStep.Length>300 || (pelvisStep-chestStep).Length>65) {
                Reset();
                return false;
            }
            return true;
        }

        // Called after rebuilding the palette. Never accumulate offsets into asset data.
        public bool Prepare(float seconds,float[] bones,float[] m,float[] t)
        {
            if (!BeginPose(seconds,bones)) return false;
            V pelvisStep=pose[1]-previous[1];
            // A fast attack can carry the whole pose between two widely spaced frames.
            // Move the cloth with the pelvis without cancelling a pending particle pulse.
            V shift=pelvisStep;
            if(cloth.Length>0 && shift.Dot(shift)>18f*18f) {
                for(int i=0;i<Points;i++) {
                    prevTarget[i]+=shift;
                    now[i]+=shift;
                    last[i]+=shift;
                }
                Reanchors++;
            }
            float dt=seconds;
            DetectGroundCast(dt);
            Tint(age<1.28f);
            float envelope=Pulse;
            int steps=Math.Max(1,(int)Math.Ceiling(dt*100));
            float h=dt/steps;
            if(HasWings) for(int side=0;side<2;side++) {
                int a=side==0?10:4;
                float sign=side==0?1f:-1f;
                float velocity=(pose[a].Y-previous[a].Y+.32f*(pose[a].Z-previous[a].Z))/dt;
                float target=sign*(Clamp(-velocity*.00145f,-.16f,.16f)+.22f*envelope);
                for(int k=0;k<steps;k++) {
                    wingRate[side]+=h*(145*(target-wing[side])-16*wingRate[side]);
                    wing[side]=Clamp(wing[side]+h*wingRate[side],-.27f,.27f);
                }
                MaxWing=Math.Max(MaxWing,Math.Abs(wing[side]));
                Bend(m,t,2*side,wing[side],sign*.58f);
                Bend(m,t,2*side+1,wing[side]*.22f,sign*.137f);
            }
            // Scale around each flower's own centre, not its attachment origin.
            // Keep the original timing for meshes without an alternate color map.
            float bloom=centers==null ? envelope : age<1.28f ? (float)Math.Sin(Math.PI*age/1.28f) : 0;
            if(bloom>0) for(int j=0;j<10;j++) {
                double theta=2.399963*j+4*age;
                V drift=new V((float)Math.Cos(theta)*32,(float)Math.Sin(theta)*32,24+j*2);
                if (centers!=null) {
                    int joint=8+j;
                    V center=centers[j];
                    float gain=bloom*2.4f;
                    for(int r=0;r<3;r++) {
                        int k=joint*9+r*3;
                        t[joint*3+r]-=gain*(m[k]*center.X+m[k+1]*center.Y+m[k+2]*center.Z);
                        m[k]*=1+gain; m[k+1]*=1+gain; m[k+2]*=1+gain;
                    }
                    double a=j*Math.PI/5+1.65*age;
                    drift=new V((float)Math.Sin(theta)*24,(float)Math.Cos(a)*92,35+(float)Math.Sin(a)*58);
                }
                (drift*bloom).AddTo(t,(8+j)*3);
            }
            for(int i=0;i<16;i++) previous[i]=pose[i];
            return true;
        }

        // Collision against the two thigh and calf segments, all in component space.
        static V Outside(V p,V a,V b,float radius)
        {
            V ab=b-a;
            float u=Clamp((p-a).Dot(ab)/Math.Max(ab.Dot(ab),.001f),0,1);
            V d=p-(a+ab*u);
            float d2=d.Dot(d);
            if(d2>=radius*radius || d2<.0001f) return p;
            return p+d*(radius/(float)Math.Sqrt(d2)-1f);
        }
        void Edge(int i,int j)
        {
            V d=now[j]-now[i];
            float len=d.Length;
            if(len<.001f) return;
            V drift=d*((len-(rest[j]-rest[i]).Length)*.38f/len);
            if(i>=N) now[i]+=drift;
            now[j]-=drift;
        }
        public void Drape(float seconds,bool step,float[] vertices)
        {
            if(cloth.Length==0) return;
            for(int j=0;j<Points;j++) goal[j]=Read(vertices,sample[j]);
            if(!step || !ready || !(seconds>0 && seconds<=.25f)) {
                for(int j=0;j<Points;j++) prevTarget[j]=now[j]=last[j]=goal[j];
                previousStep=0;
                return;
            }
            int steps=Math.Max(1,(int)Math.Ceiling(seconds*90));
            float dt=seconds/steps;
            float damping=(float)Math.Exp(-9f*dt);
            for(int k=1;k<=steps;k++) {
                float ratio=previousStep>0 ? Clamp(dt/previousStep,.1f,2f) : 0;
                previousStep=dt;
                for(int i=0;i<Points;i++) {
                    rest[i]=Mix(prevTarget[i],goal[i],(float)k/steps);
                    V p=now[i];
                    float depth=(i/N)/(Rows-1f);
                    V inertia=(p-last[i])*(ratio*damping);
                    V accel=(rest[i]-p)*(245-120*depth);
                    accel.Z-=75*depth;
                    now[i]=i<N ? rest[i] : p+inertia+accel*(dt*dt);
                    last[i]=p;
                }
                for(int pass=0;pass<3;pass++) {
                    for(int i=N;i<Points;i++) {
                        Edge(i-N,i);
                        Edge(i,i%N==N-1 ? i-N+1 : i+1);
                    }
                }
                for(int i=N;i<Points;i++) {
                    V p=now[i];
                    for(int a=7;a<=13;a+=6) {
                        p=Outside(p,pose[a],pose[a+1],7.8f);
                        p=Outside(p,pose[a+1],pose[a+2],5.5f);
                    }
                    now[i]=rest[i]+(p-rest[i]).Limit(13f*(i/N)/(Rows-1f));
                }
            }
            for(int i=0;i<Points;i++) {
                delta[i]=now[i]-goal[i]; prevTarget[i]=goal[i];
                MaxCloth=Math.Max(MaxCloth,delta[i].Length);
            }
            for(int i=0;i<cloth.Length;i++) {
                Binding b=cloth[i];
                if(b.Free<=0f) continue;
                float left=(1f-b.U)*b.Free, right=b.U*b.Free;
                float u=left*(1f-b.T), v=right*(1f-b.T), w=left*b.T, z=right*b.T;
                int o=b.Vertex*3;
                V a=delta[b.A], c=delta[b.B], d=delta[b.A+N], e=delta[b.B+N];
                vertices[o]+=u*a.X+v*c.X+w*d.X+z*e.X;
                vertices[o+1]+=u*a.Y+v*c.Y+w*d.Y+z*e.Y;
                vertices[o+2]+=u*a.Z+v*c.Z+w*d.Z+z*e.Z;
            }
        }
    }

    // Only the verified PBD4 wing island is rigid on spine anchor 3. Keep the
    // section/index layout and all garment vertices unchanged.
    public sealed class AngelMotion
    {
        readonly PeachBodyMesh mesh;
        readonly PeachDynamics cast=new PeachDynamics();
        readonly float[] rest, normals;
        readonly int[] indices;
        double lastTime;
        float phase, angle, rate;
        public float Angle { get { return angle; } }
        public int Bursts { get { return cast.Bursts; } }
        public int Count { get { return indices.Length; } }
        readonly bool standalone;
        public AngelMotion(PeachBodyMesh body,bool accessory=false,int offset=0)
        {
            standalone=accessory;
            if (accessory) {
                int split=body.IndexCount-70152;
                if (body.GameMaterials || !body.HasUv || offset<0 || body.VertexCount!=offset+20548 ||
                    split<0 || (offset==0)!=(split==0)) throw new ArgumentException("standalone wing layout");
                for(int i=0;i<body.IndexCount;i++)
                    if ((i<split)!=(body.Indices[i]<offset)) throw new ArgumentException("mixed wing triangles");
            } else if (!body.AngelTextures || body.Draws.Length!=4 || body.Draws[1].Slot!=4)
                throw new ArgumentException("wing layout");
            mesh=body;
            int start=accessory ? offset : body.Draws[1].FirstVertex;
            int count=accessory ? body.VertexCount-offset : body.Draws[1].VertexCount;
            var list=new List<int>();
            for(int j=start;j<start+count;j++) {
                if(!accessory && body.UVs[2*j]>=.5f) continue;
                if(body.AnchorIds[4*j]!=3 || body.Weights[4*j]!=255)
                    throw new ArgumentException("wing anchor");
                list.Add(3*j);
            }
            if(list.Count!=20548) throw new ArgumentException("wing island");
            indices=list.ToArray();
            rest=new float[indices.Length*3];
            normals=new float[rest.Length];
            for(int j=0;j<indices.Length;j++) {
                Array.Copy(mesh.Positions,indices[j],rest,3*j,3);
                Array.Copy(mesh.Normals,indices[j],normals,3*j,3);
            }
        }
        public void Step(double now,float[] bones)
        {
            float dt=(float)(now-lastTime);
            lastTime=now;
            if(standalone ? !(dt>0 && dt<=.25f) : !cast.AdvancePose(dt,bones)) {
                phase=angle=rate=0;
            } else {
                phase=(phase+dt*2.36f)%6.2831853f;
                float target=.084f*(float)Math.Sin(phase)+.27f*cast.Pulse;
                int n=(int)Math.Ceiling(dt*120);
                float h=dt/n;
                for(int j=0;j<n;j++) {
                    rate+=h*(160*(target-angle)-19*rate);
                    angle+=h*rate;
                }
            }
            float c=(float)Math.Cos(angle), s=(float)Math.Sin(angle);
            // Mirror around the spine. Rigid rotation preserves feather lengths.
            for(int j=0,k=0;j<indices.Length;j++,k+=3) {
                int i=indices[j];
                float sign=rest[k]<0 ? -1f : 1f;
                float x=rest[k]-.025f*sign, y=rest[k+1]-.265f;
                mesh.Positions[i]=x*c-sign*y*s+.025f*sign;
                mesh.Positions[i+1]=sign*x*s+y*c+.265f;
                mesh.Normals[i]=normals[k]*c-sign*normals[k+1]*s;
                mesh.Normals[i+1]=sign*normals[k]*s+normals[k+1]*c;
            }
        }
    }
}
