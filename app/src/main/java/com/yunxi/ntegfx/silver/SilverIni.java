package com.yunxi.ntegfx.silver;

import java.util.*;
import java.util.regex.*;

public final class SilverIni {
    public static final String[] GROUPS = {"Resolution","ViewDistance","AntiAliasing","Shadow",
        "GlobalIllumination","RayTracing","Reflection","PostProcess","Texture","Effects",
        "Foliage","Shading","Landscape"};
    private static final Pattern LINE = Pattern.compile("(?m)^([ \\t]*)([\\w.]+)([ \\t]*=[ \\t]*)([^;#\\r\\n]*?)([ \\t]*(?:[;#].*)?)$|^\\s*\\[([^\\]]+)\\][^\\r\\n]*$");
    private static final String ENGINE = "/Script/Engine.GameUserSettings";
    public static Map<String,String> read(String text) {
        Map<String,String> result = new LinkedHashMap<>();
        scan(text, result, Collections.emptyMap());
        if (!result.containsKey("FrameRateLimit") || !result.containsKey("sg.ShadowQuality"))
            throw new IllegalArgumentException("无法识别 GUS 配置");
        return result;
    }
    public static String edit(String text, Map<String,String> changes) {
        Map<String,String> old = read(text);
        Map<String,String> patch = new HashMap<>();
        for (Map.Entry<String,String> item : changes.entrySet()) {
            String key = item.getKey(), v = item.getValue();
            if (!old.containsKey(key) || key.startsWith("Last")) throw new IllegalArgumentException(key);
            if (old.get(key).equals(v)) continue;
            boolean fps = key.equals("FrameRateLimit"), size = key.startsWith("ResolutionSize");
            int min = size ? 320 : fps ? 15 : 0;
            int max = size ? 4096 : fps ? 144 : key.equals("sg.ResolutionQuality") ? 100 : 3;
            if (!v.matches("[0-9]{1,4}") || Integer.parseInt(v)<min || Integer.parseInt(v)>max)
                throw new IllegalArgumentException(key+" 请输入 "+min+"–"+max+" 的整数");
            patch.put(key, fps ? v+".000000" : v);
            if(size && old.containsKey("LastUserConfirmed"+key)) patch.put("LastUserConfirmed"+key,v);
        }
        return scan(text, new HashMap<>(), patch);
    }
    private static String scan(String text, Map<String,String> out, Map<String,String> patch) {
        String section = "";
        int offset = text.startsWith("\uFEFF") ? 1 : 0;
        Matcher m = LINE.matcher(text.substring(offset));
        StringBuilder buf = new StringBuilder();
        int pos = 0;
        while(m.find()) {
            if(m.group(6)!=null) {section=m.group(6); continue;}
            String k=m.group(2);
            if ("ScalabilityGroups".equals(section)) {
                if (!k.startsWith("sg.") || !k.endsWith("Quality") || k.length()<11 ||
                    !Arrays.asList(GROUPS).contains(k.substring(3,k.length()-7))) continue;
            } else if (!ENGINE.equals(section) || !k.matches("FrameRateLimit|(LastUserConfirmed)?ResolutionSize[XY]")) continue;
            if(out.put(k,m.group(4))!=null) throw new IllegalArgumentException("重复字段 "+k);
            if(patch.containsKey(k)) {
                buf.append(text,pos,offset+m.start(4)).append(patch.get(k));
                pos=offset+m.end(4);
            }
        }
        return buf.append(text.substring(pos)).toString();
    }
}
