package com.android.launcher3.allapps;

import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.view.CrossWindowBlurListeners;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.LauncherPrefs;

/**
 * Hardware-accelerated progressive edge blur (AGSL {@link RuntimeShader}) applied to the Caddy
 * App Library container so folders smoothly blur as they scroll under the top status bar and
 * behind the floating bottom search pill — matching idea.mp4 with zero extra GPU taps across
 * the clear center region.
 */
final class CaddyProgressiveBlur {
    private static final String PROGRESSIVE_BLUR_AGSL =
            "uniform shader content;\n"
            + "uniform float2 resolution;\n"
            + "uniform float topZone;\n"
            + "uniform float bottomZone;\n"
            + "uniform float maxBlur;\n"
            + "half4 main(float2 coord) {\n"
            + "    float topT = topZone > 0.5 ? smoothstep(topZone, 0.0, coord.y) : 0.0;\n"
            + "    float botStart = resolution.y - bottomZone;\n"
            + "    float botT = bottomZone > 0.5 ? smoothstep(botStart, resolution.y, coord.y) : 0.0;\n"
            + "    float t = max(topT, botT);\n"
            + "    if (t <= 0.002) {\n"
            + "        return content.eval(coord);\n"
            + "    }\n"
            + "    float r = t * t * maxBlur;\n"
            + "    float2 maxC = max(resolution - float2(1.0), float2(0.0));\n"
            + "    half4 sum = content.eval(coord) * 1.4;\n"
            + "    float total = 1.4;\n"
            + "    // 12-tap Vogel spiral disc for smooth, band-free progressive blur\n"
            + "    for (int i = 0; i < 12; i++) {\n"
            + "        float fi = float(i);\n"
            + "        float frac = sqrt((fi + 0.5) / 12.0);\n"
            + "        float angle = fi * 2.3999632;\n"
            + "        float2 offset = float2(cos(angle), sin(angle)) * (r * frac);\n"
            + "        float2 p = clamp(coord + offset, float2(0.0), maxC);\n"
            + "        float w = 1.0 - 0.35 * frac;\n"
            + "        sum += content.eval(p) * w;\n"
            + "        total += w;\n"
            + "    }\n"
            + "    half4 blurred = sum / total;\n"
            + "    float edgeFade = 1.0 - 0.16 * t * t;\n"
            + "    return half4(blurred.rgb * edgeFade, blurred.a * edgeFade);\n"
            + "}\n";

    @Nullable private RuntimeShader mShader;
    @Nullable private View mTargetView;
    private float mLastWidth = -1f;
    private float mLastHeight = -1f;
    private float mLastTopZone = -1f;
    private float mLastBottomZone = -1f;
    private float mLastMaxBlur = -1f;
    private boolean mActive;

    private final View.OnLayoutChangeListener mLayoutListener =
            (v, l, t, r, b, ol, ot, or, ob) -> {
                if (mActive && v == mTargetView) {
                    applyInternal(v, mLastTopZone, mLastBottomZone);
                }
            };

    void update(@Nullable View target, boolean enable, float topZonePx, float bottomZonePx) {
        if (mTargetView != null && mTargetView != target) {
            clear();
        }
        if (target == null || !enable || !isBlurAllowed(target.getContext())) {
            clear();
            return;
        }
        if (mTargetView != target) {
            mTargetView = target;
            mTargetView.addOnLayoutChangeListener(mLayoutListener);
        }
        mActive = true;
        applyInternal(target, topZonePx, bottomZonePx);
    }

    void clear() {
        if (mTargetView != null) {
            mTargetView.removeOnLayoutChangeListener(mLayoutListener);
            mTargetView.setRenderEffect(null);
            mTargetView = null;
        }
        mActive = false;
        mLastWidth = -1f;
        mLastHeight = -1f;
        mLastTopZone = -1f;
        mLastBottomZone = -1f;
        mLastMaxBlur = -1f;
    }

    private void applyInternal(View target, float topZonePx, float bottomZonePx) {
        int w = target.getWidth();
        int h = target.getHeight();
        if (w <= 0 || h <= 0) {
            mLastTopZone = topZonePx;
            mLastBottomZone = bottomZonePx;
            return;
        }
        float maxBlur = Math.min(CaddyStyle.dp(target.getContext(), 18),
                Math.max(CaddyStyle.dp(target.getContext(), 10),
                        LauncherPrefs.BLUR_DEPTH.get(target.getContext()) * 0.75f));

        if (mLastWidth == w && mLastHeight == h
                && Math.abs(mLastTopZone - topZonePx) < 1f
                && Math.abs(mLastBottomZone - bottomZonePx) < 1f
                && Math.abs(mLastMaxBlur - maxBlur) < 1f) {
            return;
        }

        if (mShader == null) {
            mShader = new RuntimeShader(PROGRESSIVE_BLUR_AGSL);
        }
        mShader.setFloatUniform("resolution", (float) w, (float) h);
        mShader.setFloatUniform("topZone", Math.max(0f, topZonePx));
        mShader.setFloatUniform("bottomZone", Math.max(0f, bottomZonePx));
        mShader.setFloatUniform("maxBlur", maxBlur);
        target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(mShader, "content"));

        mLastWidth = w;
        mLastHeight = h;
        mLastTopZone = topZonePx;
        mLastBottomZone = bottomZonePx;
        mLastMaxBlur = maxBlur;
    }

    private static boolean isBlurAllowed(Context context) {
        return LauncherPrefs.CADDY_PROGRESSIVE_BLUR.get(context)
                && CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled()
                && LauncherPrefs.BLUR_DEPTH.get(context) > 0;
    }
}
