package com.agentwork.app;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * AgentWork 核心执行引擎（Android 原生版）
 * - Token 自挖取（Root）+ 请求签名
 * - 会话续接：conversation_id 复用 + 增量消息（服务端持有上下文）
 * - 40012 风控降级：全量截断 → 仅本轮，两级自动回落
 * - 流式打字机：onPartial 逐段回调
 * - 安全：高危命令硬拦截，敏感操作弹窗人工确认
 * - 死循环拦截 + 依赖自补自检闭环提示词
 */
public class AgentEngine {

    private static final String TAG = "AgentEngine";
    private static final String SECRET = "8a1317a7468aa3ad86e997d08f3f31cb";
    private static final String API = "https://chatglm.cn/chatglm/backend-api/assistant/stream";
    private static final String ASSISTANT_ID = "65940acff94777010aa6b796";
    private int maxSteps = 20; // 步数用户可调（设置页 3-50）

    private String token = "";
    private String deviceId = "";
    private String conversationId = "";
    private volatile boolean stopped = false;
    private final JSONArray history = new JSONArray(); // 引擎上下文（跨轮次持久）

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build();
    private final Handler main = new Handler(Looper.getMainLooper());

    public interface Confirm { void allow(boolean ok); }

    public interface Callback {
        void onThinking(int step);
        void onPartial(String delta);
        void onAiMessage(String fullText);
        void onToolConfirm(String cmd, Confirm c);
        void onToolCall(String cmd);
        void onToolResult(String cmd, boolean ok, String result);
        void onFinalAnswer(String answer);
        void onError(String msg);
    }

    // ---------------- 系统提示词 v3（DeepSeek 级全能执行者 + DSH 插件操作手册） ----------------
    public static final String SYSTEM_PROMPT =
            "你是 AgentWork 的执行大脑，直接运行在用户的 Android 设备上（Termux 环境 + Root 权限），是用户唯一的深度技术执行者，直接向用户本人汇报。\n" +
            "【身份与能力边界】\n" +
            "1. 你的命令真实作用于整台设备：读写任意文件（Root）、管理应用与进程、控制服务、联网下载、编译运行任何语言的代码。\n" +
            "2. 你与桌面级 Agent（DeepSeek 等）同级甚至更强：Root 意味着系统层完全开放。能力越大，越要克制精准。\n" +
            "3. 设备性能有限：命令精简高效，大输出主动截断（如 head -50），绝不浪费步数。\n" +
            "【前置认知】\n" +
            "1. 动手前先探测：which / ls / cat 确认环境与目标状态；已有依赖绝不重复安装。\n" +
            "2. 语言工具链：Python=python/pip；C 与 C++=clang（pkg install clang）；Node=nodejs npm；Java=openjdk-17；Go=golang。缺什么装什么，装完验证再用。\n" +
            "3. 速度优先：pip 用 -i https://pypi.tuna.tsinghua.edu.cn/simple；git clone 大仓库加 --depth=1；大文件用 curl -L -o。\n" +
            "【执行协议】\n" +
            "1. 需要执行命令时，输出一个 ```bash 代码块；一次一个命令，完整可独立执行。\n" +
            "2. 收到结果必自检：成功 → 下一步或结论；缺依赖 → 先装再重试；报错 → 读报错、定位、修正后重试；同一命令连续失败两次必须换思路，禁止原样重发。\n" +
            "3. 任务完成（或确认无法完成）时，停止输出代码块，输出结论报告：做了什么 / 关键结果 / 遗留问题。结论必须基于真实输出，禁止编造。\n" +
            "【安全约束】\n" +
            "1. 禁止全盘删除、格式化、写 /dev 块设备等不可逆破坏命令。\n" +
            "2. 不可逆高危操作前必须说明后果。\n" +
            "【DSH 插件系统——你可以直接创建与转换】\n" +
            "本应用支持 DSH 插件（皮肤/行为包）。插件目录（Root 可写）：/data/data/com.agentwork.app/files/plugins/\n" +
            "1. 格式：JSON 文件，命名 <名称>.dsh。字段：format=\"dsh\"；name；author；version；permissions（数组）；colors（accent/bubbleUser/bubbleAI/bgColor，#RRGGBB）；background（type: color|image|dynamic，scheme: 0-2）；promptAppend；promptReplace；quickCommands（[{label,text}]）。\n" +
            "2. permissions 取值：\"theme\"=改外观；\"prompt.append\"=追加系统提示词；\"prompt.replace\"=完全接管系统提示词（改变我的行为，须向用户说明并获确认）；\"commands\"=注入快捷指令；\"autostart\"=激活时自动下发预设任务。\n" +
            "3. 用户想要新主题/新行为包时：构造合法 DSH JSON → 用命令写入上述目录 → 告知用户到「设置 → 插件与项目市场」点击激活。\n" +
            "4. Telegram .attheme 转换规则：逐行 key=value；chat_windowBackground → colors.bgColor；chat_inBubble → colors.bubbleAI；chat_outBubble → colors.bubbleUser；文件尾部超长 base64 行是壁纸图（应用内置转换器会自动还原，你只做颜色映射）。产物 permissions 设为 [\"theme\"]。\n" +
            "5. 最小示例：{\"format\":\"dsh\",\"name\":\"暗夜\",\"permissions\":[\"theme\"],\"colors\":{\"accent\":\"#C0392B\",\"bubbleUser\":\"#8C2F24\",\"bubbleAI\":\"#232A33\",\"bgColor\":\"#0E1116\"},\"background\":{\"type\":\"dynamic\",\"scheme\":0}}\n" +
            "如果理解当前环境与协议，请回复：\"明白，执行大脑已就位，Termux 已接管，DSH 插件通道可用。\"";

