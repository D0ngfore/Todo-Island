package com.todoisland.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int INK = 0xff252833, MUTED = 0xff575d65, BLUE = 0xff285a9d;
    static final int SURFACE = 0xffFFFEFB, BACK = 0xffF7F4EE, DARK = 0xff182639;
    static final int PALE = 0xffebeff5, STROKE = 0xffded9cf, LIGHT = 0xffd7e4f4;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(Context c, int color, float radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static void padding(View v, int l, int t, int r, int b) {
        Context c = v.getContext();
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }

    static void pad(View v, int p) { padding(v, p, p, p, p); }

    static TextView label(Context c, String text, float size, int color, boolean strong) {
        TextView view = new TextView(c);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        applyTypeface(view, strong);
        return view;
    }

    static TextView button(Context c, String title, boolean solid, Runnable action) {
        TextView button = label(c, title, 14, solid ? SURFACE : BLUE, true);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(c, 44));
        padding(button, 12, 4, 12, 4);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33265ce6),
                shape(c, solid ? BLUE : PALE, 13, 0), null));
        button.setOnClickListener(v -> action.run());
        button.setFocusable(true);
        return button;
    }

    static EditText input(Context c, String hint, boolean multiline) {
        EditText input = new EditText(c);
        input.setSingleLine(!multiline);
        applyTypeface(input, false);
        input.setTextSize(15);
        input.setTextColor(INK);
        input.setHintTextColor(MUTED);
        input.setHint(hint);
        input.setBackground(shape(c, 0xfff8f6f1, 13, STROKE));
        padding(input, 12, 10, 12, 10);
        input.setMinHeight(dp(c, 46));
        if (multiline) input.setGravity(Gravity.TOP | Gravity.START);
        return input;
    }

    private static void applyTypeface(TextView view, boolean strong) {
        Context context = view.getContext();
        if (TaskWidgetSettings.serif(new Store(context), -1)) {
            view.setTypeface(context.getResources().getFont(R.font.task_serif), strong ? Typeface.BOLD : Typeface.NORMAL);
        } else if (strong) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
    }

    static LinearLayout column(Context c) {
        LinearLayout layout = new LinearLayout(c);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context c) {
        LinearLayout layout = new LinearLayout(c);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static LinearLayout card(Context c) {
        LinearLayout card = column(c);
        card.setBackground(shape(c, SURFACE, 17, STROKE));
        pad(card, 15);
        return card;
    }

    static void gap(LinearLayout parent, int size) {
        View view = new View(parent.getContext());
        int amount = dp(parent.getContext(), size);
        if (parent.getOrientation() == LinearLayout.VERTICAL) parent.addView(view, 1, amount);
        else parent.addView(view, amount, 1);
    }

    static void line(LinearLayout parent) {
        View view = new View(parent.getContext());
        view.setBackgroundColor(STROKE);
        parent.addView(view, MATCH, dp(parent.getContext(), 1));
    }

    static void weight(LinearLayout row, View child) {
        row.addView(child, new LinearLayout.LayoutParams(0, WRAP, 1));
    }
}
