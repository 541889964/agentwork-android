package com.agentwork.app;

import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;

/**
 * 转换引擎：把第三方主题生态（Telegram .attheme）解析并完全复刻为 DSH 插件。
 * 复刻范围：全局背景色、消息气泡双色（收/发）、背景壁纸图（base64 内嵌直接还原）、
 * 品牌强调色（取自发送气泡色相加深）。
 */
public class ThemeConverter {

    /** 识别：是否为 attheme 格式（键值行 + 可选 base64 尾块） */
    public static boolean looksLikeTheme(String content) {
        if (content == null) return false;
        if (content.trim().startsWith("{\"format\":\"dsh\"") || content.contains("\"format\": \"dsh\"")) return false;
        return content.contains("chat_inBubble") || content.contains("chat_outBubble")
                || content.contains("chat_windowBackground") || content.contains("chat_wallpaper");
    }

    /** Telegram attheme → DshPlugin。失败返回 null */
    public static DshPlugin fromAttheme(String content, String fileName) {
        try {
            DshPlugin p = new DshPlugin();
            p.name = fileName == null ? "Telegram 主题" : fileName;
            if (p.name.toLowerCase().endsWith(".attheme")) {
                p.name = p.name.substring(0, p.name.length() - 8);
            }
            p.name = p.name + " · 复刻版";
            p.author = "来源: Telegram 主题生态";
            p.bgType = Prefs.BG_DYNAMIC;

            StringBuilder b64 = new StringBuilder();
            BufferedReader r = new BufferedReader(new StringReader(content));
            String line;
            int inBubble = 0, outBubble = 0, windowBg = 0;
            boolean hasIn = false, hasOut = false, hasBg = false;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                int eq = line.indexOf('=');
                if (eq > 0 && eq < 48 && !line.contains(" ")) {
                    String key = line.substring(0, eq).trim();
                    String val = line.substring(eq + 1).trim();
                    int color = parseArgb(val);
                    if (color == Integer.MIN_VALUE) continue;
                    switch (key) {
                        case "chat_inBubble":
                            inBubble = color; hasIn = true; break;
                        case "chat_outBubble":
                            outBubble = color; hasOut = true; break;
                        case "chat_windowBackground":
                            windowBg = color; hasBg = true; break;
                        default:
                            break;
                    }
                } else if (line.length() > 200) {
                    // attheme 的背景壁纸以长 base64 行内嵌，聚合后还原
                    b64.append(line.replaceAll("\\s", ""));
                }
            }
            r.close();

            if (hasIn) p.bubbleAi = solidify(inBubble, 0xFF232A33);
            if (hasOut) p.bubbleUser = solidify(outBubble, 0xFF8C2F24);
            if (hasBg) {
                p.bgColor = solidify(windowBg, 0xFF0E1116);
            }

            // 强调色取发送气泡色相（确保与主题观感一致）
            p.accent = shiftToward(p.bubbleUser, 0xFFC0392B);

            // 壁纸图：能解出来就切到静态图模式（完全复刻原主题背景）
            if (b64.length() > 0) {
                try {
                    byte[] img = Base64.decode(b64.toString(), Base64.DEFAULT);
                    if (img.length > 512 && PluginManager.saveThemeWallpaper(img)) {
                        p.bgType = Prefs.BG_IMAGE;
                    }
                } catch (Exception ignored) {
                }
            } else if (hasBg) {
                p.bgType = Prefs.BG_COLOR;
            }

            p.promptAppend = "当前界面主题由 DSH 插件「" + p.name + "」提供，与用户对话风格保持简洁专业。";
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    /** 输出为标准 DSH JSON（安装落盘用），壁纸图直接引用已存文件 */
    public static String toDshJson(DshPlugin p) {
        JSONObject o = p.toJson();
        try {
            o.getJSONObject("background").put("type", p.bgType);
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    // ---------- 工具 ----------
    private static int parseArgb(String v) {
        try {
            if (v.contains(",")) v = v.split(",")[0].trim();
            long x = Long.parseLong(v);
            return (int) x;
        } catch (Exception e) {
            return Integer.MIN_VALUE;
        }
    }

    /** Telegram 气泡色常带 alpha 通道（0=白等），统一实心化到可视色 */
    private static int solidify(int argb, int def) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        if (a < 30 && r + g + b > 700) return 0xFFF2F2F0; // 近透明白 → 浅色
        if (a < 30) return def;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 保留被取色者色相，亮度向强调色基线靠拢（避免纯白/纯黑做强调色不可读） */
    private static int shiftToward(int from, int base) {
        int r = (from >> 16) & 0xFF, g = (from >> 8) & 0xFF, b = from & 0xFF;
        int lum = (r * 299 + g * 587 + b * 114) / 1000;
        if (lum > 200 || lum < 40) {
            int br = (base >> 16) & 0xFF, bg = (base >> 8) & 0xFF, bb = base & 0xFF;
            return 0xFF000000 | (((r + br) / 2) << 16) | (((g + bg) / 2) << 8) | ((b + bb) / 2);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
