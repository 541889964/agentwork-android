package com.agentwork.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.io.File;

public class BgView extends View {

    public static final int MODE_COLOR = 0;
    public static final int MODE_IMAGE = 1;
    public static final int MODE_DYNAMIC = 2;

    public static final int[][] SCHEMES = {
            {0xFF1A0E10, 0xFF3B1F2B, 0xFF0E1A24, 0xFF2E1520},  // 暗夜极光
            {0xFF0A1628, 0xFF10344A, 0xFF1A0E2E, 0xFF0C2030},  // 深海蓝调
            {0xFF1A0505, 0xFF4A1005, 0xFF2E0A1E, 0xFF38150A},  // 熔岩砖红
    };

    private int mode = MODE_DYNAMIC;
    private int color = 0xFF0E1116;
    private Bitmap bmp;
    private int scheme = 0;
    private int alphaPercent = 100;
    private ValueAnimator anim;
    private float t = 0f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BgView(Context c) {
        super(c);
    }

    public BgView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void apply(Prefs p) {
        String type = p.bgType();
        // 修复常量引用，加上 Prefs. 前缀
        mode = Prefs.BG_DYNAMIC.equals(type) ? MODE_DYNAMIC : (Prefs.BG_IMAGE.equals(type) ? MODE_IMAGE : MODE_COLOR);
        color = p.bgColor();
        scheme = p.dynScheme();
        if (scheme < 0 || scheme >= SCHEMES.length) scheme = 0;
        alphaPercent = Math.max(5, p.globalAlpha());
        if (mode == MODE_IMAGE) {
            String path = p.imagePath();
            bmp = null;
            if (path != null && !path.isEmpty()) {
                File f = new File(path);
                if (f.exists()) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    bmp = BitmapFactory.decodeFile(path, o);
                }
            }
            if (bmp == null) mode = MODE_COLOR;
        }
        setupAnim();
        invalidate();
    }

    private void setupAnim() {
        if (anim != null) { anim.cancel(); anim = null; }
        if (mode == MODE_DYNAMIC) {
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(14000);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(a -> {
                t = (float) a.getAnimatedValue();
                postInvalidateOnAnimation();
            });
            anim.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) anim.cancel();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setAlpha((int) (255 * alphaPercent / 100f));
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (mode == MODE_COLOR) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawColor(color);
        } else if (mode == MODE_IMAGE && bmp != null) {
            float scale = Math.max(w / (float) bmp.getWidth(), h / (float) bmp.getHeight());
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate((w - bmp.getWidth() * scale) / 2f, (h - bmp.getHeight() * scale) / 2f);
            canvas.drawBitmap(bmp, m, paint);
        } else {
            int[] c = SCHEMES[scheme];
            float angle = (float) (Math.PI * 2 * t);
            float cx = w / 2f, cy = h / 2f, r = (float) Math.hypot(w, h) / 2f;
            float x1 = cx - (float) Math.cos(angle) * r, y1 = cy - (float) Math.sin(angle) * r;
            float x2 = cx + (float) Math.cos(angle) * r, y2 = cy + (float) Math.sin(angle) * r;
            int i0 = ((int) (t * 4)) % 4;
            int i1 = (i0 + 1) % 4, i2 = (i0 + 2) % 4, i3 = (i0 + 3) % 4;
            paint.setShader(new LinearGradient(x1, y1, x2, y2,
                    new int[]{c[i0], c[i1], c[i2], c[i3], c[i0]},
                    new float[]{0f, 0.28f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
    }
}