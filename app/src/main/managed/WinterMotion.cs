using System;
using System.Collections.Generic;
using System.IO;

namespace NteGfx
{
    // Shared CPU skinning for the reviewed PBD2 outfits. A blend palette factors
    // the weighted matrix out of the vertex loop. Nothing is allocated per vertex
    // or per frame. The game owns the pose and the body transform at all times.
    public sealed class WinterMotion
    {
        public const int Christmas=1, Detective=2;
        public static int Variant(PeachBodyMesh b)
        {
            if (b==null || b.GameMaterials || !b.HasUv || b.VertexCount<3 ||
                b.Weights[0]!=255 || b.AnchorIds[0]!=0 || b.AnchorIds[2]!=14 || b.AnchorIds[3]!=15 ||
                b.Weights[1]!=0 || b.Weights[2]!=0 || b.Weights[3]!=0) return -1;
            if (b.AnchorIds[1]==1 && ((b.VertexCount==28964 && b.IndexCount==135927) ||
                                     (b.VertexCount==31604 && b.IndexCount==150189))) return Christmas;
            if (b.AnchorIds[1]==2 && b.VertexCount==48664 && b.IndexCount==202491) return Detective;
            if (b.AnchorIds[1]==0 && ((b.VertexCount==44789 && b.IndexCount==217875) ||
                                    (b.VertexCount==39955 && b.IndexCount==174384))) return 0;
            return -1;
        }

        public readonly int Style;
        public readonly bool IsRover;
        public readonly float[] DigitPositions=new float[30*3], DigitQuats=new float[30*4];
        public bool UseFingers;
        public int Blends { get { return starts.Length; } }
        public int ContactCount { get; private set; }
        public float PeakCorrection { get; private set; }
        public int FlexCount { get { return flex.Length; } }

