package com.agentwork.app;

import org.json.JSONArray;
import org.json.JSONObject;

/** 消息模型：UI 渲染与本地持久化共用 */
public class Msg {
    public static final int T_USER = 0;   // 用户消息
    public static final int T_AI = 1;     // AI 回复
    public static final int T_TOOL = 2;   // 工具执行卡片
    public static final int T_STATUS = 3; // 状态行（思考中/错误/系统提示）

    public int type;
    public String text = "";      // 用户/AI 文本 或 状态行文本
    public String cmd = "";       // 工具卡：命令
    public String result = "";    // 工具卡：执行结果
    public boolean ok;            // 工具卡：执行是否成功
    public boolean running;       // 工具卡：执行中
    public boolean expanded;      // 工具卡：结果展开
    public boolean streaming;     // AI：流式接收中
    public long ts;

    public Msg(int type, String text) {
        this.type = type;
        this.text = text == null ? "" : text;
        this.ts = System.currentTimeMillis();
    }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("t", type);
            o.put("text", text);
            o.put("cmd", cmd);
            o.put("result", result);
            o.put("ok", ok);
            o.put("run", running);
            o.put("ts", ts);
            return o;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static Msg fromJson(JSONObject o) {
        Msg m = new Msg(o.optInt("t", T_STATUS), o.optString("text"));
        m.cmd = o.optString("cmd");
        m.result = o.optString("result");
        m.ok = o.optBoolean("ok");
        m.running = o.optBoolean("run");
        m.ts = o.optLong("ts", System.currentTimeMillis());
        m.expanded = false;
        return m;
    }

    public static JSONArray listToJson(java.util.List<Msg> list) {
        JSONArray arr = new JSONArray();
        for (Msg m : list) arr.put(m.toJson());
        return arr;
    }
}
