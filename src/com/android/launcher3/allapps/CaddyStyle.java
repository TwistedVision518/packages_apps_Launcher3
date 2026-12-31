package com.android.launcher3.allapps;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.CrossWindowBlurListeners;

import androidx.core.graphics.ColorUtils;

import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.util.Themes;

final class CaddyStyle {
    private CaddyStyle() { }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int textColor(Context context) {
        return LauncherPrefs.ALL_APPS_DARK_TEXT.get(context)
                ? context.getColor(R.color.all_apps_label_color_dark_forced)
                : Themes.getAttrColor(context, android.R.attr.textColorPrimary);
    }

    static int surfaceColor(Context context, boolean sheet, boolean blurEnabled) {
        int base = Themes.getAttrColor(context, R.attr.allAppsScrimColor);
        if (LauncherPrefs.APP_DRAWER_CUSTOM_COLOR_ENABLED.get(context)) {
            base = Utilities.isDarkTheme(context)
                    ? LauncherPrefs.APP_DRAWER_CUSTOM_COLOR_DARK.get(context)
                    : LauncherPrefs.APP_DRAWER_CUSTOM_COLOR_LIGHT.get(context);
        }
        float opacity = Math.max(0, Math.min(100,
                LauncherPrefs.APP_DRAWER_OPACITY.get(context))) / 100f;
        int surface = ColorUtils.blendARGB(base, textColor(context), sheet ? .05f : .10f);
        int alpha;
        if (sheet) {
            alpha = Math.round(255 * (blurEnabled ? .46f + .24f * opacity : .94f));
        } else {
            // Subtle frosted card surface over the already-blurred All Apps background
            alpha = Math.round(255 * (.18f + .18f * opacity));
        }
        return ColorUtils.setAlphaComponent(surface, Math.max(0, Math.min(255, alpha)));
    }

    static float cornerRadiusPx(Context context, CaddyAppLibrary.CardShape shape,
            float width, float height) {
        float minDim = Math.min(width, height);
        float maxR = minDim * 0.44f;
        return switch (shape) {
            case SQUIRCLE -> Math.min(dp(context, 32), maxR);
            case SOFT -> Math.min(dp(context, 16), maxR);
            case PILL -> Math.min(dp(context, 38), minDim * 0.30f);
            case ROUNDED -> Math.min(dp(context, 26), maxR);
        };
    }

    static Drawable background(Context context, boolean sheet) {
        boolean blurEnabled = CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled()
                && LauncherPrefs.BLUR_DEPTH.get(context) > 0;
        int color = surfaceColor(context, sheet, blurEnabled);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, sheet ? 32 : 24));
        shape.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(
                textColor(context), sheet ? 36 : 24));
        if (sheet) {
            return shape;
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(android.graphics.Color.WHITE);
        mask.setCornerRadius(dp(context, 24));
        return new RippleDrawable(ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(textColor(context), 24)), shape, mask);
    }

    static Drawable pillBackground(Context context, boolean accent) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(context, 999));
        int fg = textColor(context);
        if (accent) {
            shape.setColor(fg);
        } else {
            shape.setColor(ColorUtils.setAlphaComponent(fg, 34));
            shape.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(fg, 44));
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(android.graphics.Color.WHITE);
        mask.setCornerRadius(dp(context, 999));
        return new RippleDrawable(ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(fg, 40)), shape, mask);
    }

    static Drawable chipBackground(Context context, boolean selected) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(context, 18));
        int fg = textColor(context);
        if (selected) {
            shape.setColor(ColorUtils.setAlphaComponent(fg, 48));
            shape.setStroke(dp(context, 1.5f), ColorUtils.setAlphaComponent(fg, 160));
        } else {
            shape.setColor(ColorUtils.setAlphaComponent(fg, 18));
            shape.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(fg, 28));
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(android.graphics.Color.WHITE);
        mask.setCornerRadius(dp(context, 18));
        return new RippleDrawable(ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(fg, 32)), shape, mask);
    }
}