        // R2T1 reference, right then left. Each digit is proximal to distal.
        static readonly float[] FingerRest={
            0.22287218f, 0.73857737f, -0.63626343f, 0.63883245f, 0.38235232f, 0.6676082f, 0.736358f, -0.5552578f, -0.38661188f, -29.697155f, 5.6193047f, 92.37698f, // Bip001RFinger0
            -0.15373468f, 0.41915336f, -0.89480484f, 0.6588963f, 0.7183317f, 0.22328497f, 0.7363582f, -0.55525774f, -0.3866115f, -28.81261f, 8.550596f, 89.85176f, // Bip001RFinger01
            -0.15373468f, 0.41915336f, -0.89480484f, 0.6588963f, 0.7183317f, 0.22328497f, 0.7363582f, -0.55525774f, -0.3866115f, -29.201427f, 9.61069f, 87.588684f, // Bip001RFinger02
            -0.21048878f, 0.3664704f, -0.90630865f, -0.8306379f, 0.42181295f, 0.36347637f, 0.5154956f, 0.8293212f, 0.21561733f, -31.716768f, 9.16958f, 87.81498f, // Bip001RFinger1
            -0.21048878f, 0.3664704f, -0.90630865f, -0.8306379f, 0.42181295f, 0.36347637f, 0.5154956f, 0.8293212f, 0.21561733f, -32.336094f, 10.247851f, 85.14834f, // Bip001RFinger11
            -0.21048878f, 0.3664704f, -0.90630865f, -0.8306379f, 0.42181295f, 0.36347637f, 0.5154956f, 0.8293212f, 0.21561733f, -32.802574f, 11.060011f, 83.13981f, // Bip001RFinger12
            -0.22211988f, 0.31644136f, -0.9222407f, -0.86323303f, 0.3759358f, 0.33689982f, 0.45331195f, 0.87094f, 0.18965988f, -32.525425f, 8.011393f, 87.55151f, // Bip001RFinger2
            0.075007096f, 0.17475034f, -0.98175186f, -0.88819015f, 0.45926657f, 0.013889851f, 0.45331267f, 0.8709397f, 0.1896598f, -33.284184f, 9.092352f, 84.40115f, // Bip001RFinger21
            0.24626286f, 0.08212248f, -0.96571785f, -0.8566576f, 0.4844785f, -0.17725305f, 0.45331272f, 0.8709396f, 0.18965995f, -33.09985f, 9.52181f, 81.98845f, // Bip001RFinger22
            -0.17369227f, 0.24605921f, -0.95356566f, -0.88498914f, 0.38575643f, 0.26074195f, 0.4320016f, 0.8891831f, 0.15075688f, -33.009155f, 6.73958f, 87.38969f, // Bip001RFinger3
            0.09265145f, 0.122519016f, -0.98813236f, -0.8971063f, 0.44083318f, -0.029457865f, 0.43199185f, 0.88918793f, 0.15075645f, -33.525658f, 7.471279f, 84.5541f, // Bip001RFinger31
            0.37728676f, -0.026350101f, -0.92572117f, -0.81916577f, 0.45679012f, -0.34686157f, 0.4319996f, 0.8891843f, 0.1507558f, -33.32762f, 7.7331557f, 82.44203f, // Bip001RFinger32
            -0.23809084f, 0.23264785f, -0.9429674f, -0.9171359f, 0.26567566f, 0.2971157f, 0.31964728f, 0.93557125f, 0.15011525f, -33.076145f, 5.47881f, 87.1704f, // Bip001RFinger4
            0.12960197f, 0.11376872f, -0.98501766f, -0.93863136f, 0.33431315f, -0.08488605f, 0.31964743f, 0.93557125f, 0.15011503f, -33.55037f, 5.942194f, 85.29221f, // Bip001RFinger41
            0.42901286f, -0.0016405575f, -0.90329665f, -0.8448511f, 0.35313788f, -0.40189612f, 0.31964803f, 0.935571f, 0.15011515f, -33.337364f, 6.129174f, 83.673325f, // Bip001RFinger42
            -0.22286902f, 0.7385808f, -0.63626057f, -0.6388357f, 0.3823486f, 0.6676071f, 0.73635566f, 0.5552556f, 0.38661835f, 29.697186f, 5.619454f, 92.37717f, // Bip001LFinger0
            0.15373905f, 0.41915822f, -0.89480186f, -0.6588974f, 0.71833026f, 0.2232855f, 0.73635584f, 0.55525565f, 0.3866179f, 28.812654f, 8.550759f, 89.85195f, // Bip001LFinger01
            0.15373905f, 0.41915822f, -0.89480186f, -0.6588974f, 0.71833026f, 0.2232855f, 0.73635584f, 0.55525565f, 0.3866179f, 29.20148f, 9.610866f, 87.58888f, // Bip001LFinger02
            0.21049319f, 0.36647537f, -0.9063057f, 0.83063555f, 0.42181116f, 0.36348262f, 0.5154967f, -0.8293199f, -0.21561925f, 31.716824f, 9.169754f, 87.815186f, // Bip001LFinger1
            0.21049319f, 0.36647537f, -0.9063057f, 0.83063555f, 0.42181116f, 0.36348262f, 0.5154967f, -0.8293199f, -0.21561925f, 32.336163f, 10.248038f, 85.14855f, // Bip001LFinger11
            0.21049319f, 0.36647537f, -0.9063057f, 0.83063555f, 0.42181116f, 0.36348262f, 0.5154967f, -0.8293199f, -0.21561925f, 32.80265f, 11.060209f, 83.14003f, // Bip001LFinger12
            0.2221243f, 0.31644636f, -0.9222378f, 0.8632309f, 0.37593418f, 0.33690596f, 0.45331293f, -0.8709388f, -0.1896623f, 32.525475f, 8.011567f, 87.55172f, // Bip001LFinger2
            -0.07500226f, 0.17475568f, -0.9817512f, 0.88818944f, 0.45926702f, 0.013896657f, 0.45331398f, -0.87093824f, -0.18966232f, 33.28425f, 9.092543f, 84.40137f, // Bip001LFinger21
            -0.24625802f, 0.082127735f, -0.96571845f, 0.8566581f, 0.48447934f, -0.17724635f, 0.4533134f, -0.87093854f, -0.18966246f, 33.099926f, 9.522014f, 81.98866f, // Bip001LFinger22
            0.17369695f, 0.2460644f, -0.9535635f, 0.8849874f, 0.38575524f, 0.26074833f, 0.43200243f, -0.8891822f, -0.15075952f, 33.00921f, 6.739756f, 87.389885f, // Bip001LFinger3
            -0.0926465f, 0.12252437f, -0.9881321f, 0.897106f, 0.4408334f, -0.029451149f, 0.43199256f, -0.88918704f, -0.15075915f, 33.525726f, 7.47147f, 84.5543f, // Bip001LFinger31
            -0.37728202f, -0.02634509f, -0.9257232f, 0.81916714f, 0.45679182f, -0.34685513f, 0.4320001f, -0.88918346f, -0.15075845f, 33.3277f, 7.7333584f, 82.44223f, // Bip001LFinger32
            0.23809546f, 0.23265299f, -0.94296503f, 0.91713405f, 0.2656741f, 0.29712152f, 0.319648f, -0.93557036f, -0.15011871f, 33.076202f, 5.478987f, 87.17059f, // Bip001LFinger4
            -0.12959701f, 0.113774136f, -0.9850176f, 0.93863136f, 0.33431378f, -0.08487972f, 0.31964824f, -0.9355703f, -0.15011856f, 33.550438f, 5.9423814f, 85.29241f, // Bip001LFinger41
            -0.42900822f, -0.0016355895f, -0.9032987f, 0.84485275f, 0.35314003f, -0.40189016f, 0.31964862f, -0.9355702f, -0.15011865f, 33.337444f, 6.1293707f, 83.67352f, // Bip001LFinger42
        };
        public static string DigitName(int i)
        {
            return "Bip001"+(i<15?"R":"L")+"Finger"+(i/3%5)+(i%3==0?"":(i%3).ToString());
        }
        readonly float[] joints=new float[46*12];
        readonly float[] digitRotation=new float[9];
        readonly int[] starts,vertexPalette;
        readonly byte[] jointIds;
        readonly float[] palette;
        readonly PeachBodyMesh b;

