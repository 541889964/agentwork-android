package com.agentwork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 设置页：背景类型 / 纯色 / 相册图 / 动态方案 / 背景分离 / 三级透明度 / DSH 插件入口。
 * 所有改动即时生效并自动保存（含实时预览）。
 */
public class SettingsActivity extends Activity {

    private static final int REQ_PICK = 41;

    private Prefs prefs;
    private BgView bgView;
    private TextView tvImgState;

    private static final int[][] COLOR_SWATCHES = {
            {0xFF0E1116, "墨黑"}, {0xFF10141C, "深空灰"}, {0xFF101B2D, "深海蓝"},
            {0xFF1A0E10, "暗酒红"}, {0xFF141F16, "松烟绿"}, {0xFF1A0F1E, "紫夜"},
            {0xFFE9E7E1, "宣纸白"}, {0xFF241C1A, "咖啡棕"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PluginManager.AppHolder.init(this);
        prefs = new Prefs(this);
        setContentView(R.layout.activity_settings);

        bgView = findViewById(R.id.bgView);
        tvImgState = findViewById(R.id.tvImgState);
        RadioGroup rg = findViewById(R.id.rgBgType);
        LinearLayout llColors = findViewById(R.id.llColors);
        LinearLayout llDyn = findViewById(R.id.llDyn);
        Switch swSep = findViewById(R.id.swSeparate);
        SeekBar sbGlobal = findViewById(R.id.sbGlobal);
        SeekBar sbMask = findViewById(R.id.sbMask);
        SeekBar sbBubble = findViewById(R.id.sbBubble);

        // 入口：插件市场
        findViewById(R.id.btnMarket).setOnClickListener(v ->
                startActivity(new Intent(this, PluginMarketActivity.class)));

        // 背景类型
        String type = prefs.bgType();
        if (Prefs.BG_IMAGE.equals(type)) rg.check(R.id.rbImage);
        else if (Prefs.BG_DYNAMIC.equals(type)) rg.check(R.id.rbDynamic);
        else rg.check(R.id.rbColor);
        syncHead(type);

        rg.setOnCheckedChangeListener((g, id) -> {
            String t = id == R.id.rbImage ? Prefs.BG_IMAGE
                    : id == R.id.rbDynamic ? Prefs.BG_DYNAMIC : Prefs.BG_COLOR;
            prefs.put("bgType", t);
            syncHead(t);
            refresh();
        });

        // 纯色色板
        for (int[] sw : COLOR_SWATCHES) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            View block = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(12));
            d.setColor(sw[0]);
            d.setStroke(1, 0x33FFFFFF);
            block.setBackground(d);
            block.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView name = new TextView(this);
            name.setText(sw[1]);
            name.setTextSize(9);
            name.setTextColor(0xFF9AA0A8);
            name.setGravity(android.view.Gravity.CENTER);
            name.setPadding(0, dp(3), 0, 0);
            wrap.addView(block);
            wrap.addView(name);
            wrap.setLayoutParams(lp);
            wrap.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            block.setOnClickListener(v -> {
                prefs.put("bgType", Prefs.BG_COLOR);
                prefs.put("bgColor", sw[0]);
                rg.check(R.id.rbColor);
                syncHead(Prefs.BG_COLOR);
                refresh();
            });
            llColors.addView(wrap);
        }

