package com.agentwork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DSH 插件与项目市场（Agent 化）：
 * - 自然语言搜索：AI 拆关键词 → 调用 github_search → AI 逐条点评特点与热度
 * - 工作流日志区实时可视化（思考中 / 调用了什么工具 / 列出结果）
 * - 主题插件模式：行尾「下载」→ 选文件 → 转换 DSH 完全复刻 → 安装
 * - 开源项目模式：行尾「部署」→ 生成部署任务 → 回主界面由 Agent 全自动克隆/装依赖/部署
 * - 本地导入 + 已装插件管理
 */
public class PluginMarketActivity extends Activity {

    private static final int REQ_IMPORT = 77;

    private static final String SEARCH_SYS =
            "你是 GitHub 搜索助手。根据用户需求输出适合仓库搜索的英文关键词：只输出一行、2-5 个词、空格分隔，不要引号不要解释。";
    private static final String NOTES_SYS =
            "你是软件点评助手。输入是若干行 GitHub 仓库信息（full_name|描述|星数）。"
            + "为每一条输出一行：full_name|10-20字中文点评（点出它是什么、特色）。"
            + "只输出这些行，不要多余内容。";

    private int mode = 0; // 0=主题插件 1=开源项目
    private TextView btnModePlugin, btnModeProject, tvState;
    private ListView listRepos, listLog, listLocal;
    private EditText etQuery;

    private final List<JSONObject> repos = new ArrayList<>();
    private final Map<String, String> notes = new HashMap<>(); // full_name -> AI 点评
    private final List<String[]> agentLog = new ArrayList<>(); // [icon, text]
    private final List<File> local = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private AgentEngine engine;
    private RepoAdapter repoAdapter;
    private LogAdapter logAdapter;
    private boolean agentBusy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PluginManager.AppHolder.init(this);
        setContentView(R.layout.activity_market);

        tvState = findViewById(R.id.tvState);
        listRepos = findViewById(R.id.listRepos);
        listLog = findViewById(R.id.listLog);
        listLocal = findViewById(R.id.listLocal);
        etQuery = findViewById(R.id.etQuery);
        btnModePlugin = findViewById(R.id.btnModePlugin);
        btnModeProject = findViewById(R.id.btnModeProject);

        // 市场自己的轻量引擎实例（askOnce 只做搜索问答，不影响主会话）
        engine = new AgentEngine();
        engine.autoDigToken();

        repoAdapter = new RepoAdapter();
        listRepos.setAdapter(repoAdapter);
        logAdapter = new LogAdapter();
        listLog.setAdapter(logAdapter);
        log("▸", "Agent 已就位：告诉我你想找什么类型的插件或项目。");

