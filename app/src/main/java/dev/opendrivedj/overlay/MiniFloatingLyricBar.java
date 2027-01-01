package dev.opendrivedj.overlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Compact floating lyric bar for portrait/split use without covering navigation or video controls.
 */
public final class MiniFloatingLyricBar extends LinearLayout {
    public interface Listener {
        void onExpand();
        void onClose();
    }

    private final TextView titleView;
    private final TextView lyricView;

    public MiniFloatingLyricBar(Context ctx, Listener listener) {
        super(ctx);
        float dp = ctx.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding((int) (14 * dp), (int) (8 * dp), (int) (10 * dp), (int) (8 * dp));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(228, 12, 18, 32));
        bg.setCornerRadius(16 * dp);
        bg.setStroke((int) Math.max(1, dp), Color.rgb(56, 78, 118));
        setBackground(bg);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(VERTICAL);

        titleView = new TextView(ctx);
        titleView.setTextColor(Color.rgb(148, 163, 184));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        titleView.setSingleLine(true);

        lyricView = new TextView(ctx);
        lyricView.setTextColor(Color.rgb(124, 231, 255));
        lyricView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        lyricView.setTypeface(Typeface.DEFAULT_BOLD);
        lyricView.setSingleLine(true);
        lyricView.setText("♪");

        textCol.addView(titleView);
        textCol.addView(lyricView);
        addView(textCol, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        addView(actionButton(ctx, "⤢", Color.rgb(30, 64, 175), v -> listener.onExpand()));
        addView(actionButton(ctx, "✕", Color.rgb(153, 27, 27), v -> listener.onClose()));
    }

    public void setHeader(String title) {
        titleView.setText(title == null ? "" : title);
    }

    public void setLyric(String line) {
        lyricView.setText(line == null || line.isEmpty() ? "♪" : line);
    }

    private static Button actionButton(Context ctx, String label, int color, View.OnClickListener click) {
        float dp = ctx.getResources().getDisplayMetrics().density;
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setMinimumWidth((int) (34 * dp));
        b.setMinimumHeight((int) (34 * dp));
        b.setPadding((int) (6 * dp), (int) (2 * dp), (int) (6 * dp), (int) (2 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(10 * dp);
        b.setBackground(bg);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (6 * dp);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }
}