        public WinterMotion(PeachBodyMesh mesh)
        {
            b=mesh;
            Style=Variant(b);
            if (Style<0) throw new InvalidDataException("unknown winter profile");
            IsRover=Style==Detective || (Style==0 && b.VertexCount==39955);
            int count=b.VertexCount;
            var blends=new Dictionary<ulong,int>(4096);
            var offsets=new List<int>(4096);
            var cloth=new List<Flex>(4096);
            vertexPalette=new int[count];
            jointIds=(byte[])b.AnchorIds.Clone();
            for(int i=0;i<count;i++) {
                int offset=i*4;
                ulong key=0;
                int total=0;
                for(int j=0;j<4;j++) {
                    int id=b.AnchorIds[offset+j],w=b.Weights[offset+j];
                    if(Style>0 && j<3 && w>0) {
                        byte digit=b.Colors[offset+1+j];
                        if(digit!=0) {
                            if(digit<16 || digit>=46 || id!=(digit<31 ? 6:12))
                                throw new InvalidDataException("digit binding");
                            jointIds[offset+j]=digit;
                            id=digit;
                        }
                    }
                    key=(key<<16) | (uint)(w==0 ? 0 : (id<<8)|w);
                    total+=w;
                }
                if(total!=255) throw new InvalidDataException("winter weights");
                int slot;
                if(!blends.TryGetValue(key,out slot)) {
                    slot=offsets.Count*12;
                    offsets.Add(offset);
                    blends.Add(key,slot);
                }
                vertexPalette[i]=slot;
                AddFlex(i,cloth);
            }
            starts=offsets.ToArray();
            palette=new float[starts.Length*12];
            flex=cloth.ToArray();
        }
        // Copy the wrist only when a rig omits a digit (e.g. a stripped LOD).
        // Source rotations remain in component space and are not filtered.
        void PrepareJoints(float[] pose,float[] m,float[] t)
        {
            for(int a=0;a<16;a++) {
                int p=a*12;
                for(int j=0;j<9;j++) joints[p+j]=m[9*a+j];
                joints[p+9]=t[a*3]; joints[p+10]=t[a*3+1]; joints[p+11]=t[a*3+2];
            }
            if(Style==0) return;
            for(int a=0;a<30;a++) {
                int refStart=12*a,dst=12*(a+16),bq=a*4,fp=a*3;
                int wrist=a<15 ? 6 : 12;
                float px=DigitPositions[fp],py=DigitPositions[fp+1],pz=DigitPositions[fp+2];
                float x=px-pose[wrist*3],y=py-pose[wrist*3+1],z=pz-pose[wrist*3+2];
                float q0=DigitQuats[bq],q1=DigitQuats[bq+1],q2=DigitQuats[bq+2],q3=DigitQuats[bq+3];
                float norm=q0*q0+q1*q1+q2*q2+q3*q3;
                if(!UseFingers || !(x*x+y*y+z*z<225 && norm>.95f && norm<1.05f)) {
                    for(int j=0;j<12;j++) joints[dst+j]=joints[wrist*12+j];
                    continue;
                }
                PeachBodyMath.QuatMatrix(q0,q1,q2,q3,digitRotation,0);
                for(int r=0;r<3;r++) {
                    int l=3*r;
                    x=digitRotation[l];y=digitRotation[l+1];z=digitRotation[l+2];
                    for(int c=0;c<3;c++) joints[dst+l+c]=x*FingerRest[refStart+c]+
                        y*FingerRest[refStart+3+c]+z*FingerRest[refStart+6+c];
                    joints[dst+9+r]=DigitPositions[fp+r]-joints[dst+l]*FingerRest[refStart+9]-
                        joints[dst+l+1]*FingerRest[refStart+10]-joints[dst+l+2]*FingerRest[refStart+11];
                }
            }
        }

