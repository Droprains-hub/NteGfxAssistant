package com.yunxi.ntegfx.wuwa;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** UE chooses the rendering backend before the in-game graphics callbacks run. */
final class VulkanStartup {
    private static final String SECTION = "[/Script/Engine.RendererSettings]";
    private static final String KEY = "r.Android.VulkanSetting";
    private static final String ON = KEY + "=1";
    private static final Pattern HEADER = Pattern.compile("(?m)^[ \\t]*(\\[[^\\r\\n]+?])[ \\t]*(?:\\r?\\n|$)");
    private static final Pattern SETTING = Pattern.compile("(?im)^[ \\t]*r\\.Android\\.VulkanSetting[ \\t]*=[^\\r\\n]*(?:\\r?\\n|$)");
    private static final String NEW_SECTION = "new-section";
    private static final String NEW_LINE = "new-line";

    final String content;
    // null = no override owned by us, "" = key inserted in an existing section.
    final String previous;

    private VulkanStartup(String content, String previous) {
        this.content = content;
        this.previous = previous;
    }

    static VulkanStartup edit(String input, boolean enable, String previous) {
        if (!enable && previous == null) return new VulkanStartup(input, null);
        String eol = input.contains("\r\n") ? "\r\n" : "\n";
        String bom = input.startsWith("\uFEFF") ? "\uFEFF" : "";
        String text = input.substring(bom.length());
        Matcher sections = HEADER.matcher(text);
        int start = -1, end = text.length(), header = -1;
        while (sections.find()) {
            if (SECTION.equalsIgnoreCase(sections.group(1))) {
                header = sections.start();
                start = sections.end();
                end = text.length();
            } else if (start >= 0 && end == text.length()) {
                end = sections.start();
            }
        }
        if (start < 0) {
            if (!enable) return new VulkanStartup(input, null);
            boolean needsBreak = !text.isEmpty() && !text.endsWith("\n");
            return new VulkanStartup(input + (needsBreak ? eol : "") + SECTION + eol + ON + eol,
                    needsBreak ? NEW_LINE : NEW_SECTION);
        }
        Matcher line = SETTING.matcher(text).region(start, end);
        int from = -1, to = -1;
        while (line.find()) { from = line.start(); to = line.end(); }
        if (from < 0) {
            if (!enable) return new VulkanStartup(input, null);
            String separator = text.charAt(start - 1) == '\n' ? "" : eol;
            return new VulkanStartup(bom + text.substring(0, start) + separator + ON + eol
                    + text.substring(start), separator.isEmpty() ? "" : "header-only");
        }
        String current = text.substring(from, to);
        boolean on = current.trim().equalsIgnoreCase(ON);
        if (enable) {
            if (on) return new VulkanStartup(input, previous);
            String suffix = current.endsWith("\r\n") ? "\r\n" : current.endsWith("\n") ? "\n" : "";
            return new VulkanStartup(bom + text.substring(0, from) + ON + suffix + text.substring(to), current);
        }
        // Do not undo a newer change made by the game or the user.
        if (!on) return new VulkanStartup(input, null);
        String replacement = previous;
        if (NEW_SECTION.equals(previous) || NEW_LINE.equals(previous)) {
            replacement = "";
            if ((text.substring(start, from) + text.substring(to, end)).trim().isEmpty()) {
                from = header;
                if (NEW_LINE.equals(previous) && end == text.length()
                        && text.substring(0, from).endsWith(eol)) from -= eol.length();
                to = end;
            }
        } else if ("header-only".equals(previous)) {
            replacement = "";
            if (from == start && to == text.length()) from -= eol.length();
        } else if (!previous.isEmpty() && !previous.endsWith("\n") && to < text.length()) {
            replacement += eol;
        }
        return new VulkanStartup(bom + text.substring(0, from) + replacement + text.substring(to), null);
    }
}