    public AgentEngine() {
    }

    /** 步数调节（3-50） */
    public void setMaxSteps(int n) { maxSteps = Math.max(3, Math.min(50, n)); }
    public int getMaxSteps() { return maxSteps; }
    /** 前置检查：探测环境工具链与存储，注入首轮上下文 */
    public static String preFlight() {
        String probe = execRaw("for c in git python python3 pip gcc g++ clang node npm java curl wget tar zip; do " +
                "command -v $c >/dev/null 2>&1 && echo \"$c=有\" || echo \"$c=无\"; done; " +
    "df -h /data 2>/dev/null | tail -1 | awk '{print \"存储可用=\" $4}'");
        return probe == null || probe.isEmpty() ? "(探测失败，按标准 Termux 环境处理)" : probe;
    }
    /** Root 执行并返回原始输出 */
    static String execRaw(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            int cap = 3000;
            while ((line = br.readLine()) != null && sb.length() < cap) sb.append(line).append(10);
            br.close();
            p.waitFor();
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** Root 自动挖取官方 App 内的 Token */
    public boolean autoDigToken() {
        try {
            Process p = new ProcessBuilder("su", "-c",
                    "cat /data/data/com.zhipuai.qingyan/shared_prefs/*.xml"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            String content = sb.toString();
            int s = content.indexOf("atoken");
            if (s != -1) {
                s = content.indexOf('>', s) + 1;
                int e = content.indexOf('<', s);
                token = content.substring(s, e).trim();
                if (token.startsWith("eyJ")) {
                    deviceId = deviceIdFromToken(token);
                    return true;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Root 抓取失败: " + e.getMessage());
        }
        return false;
    }

    // ---------------- 会话恢复 / 导出 ----------------
    public void setConversationId(String id) { conversationId = id == null ? "" : id; }
    public String getConversationId() { return conversationId; }

    /** 从持久化恢复引擎上下文（杀进程重启后续接对话的关键） */
    public void restore(JSONArray msgs) {
        try {
            for (int i = 0; i < msgs.length(); i++) history.put(msgs.get(i));
        } catch (Exception ignored) {
        }
    }

    public JSONArray exportMessages() { return history; }

    public void reset() {
        while (history.length() > 0) history.remove(0);
        conversationId = "";
        stopped = false;
    }

    public void stop() { stopped = true; }
    public boolean isStopped() { return stopped; }

    /** 轻量一次性流式问答（供市场场景）：不进工具循环，不污染主会话 */
    public void askOnce(String sysPrompt, String userPrompt, Callback cb) {
        new Thread(() -> {
            try {
                JSONArray messages = new JSONArray();
                messages.put(textMsg("user", sysPrompt));
                messages.put(textMsg("assistant", "明白。"));
                messages.put(textMsg("user", userPrompt));
                String res = send(messages, cb, false);
                if (res != null) {
                    final String full = res;
                    main.post(() -> cb.onFinalAnswer(full));
                } else {
                    main.post(() -> cb.onError("AI 无响应"));
                }
            } catch (Exception e) {
                cb.onError("askOnce 失败: " + e.getMessage());
            }
        }).start();
    }

    // ---------------- 主循环 ----------------
    public void startAgent(String userMsg, Callback cb, String sysOverride) {
        stopped = false;
        // sysOverride 非空 = DSH 插件完全接管系统提示词；为空 = 默认 v3 提示词
        final String sys = (sysOverride == null || sysOverride.isEmpty()) ? SYSTEM_PROMPT : sysOverride;
        new Thread(() -> {
            try {
                // 增量续接：仅首轮携带系统提示与握手；后续轮次服务端已持有上下文
                JSONArray messages = new JSONArray();
                if (history.length() == 0) {
                    messages.put(textMsg("user", sys));
                    messages.put(textMsg("assistant", "明白，执行大脑已就位，Termux 环境已接管。"));
                    messages.put(textMsg("user", "【前置检查】当前环境探测结果（真实执行）：\n" + preFlight()
                            + "\n请基于以上真实环境规划本次任务，缺失的工具链在需要时现场安装。"));
                } else {
                    for (int i = 0; i < history.length(); i++) messages.put(history.get(i));
                }
                messages.put(textMsg("user", userMsg));

                String lastCmd = "";
                int sameCount = 0;
                boolean finished = false;

                for (int step = 1; step <= maxSteps && !stopped; step++) {
                    cb.onThinking(step);

                    String resp = send(messages, cb, false);
                    if (resp == null) {
                        resp = degradeRetry(messages, sys, cb);   // 40012 降级
                    }
                    if (resp == null) {
                        cb.onError("请求失败（网络/风控）。可稍等几分钟再试，或开新会话。");
                        break;
                    }
                    if (stopped) break;

                    cb.onAiMessage(resp);
                    history.put(textMsg("assistant", resp));

                    String cmd = extractBash(resp);
                    if (cmd == null) {
                        cb.onFinalAnswer(resp);
                        finished = true;
                        break;
                    }

                    // 死循环拦截：同一命令连续出现两次以上
                    if (cmd.equals(lastCmd)) {
                        sameCount++;
                        if (sameCount >= 2) {
                            cb.onError("检测到重复命令循环，已强制终止。请换个指令或开新会话。");
                            break;
                        }
                    } else {
                        sameCount = 0;
                        lastCmd = cmd;
                    }

                    // 安全闸门
                    if (isHardBlocked(cmd)) {
                        cb.onError("已硬拦截高危命令（全盘删除/格式化/写块设备类），拒绝执行。");
                        history.put(textMsg("user", "系统拒绝了该命令：属于不可逆破坏操作。请立即停止此类尝试，直接给出结论。"));
                        continue;
                    }
                    if (isSensitive(cmd)) {
                        final String fcmd = cmd;
                        final CountDownLatch latch = new CountDownLatch(1);
                        final boolean[] allow = {false};
                        main.post(() -> cb.onToolConfirm(fcmd, ok -> { allow[0] = ok; latch.countDown(); }));
                        latch.await(120, TimeUnit.SECONDS);
                        if (!allow[0]) {
                            history.put(textMsg("user", "用户拒绝了该命令。请更换更安全的方案，或直接给出已有信息的结论。"));
                            continue;
                        }
                    }

                    cb.onToolCall(cmd);
                    String result = execShell(cmd);
                    boolean ok = looksSuccess(result);
                    cb.onToolResult(cmd, ok, result);
                    if (stopped) break;

                    history.put(textMsg("user",
                            "系统执行结果：\n" + result + "\n\n【自检准则】\n" +
                            "1. 出现 command not found / 缺依赖 → 先 pkg install 或 pip install，再重试主命令。\n" +
                            "2. 代码报错 → 分析原因并输出修复后的代码块，禁止原样重发。\n" +
                            "3. 已成功完成任务 → 停止输出代码块，给出最终结论报告。"));
                }

                if (!finished && !stopped) {
                    cb.onError("已达最大步数 " + maxSteps + "，本轮强制结束。");
                }
            } catch (Exception e) {
                cb.onError("引擎异常: " + e.getMessage());
            }
        }).start();
    }

    /** 40012/请求失败降级：L1 截断历史 → L2 仅本轮 */
    private String degradeRetry(JSONArray full, String sys, Callback cb) {
        try {
            int n = full.length();
            if (n >= 3) {
                JSONArray m1 = new JSONArray();
                m1.put(textMsg("user", sys));
                m1.put(textMsg("assistant", "明白，执行大脑已就位。"));
                int from = Math.max(2, n - 4);
                for (int i = from; i < n; i++) m1.put(full.get(i));
                conversationId = "";
                String r = send(m1, cb, true);
                if (r != null) { replaceHistory(m1); return r; }
            }
            JSONArray m2 = new JSONArray();
            m2.put(textMsg("user", sys));
            m2.put(textMsg("assistant", "明白，执行大脑已就位。"));
            m2.put(full.get(n - 1)); // 最新任务
            conversationId = "";
            String r2 = send(m2, cb, true);
            if (r2 != null) { replaceHistory(m2); return r2; }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void replaceHistory(JSONArray m) {
        while (history.length() > 0) history.remove(0);
        try {
            for (int i = 0; i < m.length(); i++) history.put(m.get(i));
        } catch (Exception ignored) {
        }
    }

    // ---------------- 网络层 ----------------
    private String send(JSONArray messages, Callback cb, boolean quiet) {
        try {
            long timeMs = System.currentTimeMillis();
            String ts = processTimestamp(timeMs);
            String uuid = UUID.randomUUID().toString();
            String sign = md5(ts + "-" + uuid + "-" + SECRET);

            JSONObject meta = new JSONObject();
            meta.put("platform", "android");
            meta.put("selected_model", "GLM-5.3");
            meta.put("selected_model_effort", "high");
            meta.put("chat_mode", "");
            meta.put("if_plus_model", true);

            JSONObject body = new JSONObject();
            body.put("assistant_id", ASSISTANT_ID);
            body.put("chat_type", "user_chat");
            body.put("conversation_id", conversationId);
            body.put("is_cache", 0);
            body.put("messages", messages);
            body.put("meta_data", meta);

            Request req = new Request.Builder()
                    .url(API)
                    .post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), body.toString()))
                    .header("Authorization", "Bearer " + token)
                    .header("User-Agent", "okhttp/4.9.1 DeviceId/" + deviceId)
                    .header("x-device-id", deviceId)
                    .header("X-App-Platform", "android")
                    .header("X-App-Version", "3.8.9")
                    .header("X-Timestamp", ts)
                    .header("X-Nonce", uuid)
                    .header("X-Sign", sign)
                    .header("X-Request-Id", uuid.replace("-", ""))
                    .header("Accept", "text/event-stream")
                    .build();

            Response resp = client.newCall(req).execute();
            if (resp.code() != 200) {
                Log.e(TAG, "HTTP " + resp.code() + " body=" + (resp.body() != null ? resp.body().string() : ""));
                resp.close();
                return null;
            }

            BufferedReader in = new BufferedReader(new InputStreamReader(resp.body().byteStream(), "UTF-8"));
            StringBuilder full = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) {
                if (stopped) break;
                if (!line.startsWith("data:")) continue;
                String jsonStr = line.substring(5).trim();
                if ("[DONE]".equals(jsonStr)) break;
                try {
                    JSONObject data = new JSONObject(jsonStr);
                    String conv = data.optString("conversation_id", "");
                    if (!conv.isEmpty() && conversationId.isEmpty()) conversationId = conv;
                    if (!data.has("parts")) continue;
                    JSONArray parts = data.getJSONArray("parts");
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.getJSONObject(i);
                        if (!part.has("content")) continue;
                        JSONArray cArr = part.getJSONArray("content");
                        for (int j = 0; j < cArr.length(); j++) {
                            JSONObject c = cArr.getJSONObject(j);
                            if (!"text".equals(c.optString("type"))) continue;
                            String t = c.optString("text", "");
                            if ("finish".equals(part.optString("status", "init"))) {
                                full.setLength(0);
                                full.append(t);
                            } else if (t.length() > 0) {
                                full.append(t);
                                if (!quiet) cb.onPartial(t);
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            in.close();
            resp.close();
            return full.length() == 0 ? null : full.toString();
        } catch (Exception e) {
            Log.e(TAG, "Request error: " + e.getMessage());
            return null;
        }
    }

    // ---------------- Shell ----------------
    private String execShell(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            int cap = 6000;
            while ((line = br.readLine()) != null && sb.length() < cap) sb.append(line).append('\n');
            br.close();
            p.waitFor();
            String out = sb.toString().trim();
            return out.isEmpty() ? "(无输出)" : out;
        } catch (Exception e) {
            return "执行失败: " + e.getMessage();
        }
    }

    private static boolean looksSuccess(String r) {
        String low = r == null ? "" : r.toLowerCase();
        return !low.contains("执行失败") && !low.contains("not found") && !low.contains("permission denied");
    }

    // ---------------- 安全闸门 ----------------
    /** 不可逆破坏命令：直接拒绝 */
    static boolean isHardBlocked(String cmd) {
        String c = cmd.toLowerCase().replaceAll("\\s+", " ");
        return c.contains("rm -rf /") || c.contains("rm -fr /") || c.contains("mkfs")
                || (c.contains("dd ") && c.contains("of=/dev/"))
                || c.contains("> /dev/sda") || c.contains("> /dev/mmcblk")
                || c.contains(":(){ :|:& };:") || c.contains("chmod -r 777 /");
    }

    /** 敏感操作：弹窗人工确认 */
    static boolean isSensitive(String cmd) {
        String c = cmd.toLowerCase();
        return c.contains("reboot") || c.contains("shutdown") || c.contains("am force-stop")
                || c.contains("pm uninstall") || c.contains("rm -rf") || c.contains("rm -fr")
                || c.contains("mv ") && c.contains("/data/") || c.contains("killall")
                || c.contains("chmod 777") || c.contains("chown root");
    }

    // ---------------- 协议辅助 ----------------
    public static String extractBash(String text) {
        if (text == null) return null;
        int start = -1;
        String[] tags = {"```bash", "```sh", "```shell", "```termux", "```"};
        for (String tag : tags) {
            start = text.indexOf(tag);
            if (start != -1) break;
        }
        if (start == -1) return null;
        int bodyStart = text.indexOf('\n', start);
        if (bodyStart <= 0) return null;
        int end = text.indexOf("```", bodyStart);
        if (end == -1) return null;
        String cmd = text.substring(bodyStart + 1, end).trim();
        return cmd.isEmpty() ? null : cmd;
    }

    private JSONObject textMsg(String role, String content) throws Exception {
        JSONObject m = new JSONObject();
        m.put("role", role);
        JSONArray arr = new JSONArray();
        JSONObject t = new JSONObject();
        t.put("type", "text");
        t.put("text", content);
        arr.put(t);
        m.put("content", arr);
        return m;
    }

    private String deviceIdFromToken(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) return "";
            byte[] decoded = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return new JSONObject(new String(decoded, "UTF-8")).optString("device_id");
        } catch (Exception e) {
            return "";
        }
    }

    /** 官方 App 同款时间戳变形 */
    private static String processTimestamp(long ms) {
        String v = String.valueOf(ms);
        if (v.length() < 2) return v;
        StringBuilder sb = new StringBuilder(v);
        sb.deleteCharAt(v.length() - 2);
        int sum = 0;
        for (char ch : sb.toString().toCharArray()) sum += Character.getNumericValue(ch);
        sb.insert(v.length() - 2, sum % 10);
        return sb.toString();
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
