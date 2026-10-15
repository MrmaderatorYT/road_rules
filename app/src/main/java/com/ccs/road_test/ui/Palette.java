package com.ccs.road_test.ui;

import android.graphics.Color;

/** Semantic colors shared by every screen. */
public final class Palette {
    public final int background, surface, accent, text, muted, line, positive, negative, onAccent;
    public final boolean dark;

    public Palette(boolean dark) {
        this.dark = dark;
        background = color(dark ? "#202322" : "#F8F7F2");
        surface = color(dark ? "#292C2A" : "#F0EEE6");
        accent = color(dark ? "#C7B98B" : "#77663B");
        text = color(dark ? "#E2E2DA" : "#343D36");
        muted = color(dark ? "#ADB2A9" : "#626B61");
        line = color(dark ? "#545C53" : "#CFD2C7");
        positive = color(dark ? "#9CC9A5" : "#326341");
        negative = color(dark ? "#E8AAA1" : "#9B4039");
        onAccent = dark ? background : Color.WHITE;
    }

    private static int color(String value) { return Color.parseColor(value); }
}