        // 动态方案
        String[] dynNames = {"暗夜极光", "深海蓝调", "熔岩砖红"};
        for (int i = 0; i < BgView.SCHEMES.length; i++) {
            int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(4), dp(14), dp(4));
            View block = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(10));
            d.setOrientation(GradientDrawable.Orientation.TL_BR);
            d.setColors(BgView.SCHEMES[i]);
            block.setBackground(d);
            block.setLayoutParams(new LinearLayout.LayoutParams(dp(72), dp(40)));
            TextView name = new TextView(this);
            name.setText(dynNames[i]);
            name.setTextSize(10);
            name.setTextColor(0xFF9AA0A8);
            name.setGravity(android.view.Gravity.CENTER);
            name.setPadding(0, dp(3), 0, 0);
            row.addView(block);
            row.addView(name);
            row.setOnClickListener(v -> {
                prefs.put("bgType", Prefs.BG_DYNAMIC);
                prefs.put("dynScheme", idx);
                rg.check(R.id.rbDynamic);
                syncHead(Prefs.BG_DYNAMIC);
                refresh();
            });
            llDyn.addView(row);
        }

        // 静态图选择（content:// 直读，零权限）
        findViewById(R.id.btnPickImage).setOnClickListener(v -> {
            Intent it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("image/*");
            startActivityForResult(it, REQ_PICK);
        });

        // 背景分离
        swSep.setChecked(prefs.separate());
        swSep.setOnCheckedChangeListener((b, checked) -> {
            prefs.put("separate", checked);
            refresh();
        });

        // 三级透明度
        sbGlobal.setMax(100); sbGlobal.setProgress(prefs.globalAlpha());
        sbMask.setMax(255);   sbMask.setProgress(prefs.maskAlpha());
        sbBubble.setMax(100); sbBubble.setProgress(prefs.bubbleAlpha());
        sbGlobal.setOnSeekBarChangeListener(simpleSeek(v -> { prefs.put("globalAlpha", v); refresh(); }));
        sbMask.setOnSeekBarChangeListener(simpleSeek(v -> { prefs.put("maskAlpha", v); refresh(); }));
        sbBubble.setOnSeekBarChangeListener(simpleSeek(v -> { prefs.put("bubbleAlpha", v); refresh(); }));

        // Agent 步数调节（3-50，调大给复杂部署任务更多轮次）
        SeekBar sbSteps = findViewById(R.id.sbSteps);
        TextView lbSteps = findViewById(R.id.lbSteps);
        sbSteps.setMax(47);
        sbSteps.setProgress(prefs.maxSteps() - 3);
        lbSteps.setText("Agent 最大执行步数：" + prefs.maxSteps() + "（任务复杂时可调大）");
        sbSteps.setOnSeekBarChangeListener(simpleSeek(v -> {
            int steps = v + 3;
            prefs.put("maxSteps", steps);
            lbSteps.setText("Agent 最大执行步数：" + steps + "（任务复杂时可调大）");
        }));

        refresh();
    }

    /** API 21 兼容的 SeekBar 监听（避免 java.util.function 需 API 24 的问题） */
    private interface IntFn { void run(int v); }

    private SeekBar.OnSeekBarChangeListener simpleSeek(IntFn fn) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                if (fromUser) fn.run(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        };
    }

    private void syncHead(String type) {
        findViewById(R.id.headColor).setVisibility(Prefs.BG_COLOR.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.llColors).setVisibility(Prefs.BG_COLOR.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.headImage).setVisibility(Prefs.BG_IMAGE.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnPickImage).setVisibility(Prefs.BG_IMAGE.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.tvImgState).setVisibility(Prefs.BG_IMAGE.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.headDyn).setVisibility(Prefs.BG_DYNAMIC.equals(type) ? View.VISIBLE : View.GONE);
        findViewById(R.id.llDyn).setVisibility(Prefs.BG_DYNAMIC.equals(type) ? View.VISIBLE : View.GONE);
        String active = prefs.activePlugin();
        if (!active.isEmpty()) {
            tvImgState.setText("当前主题壁纸来自 DSH 插件：可在插件市场更换");
        } else {
            java.io.File f = new java.io.File(getFilesDir(), "bg.jpg");
            tvImgState.setText(f.exists() ? "已选背景图：" + f.getAbsolutePath()
                    : "尚未选择图片，点击上方按钮从相册选取");
        }
    }

    private void refresh() {
        bgView.apply(prefs);
        String t = prefs.bgType();
        if (Prefs.BG_IMAGE.equals(t)) syncHead(t);
    }

    /** API 21 兼容的 SeekBar 监听（避免 java.util.function 需 API 24 的问题） */
    private interface IntFn { void run(int v); }

    private SeekBar.OnSeekBarChangeListener simpleSeek(IntFn fn) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                if (fromUser) fn.run(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        };
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                if (ChatStore.importImage(this, getContentResolver().openInputStream(uri))) {
                    prefs.put("imgPath", new java.io.File(getFilesDir(), "bg.jpg").getAbsolutePath());
                    prefs.put("bgType", Prefs.BG_IMAGE);
                    ((RadioGroup) findViewById(R.id.rgBgType)).check(R.id.rbImage);
                    syncHead(Prefs.BG_IMAGE);
                    refresh();
                    Toast.makeText(this, "背景图已应用", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "读取失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
