package com.agentwork.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.List;

/** 聊天列表适配器：用户气泡 / AI 气泡（Markdown 渲染+流式）/ 工具卡片 / 状态行 */
public class ChatAdapter extends BaseAdapter {

    private static final int VT_USER = 0, VT_AI = 1, VT_TOOL = 2, VT_STATUS = 3;

    private final Context ctx;
    private final List<Msg> data;
    private final Prefs prefs;
    private final int accent;

    public ChatAdapter(Context ctx, List<Msg> data, Prefs prefs) {
        this.ctx = ctx;
        this.data = data;
        this.prefs = prefs;
        this.accent = prefs.accentColor();
    }

    public void refreshAccent() { /* 颜色在 getView 动态取，无需缓存失效处理 */ }

    @Override
    public int getCount() { return data.size(); }

    @Override
    public Msg getItem(int position) { return data.get(position); }

    @Override
    public long getItemId(int position) { return position; }

    @Override
    public int getViewTypeCount() { return 4; }

    @Override
    public int getItemViewType(int position) {
        int t = data.get(position).type;
        if (t == Msg.T_USER) return VT_USER;
        if (t == Msg.T_AI) return VT_AI;
        if (t == Msg.T_TOOL) return VT_TOOL;
        return VT_STATUS;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Msg m = getItem(position);
        int vt = getItemViewType(position);
        View v = convertView;
        if (v == null) {
            LayoutInflater inf = LayoutInflater.from(ctx);
            int res = vt == VT_USER ? R.layout.item_msg_user
                    : vt == VT_AI ? R.layout.item_msg_ai
                    : vt == VT_TOOL ? R.layout.item_tool : R.layout.item_status;
            v = inf.inflate(res, parent, false);
        }

        if (vt == VT_USER) {
            TextView tv = v.findViewById(R.id.tvText);
            tv.setText(m.text);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(18));
            d.setColor(applyAlpha(prefs.bubbleUserColor(), prefs.bubbleAlpha()));
            tv.setBackground(d);
        } else if (vt == VT_AI) {
            TextView tv = v.findViewById(R.id.tvText);
            tv.setText(MarkdownLite.render(m.text, accent));
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(16));
            d.setColor(applyAlpha(prefs.bubbleAiColor(), prefs.bubbleAlpha()));
            tv.setBackground(d);
            if (m.streaming) {
                tv.append(m.text.isEmpty() ? " " : "▍");
            }
        } else if (vt == VT_TOOL) {
            TextView tvCmd = v.findViewById(R.id.tvCmd);
            TextView tvLabel = v.findViewById(R.id.tvLabel);
            TextView tvToggle = v.findViewById(R.id.tvToggle);
            TextView tvResult = v.findViewById(R.id.tvResult);
            View dot = v.findViewById(R.id.dot);

            tvCmd.setText(m.cmd);
            GradientDrawable card = new GradientDrawable();
            card.setCornerRadius(dp(10));
            card.setColor(applyAlpha(0xFF1B212B, prefs.bubbleAlpha()));
            card.setStroke(1, 0x33C0392B);
            v.findViewById(R.id.toolCard).setBackground(card);

            GradientDrawable dotD = new GradientDrawable();
            dotD.setShape(GradientDrawable.OVAL);
            int dotColor = m.running ? 0xFFE0A93B : (m.ok ? 0xFF4CAF7D : 0xFFD95555);
            dotD.setColor(dotColor);
            dot.setBackground(dotD);

            tvLabel.setText(m.running ? "执行中" : (m.ok ? "成功" : "失败"));
            tvLabel.setTextColor(dotColor);
            tvToggle.setText(m.expanded ? "收起" : "结果");

            if (m.expanded) {
                tvResult.setVisibility(View.VISIBLE);
                tvResult.setText(m.result);
                tvResult.setMaxLines(m.expanded ? Integer.MAX_VALUE : 8);
            } else {
                tvResult.setVisibility(View.GONE);
            }
        } else {
            TextView tv = v.findViewById(R.id.tvStatus);
            boolean isErr = m.text.startsWith("✗") || m.text.startsWith("已拦截") || m.text.startsWith("引擎异常")
                    || m.text.contains("失败（网络/风控）") || m.text.startsWith("已达最大步数");
            tv.setText(isErr ? m.text : (m.text.startsWith("•") ? m.text : m.text));
            tv.setTextColor(isErr ? 0xFFD95555 : prefs.accentColor());
        }
        return v;
    }

    private int applyAlpha(int color, int alphaPercent) {
        int a = (int) (255 * Math.max(15, Math.min(100, alphaPercent)) / 100f);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }
}
