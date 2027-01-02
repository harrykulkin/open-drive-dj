package dev.opendrivedj.overlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.opendrivedj.R;

/**
 * Full-screen landscape passenger karaoke overlay view.
 */
public final class FullscreenKaraokeView extends LinearLayout {
    public interface Listener {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onOffsetDelta(long deltaMs);
        void onLineTap(int relativeIndex);
        void onRefresh();
        void onSwitchToMini();
        void onClose();
    }

    private final TextView titleView;
    private final TextView statusView;
    private final TextView prevView;
    private final TextView curView;
    private final TextView nextView;

    public FullscreenKaraokeView(Context ctx, Listener listener) {
        super(ctx);
        float dp = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (18 * dp);
        int baseH = pad;
        int baseTop = (int) (12 * dp);
        int baseBottom = (int) (14 * dp);
        setOrientation(VERTICAL);
        setBackgroundColor(Color.rgb(7, 10, 18));
        setPadding(baseH, baseTop, baseH, baseBottom);
        if (Build.VERSION.SDK_INT >= 30) {
            setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(
                        baseH + bars.left,
                        baseTop + bars.top,
                        baseH + bars.right,
                        baseBottom + bars.bottom);
                return insets;
            });
        } else {
            setFitsSystemWindows(true);
        }

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout meta = new LinearLayout(ctx);
        meta.setOrientation(VERTICAL);
        titleView = new TextView(ctx);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setText(ctx.getString(R.string.karaoke_title));

        statusView = new TextView(ctx);
        statusView.setTextColor(Color.rgb(148, 163, 184));
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusView.setSingleLine(true);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        statusView.setText(ctx.getString(R.string.karaoke_waiting));

        meta.addView(titleView);
        meta.addView(statusView);
        top.addView(meta, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        top.addView(chip(ctx, "-2s", Color.rgb(30, 41, 59), v -> listener.onOffsetDelta(-2000L)));
        top.addView(chip(ctx, "-0.5s", Color.rgb(30, 41, 59), v -> listener.onOffsetDelta(-500L)));
        top.addView(chip(ctx, "+0.5s", Color.rgb(30, 41, 59), v -> listener.onOffsetDelta(500L)));
        top.addView(chip(ctx, "+2s", Color.rgb(30, 41, 59), v -> listener.onOffsetDelta(2000L)));
        top.addView(chip(ctx, ctx.getString(R.string.btn_mini), Color.rgb(30, 64, 175), v -> listener.onSwitchToMini()));
        top.addView(chip(ctx, "↻", Color.rgb(30, 41, 59), v -> listener.onRefresh()));
        top.addView(chip(ctx, "✕", Color.rgb(153, 27, 27), v -> listener.onClose()));
        addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout stage = new LinearLayout(ctx);
        stage.setOrientation(VERTICAL);
        stage.setGravity(Gravity.CENTER);
        stage.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), (int) (8 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(15, 22, 38));
        bg.setCornerRadius(18 * dp);
        bg.setStroke((int) Math.max(1, dp), Color.rgb(35, 49, 76));
        stage.setBackground(bg);

        prevView = new TextView(ctx);
        prevView.setTextColor(Color.rgb(100, 116, 139));
        prevView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        prevView.setGravity(Gravity.CENTER);
        prevView.setMaxLines(2);
        prevView.setEllipsize(TextUtils.TruncateAt.END);
        prevView.setAutoSizeTextTypeUniformWithConfiguration(13, 22, 1, TypedValue.COMPLEX_UNIT_SP);
        prevView.setClickable(true);
        prevView.setOnClickListener(v -> listener.onLineTap(-1));

        curView = new TextView(ctx);
        curView.setTextColor(Color.rgb(124, 231, 255));
        curView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
        curView.setTypeface(Typeface.DEFAULT_BOLD);
        curView.setGravity(Gravity.CENTER);
        curView.setMaxLines(2);
        curView.setEllipsize(TextUtils.TruncateAt.END);
        curView.setAutoSizeTextTypeUniformWithConfiguration(18, 38, 1, TypedValue.COMPLEX_UNIT_SP);
        curView.setPadding(0, (int) (6 * dp), 0, (int) (6 * dp));
        curView.setText(ctx.getString(R.string.karaoke_searching));
        curView.setClickable(true);
        curView.setOnClickListener(v -> listener.onLineTap(0));

        nextView = new TextView(ctx);
        nextView.setTextColor(Color.rgb(203, 213, 225));
        nextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        nextView.setGravity(Gravity.CENTER);
        nextView.setMaxLines(2);
        nextView.setEllipsize(TextUtils.TruncateAt.END);
        nextView.setAutoSizeTextTypeUniformWithConfiguration(13, 24, 1, TypedValue.COMPLEX_UNIT_SP);
        nextView.setClickable(true);
        nextView.setOnClickListener(v -> listener.onLineTap(1));

        stage.addView(prevView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        stage.addView(curView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 2.2f));
        stage.addView(nextView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.1f));

        LayoutParams stageLp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        stageLp.topMargin = (int) (10 * dp);
        addView(stage, stageLp);

        LinearLayout transport = new LinearLayout(ctx);
        transport.setOrientation(HORIZONTAL);
        transport.setGravity(Gravity.CENTER);
        transport.setPadding(0, (int) (10 * dp), 0, 0);

        Button prevBtn = transportButton(ctx, "⏮", v -> listener.onPrev());
        prevBtn.setContentDescription(ctx.getString(R.string.btn_prev));
        Button playPauseBtn = transportButton(ctx, "⏯", v -> listener.onPlayPause());
        playPauseBtn.setContentDescription(ctx.getString(R.string.btn_play));
        Button nextBtn = transportButton(ctx, "⏭", v -> listener.onNext());
        nextBtn.setContentDescription(ctx.getString(R.string.btn_next));

        transport.addView(prevBtn);
        transport.addView(playPauseBtn);
        transport.addView(nextBtn);
        addView(transport, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private static Button transportButton(Context ctx, String symbol, View.OnClickListener click) {
        float dp = ctx.getResources().getDisplayMetrics().density;
        Button b = new Button(ctx);
        b.setText(symbol);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setAllCaps(false);
        b.setMinHeight(0);
        b.setMinimumHeight((int) (46 * dp));
        b.setMinWidth(0);
        b.setMinimumWidth((int) (72 * dp));
        b.setPadding((int) (20 * dp), (int) (6 * dp), (int) (20 * dp), (int) (6 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(30, 41, 59));
        bg.setCornerRadius(14 * dp);
        bg.setStroke((int) Math.max(1, dp), Color.rgb(51, 65, 85));
        b.setBackground(bg);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (10 * dp);
        lp.rightMargin = (int) (10 * dp);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    public void setHeader(String title, String status) {
        titleView.setText(title == null ? "" : title);
        statusView.setText(status == null ? "" : status);
    }

    public void setLyrics(String prev, String current, String next) {
        prevView.setText(prev == null ? "" : prev);
        curView.setText(current == null ? "" : current);
        nextView.setText(next == null ? "" : next);
    }

    private static Button chip(Context ctx, String label, int color, View.OnClickListener click) {
        float dp = ctx.getResources().getDisplayMetrics().density;
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setAllCaps(false);
        b.setPadding((int) (10 * dp), (int) (4 * dp), (int) (10 * dp), (int) (4 * dp));
        b.setMinHeight(0);
        b.setMinimumHeight((int) (36 * dp));
        b.setMinWidth(0);
        b.setMinimumWidth((int) (42 * dp));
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
