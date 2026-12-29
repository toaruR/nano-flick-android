package jp.tenari.flick;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Setup extends Activity {
    private LinearLayout list;
    private SharedPreferences prefs;
    private static final int PICK_PICTURE=1;
    private static final ExecutorService PICTURE_IO=Executors.newSingleThreadExecutor();
    private LinearLayout pictureOptions;
    private Button pickPicture;
    private boolean savingPicture;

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
                height.setText("標準のキーの高さ  "+(value+44)+" dp");
                if (user) prefs.edit().putInt("height",value+44).apply();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        height.setText("標準のキーの高さ  44 dp");
        size.setProgress(prefs.getInt("height",60)-44);
        list.addView(size);
        title("盤面の背景画像",20);
        pickPicture=button("画像を選ぶ",() -> {
            Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(picker,PICK_PICTURE);
        });
        pictureOptions=new LinearLayout(this);
        pictureOptions.setOrientation(LinearLayout.VERTICAL);
        list.addView(pictureOptions);
        toggle("続きの予測","predict.continuation",true);
        button("学習を消す",() -> new AlertDialog.Builder(this)
            .setMessage("この端末で覚えた表記をすべて消しますか？")
            .setNegativeButton("キャンセル",null)
            .setPositiveButton("消す",(d,i) -> {
                Learning.get(this).clear();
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

    private Button button(String text,Runnable action) {
        Button b=new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
        return b;
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=PICK_PICTURE || result!=RESULT_OK || data==null || data.getData()==null) return;
        savingPicture=true;
        pickPicture.setEnabled(false);
        pictureOptions.setVisibility(View.GONE);
        PICTURE_IO.execute(() -> {
            boolean saved;
            try {
                BoardPicture.save(getApplicationContext(),data.getData());
                saved=true;
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                saved=false;
            }
            boolean success=saved;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                savingPicture=false;
                showPicture();
                if (!success) Toast.makeText(this,"画像を読み込めませんでした",Toast.LENGTH_SHORT).show();
            });
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (pictureOptions!=null && !savingPicture) showPicture();
    }

    private void showPicture() {
        pictureOptions.removeAllViews();
        Bitmap image=BoardPicture.load(this);
        pickPicture.setText(image==null ? "画像を選ぶ" : "画像を替える");
        pickPicture.setEnabled(true);
        pictureOptions.setVisibility(image==null ? View.GONE : View.VISIBLE);
        if (image==null) return;
        android.widget.FrameLayout sample=new android.widget.FrameLayout(this);
        sample.setBackground(new BoardPicture(image));
        TextView keys=new TextView(this);
        keys.setText("あ　か　さ");
        keys.setGravity(Gravity.CENTER);
        keys.setTextSize(22);
        keys.setTextColor(0xff152a40);
        sample.addView(keys,new FrameLayout.LayoutParams(-2,dp(44),Gravity.CENTER));
        pictureOptions.addView(sample,-1,dp(110));
        TextView label=new TextView(this);
        pictureOptions.addView(label);
        SeekBar opacity=new SeekBar(this);
        opacity.setMax(40);
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user) {
                int percent=value+50;
                label.setText("キーの濃さ "+percent+"%");
                keys.setBackgroundColor(Color.argb(percent*255/100,255,255,255));
                if (user) prefs.edit().putInt(BoardPicture.OPACITY,percent).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        opacity.setProgress(prefs.getInt(BoardPicture.OPACITY,BoardPicture.DEFAULT_OPACITY)-50);
        if (opacity.getProgress()==0) {
            label.setText("キーの濃さ 50%");
            keys.setBackgroundColor(0x7fffffff);
        }
        pictureOptions.addView(opacity);
        Button remove=new Button(this);
        remove.setText("画像を外す");
        remove.setOnClickListener(v -> { BoardPicture.remove(this); showPicture(); });
        pictureOptions.addView(remove);
    }

    private int dp(int value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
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
