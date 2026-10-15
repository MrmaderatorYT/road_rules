package com.ccs.road_test.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small, native view factory; all sizes use dp/sp and support font scaling. */
public final class Ui {
    private final Context context;
    public final Palette colors;
    public Ui(Context context, Palette colors) { this.context = context; this.colors = colors; }
    public int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    public LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    public LinearLayout row() {
        LinearLayout view = new LinearLayout(context);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    public TextView text(CharSequence text, int size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setFontFeatureSettings("tnum");
        view.setLineSpacing(dp(3), 1f);
        return view;
    }
    public TextView title(CharSequence text) {
        TextView view = text(text, 34, colors.text);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return view;
    }
    public Button button(CharSequence label, boolean primary, Runnable action) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTextColor(primary ? colors.onAccent : colors.text);
        button.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        button.setMinHeight(dp(54));
        button.setMinimumHeight(dp(54));
        button.setPadding(dp(20), dp(12), dp(20), dp(12));
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(colors.line),
                shape(primary ? colors.accent : colors.background, primary ? colors.accent : colors.line, 28), null));
        button.setOnClickListener(v -> action.run());
        return button;
    }
    public GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }
    public void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }
    public void line(LinearLayout parent, int top) {
        View line = new View(context);
        line.setBackgroundColor(colors.line);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.topMargin = dp(top);
        parent.addView(line, params);
    }
}
