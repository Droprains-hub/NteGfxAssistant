package com.yunxi.ntegfx.wuwa;

// The managed login renderer accepts only these base-colour maps.
public enum LoginTexture {
    JINHSI_SKIRT("1304_Skirt", "今汐 · 裙装", "Jinhsi · Dress"),
    JINHSI_HAIR("1304_Hair", "今汐 · 长发", "Jinhsi · Hair"),
    JINHSI_BANGS("1304_Bangs", "今汐 · 刘海", "Jinhsi · Bangs"),
    CHANGLI_UP("1205_Up", "长离 · 上衣", "Changli · Top"),
    CHANGLI_CLOTH("1205_Cloth", "长离 · 衣料", "Changli · Cloth"),
    CHANGLI_HAIR("1205_Hair", "长离 · 长发", "Changli · Hair"),
    CHANGLI_BANGS("1205_Bangs", "长离 · 刘海", "Changli · Bangs");

    public final String filename;
    public final String zh;
    public final String en;

    LoginTexture(String part, String zh, String en) {
        this.filename = "NteLogin_" + part + ".png";
        this.zh = zh;
        this.en = en;
    }

    static final String SAVED = "/UE4Game/Client/Client/Saved/";

    static String roleStatusScript(String files) {
        String dir = files + "/" + ConfigRepository.HOOK_DIRECTORY_NAME;
        return "if [ -s " + ShellEscaper.quote(dir + "/ntegfx_active")
                + " ] && [ \"$(cat " + ShellEscaper.quote(dir + "/" + ConfigRepository.HOOK_LOGIN_ROLES_FILE)
                + " 2>/dev/null)\" = 1 ]; then echo ready; fi\n";
    }

    static String statusScript(String files) {
        StringBuilder script = new StringBuilder(roleStatusScript(files));
        for (LoginTexture slot : values()) {
            script.append("if [ -s ").append(ShellEscaper.quote(files + SAVED + slot.filename))
                    .append(" ]; then echo ").append(slot.name()).append("; fi\n");
        }
        return script.toString();
    }
}
