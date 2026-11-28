package com.agentwork.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 主界面：聊天 + 会话持久化恢复 + 插件快捷指令条 + 流式打字机 + 工具确认弹窗 + 背景系统。
 */
public class MainActivity extends Activity {

    private BgView bgView;
    private View mask;
    private ListView list;
    private EditText etInput;
    private TextView btnSend;
    private TextView tvEngineState;
    private LinearLayout quickBar;

    private Prefs prefs;
    private AgentEngine engine;
    private ChatAdapter adapter;
    private final List<Msg> msgs = new ArrayList<>();
    private boolean sending = false;
    private String streamBuf = "";
    private int streamTarget = -1; // 流式中的 Msg 索引
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable flushRun = () -> adapter.notifyDataSetChanged();

    // 快捷指令（内置 + 插件提供）
    private static final String[][] BUILTIN_QUICK = {
            {"磁盘体检", "帮我做一次磁盘占用体检，列出最占空间的目录和文件"},
            {"系统速览", "快速汇总当前系统信息：内存、存储、网络、电池"},
            {"最近文件", "看看最近 24 小时内改动的文件有哪些"},
    };

    private String sessionId = ChatStore.DEFAULT_ID;   // 当前会话 id
    private String sessionTitle = "";                  // 自动取首条用户消息前 16 字

    /** 项目市场跳转过来的部署任务（静态接力） */
    public static String[] pendingDeploy = null; // [repoName, repoUrl]

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PluginManager.AppHolder.init(this);
        prefs = new Prefs(this);
        setContentView(R.layout.activity_main);

        engine = new AgentEngine();
        engine.setMaxSteps(prefs.maxSteps());
        boolean ready = engine.autoDigToken();

        ChatStore.migrateLegacy(this); // 旧版单会话文件 → 多会话体系
        sessionId = ChatStore.currentId(this);

        bgView = findViewById(R.id.bgView);
        mask = findViewById(R.id.mask);
        list = findViewById(R.id.list);
        etInput = findViewById(R.id.etInput);
        btnSend = findViewById(R.id.btnSend);
        tvEngineState = findViewById(R.id.tvEngineState);
        quickBar = findViewById(R.id.quickBar);

        adapter = new ChatAdapter(this, msgs, prefs);
        list.setAdapter(adapter);

        applyBackground();
        applyEngineState(ready);

