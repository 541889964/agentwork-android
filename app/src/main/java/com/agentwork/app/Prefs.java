package com.agentwork.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 设置存储：外观 / 背景分层 / 插件覆盖键 */
public class Prefs {
    private static final String NAME = "agentwork_prefs";

    // 背景类型
    public static final String BG_COLOR = "color";
    public static final String BG_IMAGE = "image";
    public static final String BG_DYNAMIC = "dynamic";

    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public void put(String k, String v) { sp.edit().putString(k, v).apply(); }
    public void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    public void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }

    public String getString(String k, String d) { return sp.getString(k, d); }
    public int getInt(String k, int d) { return sp.getInt(k, d); }
    public boolean getBool(String k, boolean d) { return sp.getBoolean(k, d); }

    public int maxSteps() { return sp.getInt("maxSteps", 20); }

    // ---- 常用访问器 ----
    public String bgType() { return sp.getString("bgType", BG_DYNAMIC); }
    public int bgColor() { return sp.getInt("bgColor", 0xFF0E1116); }
    public int dynScheme() { return sp.getInt("dynScheme", 0); }
    public String imagePath() { return sp.getString("imgPath", ""); }
    public int globalAlpha() { return sp.getInt("globalAlpha", 100); }   // 全局背景浓度 0-100
    public int maskAlpha() { return sp.getInt("maskAlpha", 120); }        // 聊天遮罩 0-255
    public int bubbleAlpha() { return sp.getInt("bubbleAlpha", 92); }     // 气泡不透明度 0-100
    public boolean separate() { return sp.getBoolean("separate", true); } // 背景分离

    // ---- 插件覆盖键（激活插件时写入，停用时清除） ----
    public int bubbleUserColor() { return sp.getInt("plBubbleUser", 0xFF8C2F24); }
    public int bubbleAiColor() { return sp.getInt("plBubbleAI", 0xFF232A33); }
    public int accentColor() { return sp.getInt("plAccent", 0xFFC0392B); }
    public String promptAppend() { return sp.getString("plPromptAppend", ""); }
    public String promptMode() { return sp.getString("plPromptMode", "append"); }   // append / replace
    public String promptReplace() { return sp.getString("plPromptText", ""); }      // replace 模式的完整接管文本
    public String autoTask() { return sp.getString("plAutoTask", ""); }             // 插件激活时待下发的自动任务
    public String quickCommands() { return sp.getString("plQuickCmds", ""); }
    public String activePlugin() { return sp.getString("plActive", ""); }

    public void clearPlugin() {
        sp.edit().remove("plBubbleUser").remove("plBubbleAI").remove("plAccent")
                .remove("plPromptAppend").remove("plQuickCmds").remove("plActive")
                .remove("plPromptMode").remove("plPromptText").remove("plAutoTask").apply();
    }
}
