package com.agentwork.app;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;

/** 轻量渲染：代码块深色卡片化 + 简单加粗，不引任何库 */
public class MarkdownLite {

    private static final int CODE_BG = 0xFF161B22;
    private static final int CODE_FG = 0xFF9ECBFF;

    /** 把 AI 文本转成带样式的 Spannable：```代码块``` 深色等宽染色，**加粗**生效 */
    public static SpannableStringBuilder render(String raw, int accent) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (raw == null) return sb;
        int i = 0;
        while (true) {
            int start = raw.indexOf("```", i);
            if (start == -1) {
                appendPlain(sb, raw.substring(i), accent);
                break;
            }
            appendPlain(sb, raw.substring(i, start), accent);
            // 跳过语言标识行
            int bodyStart = raw.indexOf('\n', start);
            if (bodyStart == -1) break;
            int end = raw.indexOf("```", bodyStart);
            if (end == -1) end = raw.length();
            String code = raw.substring(bodyStart + 1, end);
            int from = sb.length();
            sb.append(code);
            sb.setSpan(new TypefaceSpan("monospace"), from, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new BackgroundColorSpan(CODE_BG), from, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(CODE_FG), from, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("\n");
            i = (end >= raw.length()) ? raw.length() : end + 3;
        }
        return sb;
    }

    private static void appendPlain(SpannableStringBuilder sb, String text, int accent) {
        // 处理 **加粗**
        int i = 0;
        while (true) {
            int b = text.indexOf("**", i);
            if (b == -1 || b + 2 >= text.length()) {
                if (i < text.length()) sb.append(text.substring(i));
                break;
            }
            int e = text.indexOf("**", b + 2);
            if (e == -1) {
                if (i < text.length()) sb.append(text.substring(i));
                break;
            }
            if (b > i) sb.append(text.substring(i, b));
            int from = sb.length();
            sb.append(text.substring(b + 2, e));
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), from, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(accent), from, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = e + 2;
        }
    }
}