        restoreSession();
        buildQuickBar();

        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.btnSessions).setOnClickListener(v ->
                startActivity(new Intent(this, SessionsActivity.class)));
        findViewById(R.id.btnNew).setOnClickListener(v -> confirmNewSession());
        btnSend.setOnClickListener(v -> {
            if (sending) { engine.stop(); return; }
            send();
        });

        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Msg m = adapter.getItem(position);
            showMsgMenu(m, position);
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 会话页可能切换了会话：指针变化则整体重载
        if (!sessionId.equals(ChatStore.currentId(this))) {
            sessionId = ChatStore.currentId(this);
            reloadSession();
            return;
        }
        // 设置页/插件页改动后回来即时生效
        prefs = new Prefs(this);
        engine.setMaxSteps(prefs.maxSteps());
        adapter = new ChatAdapter(this, msgs, prefs);
        list.setAdapter(adapter);
        adapter.notifyDataSetChanged();
        applyBackground();
        buildQuickBar();
        // 项目市场/插件一键任务：市场侧已组装完整任务文本，直接下发
        if (pendingDeploy != null) {
            String task = pendingDeploy[1];
            pendingDeploy = null;
            etInput.setText(task);
            send();
        }
    }

    // ---------------- 背景与遮罩 ----------------
    private void applyBackground() {
        bgView.apply(prefs);
        int maskA = prefs.separate() ? prefs.maskAlpha() : 255;
        mask.setBackgroundColor(Color.argb(maskA, 0x08, 0x0B, 0x10));
    }

    // ---------------- 会话恢复 / 重载（痛点核心） ----------------
    private void restoreSession() {
        JSONObject saved = ChatStore.load(this, sessionId);
        if (saved == null) {
            addStatus("• 新会话就绪。引擎已就位，直接下发任务。");
            return;
        }
        engine.setConversationId(saved.optString("conversation_id", ""));
        JSONArray engineMsgs = saved.optJSONArray("engine");
        if (engineMsgs != null) engine.restore(engineMsgs);
        JSONArray ui = saved.optJSONArray("ui");
        if (ui != null) {
            for (int i = 0; i < ui.length(); i++) {
                JSONObject o = ui.optJSONObject(i);
                if (o != null) msgs.add(Msg.fromJson(o));
            }
            // 恢复会话标题：取第一条用户消息
            for (int i = 0; i < msgs.size(); i++) {
                if (msgs.get(i).type == Msg.T_USER) {
                    sessionTitle = abbreviate(msgs.get(i).text);
                    break;
                }
            }
        }
        addStatus("• 已恢复「" + (sessionTitle.isEmpty() ? "会话" : sessionTitle)
                + "」，上下文续接完成，直接继续对话即可。");
    }

    private void reloadSession() {
        engine.reset();
        msgs.clear();
        streamTarget = -1;
        sessionTitle = "";
        restoreSession();
        adapter.notifyDataSetChanged();
        applyBackground();
        buildQuickBar();
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 16 ? s.substring(0, 16) + "…" : s;
    }

    private void saveSession() {
        if (sessionTitle.isEmpty()) {
            for (Msg m : msgs) {
                if (m.type == Msg.T_USER) { sessionTitle = abbreviate(m.text); break; }
            }
        }
        ChatStore.save(this, sessionId, sessionTitle, engine.getConversationId(), engine.exportMessages(), msgs);
    }

            // ---------------- 发送与引擎回调 ----------------
    private void send() {
        String text = etInput.getText().toString().trim();
        if (text.isEmpty()) return;
        etInput.setText("");
        msgs.add(new Msg(Msg.T_USER, text));
        setSending(true);
        saveSession();
        adapter.notifyDataSetChanged();

        final Msg[] activeToolMsg = {null};

        String sysOverride = null;
        if ("replace".equals(prefs.promptMode()) && !prefs.promptReplace().isEmpty()) {
            sysOverride = prefs.promptReplace();
        } else if (!prefs.promptAppend().isEmpty()) {
            sysOverride = AgentEngine.SYSTEM_PROMPT + "
【附加指令】
" + prefs.promptAppend();
        }

        engine.startAgent(text, new AgentEngine.Callback() {
            @Override public void onThinking(int step) {
                runOnUiThread(() -> {
                    tvEngineState.setText("Agent 正在深度执行 (Step " + step + ")...");
                    tvEngineState.setTextColor(prefs.accentColor());
                });
            }

            @Override public void onPartial(String delta) {
                runOnUiThread(() -> {
                    Msg last = msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
                    if (last != null && last.type == Msg.T_AI && last.streaming) {
                        last.text += delta;
                    } else {
                        Msg m = new Msg(Msg.T_AI, delta);
                        m.streaming = true;
                        msgs.add(m);
                    }
                    ui.removeCallbacks(flushRun);
                    ui.postDelayed(flushRun, 90);
                });
            }

            @Override public void onAiMessage(String fullText) {
                runOnUiThread(() -> {
                    Msg last = msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
                    if (last != null && last.type == Msg.T_AI && last.streaming) {
                        last.streaming = false;
                        last.text = fullText;
                    } else if (fullText != null && !fullText.trim().isEmpty() && !fullText.contains("```bash")) {
                        msgs.add(new Msg(Msg.T_AI, fullText));
                    }
                    adapter.notifyDataSetChanged();
                });
            }

            @Override public void onToolConfirm(String cmd, AgentEngine.Confirm c) {
                runOnUiThread(() -> showConfirmDialog(cmd, c));
            }

            @Override public void onToolCall(String cmd) {
                runOnUiThread(() -> {
                    if (activeToolMsg[0] == null) {
                        activeToolMsg[0] = new Msg(Msg.T_TOOL, "");
                        activeToolMsg[0].cmd = "▶ 正在执行底层指令链...";
                        activeToolMsg[0].result = ""; 
                        activeToolMsg[0].running = true;
                        msgs.add(activeToolMsg[0]);
                    }
                    activeToolMsg[0].result += "【执行命令】
" + cmd + "

";
                    adapter.notifyDataSetChanged();
                });
            }

            @Override public void onToolResult(String cmd, boolean ok, String result) {
                runOnUiThread(() -> {
                    if (activeToolMsg[0] != null) {
                        activeToolMsg[0].result += "【执行结果】" + (ok ? "✅" : "❌") + "
" + result + "

";
                        if (!ok) {
                            activeToolMsg[0].cmd = "▶ 执行遇到阻碍，正在尝试自愈...";
                        }
                    }
                    adapter.notifyDataSetChanged();
                });
            }

            @Override public void onFinalAnswer(String answer) {
                runOnUiThread(() -> {
                    if (activeToolMsg[0] != null) {
                        activeToolMsg[0].cmd = "✅ 执行链路已完成 (点击查看详情)";
                        activeToolMsg[0].running = false;
                        activeToolMsg[0].ok = true;
                        activeToolMsg[0].expanded = false; 
                        activeToolMsg[0] = null; 
                    }
                    setSending(false);
                    saveSession();
                });
            }

            @Override public void onError(String msg) {
                runOnUiThread(() -> {
                    if (activeToolMsg[0] != null) {
                        activeToolMsg[0].cmd = "❌ 执行链路异常中断";
                        activeToolMsg[0].running = false;
                        activeToolMsg[0].ok = false;
                        activeToolMsg[0].result += "
[异常] " + msg;
                        activeToolMsg[0].expanded = true; 
                        activeToolMsg[0] = null;
                    } else {
                        msgs.add(new Msg(Msg.T_STATUS, "✗ " + msg));
                    }
                    setSending(false);
                    adapter.notifyDataSetChanged();
                    saveSession();
                });
            }
        }, sysOverride);
    }

    /** 状态行去重：连续多条仅保留最后两条 */
    private void trimStatus() {
        int count = 0;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            if (msgs.get(i).type == Msg.T_STATUS) {
                count++;
                if (count > 2) msgs.remove(i);
            } else break;
        }
    }

    private void setSending(boolean s) {
        sending = s;
        btnSend.setText(s ? "停止" : "发送");
        btnSend.setBackgroundColor(s ? 0xFF555F6B : prefs.accentColor());
    }

    private void applyEngineState(boolean ready) {
        tvEngineState.setText(ready ? "私有通道 · 已连接" : "私有通道 · 未就绪（需 Root）");
        tvEngineState.setTextColor(ready ? 0xFF4CAF7D : 0xFFD95555);
    }

    // ---------------- 交互弹窗 ----------------
    private void showConfirmDialog(String cmd, AgentEngine.Confirm c) {
        new AlertDialog.Builder(this)
                .setTitle("敏感命令确认")
                .setMessage("Agent 请求执行：\n\n" + cmd + "\n\n该命令涉及系统级操作，允许执行吗？")
                .setPositiveButton("允许执行", (d, w) -> c.allow(true))
                .setNegativeButton("拒绝", (d, w) -> c.allow(false))
                .setCancelable(false)
                .show();
    }

    private void confirmNewSession() {
        new AlertDialog.Builder(this)
                .setTitle("新会话")
                .setMessage("创建新会话？当前会话会保留在「会话管理」里，随时切回。")
                .setPositiveButton("新建", (d, w) -> {
                    engine.stop();
                    sessionId = ChatStore.newId();
                    ChatStore.setCurrent(this, sessionId);
                    engine.reset();
                    msgs.clear();
                    streamTarget = -1;
                    sessionTitle = "";
                    adapter.notifyDataSetChanged();
                    addStatus("• 新会话就绪。");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showMsgMenu(Msg m, int position) {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"复制内容", "删除此条"}, (d, w) -> {
                    if (w == 0) {
                        String text = m.type == Msg.T_TOOL ? m.cmd + "\n" + m.result : m.text;
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("aw", text));
                        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
                    } else {
                        if (position < msgs.size()) {
                            msgs.remove(position);
                            saveSession();
                            adapter.notifyDataSetChanged();
                        }
                    }
                })
                .show();
    }

    private void addStatus(String s) {
        msgs.add(new Msg(Msg.T_STATUS, s));
        adapter.notifyDataSetChanged();
    }

    // ---------------- 快捷指令条（内置 + 插件注入） ----------------
    private void buildQuickBar() {
        quickBar.removeAllViews();
        List<String[]> cmds = new ArrayList<>();
        for (String[] q : BUILTIN_QUICK) cmds.add(q);
        try {
            JSONArray arr = new JSONArray(prefs.quickCommands());
            for (int i = 0; i < arr.length() && cmds.size() < 12; i++) {
                JSONObject q = arr.optJSONObject(i);
                if (q != null) cmds.add(new String[]{q.optString("label"), q.optString("text")});
            }
        } catch (Exception ignored) {
        }
        int accent = prefs.accentColor();
        for (String[] q : cmds) {
            TextView chip = new TextView(this);
            chip.setText(q[0]);
            chip.setTextSize(12);
            chip.setTextColor(accent);
            chip.setPadding(dp(14), dp(7), dp(14), dp(7));
            chip.setGravity(Gravity.CENTER);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(16));
            d.setColor(0x1AC0392B);
            d.setStroke(1, (accent & 0x00FFFFFF) | 0x33000000);
            chip.setBackground(d);
            chip.setOnClickListener(v -> {
                if (!sending) {
                    etInput.setText(q[1]);
                    etInput.setSelection(q[1].length());
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            quickBar.addView(chip, lp);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
