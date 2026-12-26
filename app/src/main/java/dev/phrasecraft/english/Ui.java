package dev.phrasecraft.english;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class Ui {
    static final int PAPER = 0xFFF8F6F2;
    static final int INK = 0xFF241D2D;
    static final int MUTED = 0xFF62596A;
    static final int BRAND = 0xFF4D3877;
    static final int DARK = 0xFF2E2043;
    static final int LILAC = 0xFFEDE7F7;
    static final int LILAC_TEXT = 0xFFECE3F4;
    static final int GREEN = 0xFFD7F2C3;
    static final int GREEN_INK = 0xFF273F24;
    static final int BORDER = 0xFFE2DCE7;
    static final int WHITE = Color.WHITE;
    static final int ERROR = 0xFF862D34;
    static final int WARM = 0xFFF3EBDF;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity activity;

    Ui(Activity activity) {
        this.activity = activity;
    }

    int dp(float size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    void weight(LinearLayout row, View child, int left) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1f);
        params.setMarginStart(dp(left));
        row.addView(child, params);
    }

    void padding(View view, int horizontal, int vertical) {
        view.setPadding(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setLineSpacing(dp(2), 1f);
        return view;
    }

    TextView heading(String value, float size, int color) {
        TextView view = text(value, size, color, true);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        return view;
    }

    TextView display(String value, float size, int color) {
        TextView title = heading(value, size, color);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        title.setLineSpacing(dp(1), 1f);
        return title;
    }

    TextView status() {
        TextView status = text("", 15, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        return status;
    }

    void updateStatus(TextView view, String value, int color) {
        view.setText(value);
        view.setTextColor(color);
        view.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    LinearLayout card(int color) {
        LinearLayout card = column();
        card.setBackground(shape(color, 22, color == WHITE ? BORDER : color));
        padding(card, 18, 17);
        return card;
    }

    Button button(String value, int background, int foreground, Runnable action) {
        Button button = new Button(activity);
        button.setText(value);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        button.setTextColor(foreground);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(48));
        button.setMinHeight(dp(48));
        padding(button, 11, 9);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(foreground == WHITE ? 0x2AFFFFFF : 0x24523D72),
                shape(background, 14, background == WHITE ? BORDER : background),
                null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    EditText input(String hint, boolean uri) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setInputType(uri ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setSingleLine(uri);
        field.setMinHeight(dp(52));
        if (!uri) field.setMinLines(3);
        field.setGravity(Gravity.TOP | Gravity.START);
        padding(field, 12, 12);
        field.setBackground(shape(WHITE, 12, BORDER));
        return field;
    }

    void progress(LinearLayout parent, int value, int total, boolean dark, String description) {
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(total);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(dark ? GREEN : BRAND));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF675975 : LILAC));
        bar.setContentDescription(description);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(8));
        params.topMargin = dp(11);
        parent.addView(bar, params);
    }

    GradientDrawable shape(int color, float radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != color) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    GradientDrawable heroBackground() {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF2C203E, 0xFF4A356B});
        drawable.setCornerRadius(dp(25));
        return drawable;
    }

    View mark() {
        return new View(activity) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path tail = new android.graphics.Path();

            {
                tail.moveTo(14, 30);
                tail.lineTo(14, 39);
                tail.lineTo(22, 32);
                tail.close();
                setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float unit = getWidth() / 48f;
                canvas.save();
                canvas.scale(unit, unit);
                paint.setColor(DARK);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(0, 0, 48, 48, 14, 14, paint);
                paint.setColor(GREEN);
                canvas.drawRoundRect(10, 11, 38, 34, 6, 6, paint);
                canvas.drawPath(tail, paint);
                paint.setColor(DARK);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(2.3f);
                canvas.drawLine(16, 20, 32, 20, paint);
                canvas.drawLine(16, 26, 26, 26, paint);
                canvas.restore();
            }
        };
    }
}
