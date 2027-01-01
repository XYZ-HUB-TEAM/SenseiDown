package com.videofetch.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * OLED Accent Theme registry (#71).
 * Swaps highlight tints cleanly across Sensei Down without recreating Activities.
 */
public class AccentTheme {
    public static final String[] KEYS = {"silver", "cyan", "emerald", "crimson", "amber", "sakura"};
    public static final String[] LABELS = {"Silver", "Cyan", "Emerald", "Crimson", "Amber", "Sakura"};
    public static final int[] COLORS = {
            0xFFFFFFFF, // Silver (classic OLED monochrome)
            0xFF22D3EE, // Cyan
            0xFF34D399, // Emerald
            0xFFFB7185, // Crimson
            0xFFFBBF24, // Amber
            0xFFF472B6  // Sakura
    };
    public static final int[] INKS = {
            0xFF09090B,
            0xFF04161D,
            0xFF041C14,
            0xFF22060B,
            0xFF1F1403,
            0xFF210715
    };

    public static int indexOf(String key) {
        if (key != null) {
            for (int i = 0; i < KEYS.length; i++) {
                if (KEYS[i].equals(key)) return i;
            }
        }
        return 0;
    }

    public static int getAccent(Context ctx) {
        return COLORS[indexOf(AppSettings.getAccentTheme(ctx))];
    }

    public static int getInk(Context ctx) {
        return INKS[indexOf(AppSettings.getAccentTheme(ctx))];
    }

    public static int getSoftBg(Context ctx) {
        return (0x26 << 24) | (getAccent(ctx) & 0x00FFFFFF);
    }

    public static boolean isDefault(Context ctx) {
        return indexOf(AppSettings.getAccentTheme(ctx)) == 0;
    }

    public static void tintSwitch(Switch sw, Context ctx) {
        if (sw == null) return;
        int acc = getAccent(ctx);
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        sw.setThumbTintList(new ColorStateList(states, new int[]{acc, 0xFF71717A}));
        int trackOn = (0x66 << 24) | (acc & 0x00FFFFFF);
        sw.setTrackTintList(new ColorStateList(states, new int[]{trackOn, 0xFF232328}));
    }

    public static void tintSeekBar(SeekBar sb, Context ctx) {
        if (sb == null) return;
        int acc = getAccent(ctx);
        sb.setProgressTintList(ColorStateList.valueOf(acc));
        sb.setThumbTintList(ColorStateList.valueOf(acc));
    }

    public static void styleChip(TextView tv, boolean active, Context ctx) {
        if (tv == null) return;
        if (active) {
            tv.setBackgroundResource(R.drawable.bg_chip_active);
            tv.setBackgroundTintList(isDefault(ctx) ? null : ColorStateList.valueOf(getAccent(ctx)));
            tv.setTextColor(getInk(ctx));
        } else {
            tv.setBackgroundResource(R.drawable.bg_chip_inactive);
            tv.setBackgroundTintList(null);
            tv.setTextColor(ctx.getColor(R.color.text_secondary));
        }
    }
}