        findViewById(R.id.btnSearch).setOnClickListener(v -> aiSearch());
        findViewById(R.id.btnImport).setOnClickListener(v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            startActivityForResult(it, REQ_IMPORT);
        });

        btnModePlugin.setOnClickListener(v -> setMode(0));
        btnModeProject.setOnClickListener(v -> setMode(1));

        listRepos.setOnItemClickListener((p, v, pos, id) -> {
            if (mode == 0) pickRepo(pos); else askDeploy(pos);
        });

        listLocal.setOnItemClickListener((p, v, pos, id) -> toggleLocal(pos));
        listLocal.setOnItemLongClickListener((p, v, pos, id) -> {
            File f = local.get(pos);
            new AlertDialog.Builder(this)
                    .setTitle("删除插件")
                    .setMessage("删除 " + f.getName() + " ？")
                    .setPositiveButton("删除", (d, w) -> {
                        PluginManager.remove(this, f);
                        refreshLocal();
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return true;
        });

        refreshLocal();
    }

    private void setMode(int m) {
        mode = m;
        boolean isPlugin = m == 0;
        btnModePlugin.setTextColor(isPlugin ? Color.WHITE : getResources().getColor(R.color.ink));
        btnModePlugin.setBackground(rounded(isPlugin ? 0xFFC0392B : 0x331B212B));
        btnModeProject.setTextColor(!isPlugin ? Color.WHITE : getResources().getColor(R.color.ink));
        btnModeProject.setBackground(rounded(!isPlugin ? 0xFFC0392B : 0x331B212B));
        log("▸", isPlugin ? "已切换：主题插件（搜索结果可下载并转换为 DSH）"
                : "已切换：开源项目（结果可一键交给 Agent 部署）");
        repoAdapter.notifyDataSetChanged();
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(6));
        d.setColor(color);
        return d;
    }

    // ---------------- Agent 工作流日志 ----------------
    private void log(String icon, String text) {
        agentLog.add(new String[]{icon, text});
        if (agentLog.size() > 40) agentLog.remove(0);
        ui.post(() -> logAdapter.notifyDataSetChanged());
    }

    private class LogAdapter extends BaseAdapter {
        @Override public int getCount() { return agentLog.size(); }
        @Override public Object getItem(int i) { return agentLog.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup p) {
            if (v == null) {
                v = new TextView(PluginMarketActivity.this);
                ((TextView) v).setTextSize(11);
                ((TextView) v).setTypeface(Typeface.MONOSPACE);
            }
            String[] row = agentLog.get(i);
            TextView tv = (TextView) v;
            tv.setText(row[0] + "  " + row[1]);
            tv.setTextColor(row[0].equals("✓") ? 0xFF4CAF7D
                    : row[0].equals("✗") ? 0xFFD95555
                    : row[0].equals("⚙") ? 0xFFE0A93B : 0xFF9AA0A8);
            tv.setPadding(0, dp(3), 0, dp(3));
            return v;
        }
    }

    // ---------------- AI 搜索主流程 ----------------
    private void aiSearch() {
        if (agentBusy) {
            Toast.makeText(this, "Agent 正在工作中，稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        String need = etQuery.getText().toString().trim();
        if (need.isEmpty()) need = mode == 0 ? "好看的聊天主题皮肤" : "有趣的 Termux 开源项目";
        final String userNeed = need;
        agentBusy = true;

        log("▸", "思考中：解析「" + userNeed + "」的搜索意图…");

        // 1) AI 拆关键词（完成后进入检索；失败则用原话直搜）
        engine.askOnce(SEARCH_SYS, "用户需求：" + userNeed, new AgentEngine.Callback() {
            @Override public void onThinking(int step) { }
            @Override public void onPartial(String delta) { }
            @Override public void onAiMessage(String fullText) { }
            @Override public void onToolConfirm(String cmd, AgentEngine.Confirm c) { }
            @Override public void onToolCall(String cmd) { }
            @Override public void onToolResult(String cmd, boolean ok, String result) { }
            @Override public void onFinalAnswer(String answer) {
                String kw = answer == null ? "" : answer.trim();
                if (kw.contains("\n")) kw = kw.split("\n")[0];
                kw = kw.replace("`", "").replace("\"", "").replace("。", "").trim();
                if (kw.isEmpty()) kw = userNeed;
                final String keywords = kw;
                ui.post(() -> doGithubSearch(keywords));
            }
            @Override public void onError(String msg) {
                ui.post(() -> {
                    log("✗", "关键词解析失败（" + msg + "），改用原始输入直搜");
                    doGithubSearch(userNeed);
                });
            }
        });
    }

    // ---------------- GitHub 检索 ----------------
    private void doGithubSearch(String keywords) {
        log("⚙", "调用工具 github_search(\"" + keywords + "\")");
        final String kw = keywords;
        new Thread(() -> {
            try {
                String url = "https://api.github.com/search/repositories?q=" +
                        java.net.URLEncoder.encode(kw, "UTF-8") + "&sort=stars&per_page=15";
                String body = PluginManager.httpGet(url);
                JSONObject obj = new JSONObject(body);
                JSONArray items = obj.optJSONArray("items");
                List<JSONObject> out = new ArrayList<>();
                if (items != null) {
                    for (int i = 0; i < items.length() && out.size() < 15; i++) {
                        JSONObject it = items.optJSONObject(i);
                        if (it != null) out.add(it);
                    }
                }
                ui.post(() -> {
                    repos.clear();
                    repos.addAll(out);
                    notes.clear();
                    log("✓", "获取 " + repos.size() + " 条结果，AI 正在生成特点点评…");
                    repoAdapter.notifyDataSetChanged();
                    aiNotes();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    agentBusy = false;
                    log("✗", "搜索失败: " + e.getMessage() + "（GitHub 匿名限流约 10 次/分钟）");
                });
            }
        }).start();
    }

    // ---------------- AI 批量点评 ----------------
    private void aiNotes() {
        if (repos.isEmpty()) {
            agentBusy = false;
            log("✗", "没有搜到结果，换个说法再试");
            tvState.setText("没有搜到结果。换个说法，或更具体一点（如：暗色主题 / 手机部署博客）。");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (JSONObject r : repos) {
            sb.append(r.optString("full_name")).append("|")
              .append(r.optString("description", "")).append("|")
              .append(r.optInt("stargazers_count", 0)).append("\n");
        }
        final String payload = sb.toString();
        final StringBuilder acc = new StringBuilder();
        engine.askOnce(NOTES_SYS, payload, new AgentEngine.Callback() {
            @Override public void onThinking(int step) { }
            @Override public void onPartial(String delta) { acc.append(delta); }
            @Override public void onAiMessage(String fullText) { }
            @Override public void onToolConfirm(String cmd, AgentEngine.Confirm c) { }
            @Override public void onToolCall(String cmd) { }
            @Override public void onToolResult(String cmd, boolean ok, String result) { }
            @Override public void onFinalAnswer(String answer) { }
            @Override public void onError(String msg) {
                ui.post(() -> {
                    agentBusy = false;
                    log("✗", "点评生成失败（不影响下载）：使用官方描述");
                    tvState.setText("结果已列出（点击行尾按钮操作）。");
                    repoAdapter.notifyDataSetChanged();
                });
            }
            // askOnce 无 final 回调时由 onPartial 累积，无显式结束信号 → 用轮询兜底（见下）
        });
        // 兜底：8 秒后无论如何刷新列表（点评已尽力）
        ui.postDelayed(() -> {
            parseNotes(acc.toString());
            agentBusy = false;
            log("✓", "已列出 " + repos.size() + " 条（含热度与 AI 点评），点击行尾按钮操作");
            tvState.setText(mode == 0
                    ? "主题插件结果：点「下载」→ 选主题文件 → 自动转换 DSH 完全复刻。"
                    : "开源项目结果：点「部署」→ Agent 自动克隆、补依赖、构建并报告用法。");
            repoAdapter.notifyDataSetChanged();
        }, 8000);
    }

    private void parseNotes(String text) {
        if (text == null || text.isEmpty()) return;
        for (String line : text.split("\n")) {
            int idx = line.indexOf('|');
            if (idx > 0) {
                String name = line.substring(0, idx).trim();
                String note = line.substring(idx + 1).trim();
                if (!name.isEmpty() && !note.isEmpty()) notes.put(name, note);
            }
        }
    }

    // ---------------- 仓库文件选择（插件模式） ----------------
    private void pickRepo(int pos) {
        JSONObject repo = repos.get(pos);
        String fullName = repo.optString("full_name");
        log("⚙", "调用工具 github_list_files(" + fullName + ")");
        tvState.setText("正在读取仓库文件列表: " + fullName);
        new Thread(() -> {
            try {
                String body = PluginManager.httpGet("https://api.github.com/repos/" + fullName + "/contents/");
                JSONArray arr = new JSONArray(body);
                List<String[]> files = new ArrayList<>(); // [name, download_url]
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject f = arr.optJSONObject(i);
                    if (f == null) continue;
                    String name = f.optString("name", "");
                    String dl = f.optString("download_url", "");
                    String lower = name.toLowerCase();
                    if (dl.isEmpty()) continue;
                    if (lower.endsWith(".attheme") || lower.endsWith(".dsh")
                            || (lower.endsWith(".json") && !lower.equals("package.json"))) {
                        files.add(new String[]{name, dl});
                    }
                }
                ui.post(() -> {
                    if (files.isEmpty()) {
                        tvState.setText("该仓库根目录没有 .attheme/.dsh 文件，换一个仓库试试。");
                        log("✗", fullName + " 根目录无可转换文件");
                        return;
                    }
                    log("✓", "发现 " + files.size() + " 个可转换文件");
                    if (files.size() == 1) {
                        downloadAndInstall(files.get(0)[1], files.get(0)[0]);
                    } else {
                        String[] names = new String[files.size()];
                        for (int i = 0; i < files.size(); i++) names[i] = files.get(i)[0];
                        new AlertDialog.Builder(this)
                                .setTitle("选择主题文件（" + files.size() + "）")
                                .setItems(names, (d, w) -> downloadAndInstall(files.get(w)[1], files.get(w)[0]))
                                .setNegativeButton("取消", null)
                                .show();
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    log("✗", "读取失败: " + e.getMessage());
                    tvState.setText("读取失败: " + e.getMessage());
                });
            }
        }).start();
    }

    private void downloadAndInstall(String url, String fileName) {
        log("⚙", "调用工具 http_download(" + fileName + ")");
        tvState.setText("下载中: " + fileName);
        new Thread(() -> {
            try {
                String content = PluginManager.httpGet(url);
                ui.post(() -> installContent(content, fileName));
            } catch (Exception e) {
                ui.post(() -> {
                    log("✗", "下载失败: " + e.getMessage());
                    tvState.setText("下载失败: " + e.getMessage());
                });
            }
        }).start();
    }

    private void installContent(String content, String fileName) {
        if (ThemeConverter.looksLikeTheme(content)) {
            DshPlugin p = ThemeConverter.fromAttheme(content, fileName);
            if (p == null) {
                tvState.setText("转换失败：主题文件解析异常。");
                return;
            }
            boolean ok = PluginManager.install(this, ThemeConverter.toDshJson(p), fileName);
            log(ok ? "✓" : "✗", ok ? "已完全复刻「" + p.name + "」为 DSH（配色+背景+强调色）"
                    : "安装失败");
            tvState.setText(ok ? "✓ 「" + fileName + "」已转换为 DSH 并安装，在下方点击激活。"
                    : "安装失败");
            refreshLocal();
        } else {
            boolean ok = PluginManager.install(this, content, fileName);
            log(ok ? "✓" : "✗", ok ? "已安装 " + fileName : "无法识别该插件格式");
            tvState.setText(ok ? "✓ 已安装 " + fileName + "，在下方点击激活。" : "无法识别格式");
            refreshLocal();
        }
    }

    // ---------------- 开源项目一键部署 ----------------
    private void askDeploy(int pos) {
        JSONObject repo = repos.get(pos);
        final String name = repo.optString("name", "project");
        final String url = repo.optString("html_url", "");
        final int stars = repo.optInt("stargazers_count", 0);
        new AlertDialog.Builder(this)
                .setTitle("一键部署 " + name)
                .setMessage("Agent 将自动执行：\n"
                        + "1. 克隆仓库到 ~/projects/" + name + "（--depth=1 省流量）\n"
                        + "2. 阅读 README 与构建脚本\n"
                        + "3. 前置检查 + 自动补齐依赖（国内镜像加速）\n"
                        + "4. 完成构建/部署并报告启动方式\n\n"
                        + "★ " + stars + " · 确定开始？")
                .setPositiveButton("开始部署", (d, w) -> {
                    log("⚙", "任务已下发：部署 " + name + "（返回聊天页查看全过程）");
                    String task = "部署开源项目 " + name + "：先把仓库 " + url
                            + " 克隆到 ~/projects/" + name + "（大仓库用 --depth=1），"
                            + "阅读其 README 与构建脚本，做前置检查并自动补齐缺失依赖（考虑速度用国内镜像），"
                            + "然后完成部署/构建，最后报告：项目是什么、怎么启动使用。";
                    MainActivity.pendingDeploy = new String[]{name, task};
                    finish(); // 回到主界面，onResume 自动下发
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 本地导入 ----------------
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    String content = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                    String name = queryDisplayName(uri, new File(uri.getPath()).getName());
                    ui.post(() -> installContent(content, name));
                } catch (Exception e) {
                    ui.post(() -> tvState.setText("导入失败: " + e.getMessage()));
                }
            }).start();
        }
    }

    private String queryDisplayName(Uri uri, String fallback) {
        try {
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                String name = fallback;
                if (c.moveToFirst() && idx >= 0) name = c.getString(idx);
                c.close();
                return name;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    // ---------------- 本地插件列表 ----------------
    private void refreshLocal() {
        local.clear();
        local.addAll(PluginManager.list(this));
        String active = new Prefs(this).activePlugin();

        List<String> labels = new ArrayList<>();
        for (File f : local) {
            DshPlugin d = PluginManager.load(this, f);
            String tag = f.getName().equals(active) ? " [激活中]" : "";
            String author = d == null ? "" : " · " + d.author;
            int qc = d == null ? 0 : d.quickCommands.size();
            labels.add(f.getName().replace(".dsh", "") + tag + author
                    + (qc > 0 ? " · " + qc + " 条快捷指令" : ""));
        }
        listLocal.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return labels.size(); }
            @Override public Object getItem(int i) { return local.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                TextView tv = new TextView(PluginMarketActivity.this);
                tv.setText(labels.get(i));
                tv.setTextSize(13);
                tv.setTextColor(labels.get(i).contains("[激活中]") ? 0xFF4CAF7D : 0xFFE8E6E3);
                tv.setPadding(dp(4), dp(8), dp(4), dp(8));
                return tv;
            }
        });
    }

    private void toggleLocal(int pos) {
        File f = local.get(pos);
        Prefs p = new Prefs(this);
        if (f.getName().equals(p.activePlugin())) {
            PluginManager.deactivate(this);
            toast("已停用插件，恢复默认外观");
            refreshLocal();
            return;
        }
        PluginManager.activate(this, f);
        DshPlugin d = PluginManager.load(this, f);
        toast("已激活「" + (d == null ? f.getName() : d.name) + "」");
        if (d == null) { refreshLocal(); return; }

        // DeepSeek 级权限：prompt.replace 需明确告知
        if (d.hasPerm("prompt.replace") && !d.promptReplace.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("提示词接管警告")
                    .setMessage("插件「" + d.name + "」将完全接管 Agent 的系统提示词（改变执行大脑的行为准则）。\n\n停用插件即可恢复默认。")
                    .setPositiveButton("知情，继续", null)
                    .setCancelable(true)
                    .show();
        }
        // autostart 权限：请求自动下发预设任务
        String auto = p.autoTask();
        if (!auto.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("插件请求执行任务")
                    .setMessage("「" + d.name + "」请求激活后自动下发任务：\n\n" + auto + "\n\n允许执行吗？")
                    .setPositiveButton("允许", (dw, w) -> {
                        MainActivity.pendingDeploy = new String[]{d.name, auto};
                        finish(); // 回聊天页自动下发
                    })
                    .setNegativeButton("本次跳过", null)
                    .show();
        }
        refreshLocal();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    // ---------------- 结果列表适配器（含热度 + AI 点评 + 动作键） ----------------
    private class RepoAdapter extends BaseAdapter {
        @Override public int getCount() { return repos.size(); }
        @Override public Object getItem(int i) { return repos.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup p) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.item_repo, p, false);
            JSONObject r = repos.get(i);
            String fn = r.optString("full_name");
            ((TextView) v.findViewById(R.id.tvRepo)).setText(fn);
            String note = notes.get(fn);
            TextView tvNote = v.findViewById(R.id.tvNote);
            tvNote.setVisibility(note == null ? View.GONE : View.VISIBLE);
            if (note != null) tvNote.setText("AI: " + note);
            ((TextView) v.findViewById(R.id.tvDesc)).setText(r.optString("description", "（无描述）"));
            ((TextView) v.findViewById(R.id.tvMeta)).setText(
                    "★ " + r.optInt("stargazers_count", 0) + " 收藏热度 · "
                            + r.optString("language", "未知语言"));
            TextView action = v.findViewById(R.id.tvAction);
            action.setText(mode == 0 ? "下载" : "部署");
            action.setBackground(rounded(mode == 0 ? 0xFFC0392B : 0xFF2E6E4E));
            action.setOnClickListener(vv -> {
                if (mode == 0) pickRepo(i); else askDeploy(i);
            });
            return v;
        }
    }
}
