package dev.opendrivedj.overlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Upgraded compact floating lyric bar (T996/T999 parity):
 * - 85% translucent dark background (0xD90D111C) with subtle border
 * - Vertical drag handle with persisted Y offset (default 152dp bottom margin)
 * - 2-line display (current + next line) + badge chip ([n/N], (원곡), (반복))
 * - Transport controls: ⏮ / ⏯ / ⏭ / ⤢ / ✕
 */
public final class MiniFloatingLyricBar extends LinearLayout {
    public interface Listener {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onExpand();
        void onClose();
        void onDragDeltaY(int deltaPx);
        void onDragEnd();
    }

    private final TextView titleView;
    private final TextView badgeView;
    private final TextView curLyricView;
    private final TextView nextLyricView;
    private float lastRawY;
    private boolean dragging;

    public MiniFloatingLyricBar(Context ctx, Listener listener) {
        super(ctx);
        float dp = ctx.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setPadding((int) (12 * dp), (int) (8 * dp), (int) (10 * dp), (int) (8 * dp));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD90D111C); // 85% translucent dark slate for legibility over text-heavy screens
        bg.setCornerRadius(16 * dp);
        bg.setStroke((int) Math.max(1, dp), 0x4D7CE7FF);
        setBackground(bg);

        // Top row: header + badge + drag affordance
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(ctx);
        titleView.setTextColor(Color.rgb(203, 213, 225));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(titleView, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        badgeView = new TextView(ctx);
        badgeView.setTextColor(Color.rgb(253, 224, 71));
        badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        badgeView.setTypeface(Typeface.DEFAULT_BOLD);
        badgeView.setPadding((int) (6 * dp), (int) (1 * dp), (int) (6 * dp), (int) (1 * dp));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(0x55334155);
        badgeBg.setCornerRadius(6 * dp);
        badgeView.setBackground(badgeBg);
        badgeView.setVisibility(GONE);
        topRow.addView(badgeView);

        TextView dragHint = new TextView(ctx);
        dragHint.setText("≡");
        dragHint.setTextColor(Color.rgb(148, 163, 184));
        dragHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dragHint.setPadding((int) (8 * dp), 0, (int) (4 * dp), 0);
        topRow.addView(dragHint);
        addView(topRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Middle: 2-line lyrics (current + next)
        curLyricView = new TextView(ctx);
        curLyricView.setTextColor(Color.rgb(124, 231, 255));
        curLyricView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        curLyricView.setTypeface(Typeface.DEFAULT_BOLD);
        curLyricView.setSingleLine(true);
        curLyricView.setEllipsize(TextUtils.TruncateAt.END);
        curLyricView.setText("♪");
        addView(curLyricView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        nextLyricView = new TextView(ctx);
        nextLyricView.setTextColor(Color.rgb(203, 213, 225));
        nextLyricView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nextLyricView.setSingleLine(true);
        nextLyricView.setEllipsize(TextUtils.TruncateAt.END);
        nextLyricView.setText("");
        addView(nextLyricView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Bottom row: transport controls
        LinearLayout controls = new LinearLayout(ctx);
        controls.setOrientation(HORIZONTAL);
        controls.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LayoutParams ctrlLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ctrlLp.topMargin = (int) (6 * dp);
        controls.addView(actionButton(ctx, "⏮", 0x881E293B, v -> listener.onPrev()));
        controls.addView(actionButton(ctx, "⏯", 0x881E293B, v -> listener.onPlayPause()));
        controls.addView(actionButton(ctx, "⏭", 0x881E293B, v -> listener.onNext()));
        controls.addView(actionButton(ctx, "⤢", 0xAA1E40AF, v -> listener.onExpand()));
        controls.addView(actionButton(ctx, "✕", 0xAA991B1B, v -> listener.onClose()));
        addView(controls, ctrlLp);

        // Vertical drag support on the top header/lyrics area
        View.OnTouchListener dragTouch = (v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastRawY = ev.getRawY();
                    dragging = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        int dy = Math.round(ev.getRawY() - lastRawY);
                        lastRawY = ev.getRawY();
                        if (dy != 0) {
                            listener.onDragDeltaY(dy);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    listener.onDragEnd();
                    return true;
                default:
                    return false;
            }
        };
        topRow.setOnTouchListener(dragTouch);
        curLyricView.setOnTouchListener(dragTouch);
        nextLyricView.setOnTouchListener(dragTouch);
    }

    public void setHeader(String title) {
        titleView.setText(title == null ? "" : title);
    }

    public void setBadge(String badge) {
        if (badge == null || badge.trim().isEmpty()) {
            badgeView.setText("");
            badgeView.setVisibility(GONE);
        } else {
            badgeView.setText(badge.trim());
            badgeView.setVisibility(VISIBLE);
        }
    }

    public void setLyrics(String current, String next) {
        curLyricView.setText(current == null || current.isEmpty() ? "♪" : current);
        nextLyricView.setText(next == null ? "" : next);
    }

    public void setLyric(String line) {
        setLyrics(line, "");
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
        b.setMinimumWidth((int) (36 * dp));
        b.setMinimumHeight((int) (32 * dp));
        b.setPadding((int) (8 * dp), (int) (2 * dp), (int) (8 * dp), (int) (2 * dp));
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
