package com.agentwork.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 多会话持久化：每个会话一个 JSON 文件（sessions/{id}.json），meta.json 做索引。
 * 文件层天然抗杀进程：退出/清后台/重启后原样恢复；切换会话互不干扰。
 */
public class ChatStore {

    public static final String DEFAULT_ID = "s_main";

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "sessions");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File metaFile(Context c) {
        return new File(dir(c), "meta.json");
    }

    // ---------------- 当前会话指针 ----------------
    public static String currentId(Context c) {
        Prefs p = new Prefs(c);
        String id = p.getString("curSession", "");
        return id.isEmpty() ? DEFAULT_ID : id;
    }

    public static void setCurrent(Context c, String id) {
        new Prefs(c).put("curSession", id);
    }

    public static String newId() {
        return "s" + System.currentTimeMillis();
    }

    private static File file(Context c, String id) {
        return new File(dir(c), id + ".json");
    }

    // ---------------- 会话文件读写 ----------------
    /** 异步保存单个会话：会话内容 + 索引（title 首次写入后以传入值为准） */
    public static void save(Context ctx, String id, String title, String convId,
                            JSONArray engineMsgs, java.util.List<Msg> ui) {
        try {
            final JSONObject snapshot = new JSONObject();
            snapshot.put("version", 4);
            snapshot.put("savedAt", System.currentTimeMillis());
            snapshot.put("title", title == null || title.isEmpty() ? "未命名会话" : title);
            snapshot.put("conversation_id", convId == null ? "" : convId);
            snapshot.put("engine", new JSONArray(engineMsgs == null ? "[]" : engineMsgs.toString()));
            snapshot.put("ui", Msg.listToJson(ui));
            final Context app = ctx.getApplicationContext();
            new Thread(() -> {
                try {
                    FileOutputStream fo = new FileOutputStream(file(app, id), false);
                    fo.write(snapshot.toString().getBytes("UTF-8"));
                    fo.close();
                    updateMeta(app, id, snapshot.optString("title"), snapshot.optLong("savedAt"), ui == null ? 0 : ui.size());
                } catch (Exception ignored) {
                }
            }).start();
        } catch (Exception ignored) {
        }
    }

    /** 同步读取（启动/切换恢复）。返回 null 表示无此会话 */
    public static JSONObject load(Context ctx, String id) {
        try {
            File f = file(ctx, id);
            if (!f.exists() || f.length() == 0) return null;
            FileInputStream fi = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int read = fi.read(buf);
            fi.close();
            if (read <= 0) return null;
            return new JSONObject(new String(buf, "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    /** 删除会话文件并从索引移除；若删的是当前会话，指针回落到默认 */
    public static void remove(Context ctx, String id) {
        try {
            file(ctx, id).delete();
            JSONArray list = list(ctx);
            JSONArray keep = new JSONArray();
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o != null && !id.equals(o.optString("id"))) keep.put(o);
            }
            FileOutputStream fo = new FileOutputStream(metaFile(ctx), false);
            fo.write(keep.toString().getBytes("UTF-8"));
            fo.close();
            if (id.equals(currentId(ctx))) setCurrent(ctx, DEFAULT_ID);
        } catch (Exception ignored) {
        }
    }

    // ---------------- 会话索引 ----------------
    /** meta.json 会话索引，按更新时间倒序 */
    public static JSONArray list(Context ctx) {
        try {
            File f = metaFile(ctx);
            if (!f.exists()) return new JSONArray();
            FileInputStream fi = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int read = fi.read(buf);
            fi.close();
            if (read <= 0) return new JSONArray();
            JSONArray arr = new JSONArray(new String(buf, "UTF-8"));
            // 简单插入排序（条目少）
            JSONArray sorted = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                int at = sorted.length();
                for (int j = 0; j < sorted.length(); j++) {
                    if (sorted.optJSONObject(j).optLong("updatedAt") < o.optLong("updatedAt")) { at = j; break; }
                }
                JSONArray next = new JSONArray();
                for (int j = 0; j < sorted.length(); j++) {
                    if (j == at) next.put(o);
                    next.put(sorted.get(j));
                }
                sorted = next;
            }
            return sorted;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static void updateMeta(Context app, String id, String title, long updatedAt, int count) {
        try {
            JSONArray list = list(app);
            JSONObject target = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o != null && id.equals(o.optString("id"))) { target = o; break; }
            }
            if (target == null) {
                target = new JSONObject();
                target.put("id", id);
                list.put(target);
            }
            target.put("title", title);
            target.put("updatedAt", updatedAt);
            target.put("count", count);
            FileOutputStream fo = new FileOutputStream(metaFile(app), false);
            fo.write(list.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Exception ignored) {
        }
    }

    /** 兼容旧迁移：把旧版单文件 active_session.json 导入为默认会话 */
    public static void migrateLegacy(Context ctx) {
        try {
            File old = new File(ctx.getFilesDir(), "active_session.json");
            if (!old.exists()) return;
            FileInputStream fi = new FileInputStream(old);
            byte[] buf = new byte[(int) old.length()];
            int read = fi.read(buf);
            fi.close();
            if (read <= 0) { old.delete(); return; }
            JSONObject legacy = new JSONObject(new String(buf, "UTF-8"));
            legacy.put("title", "默认会话");
            FileOutputStream fo = new FileOutputStream(file(ctx, DEFAULT_ID), false);
            fo.write(legacy.toString().getBytes("UTF-8"));
            fo.close();
            updateMeta(ctx, DEFAULT_ID, "默认会话", legacy.optLong("savedAt"),
                    legacy.optJSONArray("ui") == null ? 0 : legacy.optJSONArray("ui").length());
            old.delete();
        } catch (Exception ignored) {
        }
    }

    /** 复制选中的背景图到应用私有目录（不受系统相册权限变化影响） */
    public static boolean importImage(Context ctx, InputStream in) {
        try {
            FileOutputStream fo = new FileOutputStream(new File(ctx.getFilesDir(), "bg.jpg"), false);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            fo.close();
            in.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
