package jp.tenari.flick;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.util.*;

public class Keyboard extends InputMethodService {
    private Engine engine;
    private Board grid;
    private Nano nano;
    private String context="", status="AI準備中";
    private SharedPreferences prefs, memory;
    private LinearLayout board, strip;
    private HorizontalScrollView scroll;
    private EraseBar eraseBar;
    /** ⌫ を滑らせて選んでいる、消す文字。選んでいなければ null。 */
    private String erasing;
    private final Map<Integer,TextView> keys = new HashMap<>();
    private List<String> choices = Collections.emptyList();
    private int mode, selected, shift, boundary;
    private long lastShift;
    private boolean privateField, password, editing;
    private String word = "";
    private static final int INK = 0xff152a40, BLUE = 0xff145997;

    @Override public void onCreate() {
        super.onCreate();
        nano=new Nano(getApplicationContext(),ok -> {
            status=ok ? "AI" : "辞書のみ";
            if (!active() && board!=null && !grid.shaping) refresh();
        });
        prefs = getSharedPreferences("settings",0);
        memory = getSharedPreferences("learned",0);
        try (AssetFileDescriptor fd = getAssets().openFd("words.dict");
             FileInputStream input = fd.createInputStream()) {
            engine = new Engine(input.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    fd.getStartOffset(), fd.getLength()));
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private InputConnection ic() { return getCurrentInputConnection(); }
    private boolean active() { return engine.reading.length() > 0; }
    private void reset() {
        stopErase();
        nano.cancel();
        context="";
        engine.clear();
        editing = false;
        boundary = selected = 0;
        choices = Collections.emptyList();
        word = "";
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info,restarting);
        if (restarting && active() && ic()!=null) ic().finishComposingText();
        reset();
        shift = 0;
        int type = info.inputType & InputType.TYPE_MASK_CLASS;
        int variant = info.inputType & InputType.TYPE_MASK_VARIATION;
        password = type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            || type == InputType.TYPE_CLASS_TEXT && (variant == 128 || variant == 144 || variant == 224);
        privateField = password || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)!=0;
        mode = type == 2 || type == 3 || type == 4 ? 2 :
            password || variant == 32 || variant == 16 || variant == 208 ? 1 : 0;
    }

    @Override public void onFinishInput() {
        if (ic()!=null && active()) ic().finishComposingText();
        reset();
        super.onFinishInput();
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int start, int end) {
        super.onUpdateSelection(os,oe,ns,ne,start,end);
        if (active() && (ns != end || ne != end)) {
            reset();
            if (ic()!=null) ic().finishComposingText();
            refresh();
        }
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public View onCreateInputView() {
        board = new LinearLayout(this);
        board.setOrientation(LinearLayout.VERTICAL);
        board.setBackgroundColor(0xffd9e2ed);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            board.setOnApplyWindowInsetsListener((v,insets) -> {
                int bottom=insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                v.setPadding(0,0,0,Math.max(dp(24),bottom));
                return insets;
            });
            board.setPadding(0,0,0,dp(24));
        }
        scroll = new HorizontalScrollView(this);
        strip = new LinearLayout(this);
        scroll.addView(strip);
        board.addView(scroll,-1,dp(46));
        eraseBar=new EraseBar(this);
        board.addView(eraseBar,-1,dp(46));
        grid=new Board(this);
        board.addView(grid,-1,dp(240));
        keys.clear();
        for (int r=0;r<4;r++) {
            addKey(12+r);
            for (int c=0;c<3;c++) addKey(r*3+c);
            if (r==2) { addKey(18); addKey(19); }
            else addKey(r==3 ? 20 : 16+r);
        }
        refresh();
        return board;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting);
        int height = Math.min(dp(prefs.getInt("height",60)), getResources().getDisplayMetrics().heightPixels / 6);
        grid.reload();
        grid.getLayoutParams().height=4*height;
        board.requestLayout();
        refresh();
    }

    private TextView tile(int color, int size) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(size);
        t.setTextColor(color==BLUE ? -1 : INK);
        t.setSingleLine();
        t.setClickable(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(8));
        t.setBackground(shape);
        return t;
    }

    private void addKey(int id) {
        int color=id==20 ? BLUE : id<12 ? -1 : 0xffc2d2e4;
        TextView key=tile(color,16);
        keys.put(id,key);
        grid.add(key,color);
        key.setOnClickListener(v -> press(id,0));
        key.setOnTouchListener(new View.OnTouchListener() {
            float x,y;
            boolean repeated,sliding;
            final Runnable repeat = new Runnable() {
                public void run() {
                    if (!key.isPressed() || !key.isAttachedToWindow()) return;
                    repeated = true;
                    press(id,0);
                    key.postDelayed(this,75);
                }
            };
            @Override public boolean onTouch(View v,MotionEvent event) {
                int dir = Engine.direction(event.getX()-x,event.getY()-y,dp(16));
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=event.getX(); y=event.getY(); repeated=sliding=false;
                        key.setPressed(true);
                        key.setAlpha(.6f);
                        if (prefs.getBoolean("sound",false)) getSystemService(android.media.AudioManager.class)
                                .playSoundEffect(android.media.AudioManager.FX_KEYPRESS_STANDARD);
                        if (prefs.getBoolean("vibration",true)) key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (id==16 || id==18 || id==19) key.postDelayed(repeat,400);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (id==16) {
                            float density=getResources().getDisplayMetrics().density;
                            int count=Engine.eraseCount(x/density,event.getX()/density);
                            if (!sliding && !repeated && count>0 && ic()!=null) {
                                sliding=true;
                                key.removeCallbacks(repeat);
                                erasing="";
                                scroll.setVisibility(View.GONE);
                                eraseBar.setVisibility(View.VISIBLE);
                            }
                            // 欄が変わって取り消されたら、指を離すまで何もしない
                            if (sliding && erasing!=null) {
                                chooseErase(count);
                                grid.showErase(key,x,event.getX());
                            }
                        } else if (id<12 && !Engine.KEYS[mode][id].isEmpty()) {
                            String set = Engine.KEYS[mode][id];
                            key.setText(dir<set.length() ? set.substring(dir,dir+1) : label(id));
                        } else if (mode==0 && id<12) {
                            key.setText(dir==0 ? label(id) : dir==1 ? "゛" : dir==3 ? "゜" : "");
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_UP:
                        key.removeCallbacks(repeat);
                        key.setPressed(false);
                        key.setAlpha(1);
                        if (sliding) {
                            String text=erasing;
                            stopErase();
                            if (text!=null && event.getActionMasked()==MotionEvent.ACTION_UP) erase(text);
                        } else if (!repeated && event.getActionMasked()==MotionEvent.ACTION_UP) {
                            if (dir==0) key.performClick();
                            else press(id,dir);
                        }
                        key.setText(label(id));
                }
                return true;
            }
        });
        key.setSoundEffectsEnabled(false);
    }

    /** ⌫ を滑らせて消せる文。未確定の間は、カーソルより前の読み。 */
    private String erasable() {
        if (active()) return engine.reading.substring(0,engine.cursor);
        CharSequence before=ic()==null ? null : ic().getTextBeforeCursor(500,0);
        return before==null ? "" : before.toString();
    }

    private void chooseErase(int count) {
        String text=erasable();
        int at=Engine.eraseStart(text,count);
        erasing=text.substring(at);
        String kept=text.substring(Math.max(0,at-60),at);
        // パスワードを帯に映さない
        if (password) eraseBar.show(kept.replaceAll("(?s).","•"),erasing.replaceAll("(?s).","•"));
        else eraseBar.show(kept,erasing);
    }

    private void stopErase() {
        if (erasing==null) return;
        erasing=null;
        eraseBar.setVisibility(View.GONE);
        scroll.setVisibility(View.VISIBLE);
        grid.showErase(null,0,0);
    }

    /** 選んだ文字をまとめて消す。選んでいる間に欄が変わり、末尾が違っていたら何もしない。 */
    private void erase(String text) {
        if (ic()==null || text.isEmpty() || !erasable().endsWith(text)) return;
        if (active()) {
            for (int i=0;i<text.length();i++) engine.delete();
            compose();
        } else ic().deleteSurroundingText(text.length(),0);
    }

    private String label(int id) {
        if (id<12) {
            String set = Engine.KEYS[mode][id];
            if (set.isEmpty()) return mode==0 ? "小゛゜" : shift==2 ? "固定" : "a/A";
            if (mode==1) return shift==0 ? set : set.toUpperCase(Locale.ROOT);
            return id==11 || id==9 ? set.substring(0,4) : set.substring(0,1);
        }
        String[] side = {mode==2?"あいう":"☆123",mode==1?"あいう":"ABC","☺",
            active()?"読み":"^_^","⌫",active()?"変換":"空白","←","→",active()?"確定":"改行"};
        return side[id-12];
    }

    private void chip(String text,boolean primary,Runnable action) {
        TextView t=tile(primary ? BLUE : 0xffeef4fb,17);
        t.setText(text);
        t.setPadding(dp(12),0,dp(12),0);
        t.setOnClickListener(v -> { if (ic()!=null) action.run(); });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(40));
        lp.setMargins(dp(2),dp(3),dp(2),dp(3));
        strip.addView(t,lp);
    }

    private void refresh() {
        if (board==null) return;
        keys.forEach((id,key) -> key.setText(label(id)));
        strip.removeAllViews();
        scroll.scrollTo(0,0);
        if (!active()) {
            if (grid.shaping) {
                chip("保存",true,() -> { grid.save(); refresh(); });
                chip("取消",false,() -> { grid.reload(); refresh(); });
                chip(grid.individual?"盤面へ":"キー別",false,() -> { grid.toggleMode(); refresh(); });
                if (grid.individual) {
                    chip("−",false,() -> grid.resize(-.1f));
                    chip("＋",false,() -> grid.resize(.1f));
                }
                chip("初期形状",false,grid::resetShape);
                return;
            }
            chip("変形",false,() -> { grid.shaping=true; grid.invalidate(); refresh(); });
            chip("🌐",false,() -> getSystemService(InputMethodManager.class).showInputMethodPicker());
            chip("⚙  "+(privateField ? "辞書" : status),false,() -> startActivity(new Intent(this,Setup.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        } else if (editing) {
            for (int i=0;i<=engine.reading.length();i++) {
                int pos=i;
                chip(i==engine.reading.length()?"末":engine.reading.substring(i,i+1),
                    i==engine.cursor,() -> {engine.cursor=pos; refresh();});
            }
        } else {
            int first=selected;
            for (int j=0;j<Math.min(choices.size(),100);j++) {
                int index=(first+j)%choices.size();
                chip(choices.get(index),j==0,() -> { selected=index; commit(true); });
            }
            if (!privateField) {
                int count=0;
                for (String key:memory.getAll().keySet()) {
                    if (key.length()>word.length() && key.startsWith(word)) {
                        String prediction=memory.getString(key,key);
                        chip("↗ "+prediction,false,() -> {ic().commitText(prediction,1);reset();refresh();});
                        if (++count==8) break;
                    }
                }
            }
        }
    }

    private void symbols(String type,int page) {
        List<String> items=engine.lookup(type);
        strip.removeAllViews();
        scroll.scrollTo(0,0);
        chip("戻る",true,this::refresh);
        if (page>0) chip("前",false,() -> symbols(type,page-1));
        if ((page+1)*40<items.size()) chip("次",false,() -> symbols(type,page+1));
        for (int i=page*40;i<Math.min(items.size(),page*40+40);i++) {
            String s=items.get(i);
            chip(s,false,() -> ic().commitText(s,1));
        }
    }

    @Override public void onDestroy() {
        nano.destroy();
        board=null;
        super.onDestroy();
    }

    private void convert() {
        nano.cancel();
        Map<String,?> learned=privateField ? Collections.emptyMap() : memory.getAll();
        choices=engine.candidates(word,learned);
        display();
        if (privateField || editing || word.length()>80) return;
        nano.request(context,word,results -> {
            if (ic()==null || !active() || selected!=0 || editing) return;
            choices=Engine.merge(word,learned,results,choices);
            display();
            refresh();
        });
    }

    private void compose() {
        boundary=0;
        selected=0;
        word=engine.reading.toString();
        if (!active()) {
            ic().commitText("",1);
            reset();
        } else {
            convert();
        }
        refresh();
    }

    private void display() {
        ic().setComposingText(editing ? engine.reading.toString() :
            choices.get(selected)+engine.reading.substring(word.length()),1);
    }

    private void commit(boolean learn) {
        if (!active()) return;
        String value=editing ? engine.reading.toString() : choices.get(selected);
        if (learn && !privateField && word.length()<=24) {
            SharedPreferences.Editor change=memory.edit();
            Map<String,?> old=memory.getAll();
            if (old.size()>=500 && !old.containsKey(word)) change.remove(old.keySet().iterator().next());
            change.putString(word,value).apply();
        }
        String rest=engine.reading.substring(word.length());
        String preceding=context+value;
        ic().commitText(value,1);
        reset();
        if (!rest.isEmpty()) {
            if (!privateField) context=preceding.substring(Math.max(0,preceding.length()-96));
            for (char c:rest.toCharArray()) engine.insert(c);
            compose();
        } else refresh();
    }

    private void finishAll() {
        if (!active()) return;
        ic().finishComposingText();
        reset();
        refresh();
    }

    private void move(int delta) {
        if (!active()) {
            sendDownUpKeyEvents(delta<0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        } else if (editing) {
            engine.cursor=Math.max(0,Math.min(engine.reading.length(),engine.cursor+delta));
            refresh();
        } else {
            int len=engine.reading.length();
            boundary=Math.min(len,Math.max(1,(boundary==0 ? len : boundary)+delta));
            word=engine.reading.substring(0,boundary);
            selected=0;
            convert();
            refresh();
        }
    }

    private void press(int id,int dir) {
        if (ic()==null || grid.shaping) return;
        if (id<12) {
            String set=Engine.KEYS[mode][id];
            if (set.isEmpty()) {
                if (mode==0) {
                    if (!active() || dir==2 || dir==4) return;
                    String before=engine.reading.toString();
                    if (dir==0) engine.modify(); else engine.mark(dir==3);
                    if (!before.equals(engine.reading.toString())) compose();
                } else {
                    long now=SystemClock.uptimeMillis();
                    shift=shift==0 ? 1 : shift==1 && now-lastShift<=300 ? 2 : 0;
                    lastShift=now;
                    refresh();
                }
                return;
            }
            if (dir>=set.length()) return;
            char c=set.charAt(dir);
            if (mode==0 && !password && ((c>='ぁ' && c<='ゖ') || c=='ー')) {
                if (!active() && !privateField) {
                    CharSequence before=ic().getTextBeforeCursor(96,0);
                    context=before==null ? "" : before.toString();
                }
                engine.insert(c);
                compose();
            } else {
                finishAll();
                ic().commitText(String.valueOf(shift==0 ? c : Character.toUpperCase(c)),1);
                if (shift==1) { shift=0; refresh(); }
            }
            return;
        }
        switch (id) {
            case 12: case 13:
                finishAll();
                int target=id==12 ? 2 : 1;
                mode=mode==target ? 0 : target;
                shift=0;
                refresh();
                break;
            case 14: finishAll(); symbols("#emoji",0); break;
            case 15:
                if (!active()) symbols("#faces",0);
                else { editing=true; compose(); }
                break;
            case 16:
                if (active()) { engine.delete(); compose(); }
                else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                break;
            case 17:
                if (editing) { editing=false; engine.cursor=engine.reading.length(); compose(); }
                else if (active()) { nano.cancel(); selected=(selected+1)%choices.size(); display(); refresh(); }
                else if (dir==1 || dir==3) move(dir==1 ? -1 : 1);
                else ic().commitText(" ",1);
                break;
            case 18: case 19: move(id==18 ? -1 : 1); break;
            case 20:
                if (active()) commit(editing || selected!=0 || boundary!=0);
                else if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
                break;
        }
    }
}
