package com.agentwork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 会话管理：列表（标题/更新时间/条数）+ 新建 / 切换（点击）/ 删除与重命名（长按）。
 * 当前会话高亮显示；切换后回聊天页自动恢复对应上下文。
 */
public class SessionsActivity extends Activity {

    private JSONArray sessions = new JSONArray();
    private TextView tvCurrent;
    private SessionAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PluginManager.AppHolder.init(this);
        ChatStore.migrateLegacy(this);
        setContentView(R.layout.activity_sessions);

        tvCurrent = findViewById(R.id.tvCurrent);
        ListView list = findViewById(R.id.listSessions);
        adapter = new SessionAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnNewSession).setOnClickListener(v -> createNew());

        list.setOnItemClickListener((p, v, pos, id) -> {
            JSONObject o = sessions.optJSONObject(pos);
            if (o == null) return;
            String sid = o.optString("id");
            if (sid.equals(ChatStore.currentId(this))) {
                Toast.makeText(this, "这就是当前会话", Toast.LENGTH_SHORT).show();
                return;
            }
            ChatStore.setCurrent(this, sid);
            finish(); // 回聊天页，onResume 检测指针变化自动重载
        });

        list.setOnItemLongClickListener((p, v, pos, id) -> {
            JSONObject o = sessions.optJSONObject(pos);
            if (o == null) return true;
            String sid = o.optString("id");
            String title = o.optString("title", "未命名");
            new AlertDialog.Builder(this)
                    .setItems(new String[]{"重命名", "删除会话"}, (d, w) -> {
                        if (w == 0) rename(sid, title);
                        else delete(sid, title);
                    })
                    .show();
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        sessions = ChatStore.list(this);
        String cur = ChatStore.currentId(this);
        tvCurrent.setText("当前会话：" + cur.equals(ChatStore.DEFAULT_ID) ? "默认会话" : cur);
        adapter.notifyDataSetChanged();
    }

    private void createNew() {
        String id = ChatStore.newId();
        ChatStore.save(this, id, "新会话", "", new org.json.JSONArray(), new java.util.ArrayList<>());
        ChatStore.setCurrent(this, id);
        Toast.makeText(this, "新会话已创建并切换", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void rename(String sid, String oldTitle) {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setText(oldTitle);
        et.setSelection(et.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("重命名会话")
                .setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    String t = et.getText().toString().trim();
                    if (t.isEmpty()) t = oldTitle;
                    JSONObject saved = ChatStore.load(this, sid);
                    if (saved != null) {
                        ChatStore.save(this, sid, t, saved.optString("conversation_id"),
                                saved.optJSONArray("engine"), toMsgList(saved.optJSONArray("ui")));
                    }
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void delete(String sid, String title) {
        new AlertDialog.Builder(this)
                .setTitle("删除会话")
                .setMessage("删除「" + title + "」？记录不可恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    ChatStore.remove(this, sid);
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static java.util.List<Msg> toMsgList(JSONArray ui) {
        java.util.List<Msg> out = new java.util.ArrayList<>();
        if (ui != null) {
            for (int i = 0; i < ui.length(); i++) {
                JSONObject o = ui.optJSONObject(i);
                if (o != null) out.add(Msg.fromJson(o));
            }
        }
        return out;
    }

    private class SessionAdapter extends BaseAdapter {
        @Override public int getCount() { return sessions.length(); }
        @Override public Object getItem(int i) { return sessions.optJSONObject(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup p) {
            if (v == null) {
                v = getLayoutInflater().inflate(R.layout.item_session, p, false);
            }
            JSONObject o = sessions.optJSONObject(i);
            if (o == null) return v;
            String sid = o.optString("id");
            boolean cur = sid.equals(ChatStore.currentId(SessionsActivity.this));

            TextView title = v.findViewById(R.id.tvSessTitle);
            TextView meta = v.findViewById(R.id.tvSessMeta);
            TextView tag = v.findViewById(R.id.tvSessTag);

            title.setText(o.optString("title", "未命名"));
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                    .format(new Date(o.optLong("updatedAt", 0)));
            meta.setText(time + " · " + o.optInt("count", 0) + " 条记录");
            tag.setVisibility(cur ? View.VISIBLE : View.GONE);
            title.setTextColor(cur ? 0xFF4CAF7D : 0xFFE8E6E3);
            v.setBackgroundColor(cur ? 0x1A4CAF7D : Color.TRANSPARENT);
            return v;
        }
    }
}
