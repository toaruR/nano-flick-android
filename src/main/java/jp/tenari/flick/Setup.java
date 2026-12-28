package jp.tenari.flick;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;

public class Setup extends Activity {
    private LinearLayout list;
    private SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("settings",0);
        ScrollView scroll=new ScrollView(this);
        list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int gap=(int)(20*getResources().getDisplayMetrics().density);
        list.setPadding(gap,gap,gap,gap);
        scroll.addView(list);
        scroll.setOnApplyWindowInsetsListener((v,insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        title("テナリフリック",26);
        title("Android 版  0.2  •  盤面変形と端末内AI変換",14);
        button("1　キーボードを有効にする",() ->
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("2　テナリフリックに切り替える",() ->
            getSystemService(InputMethodManager.class).showInputMethodPicker());
        EditText test=new EditText(this);
        test.setHint("ここで試し打ち");
        test.setMinLines(2);
        test.setSaveEnabled(false);
        list.addView(test);
        title("「あ」を左・上・右・下にはらうと「い・う・え・お」。候補をタップすると表記を覚えます。",15);
        title("キーボードの設定",20);
        toggle("キーの音","sound",false);
        toggle("振動","vibration",true);
        TextView height=title("",16);
        SeekBar size=new SeekBar(this);
        size.setMax(36);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int value,boolean user) {
                height.setText("キーの高さ  "+(value+44)+" dp");
                if (user) prefs.edit().putInt("height",value+44).apply();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        height.setText("キーの高さ  44 dp");
        size.setProgress(prefs.getInt("height",60)-44);
        list.addView(size);
        button("学習を消す",() -> new AlertDialog.Builder(this)
            .setMessage("この端末で覚えた表記をすべて消しますか？")
            .setNegativeButton("キャンセル",null)
            .setPositiveButton("消す",(d,i) -> {
                getSharedPreferences("learned",0).edit().clear().apply();
                Toast.makeText(this,"学習を消しました",Toast.LENGTH_SHORT).show();
            }).show());
        button("辞書とライセンス",this::licenses);
    }

    private TextView title(String text,int size) {
        TextView t=new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(0xff152a40);
        t.setPadding(0,18,0,18);
        list.addView(t);
        return t;
    }

    private void button(String text,Runnable action) {
        Button b=new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    private void toggle(String text,String key,boolean initial) {
        CheckBox box=new CheckBox(this);
        box.setText(text);
        box.setChecked(prefs.getBoolean(key,initial));
        box.setOnCheckedChangeListener((v,on) -> prefs.edit().putBoolean(key,on).apply());
        list.addView(box);
    }

    private void licenses() {
        StringBuilder text=new StringBuilder("mitsume-engine / mitsume-v1-nano (Apache-2.0)\nAndroid 版では辞書を読み別に再編し、候補を追加しています。\n");
        for (String file:new String[]{"LICENSE","dictionaries.txt","unicode.txt","mozc.txt","emojibase.txt","apache-2.0.txt","ggml.txt","rust-crates.txt","sudachidict.txt","mozc-dictionary.txt","mozc-single-kanji.txt"}) {
            try (BufferedReader r=new BufferedReader(new InputStreamReader(getAssets().open(file)))) {
                String line;
                while ((line=r.readLine())!=null) text.append(line).append('\n');
            } catch (IOException e) { text.append(e.getMessage()); }
        }
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("閉じる",null).show();
    }
}
