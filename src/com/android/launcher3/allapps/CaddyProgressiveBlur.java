package com.android.launcher3.allapps;

import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.view.CrossWindowBlurListeners;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.LauncherPrefs;

/**
 * Hardware-accelerated 2-pass separable Gaussian progressive edge blur (AGSL {@link RuntimeShader})
 * applied to the Caddy App Library container. Chaining a 13-tap horizontal Gaussian into a 13-tap
 * vertical Gaussian yields 169 effective 2D Gaussian samples with zero ringing/ghosting artifacts
 * and zero extra GPU taps across the clear middle of the screen.
 */
final class CaddyProgressiveBlur {
    private static final String HORIZONTAL_BLUR_AGSL =
            "uniform shader content;\n"
            + "uniform float2 resolution;\n"
            + "uniform float topZone;\n"
            + "uniform float bottomZone;\n"
            + "uniform float maxBlur;\n"
            + "half4 main(float2 coord) {\n"
            + "    float topT = topZone > 0.5 ? smoothstep(topZone, 0.0, coord.y) : 0.0;\n"
            + "    float botT = bottomZone > 0.5 ? smoothstep(resolution.y - bottomZone, resolution.y, coord.y) : 0.0;\n"
            + "    float t = max(topT, botT);\n"
            + "    if (t <= 0.002) {\n"
            + "        return content.eval(coord);\n"
            + "    }\n"
            + "    float r = t * t * maxBlur;\n"
            + "    float maxX = max(resolution.x - 1.0, 0.0);\n"
            + "    half4 sum = content.eval(coord) * 0.19648255;\n"
            + "    float step1 = r * 0.22;\n"
            + "    float step2 = r * 0.48;\n"
            + "    float step3 = r * 0.74;\n"
            + "    float step4 = r * 1.00;\n"
            + "    float step5 = r * 1.28;\n"
            + "    float step6 = r * 1.56;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step1, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step1, 0.0, maxX), coord.y))) * 0.175713;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step2, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step2, 0.0, maxX), coord.y))) * 0.120985;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step3, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step3, 0.0, maxX), coord.y))) * 0.064759;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step4, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step4, 0.0, maxX), coord.y))) * 0.026995;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step5, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step5, 0.0, maxX), coord.y))) * 0.008764;\n"
            + "    sum += (content.eval(float2(clamp(coord.x - step6, 0.0, maxX), coord.y))\n"
            + "          + content.eval(float2(clamp(coord.x + step6, 0.0, maxX), coord.y))) * 0.004543;\n"
            + "    return sum;\n"
            + "}\n";

    private static final String VERTICAL_BLUR_AGSL =
            "uniform shader content;\n"
            + "uniform float2 resolution;\n"
            + "uniform float topZone;\n"
            + "uniform float bottomZone;\n"
            + "uniform float maxBlur;\n"
            + "half4 main(float2 coord) {\n"
            + "    float topT = topZone > 0.5 ? smoothstep(topZone, 0.0, coord.y) : 0.0;\n"
            + "    float botT = bottomZone > 0.5 ? smoothstep(resolution.y - bottomZone, resolution.y, coord.y) : 0.0;\n"
            + "    float t = max(topT, botT);\n"
            + "    if (t <= 0.002) {\n"
            + "        return content.eval(coord);\n"
            + "    }\n"
            + "    float r = t * t * maxBlur;\n"
            + "    float maxY = max(resolution.y - 1.0, 0.0);\n"
            + "    half4 sum = content.eval(coord) * 0.19648255;\n"
            + "    float step1 = r * 0.22;\n"
            + "    float step2 = r * 0.48;\n"
            + "    float step3 = r * 0.74;\n"
            + "    float step4 = r * 1.00;\n"
            + "    float step5 = r * 1.28;\n"
            + "    float step6 = r * 1.56;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step1, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step1, 0.0, maxY)))) * 0.175713;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step2, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step2, 0.0, maxY)))) * 0.120985;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step3, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step3, 0.0, maxY)))) * 0.064759;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step4, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step4, 0.0, maxY)))) * 0.026995;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step5, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step5, 0.0, maxY)))) * 0.008764;\n"
            + "    sum += (content.eval(float2(coord.x, clamp(coord.y - step6, 0.0, maxY)))\n"
            + "          + content.eval(float2(coord.x, clamp(coord.y + step6, 0.0, maxY)))) * 0.004543;\n"
            + "    float edgeFade = 1.0 - 0.18 * t * t;\n"
            + "    return half4(sum.rgb * edgeFade, sum.a * edgeFade);\n"
            + "}\n";

    @Nullable private RuntimeShader mHorizShader;
    @Nullable private RuntimeShader mVertShader;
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
        float maxBlur = Math.min(CaddyStyle.dp(target.getContext(), 22),
                Math.max(CaddyStyle.dp(target.getContext(), 12),
                        LauncherPrefs.BLUR_DEPTH.get(target.getContext()) * 0.85f));

        if (mLastWidth == w && mLastHeight == h
                && Math.abs(mLastTopZone - topZonePx) < 1f
                && Math.abs(mLastBottomZone - bottomZonePx) < 1f
                && Math.abs(mLastMaxBlur - maxBlur) < 1f) {
            return;
        }

        if (mHorizShader == null) {
            mHorizShader = new RuntimeShader(HORIZONTAL_BLUR_AGSL);
        }
        if (mVertShader == null) {
            mVertShader = new RuntimeShader(VERTICAL_BLUR_AGSL);
        }
        applyUniforms(mHorizShader, w, h, topZonePx, bottomZonePx, maxBlur);
        applyUniforms(mVertShader, w, h, topZonePx, bottomZonePx, maxBlur);

        RenderEffect horiz = RenderEffect.createRuntimeShaderEffect(mHorizShader, "content");
        RenderEffect vert = RenderEffect.createRuntimeShaderEffect(mVertShader, "content");
        target.setRenderEffect(RenderEffect.createChainEffect(vert, horiz));

        mLastWidth = w;
        mLastHeight = h;
        mLastTopZone = topZonePx;
        mLastBottomZone = bottomZonePx;
        mLastMaxBlur = maxBlur;
    }

    private static void applyUniforms(RuntimeShader shader, int w, int h,
            float topZonePx, float bottomZonePx, float maxBlur) {
        shader.setFloatUniform("resolution", (float) w, (float) h);
        shader.setFloatUniform("topZone", Math.max(0f, topZonePx));
        shader.setFloatUniform("bottomZone", Math.max(0f, bottomZonePx));
        shader.setFloatUniform("maxBlur", maxBlur);
    }

    private static boolean isBlurAllowed(Context context) {
        return LauncherPrefs.CADDY_PROGRESSIVE_BLUR.get(context)
                && CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled()
                && LauncherPrefs.BLUR_DEPTH.get(context) > 0;
    }
}