        public void Skin(float[] pose,float[] m,float[] t,float[] dst,float[] norm)
        {
            PrepareJoints(pose,m,t);
            float[] a=palette;
            byte[] weights=b.Weights;
            for(int i=0;i<starts.Length;i++) {
                int s=starts[i],o=i*12;
                int from=12*jointIds[s];
                float first=weights[s]*(1f/255);
                for(int j=0;j<12;j++) a[o+j]=joints[from+j]*first;
                for(int k=1;k<4;k++) {
                    int w=weights[s+k];
                    if(w==0) continue;
                    float scale=w*(1f/255);
                    int b0=12*jointIds[s+k];
                    for(int j=0;j<12;j++) a[o+j]+=joints[b0+j]*scale;
                }
            }
            float[] p=b.Positions,n=b.Normals;
            for(int i=0,k=0;i<vertexPalette.Length;i++,k+=3) {
                int o=vertexPalette[i];
                float x=p[k],y=p[k+1],z=p[k+2];
                float u=n[k],v=n[k+1],w=n[k+2];
                float ax=a[o],ay=a[o+1],az=a[o+2],bx=a[o+3],by=a[o+4],bz=a[o+5],
                      cx=a[o+6],cy=a[o+7],cz=a[o+8];
                dst[k]=x*ax+y*ay+z*az+a[o+9];
                dst[k+1]=x*bx+y*by+z*bz+a[o+10];
                dst[k+2]=x*cx+y*cy+z*cz+a[o+11];
                float nx=u*ax+v*ay+w*az,ny=u*bx+v*by+w*bz,nz=u*cx+v*cy+w*cz;
                if(weights[4*i]!=255) {
                    float length=nx*nx+ny*ny+nz*nz;
                    if(length>1e-10f) {
                        float inv=1f/(float)Math.Sqrt(length);
                        nx*=inv; ny*=inv; nz*=inv;
                    } else {nx=ny=0; nz=1;}
                }
                norm[k]=nx; norm[k+1]=ny; norm[k+2]=nz;
            }
        }


