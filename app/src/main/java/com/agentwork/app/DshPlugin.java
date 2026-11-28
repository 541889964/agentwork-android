package com.agentwork.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * DSH 插件（Dynamic Skin & Hook 包）：本应用的自定义插件格式。
 * 一个 .dsh = JSON 清单：主题颜色 + 背景 + 附加提示词 + 快捷指令。
 */
public class DshPlugin {

    public String name = "", author = "", source = "";
    public int version = 1;

    public int accent = 0xFFC0392B;
    public int bubbleUser = 0xFF8C2F24;
    public int bubbleAi = 0xFF232A33;
    public int bgColor = 0xFF0E1116;

    public String bgType = Prefs.BG_DYNAMIC; // color / image / dynamic
    public int dynScheme = 0;

    public String promptAppend = "";

    /** DeepSeek 级权限：完全接管系统提示词（permissions 含 prompt.replace 时生效） */
    public String promptReplace = "";

    /** 激活时自动下发的预设任务（permissions 含 autostart 时生效） */
    public List<String> autoTasks = new ArrayList<>();

    /** 权限清单：theme / prompt.append / prompt.replace / commands / autostart */
    public List<String> permissions = new ArrayList<>();

    public List<String[]> quickCommands = new ArrayList<>(); // [label, text]

    // ---- 权限判定 ----
    public boolean hasPerm(String p) { return permissions.contains(p); }

    // ---------- 解析 ----------
    public static DshPlugin parse(String jsonStr) {
        try {
            JSONObject o = new JSONObject(jsonStr);
            DshPlugin p = new DshPlugin();
            p.name = o.optString("name", "").trim();
            if (!"dsh".equals(o.optString("format", "dsh"))) {
                // 兼容：无 format 字段但含 colors/background 的也视为 dsh
                if (!o.has("colors") && !o.has("background")) return null;
            }
            if (p.name.isEmpty()) p.name = "未命名插件";
            p.author = o.optString("author", "");
            p.version = o.optInt("version", 1);
            JSONObject colors = o.optJSONObject("colors");
            if (colors != null) {
                p.accent = parseColor(colors.optString("accent"), p.accent);
                p.bubbleUser = parseColor(colors.optString("bubbleUser"), p.bubbleUser);
                p.bubbleAi = parseColor(colors.optString("bubbleAI"), p.bubbleAi);
                p.bgColor = parseColor(colors.optString("bgColor"), p.bgColor);
            }
            JSONObject bg = o.optJSONObject("background");
            if (bg != null) {
                String t = bg.optString("type", "dynamic");
                if (Prefs.BG_COLOR.equals(t) || Prefs.BG_IMAGE.equals(t) || Prefs.BG_DYNAMIC.equals(t)) {
                    p.bgType = t;
                }
                p.dynScheme = bg.optInt("scheme", 0);
            }
            p.promptAppend = o.optString("promptAppend", "");
            p.promptReplace = o.optString("promptReplace", "");
            JSONArray perms = o.optJSONArray("permissions");
            if (perms != null) {
                for (int i = 0; i < perms.length(); i++) {
                    String pm = perms.optString(i, "").trim();
                    if (!pm.isEmpty() && !p.permissions.contains(pm)) p.permissions.add(pm);
                }
            }
            JSONArray at = o.optJSONArray("autoTasks");
            if (at != null) {
                for (int i = 0; i < at.length(); i++) {
                    String task = at.optString(i, "").trim();
                    if (!task.isEmpty()) p.autoTasks.add(task);
                }
            }
            JSONArray qc = o.optJSONArray("quickCommands");
            if (qc != null) {
                for (int i = 0; i < qc.length(); i++) {
                    JSONObject q = qc.optJSONObject(i);
                    if (q != null) {
                        String label = q.optString("label", "").trim();
                        String text = q.optString("text", "").trim();
                        if (!label.isEmpty() && !text.isEmpty()) p.quickCommands.add(new String[]{label, text});
                    }
                }
            }
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    public static int parseColor(String s, int def) {
        try {
            if (s == null || s.isEmpty()) return def;
            if (s.startsWith("#")) {
                return (int) (0xFF000000L | Long.parseLong(s.substring(1), 16));
            }
            return (int) Long.parseLong(s);
        } catch (Exception e) {
            return def;
        }
    }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("format", "dsh");
            o.put("name", name);
            o.put("author", author);
            o.put("version", version);
            JSONObject colors = new JSONObject();
            colors.put("accent", toHex(accent));
            colors.put("bubbleUser", toHex(bubbleUser));
            colors.put("bubbleAI", toHex(bubbleAi));
            colors.put("bgColor", toHex(bgColor));
            o.put("colors", colors);
            JSONObject bg = new JSONObject();
            bg.put("type", bgType);
            bg.put("scheme", dynScheme);
            o.put("background", bg);
            o.put("promptAppend", promptAppend);
            o.put("promptReplace", promptReplace);
            o.put("permissions", new JSONArray(permissions));
            JSONArray at = new JSONArray();
            for (String t : autoTasks) at.put(t);
            o.put("autoTasks", at);
            JSONArray qc = new JSONArray();
            for (String[] cmd : quickCommands) {
                JSONObject q = new JSONObject();
                q.put("label", cmd[0]);
                q.put("text", cmd[1]);
                qc.put(q);
            }
            o.put("quickCommands", qc);
            return o;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static String toHex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }
}
