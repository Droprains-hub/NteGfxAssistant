package com.yunxi.ntegfx.wuwa;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Static reader for a narrow WWMI-Tools layout. Never evaluates commands or extracts ZIP paths. */
public final class WwmiMeshReader {
    static final String[] names={"index","position","blend","vector","color","texcoord"};
    static final String[] formats={"r32_uint","r32g32b32_float","r8_uint","r8g8b8a8_snorm","r8g8b8a8_unorm","r16g16_float"};
    static final int[] uvOffsets={0,2,8,10,12,14};
    static final int[] strides={12,12,8,8,4,16};
    static void require(boolean ok,String why) {
        if(!ok) throw new IllegalArgumentException(why);
    }
    static String path(String raw){
        String s=raw.replace('\\','/').toLowerCase(Locale.ROOT);
        require(s.length()<=512 && !s.startsWith("/") && !s.contains(":") && !s.contains("\0"),"path");
        List<String> pieces=new ArrayList<>();
        for(String p:s.split("/")){
            if(p.isEmpty()||p.equals("."))continue;
            require(!p.equals(".."),"parent-path");
            pieces.add(p);
        }
        return String.join("/",pieces);
    }
    static ByteBuffer read(ZipFile z,ZipEntry e,int limit,String id)throws IOException{
        require(e!=null,"missing-"+id);
        long size=e.getSize();
        require(size>0 && size<=limit,"size-"+id);
        byte[] data=new byte[(int)size];
        try(DataInputStream in=new DataInputStream(z.getInputStream(e))){
            in.readFully(data);require(in.read()==-1,"length-"+id);
        }
        CRC32 crc=new CRC32();crc.update(data);
        require(crc.getValue()==e.getCrc(),"crc-"+id);
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    }
    static float half(short bits){
        int sign=(bits&32768)==0?1:-1, exp=(bits>>10)&31, frac=bits&1023;
        require(exp!=31,"uv-nonfinite");
        return sign*Math.scalb((float)(exp==0?frac:1024+frac),exp==0?-24:exp-25);
    }
    public static final class Mesh {
        ByteBuffer[] buf=new ByteBuffer[6];
        List<int[]> draws=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        List<Integer> components=new ArrayList<>();
        int count,triangles,maxJoint,dds,hlsl;
        boolean skeleton;
        int influences = 4;
        String[] jointNames = new String[0];
        void load(File input)throws IOException{ load(input,null); }
        void load(File input,String selectedIni)throws IOException{
            Map<String,ZipEntry> files=new HashMap<>();
            List<String> configs=new ArrayList<>();
            try(ZipFile z=new ZipFile(input)){
                require(z.size()>0 && z.size()<=4096,"zip-count");
                Enumeration<? extends ZipEntry> entries=z.entries();
                while(entries.hasMoreElements()){
                    ZipEntry e=entries.nextElement();
                    if(e.isDirectory())continue;
                    String p=path(e.getName());
                    if(("/"+p).contains("/disabled"))continue;
                    require(files.put(p,e)==null,"ambiguous-zip-path");
                    if(p.endsWith(".ini") && (selectedIni==null || p.equals(path(selectedIni))))configs.add(p);
                    if(p.endsWith(".dds"))dds++;
                    if(p.endsWith(".hlsl"))hlsl++;
                }
                require(configs.size()==1,"need-one-ini");
                String ini=configs.get(0),base=ini.substring(0,ini.lastIndexOf('/')+1);
                ZipEntry joints=files.get(base+"joints.txt");
                if(joints!=null && joints.getSize()>0 && joints.getSize()<=32768) {
                    String[] lines=new String(read(z,joints,32768,"joints").array(),StandardCharsets.UTF_8)
                            .replace("\ufeff","").split("\\r?\\n");
                    if(lines.length<=256) jointNames=lines;
                }
                Map<String,Map<String,String>> sections=new HashMap<>();
                Map<String,String> current=null;
                String section="", comment="";
                int component=-1;
                String text=new String(read(z,files.get(ini),2097152,"ini").array(),StandardCharsets.UTF_8);
                for(String raw:text.replace("\ufeff","").split("\n")){
                    String line=raw.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
                    if(raw.trim().startsWith(";")) comment=raw.trim().substring(1).trim();
                    if(line.startsWith("[")&&line.endsWith("]")){
                        String key=line.substring(1,line.length()-1).trim();
                        current=new HashMap<>();
                        component=key.matches("textureoverridecomponent[0-9]{1,3}") ?
                            Integer.parseInt(key.substring("textureoverridecomponent".length())) : -1;
                        section=raw.trim().split(";",2)[0].trim();
                        comment="";
                        if(key.startsWith("resource"))require(sections.put(key,current)==null,"ambiguous-resource");
                        if(key.contains("mergeskeleton")||key.contains("mergedskeleton"))skeleton=true;
                        continue;
                    }
                    String[] kv=line.split("=",2);
                    if(kv.length!=2||current==null)continue;
                    String prop=kv[0].trim(),val=kv[1].trim();
                    if(prop.equals("drawindexed")){
                        String[] args=val.split(",",-1);
                        require(args.length==3 && args[2].trim().equals("0"),"unsupported-draw");
                        require(draws.size()<4096,"draw-count");
                        String label=comment.isEmpty()?section:comment;
                        components.add(component);
                        labels.add(label.substring(0,Math.min(label.length(),64)));
                        comment="";
                        draws.add(new int[]{Integer.parseInt(args[0].trim()),Integer.parseInt(args[1].trim())});
                    }else if(prop.equals("format")||prop.equals("filename")||prop.equals("stride")){
                        require(current.put(prop,val)==null,"duplicate-field");
                    }
                }
                for(int i=0;i<names.length;i++){
                    String n=names[i];
                    Map<String,String> r=sections.get("resource"+n+"buffer");
                    require(r!=null && r.containsKey("filename"),"resource-"+n);
                    String format=r.getOrDefault("format","");
                    if(format.startsWith("dxgi_format_"))format=format.substring(12);
                    int stride=strides[i];
                    if(i==2 && "16".equals(r.get("stride"))) {
                        stride=16;
                        influences=8;
                    }
                    require(formats[i].equals(format) && String.valueOf(stride).equals(r.get("stride")),"layout-"+n);
                    String ref=r.get("filename");
                    if(ref.startsWith("\"")&&ref.endsWith("\"")&&ref.length()>=2)ref=ref.substring(1,ref.length()-1);
                    buf[i]=read(z,files.get(path(base+ref)),i==0?7200000:300000*stride,n);
                    require(buf[i].capacity()%stride==0,"stride-"+n);
                    int size=buf[i].capacity()/stride;
                    if(i==0)triangles=size;
                    if(i==1)count=size;
                    if(i>1)require(count==size,"vertex-count-"+n);
                }
            }
            for(int i=0;i<triangles*3;i++){
                int idx=buf[0].getInt(i*4);
                require(idx>=0 && idx<count,"index-range");
            }
            for(int i=0;i<count;i++){
                for(int j=0;j<3;j++)require(Math.abs(buf[1].getFloat(i*12+j*4)) < 1e7f,"position-nonfinite");
                int sum=0;
                int off=i*influences*2;
                for(int j=0;j<influences;j++){
                    int w=buf[2].get(off+influences+j)&255;sum+=w;
                    if(w>0)maxJoint=Math.max(maxJoint,buf[2].get(off+j)&255);
                }
                require(sum>=253 && sum<=257,"weight-sum");
                for(int j:uvOffsets)half(buf[5].getShort(i*16+j));
            }
            int end=0;
            for(int[] d:draws){
                require(d[0]>=0 && d[0]%3==0 && d[1]==end && d[0]<=3*triangles-end,"draw-range");
                end+=d[0];
            }
            require(end>0 && end==3*triangles,"draw-coverage");
            // WWMI exports empty components as no-op draws. Validate the
            // cursor even for these, then compact all three lists in sync.
            for(int i=draws.size()-1;i>=0;i--) if(draws.get(i)[0]==0){
                draws.remove(i);
                labels.remove(i);
                components.remove(i);
            }
        }
    }
}