        struct Flex
        {
            public int offset;
            public float x,y,left,weight;
            public bool tail;
        }
        readonly Flex[] flex;
        float sideLag,sideSpeed,sweep,sweepSpeed;
        double previousTime;

        static float Smooth(float x)
        {
            return x<=0 ? 0 : x>=1 ? 1 : x*x*(3-2*x);
        }

        void AddFlex(int i,List<Flex> list)
        {
            int part=Style!=0 ? b.Colors[i*4] :
                !IsRover && i>=32137 && i<44778 ? 18 :
                IsRover && i>=14225 && i<15866 ? 8 : -1;
            bool tail=IsRover && part==0;
            if(IsRover ? part!=8 && !tail : part!=18) return;
            int k=i*3;
            float x=b.Positions[k],y=b.Positions[k+1],z=b.Positions[k+2];
            float w=tail ? Smooth((135-z)/59)*Smooth((-y-7)/10) :
                IsRover ? Smooth((117-z)/42) : Smooth((94-z)/14);
            if(w<.001f) return;
            float radial=(float)Math.Sqrt(x*x+(y+1)*(y+1))+.0001f;
            list.Add(new Flex { offset=k,x=x/radial,y=(y+1)/radial,
                left=Smooth((x+10)/20),weight=w,tail=tail });
        }
        struct Segment
        {
            public float x,y,z,u,v,w,inv;
            public Segment(float[] p,int joint)
            {
                int a=3*joint;
                x=p[a];y=p[a+1];z=p[a+2];
                u=p[a+3]-x;v=p[a+4]-y;w=p[a+5]-z;
                float l=u*u+v*v+w*w;
                inv=l>1e-3f ? 1f/l : 0;
            }
            public float Project(ref float px,ref float py,ref float pz,float radius,float gain)
            {
                float a=px-x,b=py-y,c=pz-z;
                float q=(u*a+v*b+w*c)*inv;
                if(q<0 || q>1 || inv==0) return 0;
                a-=q*u;b-=q*v;c-=q*w;
                float d=a*a+b*b+c*c;
                if(d>=radius*radius || d<.00001f) return 0;
                float dist=(float)Math.Sqrt(d);
                float depth=Math.Min(radius-dist,4.8f)*gain;
                float push=depth/dist;
                px+=a*push;py+=b*push;pz+=c*push;
                return depth;
            }
        }

        static void Spring(ref float value,ref float speed,float goal,float dt,float stiffness)
        {
            // Exact critically damped step; independent of refresh rate.
            float d=value-goal;
            float a=speed+stiffness*d;
            float decay=(float)Math.Exp(-stiffness*dt);
            value=goal+(d+dt*a)*decay;
            speed=(speed-dt*a*stiffness)*decay;
        }
        public void Reset()
        {
            previousTime=0; sideLag=sideSpeed=sweep=sweepSpeed=0;
            ContactCount=0; PeakCorrection=0;
        }

