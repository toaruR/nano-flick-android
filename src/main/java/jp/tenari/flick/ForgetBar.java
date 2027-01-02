package jp.tenari.flick;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** 学習した候補を長押ししたときに、候補の帯の代わりに出す。消してよいか尋ねる。 */
final class ForgetBar extends LinearLayout {
    private final TextView question;
    private final TextView cancelButton;
    private final TextView forgetButton;
    private KeyboardTheme theme;

    ForgetBar(Context context, Runnable onForget, Runnable onCancel) {
        super(context);
        theme = KeyboardTheme.of(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setVisibility(GONE);
        float density = getResources().getDisplayMetrics().density;
        int padLeft = Math.round(10 * density), padRight = Math.round(4 * density);
        setPadding(padLeft, 0, padRight, 0);

        question = new TextView(context);
        question.setGravity(Gravity.CENTER_VERTICAL);
        question.setTextColor(theme.ink);
        question.setSingleLine(true);
        question.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        question.setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        LayoutParams questionLayout = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        questionLayout.rightMargin = Math.round(6 * density);
        addView(question, questionLayout);

        cancelButton = action(context, "やめる", theme.ink, theme.chip, density, onCancel);
        forgetButton = action(context, "消す", theme.danger, theme.chip, density, onForget);
        addView(cancelButton, buttonLayout(density));
        addView(forgetButton, buttonLayout(density));
    }

    void setTheme(KeyboardTheme theme) {
        this.theme = theme;
        question.setTextColor(theme.ink);
        recolor(cancelButton, theme.ink, theme.chip);
        recolor(forgetButton, theme.danger, theme.chip);
    }

    private static void recolor(TextView button, int textColor, int bgColor) {
        button.setTextColor(textColor);
        ((GradientDrawable) button.getBackground()).setColor(bgColor);
    }

    private static TextView action(Context context, String label, int color, int bgColor, float density, Runnable run) {
        TextView button = new TextView(context);
        button.setText(label);
        button.setTextColor(color);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setClickable(true);
        button.setFocusable(true);
        int pad = Math.round(12 * density);
        button.setPadding(pad, 0, pad, 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(bgColor);
        background.setCornerRadius(6 * density);
        button.setBackground(background);
        button.setOnClickListener(v -> run.run());
        return button;
    }

    private static LayoutParams buttonLayout(float density) {
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Math.round(34 * density));
        int margin = Math.round(3 * density);
        lp.leftMargin = margin;
        lp.rightMargin = margin;
        return lp;
    }

    static String questionText(List<String> words) {
        StringBuilder sb = new StringBuilder();
        for (String word : words) sb.append('「').append(word).append('」');
        sb.append("を学習から消しますか？");
        return sb.toString();
    }

    void show(List<String> words) {
        String text = questionText(words);
        question.setText(text);
        setContentDescription(text);
    }
}
