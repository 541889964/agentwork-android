package com.agentwork.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * DSH 插件管理器：安装 / 列表 / 激活 / 停用 / 删除 / 网络下载。
 * 激活 = 把插件的颜色/背景/提示词/快捷指令写入 Prefs 覆盖键（立即全局生效）。
 */
public class PluginManager {

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "plugins");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static boolean install(Context c, String jsonStr, String fileName) {
        DshPlugin p = DshPlugin.parse(jsonStr);
        if (p == null) return false;
        if (fileName != null && fileName.toLowerCase().endsWith(".dsh")) {
            fileName = fileName.substring(0, fileName.length() - 4);
        }
        try {
            String safe = p.name.replaceAll("[^\\w\\u4e00-\\u9fa5 \\-·]", "") + ".dsh";
            FileOutputStream fo = new FileOutputStream(new File(dir(c), safe), false);
            fo.write(jsonStr.getBytes("UTF-8"));
            fo.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static java.util.List<File> list(Context c) {
        File[] fs = dir(c).listFiles();
        java.util.List<File> out = new java.util.ArrayList<>();
        if (fs != null) {
            java.util.Arrays.sort(fs, (a, b) -> b.getName().compareTo(a.getName()));
            for (File f : fs) if (f.getName().endsWith(".dsh")) out.add(f);
        }
        return out;
    }

    public static DshPlugin load(Context c, File f) {
        try {
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream fi = new java.io.FileInputStream(f);
            int n = fi.read(buf);
            fi.close();
            if (n <= 0) return null;
            return DshPlugin.parse(new String(buf, "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    public static void remove(Context c, File f) {
        f.delete();
        Prefs p = new Prefs(c);
        DshPlugin active = null;
        String act = p.activePlugin();
        if (act.equals(f.getName())) p.clearPlugin();
    }

    /** 激活：写入 Prefs 覆盖键 */
    public static void activate(Context c, File f) {
        DshPlugin d = load(c, f);
        if (d == null) return;
        Prefs p = new Prefs(c);
        p.put("plBubbleUser", d.bubbleUser);
        p.put("plBubbleAI", d.bubbleAi);
        p.put("plAccent", d.accent);
        p.put("plPromptAppend", d.promptAppend);
        JSONArray qc = new JSONArray();
        for (String[] cmd : d.quickCommands) {
            try {
                JSONObject q = new JSONObject();
                q.put("label", cmd[0]);
                q.put("text", cmd[1]);
                qc.put(q);
            } catch (Exception ignored) {
            }
        }
        p.put("plQuickCmds", qc.toString());
        // DeepSeek 级权限：提示词接管模式
        if (d.hasPerm("prompt.replace") && !d.promptReplace.isEmpty()) {
            p.put("plPromptMode", "replace");
            p.put("plPromptText", d.promptReplace);
        } else if (d.hasPerm("prompt.append") && !d.promptAppend.isEmpty()) {
            p.put("plPromptMode", "append");
            p.put("plPromptText", d.promptAppend);
        } else {
            p.put("plPromptMode", "append");
            p.put("plPromptText", "");
        }
        // 自动任务（激活时下发一次）
        p.put("plAutoTask", (!d.autoTasks.isEmpty() && d.hasPerm("autostart")) ? d.autoTasks.get(0) : "");
        p.put("plActive", f.getName());
        // 背景随插件切换
        if (Prefs.BG_IMAGE.equals(d.bgType)) {
            File wall = new File(c.getFilesDir(), "theme_wallpaper.jpg");
            if (wall.exists()) {
                p.put("imgPath", wall.getAbsolutePath());
                p.put("bgType", Prefs.BG_IMAGE);
            } else {
                p.put("bgType", Prefs.BG_COLOR);
                p.put("bgColor", d.bgColor);
            }
        } else if (Prefs.BG_COLOR.equals(d.bgType)) {
            p.put("bgType", Prefs.BG_COLOR);
            p.put("bgColor", d.bgColor);
        } else {
            p.put("bgType", Prefs.BG_DYNAMIC);
            p.put("dynScheme", Math.max(0, Math.min(BgView.SCHEMES.length - 1, d.dynScheme)));
        }
    }

    public static void deactivate(Context c) {
        new Prefs(c).clearPlugin();
    }

    /** 主题壁纸落盘（Telegram 转换出来的背景图） */
    public static boolean saveThemeWallpaper(byte[] bytes) {
        try {
            File f = new File(AppHolder.ctx().getFilesDir(), "theme_wallpaper.jpg");
            FileOutputStream fo = new FileOutputStream(f, false);
            fo.write(bytes);
            fo.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 通用网络下载（GitHub raw / API） */
    public static String httpGet(String url) throws Exception {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        Request req = new Request.Builder().url(url)
                .header("User-Agent", "AgentWork/3.0 (Android)")
                .header("Accept", "application/vnd.github.v3+json")
                .build();
        Response resp = client.newCall(req).execute();
        if (resp.code() != 200) {
            int code = resp.code();
            if (resp.body() != null) resp.body().string();
            resp.close();
            throw new Exception("HTTP " + code);
        }
        InputStream in = resp.body().byteStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        resp.close();
        return bo.toString("UTF-8");
    }

    /** 应用持有一个静态 Context 供工具类使用（Application 级） */
    public static class AppHolder {
        private static Context app;
        public static void init(Context c) { app = c.getApplicationContext(); }
        public static Context ctx() { return app; }
    }
}