        // Only the free cloth and loose hair have inertia. Rigid gear, hands, ribbons,
        // boots and the hairline track the actual pose in the same game tick.
        public void Drape(float[] pose,float[] m,float[] dst,double time)
        {
            double elapsed=time-previousTime;
            float dt=(float)elapsed;
            previousTime=time;
            Segment r=new Segment(pose,7),l=new Segment(pose,13);
            float xx=m[9],xy=m[12],xz=m[15],yx=m[10],yy=m[13],yz=m[16];
            float zx=m[11],zy=m[14],zz=m[17];
            float ir=(float)Math.Sqrt(r.inv),il=(float)Math.Sqrt(l.inv);
            float rx=(r.u*xx+r.v*xy+r.w*xz)*ir+.0262f,ry=(r.u*yx+r.v*yy+r.w*yz)*ir+.0548f;
            float lx=(l.u*xx+l.v*xy+l.w*xz)*il-.0262f,ly=(l.u*yx+l.v*yy+l.w*yz)*il+.0548f;
            float yaw=m[28]*xx+m[31]*xy+m[34]*xz;
            float pace=Math.Min(1f,Math.Abs(ry-ly));
            float sideways=yaw*3.4f+(rx+lx)*1.4f;
            float extension=pace*2.4f+Math.Abs(yaw)*1.5f;
            if(dt<=0 || dt>.14f || float.IsNaN(dt)) {
                sideLag=sideways;sideSpeed=0;sweep=extension;sweepSpeed=0;
            } else {
                Spring(ref sideLag,ref sideSpeed,sideways,dt,15);
                Spring(ref sweep,ref sweepSpeed,extension,dt,14);
            }
            float lag=Math.Min(3,Math.Max(-3,sideLag-sideways));
            // Lift the whole tail in an arc before a rearward stride can cross it.
            // A common rotation prevents adjacent strands from being pushed to
            // opposite sides of a passing leg by a nearest-point test.
            float reachBack=Smooth((-Math.Min(ry,ly)-.12f)/.8f);
            float angle=IsRover ? .67f*reachBack : 0;
            float sn=(float)Math.Sin(angle),cs=(float)Math.Cos(angle)-1;
            int count=0;float peak=0;
            for(int i=0;i<flex.Length;i++) {
                int o=flex[i].offset;
                float gain=flex[i].weight;
                float a=flex[i].x,b=flex[i].y,left=flex[i].left;
                float x=dst[o],y=dst[o+1],z=dst[o+2];
                float dx,dy,dz;
                if(!IsRover) {
                    // Adjacent hem vertices blend the two strides continuously. Raise
                    // the front only when its corresponding knee lifts towards it.
                    float rp=Math.Max(0,a*rx+b*ry-.06f);
                    float lp=Math.Max(0,a*lx+b*ly-.06f);
                    float reach=rp+(lp-rp)*left;
                    float lift=reach*reach;
                    float expand=1.7f*lift+Math.Min(.28f,sweep*.11f)*reach;
                    dx=gain*(a*expand+lag*.16f);
                    dy=gain*b*expand;
                    dz=gain*4.2f*lift;
                } else {
                    float d=flex[i].tail ? 1f : .55f;
                    float by=this.b.Positions[o+1]+12, bz=this.b.Positions[o+2]-128;
                    float bend=flex[i].tail ? Smooth(gain*2) : gain*.69f;
                    dx=lag*gain*d;
                    dy=-sweep*gain*d+(cs*by+sn*bz)*bend;
                    dz=.3f*sweep*gain*d+(cs*bz-sn*by)*bend;
                }
                x+=dx*xx+dy*yx+dz*zx;
                y+=dx*xy+dy*yy+dz*zy;
                z+=dx*xz+dy*yz+dz*zz;
                float radius=flex[i].tail ? 10.2f : IsRover ? 7.8f : 8.25f;
                float contact=Math.Min(1,gain*2);
                float push=r.Project(ref x,ref y,ref z,radius,contact);
                push+=l.Project(ref x,ref y,ref z,radius,contact);
                if(push>0){count++;if(push>peak)peak=push;}
                dst[o]=x;dst[o+1]=y;dst[o+2]=z;
            }
            ContactCount=count;PeakCorrection=peak;
        }
    }
}

