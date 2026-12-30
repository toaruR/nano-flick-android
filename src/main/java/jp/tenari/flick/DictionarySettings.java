package jp.tenari.flick;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DictionarySettings extends Activity {
    private UserDictionary dictionary;
    private Button register;
    private TextView count;
    private ListView entries;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        dictionary = new UserDictionary(this);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft() + dp(20),
                    insets.getSystemWindowInsetTop() + dp(12), insets.getSystemWindowInsetRight() + dp(20),
                    insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(content);

        Button back = new Button(this);
        back.setText("‹ 戻る");
        back.setOnClickListener(view -> finish());
        content.addView(back, -2, -2);
        TextView title = new TextView(this);
        title.setText("ユーザー辞書");
        title.setTextAppearance(android.R.style.TextAppearance_Material_Headline);
        title.setPadding(0, dp(12), 0, dp(16));
        content.addView(title);

        register = new Button(this);
        register.setText("語を登録");
        register.setOnClickListener(view -> edit(null));
        content.addView(register, -1, -2);
        TextView help = new TextView(this);
        help.setText("登録した語は読みが一致すると2番目の候補から並びます。一度選ぶと、次から優先して表示します。");
        help.setPadding(0, dp(12), 0, dp(16));
        content.addView(help);

        count = new TextView(this);
        count.setTextAppearance(android.R.style.TextAppearance_Material_Subhead);
        content.addView(count);
        entries = new ListView(this);
        entries.setOnItemClickListener((parent, row, position, id) -> edit(dictionary.words().get(position)));
        content.addView(entries, new LinearLayout.LayoutParams(-1, 0, 1));
        showWords();
    }

    private void showWords() {
        List<Map<String, String>> rows = new ArrayList<>();
        for (UserDictionary.Word word : dictionary.words()) {
            Map<String, String> row = new HashMap<>();
            row.put("text", word.text);
            row.put("reading", word.reading);
            rows.add(row);
        }
        count.setText("登録した語（" + rows.size() + "件）");
        register.setEnabled(rows.size() < UserDictionary.LIMIT);
        entries.setAdapter(new SimpleAdapter(this, rows, android.R.layout.simple_list_item_2,
                new String[]{"text", "reading"}, new int[]{android.R.id.text1, android.R.id.text2}));
    }

    private void edit(UserDictionary.Word previous) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText text = new EditText(this);
        text.setHint("語（例：田中 太郎）");
        text.setSingleLine();
        text.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        form.addView(text);
        EditText reading = new EditText(this);
        reading.setHint("読み（例：たなか）");
        reading.setSingleLine();
        reading.setPrivateImeOptions(UserDictionary.READING_FIELD);
        reading.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        form.addView(reading);
        TextView limits = new TextView(this);
        limits.setGravity(Gravity.START);
        limits.setText("読みはひらがなかカタカナで " + Learning.MAX_READING +
                " 文字まで。語は " + UserDictionary.MAX_TEXT + " 文字まで。");
        form.addView(limits);
        if (previous != null) {
            text.setText(previous.text);
            reading.setText(previous.reading);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(previous == null ? "語を登録" : "登録語を編集")
                .setView(scroll)
                .setNegativeButton("キャンセル", null)
                .setPositiveButton("保存", null);
        if (previous != null) builder.setNeutralButton("削除", null);
        AlertDialog dialog = builder.show();
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        TextWatcher validation = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                save.setEnabled(word(reading, text) != null);
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        text.addTextChangedListener(validation);
        reading.addTextChangedListener(validation);
        save.setEnabled(word(reading, text) != null);
        save.setOnClickListener(view -> {
            UserDictionary.Word word = word(reading, text);
            if (word == null || !dictionary.put(word, previous)) return;
            if (previous != null && !previous.equals(word)) Learning.get(this).forget(previous);
            showWords();
            dialog.dismiss();
        });
        if (previous != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
            new AlertDialog.Builder(this).setMessage("「" + previous.text + "」を削除しますか？")
                .setNegativeButton("キャンセル", null)
                .setPositiveButton("削除", (d, i) -> {
                    dictionary.remove(previous);
                    Learning.get(this).forget(previous);
                    showWords();
                    dialog.dismiss();
                }).show());
    }

    private static UserDictionary.Word word(EditText reading, EditText text) {
        return UserDictionary.Word.create(reading.getText().toString(), text.getText().toString());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
