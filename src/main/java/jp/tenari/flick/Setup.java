package jp.tenari.flick;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Setup extends Activity {
    private LinearLayout list, group;
    private SharedPreferences prefs;
    private static final int PICK_PICTURE=1;
    private static final ExecutorService PICTURE_IO=Executors.newSingleThreadExecutor();
    private Store store;
    private LinearLayout storeBox;
    private View demo;
    private LinearLayout pictureOptions;
    private TextView pictureNotice;
    private Button pickPicture, removePicture;
    private SeekBar standardKeyHeight;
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
        group=list;
        title("テナリフリック",30);
        showVersion();
        section("使い方");
        button("1　キーボードを有効にする",() ->
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("2　テナリフリックに切り替える",() ->
            getSystemService(InputMethodManager.class).showInputMethodPicker());
        section("ためし打ち");
        EditText test=new EditText(this);
        test.setHint("ここに入力");
        test.setMinLines(2);
        test.setSaveEnabled(false);
        group.addView(test);
        button("文字を消す",() -> test.setText(""));
        group=list;
        button("ユーザー辞書",() -> startActivity(new Intent(this,DictionarySettings.class)));
        store=new Store(this,() -> { renderStore(); if (!savingPicture) showPicture(); });
        if (Store.ENABLED) {
            section("盤面の調整");
            // storeBox は状態が変わるたびに作り直すので、動画は外に置いて再生を続ける
            demo=Store.demo(this);
            if (demo!=null) group.addView(demo,-1,-2);
            storeBox=new LinearLayout(this);
            storeBox.setOrientation(LinearLayout.VERTICAL);
            group.addView(storeBox,-1,-2);
            renderStore();
        }
        section("盤面の背景画像");
        pictureNotice=new TextView(this);
        pictureNotice.setText("画像の変更はロック中です。上の「盤面の調整」から体験または購入できます。");
        pictureNotice.setVisibility(View.GONE);
        group.addView(pictureNotice);
        pickPicture=button("画像を選ぶ",() -> {
            if (!Store.canAdjust(this)) return;
            Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(picker,PICK_PICTURE);
        });
        pictureOptions=new LinearLayout(this);
        pictureOptions.setOrientation(LinearLayout.VERTICAL);
        group.addView(pictureOptions,0);
        removePicture=button("画像を外す",() -> { BoardPicture.remove(this); showPicture(); });
        removePicture.setVisibility(View.GONE);
        section("キーボードの設定");
        toggle("キーを押したときの音","sound",false);
        toggle("キーを押したときの振動","vibration",true);
        toggle("続きの予測","predict.continuation",true);
        toggle("英字をQWERTY配列にする","qwerty",false);
        TextView height=title("",16);
        standardKeyHeight=new SeekBar(this);
        standardKeyHeight.setMax(36);
        standardKeyHeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int value,boolean user) {
                height.setText("標準のキーの高さ  "+(value+44)+" dp");
                if (user && Store.canAdjust(Setup.this)) prefs.edit().putInt("height",value+44).apply();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        height.setText("標準のキーの高さ  44 dp");
        standardKeyHeight.setProgress(prefs.getInt("height",60)-44);
        group.addView(standardKeyHeight);

        button("学習を消す",() -> new AlertDialog.Builder(this)
            .setMessage("この端末で覚えた表記をすべて消しますか？")
            .setNegativeButton("キャンセル",null)
            .setPositiveButton("消す",(d,i) -> {
                Learning.get(this).clear();
                Toast.makeText(this,"学習を消しました",Toast.LENGTH_SHORT).show();
            }).show());
        button("辞書とライセンス",this::licenses);
        if (Store.ENABLED) {
            section("サポート");
            button("プライバシーポリシー",() -> openPage("https://denkasi.com/tenari-flick/android/privacy.html"));
            button("サポートページ",() -> openPage("https://denkasi.com/tenari-flick/android/"));
        }
    }

    private void openPage(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this,"ページを開けるアプリが見つかりません",Toast.LENGTH_SHORT).show();
        }
    }

    private void showVersion() {
        try {
            PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
            long code=Build.VERSION.SDK_INT>=28 ? info.getLongVersionCode() : info.versionCode;
            String version="バージョン "+info.versionName+"（ビルド "+code+"）";
            try {
                String id=ApkBuildId.from(getApplicationInfo().sourceDir,getApplicationInfo().splitSourceDirs);
                version+="\nAPK ID: "+id;
            } catch (IOException ignored) {
                // APK の情報が読めない場合も、パッケージのバージョンは表示する。
            }
            title(version,14);
        } catch (PackageManager.NameNotFoundException ignored) {
        }
    }

    private void section(String name) {
        group=list;
        title(name,18);
        group=new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(12),dp(8),dp(12),dp(8));
        GradientDrawable card=new GradientDrawable();
        card.setColor(getColor(R.color.settings_card));
        card.setCornerRadius(dp(16));
        group.setBackground(card);
        list.addView(group,-1,-2);
    }

    private TextView title(String text,int size) {
        TextView t=new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setPadding(0,dp(12),0,dp(8));
        group.addView(t);
        return t;
    }

    private Button button(String text,Runnable action) {
        Button b=new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        group.addView(b);
        return b;
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=PICK_PICTURE || result!=RESULT_OK || data==null || data.getData()==null) return;
        savingPicture=true;
        pickPicture.setEnabled(false);
        pictureOptions.setVisibility(View.GONE);
        removePicture.setVisibility(View.GONE);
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
        if (store!=null) {
            store.start();
            renderStore();
        }
        if (pictureOptions!=null && !savingPicture) showPicture();
    }

    @Override protected void onDestroy() {
        if (store!=null) store.stop();
        super.onDestroy();
    }

    private void renderStore() {
        if (storeBox==null || store==null) return;
        storeBox.removeAllViews();
        LinearLayout saved=group;
        group=storeBox;
        Entitlement.State state=store.state();
        if (standardKeyHeight!=null) standardKeyHeight.setEnabled(state.canAdjust());
        if (demo!=null) demo.setVisibility(state.kind==Entitlement.Kind.NOT_STARTED || state.kind==Entitlement.Kind.EXPIRED
                ? View.VISIBLE : View.GONE);
        TextView note=new TextView(this);
        note.setPadding(0,dp(4),0,dp(8));
        switch (state.kind) {
            case NOT_STARTED:
                note.setText("7 日間無料で試せます。体験が終わると、盤面の調整（形・高さ・位置・キーごとの調整）、背景画像の追加・差し替え、キーの濃さの変更ができなくなります。自動で課金されることはありません。入力・変換や、作った盤面と画像は引き続き使えます。");
                break;
            case TRIAL:
                note.setText("無料体験中（あと "+store.daysLeft()+" 日）。期限が切れても自動課金されず、作った盤面はそのまま使えます。");
                break;
            case EXPIRED:
                note.setText("無料体験が終了しました。作った盤面と画像はそのまま使えます。新しく調整するには買い切りを購入してください。");
                break;
            case PURCHASED:
                note.setText("購入済みです。盤面の調整と背景画像の変更をすべて利用できます。");
                break;
        }
        storeBox.addView(note);
        if (state.kind==Entitlement.Kind.NOT_STARTED) {
            button("7日間無料で試す",store::startTrial).setEnabled(!store.busy());
        }
        if (state.kind!=Entitlement.Kind.PURCHASED) {
            String price=store.priceText();
            String purchaseLabel=price.isEmpty() ? "買い切りを購入" : "買い切りを購入（"+price+"）";
            button(purchaseLabel,store::buy).setEnabled(!store.busy());
            button("購入を復元",store::restore).setEnabled(!store.busy());
        }
        String message=store.statusMessage();
        if (message!=null && !message.isEmpty()) {
            TextView status=new TextView(this);
            status.setText(message);
            status.setPadding(0,dp(8),0,0);
            storeBox.addView(status);
        }
        group=saved;
    }

    private void showPicture() {
        pictureOptions.removeAllViews();
        boolean canAdjust=Store.canAdjust(this);
        Bitmap image=BoardPicture.load(this);
        pictureNotice.setVisibility(Store.ENABLED && !canAdjust ? View.VISIBLE : View.GONE);
        pickPicture.setText(image==null ? "画像を選ぶ" : "画像を替える");
        pickPicture.setEnabled(canAdjust && !savingPicture);
        pictureOptions.setVisibility(image==null ? View.GONE : View.VISIBLE);
        removePicture.setVisibility(image==null ? View.GONE : View.VISIBLE);
        removePicture.setEnabled(!savingPicture);
        if (image==null) return;
        KeyboardTheme theme=KeyboardTheme.of(this);
        LinearLayout sample=new LinearLayout(this);
        sample.setOrientation(LinearLayout.VERTICAL);
        sample.setPadding(dp(2),dp(2),dp(2),dp(2));
        sample.setBackground(new BoardPicture(image,theme.pictureVeil));
        java.util.List<TextView> previewKeys=new java.util.ArrayList<>();
        java.util.List<Integer> previewKinds=new java.util.ArrayList<>();
        for (String[] row : new String[][]{{"数英","あ","か","さ","⌫"},{"読み","た","な","は","空白"}}) {
            LinearLayout keyRow=new LinearLayout(this);
            sample.addView(keyRow,-1,dp(47));
            for (int i=0;i<row.length;i++) {
                String key=row[i];
                TextView tile=new TextView(this);
                tile.setText(key);
                tile.setGravity(Gravity.CENTER);
                tile.setTextSize(key.length()>1 ? 13 : 20);
                tile.setTextColor(theme.ink);
                LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(0,-1,1);
                bounds.setMargins(dp(2),dp(2),dp(2),dp(2));
                keyRow.addView(tile,bounds);
                previewKeys.add(tile);
                previewKinds.add(i==0 || i==row.length-1 ? KeyboardTheme.KEY_FUNC : KeyboardTheme.KEY_CHAR);
            }
        }
        pictureOptions.addView(sample,-1,-2);
        TextView label=new TextView(this);
        pictureOptions.addView(label);
        SeekBar opacity=new SeekBar(this);
        opacity.setMax(40);
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user) {
                int percent=value+50;
                label.setText("キーの濃さ "+percent+"%");
                for (int i=0;i<previewKeys.size();i++) {
                    previewKeys.get(i).setBackgroundColor(theme.keyFill(previewKinds.get(i),false,false,percent));
                }
                if (user) prefs.edit().putInt(BoardPicture.OPACITY,percent).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        opacity.setProgress(prefs.getInt(BoardPicture.OPACITY,BoardPicture.DEFAULT_OPACITY)-50);
        opacity.setEnabled(canAdjust);
        if (opacity.getProgress()==0) {
            label.setText("キーの濃さ 50%");
            for (int i=0;i<previewKeys.size();i++) {
                previewKeys.get(i).setBackgroundColor(theme.keyFill(previewKinds.get(i),false,false,50));
            }
        }
        pictureOptions.addView(opacity);
    }

    private int dp(int value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
    }

    private void toggle(String text,String key,boolean initial) {
        Switch box=new Switch(this);
        box.setText(text);
        box.setChecked(prefs.getBoolean(key,initial));
        box.setOnCheckedChangeListener((v,on) -> prefs.edit().putBoolean(key,on).apply());
        box.setMinHeight(dp(48));
        group.addView(box);
    }

    private void licenses() {
        StringBuilder text=new StringBuilder("mitsume-engine / mitsume-v1-nano (Apache-2.0)\n\n");
        List<String> files=new ArrayList<>(Arrays.asList("LICENSE","dictionaries.txt","unicode.txt","mozc.txt","emojibase.txt","apache-2.0.txt","ggml.txt","rust-crates.txt","sudachidict.txt","mozc-dictionary.txt","mozc-single-kanji.txt"));
        if (Store.ENABLED) files.add(2,"play-libraries.txt");
        for (String file:files) {
            try (BufferedReader r=new BufferedReader(new InputStreamReader(getAssets().open(file)))) {
                String line;
                while ((line=r.readLine())!=null) text.append(line).append('\n');
            } catch (IOException e) { text.append(e.getMessage()); }
        }
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("辞書とライセンス")
                .setMessage(text).setPositiveButton("閉じる",null);
        try {
            PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
            long code=Build.VERSION.SDK_INT>=28 ? info.getLongVersionCode() : info.versionCode;
            String url="https://github.com/toaruR/nano-flick/releases/tag/dictionary-data-v"+info.versionName+"-"+code;
            dialog.setNeutralButton("加工辞書を入手",(d,i) -> openPage(url));
        } catch (PackageManager.NameNotFoundException ignored) {}
        TextView message=dialog.show().findViewById(android.R.id.message);
        if (message!=null) android.text.util.Linkify.addLinks(message,android.text.util.Linkify.WEB_URLS);
    }
}
