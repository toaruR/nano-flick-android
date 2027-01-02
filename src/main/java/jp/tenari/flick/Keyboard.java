package jp.tenari.flick;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.InputType;
import android.text.style.BackgroundColorSpan;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.util.*;

public class Keyboard extends InputMethodService {
    private Engine engine;
    private Board grid;
    private QwertyBoard qwertyBoard;
    private FlickGuideView flickGuide;
    private final android.graphics.RectF guideKeyBounds = new android.graphics.RectF();
    private Nano nano;
    private String context="";
    private String surroundingBefore="";
    private String surroundingAfter="";
    private int surroundingBoostCount;
    private SharedPreferences prefs;
    private Learning learning;
    private UserDictionary userDictionary;
    private LinearLayout board, toolbar, strip, actions, panel;
    private View closeButton, inputSwitcher;
    private View navigationDecor;
    private int systemBackId, systemSwitcherId;
    private int navInsetBottom, systemNavHeight;
    private final ViewTreeObserver.OnPreDrawListener navigationVisibility=this::syncNavigationButtons;
    private LinearLayout adjustActions, adjustTools;
    private static final int ADJUST_ROW_HEIGHT=48;
    private SymbolPicker symbolPicker;
    private LinearLayout heightControl;
    private SeekBar heightSlider;
    private TextView heightValue,undoButton;
    private boolean changingHeight,heightTracking;
    private ScrollView candidateScroll;
    private LinearLayout candidateGrid;
    private HorizontalScrollView scroll;
    private EraseBar eraseBar;
    /** ⌫ を滑らせて選んでいる、消す文字。選んでいなければ null。 */
    private String erasing;
    /** 滑らせ始めたときの erasable() と、その末尾のうち入力欄から消してある長さ。 */
    private String eraseText="";
    private int erased;
    /** 選んだ範囲を、離す前から入力欄に映す。 */
    private boolean eraseLive;
    private long eraseEnd;
    private ForgetBar forgetBar;
    /** 長押しして、学習から消すか尋ねている候補。 */
    private LearnedCandidate forgetting;
    private final Map<Integer,TextView> keys = new HashMap<>();
    private List<String> choices = Collections.emptyList();
    private List<String> rawChoices = Collections.emptyList();
    private List<String> clauseOptions = Collections.emptyList();
    private Map<String,Learning.Word> readingCorrections = Collections.emptyMap();
    private List<Learning.Word> clauseCorrections = Collections.emptyList();
    private static final int PAGE_SIZE=100;
    private int mode, selected, shift, page;
    private boolean qwertyNumber, qwertyNumberShift;
    private boolean expanded, allLoaded, clauseBusy, nativeClauses;
    private boolean choiceMade;
    private boolean symbolsOpen;
    private final List<Integer> clauseLengths=new ArrayList<>();
    private final List<String> clauseTexts=new ArrayList<>();
    private final Map<Integer,String> chosenClauses=new HashMap<>();
    private final Map<Integer,String> correctedClauseReadings=new HashMap<>();
    private final ArrayDeque<ClauseAction> clauseActions=new ArrayDeque<>();
    private int clauseIndex=-1;
    private int composingStart=-1;
    private boolean textField;
    private long lastShift;
    private boolean adjustLocked;
    private long resetConfirmUntil;
    private boolean privateField, password, readingField, editing;
    private String word = "";
    private KeyboardTheme theme = KeyboardTheme.LIGHT;
    private BoardPicture boardPicture;

    private static final class ClauseAction {
        final int delta;
        final boolean focus;

        ClauseAction(int delta,boolean focus) {
            this.delta=delta;
            this.focus=focus;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("settings",0);
        learning = Learning.get(this);
        userDictionary = new UserDictionary(this);
        try {
            AssetFileDescriptor fd = getAssets().openFd("words.mmap");
            FileInputStream input = fd.createInputStream();
            try {
                engine = new Engine(BlockDictionary.open(input.getChannel(), fd.getStartOffset(), fd.getLength(), input));
            } catch (IOException | RuntimeException e) {
                try { input.close(); } catch (IOException ignored) {}
                throw e;
            }
        } catch (IOException e) { throw new IllegalStateException(e); }
        File modelDir = new File(getApplicationContext().getNoBackupFilesDir(), Nano.MODEL_DIR);
        engine.tryAttachReadingIndex(new File(modelDir, "lexicon.dict"), new File(modelDir, ReadingIndex.FILE_NAME));
        nano = new Nano(getApplicationContext(), lexicon -> {
            if (!engine.hasReadingIndex()) {
                engine.buildAndAttachReadingIndex(lexicon, new File(lexicon.getParentFile(), ReadingIndex.FILE_NAME));
            }
        });
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private InputConnection ic() { return getCurrentInputConnection(); }
    private boolean active() { return engine.reading.length() > 0; }
    private void reset() {
        hideFlickGuide();
        stopErase();
        forgetting=null;
        leaveClauses();
        context="";
        surroundingBefore="";
        surroundingAfter="";
        surroundingBoostCount=0;
        engine.clear();
        editing = false;
        composingStart=-1;
        selected = page = 0;
        expanded = allLoaded = false;
        choiceMade=false;
        symbolsOpen=false;
        adjustLocked=false;
        resetConfirmUntil=0;
        choices = Collections.emptyList();
        rawChoices = Collections.emptyList();
        readingCorrections = Collections.emptyMap();
        clauseCorrections = Collections.emptyList();
        word = "";
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info,restarting);
        if (restarting && active() && ic()!=null) ic().finishComposingText();
        reset();
        if (!restarting) learning.breakChain();
        shift = 0;
        qwertyNumber = false;
        qwertyNumberShift = false;
        int type = info.inputType & InputType.TYPE_MASK_CLASS;
        textField = type == InputType.TYPE_CLASS_TEXT;
        int variant = info.inputType & InputType.TYPE_MASK_VARIATION;
        password = type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            || type == InputType.TYPE_CLASS_TEXT && (variant == 128 || variant == 144 || variant == 224);
        privateField = password || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)!=0;
        readingField = getPackageName().equals(info.packageName) &&
                UserDictionary.READING_FIELD.equals(info.privateImeOptions);
        userDictionary = new UserDictionary(this);
        mode = type == 2 || type == 3 || type == 4 ? 2 :
            password || variant == 32 || variant == 16 || variant == 208 ? 1 : 0;
    }

    @Override public void onFinishInput() {
        endErase(false);
        if (ic()!=null && active()) ic().finishComposingText();
        reset();
        learning.breakChain();
        super.onFinishInput();
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int start, int end) {
        super.onUpdateSelection(os,oe,ns,ne,start,end);
        if (erasing!=null && eraseLive) {
            // 知らせは遅れて届くので、今の欄を見て決める
            if (ns==ne && eraseIntact()) {
                if (active() && start>=0) composingStart=start;
                return;
            }
            stopErase();
        } else if (active() && start<0 && ns==ne && SystemClock.uptimeMillis()-eraseEnd<500) {
            // すべて消した形で見せていたときの知らせが、戻したあとに届いた
            CharSequence before=ic()==null ? null : ic().getTextBeforeCursor(500,0);
            if (before!=null && before.toString().endsWith(shownBeforeCaret())) return;
        }
        if (active()) {
            if (ns==ne && start>=0 && (ns==end || editing && ns>=start && ns<=end)) {
                composingStart=start;
            } else {
                reset();
                learning.breakChain();
                if (ic()!=null) ic().finishComposingText();
                refresh();
            }
        } else if (!active() && !privateField && (os!=ns || oe!=ne)) {
            if (ns!=ne) learning.breakChain();
            else learning.checkCursor(beforeCursor());
            if (!symbolsOpen) refresh();
        }
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public View onCreateInputView() {
        theme = KeyboardTheme.of(this);
        boardPicture = null;
        FrameLayout root = new FrameLayout(this);
        board = new LinearLayout(this) {
            // 背景は残し、キーと候補だけをガイドの形にくり抜く
            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                int saved=canvas.save();
                if (flickGuide!=null) flickGuide.clipOutTiles(canvas);
                super.dispatchDraw(canvas);
                canvas.restoreToCount(saved);
            }
        };
        board.setOrientation(LinearLayout.VERTICAL);
        board.setBackgroundColor(theme.boardBg);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v,insets) -> {
                navInsetBottom=insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                updateBottomPadding();
                return insets;
            });
            updateBottomPadding();
        }
        toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        board.addView(toolbar,-1,dp(46));
        scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(strip);
        toolbar.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        actions=new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(actions,-2,-1);
        adjustActions=new LinearLayout(this);
        adjustActions.setGravity(Gravity.CENTER_VERTICAL);
        board.addView(adjustActions,-1,dp(ADJUST_ROW_HEIGHT));
        adjustTools=new LinearLayout(this);
        adjustTools.setGravity(Gravity.CENTER_VERTICAL);
        board.addView(adjustTools,-1,dp(ADJUST_ROW_HEIGHT));
        heightControl=new LinearLayout(this);
        heightControl.setGravity(Gravity.CENTER_VERTICAL);
        heightValue=new TextView(this);
        heightValue.setTextColor(theme.ink);
        heightValue.setPadding(dp(8),0,0,0);
        heightControl.addView(heightValue,dp(92),-2);
        heightSlider=new SeekBar(this);
        heightSlider.setMax(85);
        heightSlider.setContentDescription("キーボードの高さ");
        applySliderTheme();
        heightSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user) {
                if (user) {
                    if (!heightTracking) grid.beginChange();
                    grid.heightPercent=value+70;
                    updateHeight();
                    if (!heightTracking) grid.endChange(false);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                heightTracking=true;
                grid.beginChange();
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                heightTracking=false;
                grid.endChange(false);
            }
        });
        heightControl.addView(heightSlider,new LinearLayout.LayoutParams(0,-1,1));
        board.addView(heightControl,-1,dp(42));
        eraseBar=new EraseBar(this);
        board.addView(eraseBar,-1,dp(46));
        forgetBar=new ForgetBar(this,this::confirmForget,this::stopForgetting);
        board.addView(forgetBar,-1,dp(46));
        grid=new Board(this);
        board.addView(grid,-1,dp(240));
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        board.addView(panel,-1,dp(240));
        symbolPicker=new SymbolPicker(this,this::insertSymbol,() -> {
            mode=shift=0;
            qwertyNumber=qwertyNumberShift=false;
            refresh();
        });
        board.addView(symbolPicker,-1,dp(240));
        candidateScroll=new ScrollView(this);
        candidateGrid=new LinearLayout(this);
        candidateGrid.setOrientation(LinearLayout.VERTICAL);
        candidateGrid.setPadding(dp(2),dp(2),dp(2),0);
        candidateScroll.addView(candidateGrid);
        panel.addView(candidateScroll,new LinearLayout.LayoutParams(-1,0,1));
        // 画面の回転で作り直されたとき、前の盤面に付いたままの QWERTY を使い回さない
        qwertyBoard=null;
        keys.clear();
        for (int r=0;r<4;r++) {
            addKey(12+r);
            for (int c=0;c<3;c++) addKey(r*3+c);
            if (r==2) { addKey(18); addKey(19); }
            else addKey(r==3 ? 20 : 16+r);
        }
        refresh();
        root.addView(board,new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        flickGuide=new FlickGuideView(this,board);
        root.addView(flickGuide,new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting);
        syncTheme(KeyboardTheme.isDark(getResources().getConfiguration()));
        grid.reload();
        changingHeight=false;
        heightTracking=false;
        updateHeight();
        android.graphics.Bitmap image=BoardPicture.load(this);
        boardPicture=image==null ? null : new BoardPicture(image,theme.pictureVeil);
        board.setBackground(boardPicture==null ? new android.graphics.drawable.ColorDrawable(theme.boardBg) : boardPicture);
        applyBarScrims(boardPicture!=null);
        grid.pictureOpacity=image==null ? 0 : prefs.getInt(BoardPicture.OPACITY,BoardPicture.DEFAULT_OPACITY);
        grid.invalidate();
        if (qwertyBoard!=null) {
            qwertyBoard.pictureOpacity=grid.pictureOpacity;
            qwertyBoard.invalidate();
        }
        applyWindowNavigationBar();
        refresh();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        hideFlickGuide();
        forgetting=null;
        if (board!=null) {
            closeSymbols();
            boardPicture=null;
            board.setBackgroundColor(theme.boardBg);
            applyBarScrims(false);
            grid.pictureOpacity=0;
            if (qwertyBoard!=null) qwertyBoard.pictureOpacity=0;
        }
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        syncTheme(KeyboardTheme.isDark(newConfig));
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        applyWindowNavigationBar();
        if (navigationDecor!=null || getWindow()==null || getWindow().getWindow()==null) return;
        navigationDecor=getWindow().getWindow().getDecorView();
        // Android has no public per-button visibility callback for the system bar.
        // When the framework renders it in this window, inspect its views directly.
        systemBackId=getResources().getIdentifier("input_method_nav_back","id","android");
        systemSwitcherId=getResources().getIdentifier("input_method_nav_ime_switcher","id","android");
        navigationDecor.getViewTreeObserver().addOnPreDrawListener(navigationVisibility);
    }

    private void syncTheme(boolean dark) {
        KeyboardTheme next=KeyboardTheme.of(dark);
        if (theme==next) {
            applyWindowNavigationBar();
            return;
        }
        theme=next;
        if (board==null) return;
        applyThemeToViews();
    }

    private void applyThemeToViews() {
        if (grid!=null) grid.setTheme(theme);
        if (qwertyBoard!=null) qwertyBoard.setTheme(theme);
        if (flickGuide!=null) flickGuide.setTheme(theme);
        if (symbolPicker!=null) symbolPicker.setTheme(theme);
        if (eraseBar!=null) eraseBar.setTheme(theme);
        if (forgetBar!=null) forgetBar.setTheme(theme);
        keys.forEach((id,key) -> key.setTextColor(id==20 ? theme.accentText : theme.ink));
        if (heightValue!=null) heightValue.setTextColor(theme.ink);
        applySliderTheme();
        if (boardPicture!=null) boardPicture.setVeilColor(theme.pictureVeil);
        else board.setBackgroundColor(theme.boardBg);
        applyBarScrims(boardPicture!=null);
        applyWindowNavigationBar();
        if (active() && clauseIndex>=0 && ic()!=null) display();
        if (!symbolsOpen) refresh();
    }

    private void applySliderTheme() {
        if (heightSlider==null) return;
        ColorStateList accent=ColorStateList.valueOf(theme.accentIcon);
        heightSlider.setProgressTintList(accent);
        heightSlider.setThumbTintList(accent);
        heightSlider.setProgressBackgroundTintList(ColorStateList.valueOf(theme.inkSecondary));
    }

    private void applyBarScrims(boolean hasPicture) {
        int color=hasPicture ? theme.barScrimOnPicture : 0x00000000;
        if (toolbar!=null) toolbar.setBackgroundColor(color);
        if (adjustActions!=null) adjustActions.setBackgroundColor(color);
        if (adjustTools!=null) adjustTools.setBackgroundColor(color);
        if (heightControl!=null) heightControl.setBackgroundColor(color);
        if (eraseBar!=null) eraseBar.setBackgroundColor(color);
        if (forgetBar!=null) forgetBar.setBackgroundColor(color);
    }

    @SuppressWarnings("deprecation")
    private void applyWindowNavigationBar() {
        if (getWindow()==null || getWindow().getWindow()==null) return;
        Window window=getWindow().getWindow();
        if (Build.VERSION.SDK_INT < 35) window.setNavigationBarColor(theme.boardBg);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller=window.getInsetsController();
            if (controller!=null) {
                controller.setSystemBarsAppearance(
                        theme.dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else if (Build.VERSION.SDK_INT >= 27) {
            View decor=window.getDecorView();
            int flags=decor.getSystemUiVisibility();
            if (theme.dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(flags);
        }
    }

    @Override public void onWindowHidden() {
        hideFlickGuide();
        stopWatchingNavigation();
        super.onWindowHidden();
    }

    private void stopWatchingNavigation() {
        if (navigationDecor==null) return;
        ViewTreeObserver observer=navigationDecor.getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnPreDrawListener(navigationVisibility);
        navigationDecor=null;
    }

    private boolean updateBottomPadding() {
        if (board==null || android.os.Build.VERSION.SDK_INT < 35) return false;
        int bottom=Math.max(Math.max(dp(24),navInsetBottom),systemNavHeight);
        if (board.getPaddingBottom()==bottom) return false;
        board.setPadding(0,0,0,bottom);
        return true;
    }

    private int systemNavButtonHeight(int systemId) {
        if (systemId==0 || navigationDecor==null) return 0;
        View systemButton=navigationDecor.findViewById(systemId);
        if (systemButton==null || !systemButton.isShown() ||
                systemButton.getWidth()<=0 || systemButton.getHeight()<=0 || systemButton.getAlpha()<=0)
            return 0;
        int decorHeight=navigationDecor.getHeight();
        int[] loc=new int[2];
        systemButton.getLocationInWindow(loc);
        int fromBottom=decorHeight>0 && loc[1]>0 && loc[1]<decorHeight
                ? decorHeight-loc[1] : systemButton.getHeight();
        return Math.min(dp(96),Math.max(systemButton.getHeight(),fromBottom));
    }

    private boolean syncNavigationButtons() {
        boolean changed=syncNavigationButton(closeButton,systemBackId);
        changed|=syncNavigationButton(inputSwitcher,systemSwitcherId);
        int navHeight=Math.max(systemNavButtonHeight(systemBackId),systemNavButtonHeight(systemSwitcherId));
        if (navHeight!=systemNavHeight) {
            systemNavHeight=navHeight;
            changed|=updateBottomPadding();
        }
        return !changed;
    }

    private boolean syncNavigationButton(View toolbarButton,int systemId) {
        if (toolbarButton==null || navigationDecor==null) return false;
        View systemButton=systemId==0 ? null : navigationDecor.findViewById(systemId);
        boolean visible=systemButton!=null && systemButton.isShown() &&
                systemButton.getWidth()>0 && systemButton.getHeight()>0 && systemButton.getAlpha()>0;
        int visibility=visible ? View.GONE : View.VISIBLE;
        if (toolbarButton.getVisibility()==visibility) return false;
        toolbarButton.setVisibility(visibility);
        return true;
    }

    private void updateHeight() {
        int row=dp(prefs.getInt("height",60));
        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        int maxHeight=screenHeight*2/3;
        if (grid.shaping) {
            int controls=dp(ADJUST_ROW_HEIGHT*2+(changingHeight ? 42 : 0))+board.getPaddingBottom();
            maxHeight=Math.min(maxHeight,Math.max(dp(72),screenHeight-controls-dp(48)));
        }
        int height=Math.min(4*row*grid.heightPercent/100,maxHeight);
        grid.getLayoutParams().height=height;
        if (qwertyBoard!=null) qwertyBoard.getLayoutParams().height=height;
        panel.getLayoutParams().height=height;
        symbolPicker.getLayoutParams().height=height;
        heightValue.setText("高さ "+grid.heightPercent+"%");
        board.requestLayout();
    }

    private void dragHeight(TextView button) {
        button.setOnTouchListener(new View.OnTouchListener() {
            private float startY;
            private int startHeight;
            private boolean dragging;

            @Override public boolean onTouch(View view,MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startY=event.getRawY();
                        startHeight=grid.heightPercent;
                        dragging=false;
                        grid.beginChange();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float delta=startY-event.getRawY();
                        if (dragging || Math.abs(delta)>dp(8)) {
                            dragging=true;
                            int base=4*dp(prefs.getInt("height",60));
                            grid.heightPercent=Math.max(70,Math.min(155,startHeight+Math.round(100*delta/base)));
                            heightSlider.setProgress(grid.heightPercent-70);
                            updateHeight();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        grid.endChange(false);
                        if (!dragging) view.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        grid.endChange(true);
                        heightSlider.setProgress(grid.heightPercent-70);
                        updateHeight();
                        return true;
                    default: return false;
                }
            }
        });
    }

    private void dragBoard(TextView button) {
        button.setOnTouchListener(new View.OnTouchListener() {
            private float startX,startY;
            private boolean moving;

            @Override public boolean onTouch(View view,MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        startX=event.getRawX();
                        startY=event.getRawY();
                        moving=false;
                        grid.beginMove();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float x=event.getRawX()-startX, y=event.getRawY()-startY;
                        moving=moving || Math.hypot(x,y)>dp(6);
                        if (moving) grid.moveFromStart(x,y);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        grid.endChange(event.getActionMasked()==MotionEvent.ACTION_CANCEL);
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                    default: return false;
                }
            }
        });
    }

    private void updateUndo() {
        if (undoButton==null) return;
        undoButton.setEnabled(grid.canUndo());
        undoButton.setAlpha(grid.canUndo() ? 1 : .4f);
    }

    private TextView tile(int color, int textColor, int size) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(size);
        t.setTextColor(textColor);
        t.setSingleLine();
        t.setClickable(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(8));
        t.setBackground(shape);
        return t;
    }

    private void addKey(int id) {
        int kind=id==20 ? KeyboardTheme.KEY_COMMIT : id<12 ? KeyboardTheme.KEY_CHAR : KeyboardTheme.KEY_FUNC;
        TextView key=tile(theme.keyColor(kind),theme.keyTextColor(kind),16);
        keys.put(id,key);
        if (id==12) key.setContentDescription("数字・英字・かなを切り替える");
        if (id==13) key.setContentDescription("読みを直す");
        if (id==14) key.setContentDescription("絵文字");
        if (id==15) key.setContentDescription("顔文字");
        grid.add(key,kind,id);
        key.setOnClickListener(v -> press(id,0,grid.touchNeighbor));
        key.setOnTouchListener(new View.OnTouchListener() {
            float x,y;
            boolean repeated,sliding;
            int cursorSteps;
            final Runnable repeat = new Runnable() {
                public void run() {
                    if (!key.isPressed() || !key.isAttachedToWindow()) return;
                    repeated = true;
                    press(id,0);
                    key.postDelayed(this,75);
                }
            };
            private void slideCursor(float distance) {
                int steps=(int)(distance/dp(24));
                if (steps==cursorSteps) return;
                int delta=steps-cursorSteps;
                cursorSteps=steps;
                sliding=true;
                if (id==13) editReading(delta);
                else move(delta,true);
            }

            @Override public boolean onTouch(View v,MotionEvent event) {
                int dir = Engine.direction(event.getX()-x,event.getY()-y,dp(16));
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=event.getX(); y=event.getY(); repeated=sliding=false;
                        cursorSteps=0;
                        stopForgetting();
                        key.setPressed(true);
                        key.setAlpha(.6f);
                        feedback(key);
                        showFlickGuide(id,key);
                        if (id==16 || id==18 || id==19) key.postDelayed(repeat,400);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (flickGuide!=null && flickGuide.isShowing()) flickGuide.updateDirection(dir);
                        if (id==16) {
                            float density=getResources().getDisplayMetrics().density;
                            int count=Engine.eraseCount(x/density,event.getX()/density);
                            if (!sliding && !repeated && count>0 && ic()!=null) {
                                sliding=true;
                                key.removeCallbacks(repeat);
                                startErase();
                            }
                            // 欄が変わって取り消されたら、指を離すまで何もしない
                            if (sliding && erasing!=null) {
                                chooseErase(count);
                                if (erasing!=null) grid.showErase(key,x,event.getX());
                            }
                        } else if ((id==13 || id==17) && (dir==1 || dir==3 || sliding)) {
                            slideCursor(event.getX()-x);
                        } else if (id==12) {
                            int target=layoutTarget(dir);
                            key.setText(dir==0 ? label(id) : target==mode ? "" : layoutName(target));
                        } else if (id<12 && !Engine.KEYS[mode][id].isEmpty()) {
                            String set = Engine.KEYS[mode][id];
                            if (dir<set.length()) {
                                String preview=set.substring(dir,dir+1);
                                if (mode==1 && shift!=0) preview=preview.toUpperCase(Locale.ROOT);
                                key.setText(preview);
                            } else {
                                key.setText("");
                            }
                        } else if (mode==0 && id<12) {
                            key.setText(dir==0 ? label(id) : dir==1 ? "゛" : dir==3 ? "゜" : "");
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_UP:
                        hideFlickGuide();
                        key.removeCallbacks(repeat);
                        key.setPressed(false);
                        key.setAlpha(1);
                        if (id==13 && event.getActionMasked()==MotionEvent.ACTION_UP &&
                                (sliding || dir==1 || dir==3)) slideCursor(event.getX()-x);
                        if (sliding && id==16) {
                            endErase(event.getActionMasked()==MotionEvent.ACTION_UP);
                        } else if (!sliding && !repeated && event.getActionMasked()==MotionEvent.ACTION_UP) {
                            if (dir==0) key.performClick();
                            else press(id,dir,grid.touchNeighbor);
                        }
                        key.setText(label(id));
                }
                return true;
            }
        });
        key.setSoundEffectsEnabled(false);
    }

    private void showFlickGuide(int id,View key) {
        if (flickGuide==null || grid==null || grid.shaping) return;
        String[] guideLabels=FlickGuide.labels(mode,id,shift);
        if (guideLabels==null) {
            flickGuide.hide();
            return;
        }
        grid.keyBounds(key,guideKeyBounds);
        float anchorX=grid.getLeft()+guideKeyBounds.centerX();
        float anchorY=grid.getTop()+guideKeyBounds.centerY();
        flickGuide.show(guideLabels,0,anchorX,anchorY,
                guideKeyBounds.width(),guideKeyBounds.height(),grid.getBottom(),grid.pictureOpacity);
    }

    private void hideFlickGuide() {
        if (flickGuide!=null) flickGuide.hide();
    }

    private void feedback(View view) {
        if (prefs.getBoolean("sound",false)) getSystemService(android.media.AudioManager.class)
                .playSoundEffect(android.media.AudioManager.FX_KEYPRESS_STANDARD);
        if (prefs.getBoolean("vibration",true)) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void attachHold(TextView item,LearnedCandidate learned) {
        if (learned==null) return;
        item.setHapticFeedbackEnabled(false);
        item.setOnLongClickListener(v -> {
            startForgetting(v,learned);
            return true;
        });
    }

    private void startForgetting(View view,LearnedCandidate learned) {
        if (ic()==null || learned==null) return;
        feedback(view);
        forgetting=learned;
        refresh();
    }

    private void stopForgetting() {
        if (forgetting==null) return;
        forgetting=null;
        refresh();
    }

    private LearnedCandidate learnedForChoice(int index) {
        if (privateField || !active() || editing || clauseBusy || index<0 || index>=choices.size()) return null;
        String text=choices.get(index);
        if (clauseIndex>=0) {
            Learning.Word correction=readingCorrections.get(text);
            return learning.learnedClause(correction==null ? word : correction.reading,text);
        }
        Learning.Word readingCorrection=readingCorrections.get(text);
        if (readingCorrection!=null) return learning.learnedWord(text,readingCorrection);
        String first=rawChoices.isEmpty() ? "" : rawChoices.get(0);
        return learning.learnedConversion(word,text,first);
    }

    private boolean isCandidateVisible(LearnedCandidate candidate) {
        if (privateField) return false;
        if (candidate.continuation) {
            if (active() || !continuationEnabled()) return false;
            for (Learning.Word next:learning.continuations()) {
                if (next.text.equals(candidate.text)) return true;
            }
            return false;
        }
        if (!active() || editing || clauseBusy) return false;
        if (choices.contains(candidate.text)) return true;
        if (clauseIndex>=0 || page!=0) return false;
        if (!choices.isEmpty()) {
            for (Learning.Word p:userDictionary.predictions(word,choices.get(0),choices)) {
                if (p.text.equals(candidate.text)) return true;
            }
            for (Learning.Word p:learning.predictions(word,choices.get(0),context)) {
                if (p.text.equals(candidate.text)) return true;
            }
        }
        return false;
    }

    private void confirmForget() {
        LearnedCandidate target=forgetting;
        if (target==null) return;
        forgetting=null;
        if (target.continuation) {
            if (!active() && !privateField && continuationEnabled() &&
                    learning.learnedContinuation(target.text)!=null) {
                learning.forgetContinuation(target.text);
            }
            refresh();
            return;
        }
        learning.forget(target.entries);
        clauseCorrections.removeIf(word -> target.entries.stream().anyMatch(entry -> entry.sameEntry(word.origin())));
        if (!active() || editing || clauseBusy) {
            refresh();
            return;
        }
        if (clauseIndex>=0) {
            refreshCurrentClause(target.text);
        } else {
            selected=0;
            choiceMade=false;
            page=0;
            nano.cancel();
            clauseCorrections=Collections.emptyList();
            setConversionChoices();
            if (!privateField) requestClauseCorrections();
            display();
            refresh();
        }
    }

    private void refreshCurrentClause(String forgottenText) {
        if (clauseIndex<0 || clauseIndex>=clauseTexts.size()) return;
        LinkedHashSet<String> fallback=new LinkedHashSet<>();
        fallback.addAll(clauseOptions);
        fallback.addAll(dictionary(word));
        if (clauseTexts.get(clauseIndex).equals(forgottenText)) {
            String original=chosenClauses.remove(clauseIndex);
            correctedClauseReadings.remove(clauseIndex);
            if (original!=null && !original.equals(forgottenText)) {
                clauseTexts.set(clauseIndex,original);
            } else if (!fallback.isEmpty()) {
                clauseTexts.set(clauseIndex,fallback.iterator().next());
            }
        }
        LinkedHashSet<String> available=new LinkedHashSet<>();
        available.add(clauseTexts.get(clauseIndex));
        available.addAll(fallback);
        choices=boostSurrounding(word,new ArrayList<>(available));
        addClauseCorrections();
        selected=Math.max(0,choices.indexOf(clauseTexts.get(clauseIndex)));
        page=selected/PAGE_SIZE;
        display();
        refresh();
    }

    /** ⌫ を滑らせて消せる文。未確定の間は、カーソルより前の読み。 */
    private String erasable() {
        if (active()) return engine.reading.substring(0,engine.cursor);
        CharSequence before=ic()==null ? null : ic().getTextBeforeCursor(500,0);
        return before==null ? "" : before.toString();
    }

    private void startErase() {
        eraseText=erasable();
        erasing="";
        erased=0;
        // 範囲を選択していると、入れ直した文字で選択した分が消える。離すまで欄に触らない
        CharSequence chosen=active() ? null : ic().getSelectedText(0);
        eraseLive=chosen==null || chosen.length()==0;
        toolbar.setVisibility(View.GONE);
        eraseBar.setVisibility(View.VISIBLE);
    }

    /** 消す文字数を選び直し、入力欄の文にも映す。欄が変わっていたら取り消す。 */
    private void chooseErase(int count) {
        int at=Engine.eraseStart(eraseText,count);
        if (eraseLive && !showErase(eraseText.length()-at)) {
            stopErase();
            refresh();
            return;
        }
        erasing=eraseText.substring(at);
        String kept=eraseText.substring(Math.max(0,at-60),at);
        // パスワードを帯に映さない
        if (password) eraseBar.show(kept.replaceAll("(?s).","•"),erasing.replaceAll("(?s).","•"));
        else eraseBar.show(kept,erasing);
    }

    /** 末尾の length 文字を消したように見せる。減らしたら、消した分を入れ直す。未確定の間は、変換する前のかなで見せる。 */
    private boolean showErase(int length) {
        if (length==erased) return true;
        InputConnection connection=ic();
        // 送信などで欄が変わったあとに入れ直すと、送った文が戻ってしまう
        if (connection==null || !eraseIntact()) return false;
        int old=erased, end=eraseText.length();
        if (!active()) {
            erased=length;
            return length>old ? connection.deleteSurroundingText(length-old,0) :
                    connection.commitText(eraseText.substring(end-old,end-length),1);
        }
        erased=length;
        if (length==0) {
            display();
            return true;
        }
        String head=eraseText.substring(0,end-length), tail=engine.reading.substring(engine.cursor);
        connection.beginBatchEdit();
        try {
            if (!connection.setComposingText(head+tail,1)) return false;
            if (!tail.isEmpty() && composingStart>=0)
                connection.setSelection(composingStart+head.length(),composingStart+head.length());
        } finally {
            connection.endBatchEdit();
        }
        return true;
    }

    /** カーソルより前が、自分で書いたとおりになっている。 */
    private boolean eraseIntact() {
        String expected=erased>0 ? eraseText.substring(0,eraseText.length()-erased) : active() ? shownBeforeCaret() : eraseText;
        CharSequence before=ic()==null ? null : ic().getTextBeforeCursor(Math.max(500,expected.length()),0);
        if (before==null || !before.toString().endsWith(expected)) return false;
        // 消す指示が効かない欄で入れ直すと、文字が増える
        return active() || erased==0 || !before.toString().equals(eraseText);
    }

    /** 未確定のうち、カーソルより前に見せている分。 */
    private String shownBeforeCaret() {
        if (clauseIndex>=0) return String.join("",clauseTexts);
        if (editing) return engine.reading.substring(0,engine.cursor);
        return selected<choices.size() ? choices.get(selected) : "";
    }

    private void stopErase() {
        if (erasing==null) return;
        erasing=null;
        erased=0;
        eraseEnd=SystemClock.uptimeMillis();
        eraseBar.setVisibility(View.GONE);
        toolbar.setVisibility(View.VISIBLE);
        grid.showErase(null,0,0);
        if (qwertyBoard!=null) qwertyBoard.showErase(null,0,0);
    }

    /** ⌫ を離した。commit が false なら、元の文に戻す。選んでいる間に欄が変わり、末尾が違っていたら何もしない。 */
    private void endErase(boolean commit) {
        if (erasing==null) return;
        String text=erasing;
        if (!commit || text.isEmpty()) {
            if (eraseLive) showErase(0);
            stopErase();
            refresh();
            return;
        }
        boolean intact=eraseIntact();
        stopErase();
        if (!intact) {
            refresh();
        } else if (active()) {
            for (int i=0;i<text.length();i++) engine.delete();
            compose();
        } else {
            undoLearning(eraseText.substring(Math.max(0,eraseText.length()-96)),text.length());
            if (!eraseLive) ic().deleteSurroundingText(text.length(),0);
            refresh();
        }
    }

    private String label(int id) {
        if (id<12) {
            String set = Engine.KEYS[mode][id];
            if (set.isEmpty()) return mode==0 ? "小゛゜" : shift==2 ? "固定" : "a/A";
            if (mode==1) return shift==0 ? set : set.toUpperCase(Locale.ROOT);
            return id==11 || id==9 ? set.substring(0,4) : set.substring(0,1);
        }
        String[] side = {mode==0 ? "数英" : layoutName(layoutTarget(0)),
            "読み","☺","^_^","⌫",active()?"変換":"空白","←","→",active()?"確定":"改行"};
        return side[id-12];
    }

    private int layoutTarget(int direction) {
        return FlickGuide.layoutTarget(mode,direction);
    }

    private static String layoutName(int layout) {
        return FlickGuide.layoutName(layout);
    }

    private void chip(String text,boolean primary,Runnable action) {
        addChip(strip,text,primary ? theme.accent : theme.chip,primary ? theme.accentText : theme.ink,17,-2,action);
    }

    private TextView addChip(LinearLayout row,String text,int color,int textColor,int size,int width,Runnable action) {
        TextView button=tile(color,textColor,size);
        button.setText(text);
        if (width==-2) button.setPadding(dp(12),0,dp(12),0);
        button.setOnClickListener(v -> { if (ic()!=null) action.run(); });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width,dp(34));
        lp.setMargins(dp(2),0,dp(2),0);
        row.addView(button,lp);
        return button;
    }

    private TextView adjustChip(LinearLayout row,String text,boolean primary,Runnable action) {
        TextView button=addChip(row,text,primary ? theme.accent : theme.chip,primary ? theme.accentText : theme.ink,16,0,action);
        LinearLayout.LayoutParams layout=(LinearLayout.LayoutParams)button.getLayoutParams();
        layout.weight=1;
        layout.height=dp(44);
        button.setLayoutParams(layout);
        button.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return button;
    }

    private void closeKeyboard() {
        finishAll();
        requestHideSelf(0);
    }

    private void idleBar() {
        if (adjustLocked) {
            if (Store.canAdjust(this)) {
                adjustLocked=false;
                resetConfirmUntil=0;
            } else {
                TextView notice=new TextView(this);
                notice.setText("調整はロック中（アプリで確認）");
                notice.setTextColor(theme.ink);
                notice.setTextSize(12);
                notice.setGravity(Gravity.CENTER_VERTICAL);
                notice.setPadding(dp(8),0,dp(4),0);
                strip.addView(notice,-2,dp(34));
                boolean confirming=SystemClock.uptimeMillis()<resetConfirmUntil;
                addChip(actions,confirming ? "もう一度押す" : "標準に戻す",
                        confirming ? theme.accent : theme.chip,
                        confirming ? theme.accentText : theme.ink,13,-2,() -> {
                    long now=SystemClock.uptimeMillis();
                    if (now<resetConfirmUntil) {
                        grid.resetAllAndSave();
                        adjustLocked=false;
                        resetConfirmUntil=0;
                        updateHeight();
                    } else {
                        resetConfirmUntil=now+3000;
                    }
                    refresh();
                });
                addChip(actions,"閉じる",theme.chip,theme.ink,13,-2,() -> {
                    adjustLocked=false;
                    resetConfirmUntil=0;
                    refresh();
                });
                return;
            }
        }
        List<Learning.Word> next=privateField || !continuationEnabled() ? Collections.emptyList() : learning.continuations();
        if (!next.isEmpty()) {
            for (Learning.Word prediction:next) {
                TextView item=candidate(prediction.text,false,false);
                item.setOnClickListener(v -> acceptPrediction(prediction));
                attachHold(item,LearnedCandidate.continuation(prediction.text));
                addStripCandidate(item);
            }
            idleActions();
            return;
        }
        if (!isQwertyActive()) {
            LinearLayout slots=new LinearLayout(this);
            GradientDrawable pill=new GradientDrawable();
            pill.setColor(theme.slotTrack);
            pill.setCornerRadius(dp(18));
            slots.setBackground(pill);
            strip.addView(slots,-2,dp(34));
            for (int i=0;i<Board.SLOT_COUNT;i++) {
                int slot=i;
                boolean current=grid.slot()==slot;
                TextView button=addChip(slots,String.valueOf(slot+1),
                        current ? theme.slotActive : theme.slotTrack,
                        current ? theme.ink : theme.inkSecondary,14,dp(30),
                        () -> { grid.selectSlot(slot); updateHeight(); refresh(); });
                button.setContentDescription("盤面 "+(slot+1));
                button.setSelected(current);
            }
        }
        idleActions();
    }

    private void idleActions() {
        inputSwitcher=addChip(actions,"🌍",0x00000000,theme.ink,16,dp(36),
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        inputSwitcher.setContentDescription("入力方式を切り替える");
        closeButton=toolbarIcon("キーボードを閉じる",false,this::closeKeyboard);
        if (!isQwertyActive()) {
            toolbarIcon("盤面を調整",true,() -> {
                if (Store.canAdjust(this)) {
                    adjustLocked=false;
                    resetConfirmUntil=0;
                    grid.startAdjusting(this::updateUndo);
                } else {
                    adjustLocked=true;
                    resetConfirmUntil=0;
                }
                refresh();
            });
        }
    }

    private View toolbarIcon(String description,boolean adjust,Runnable action) {
        View icon=new View(this) {
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.save();
                canvas.translate(getWidth()/2f,getHeight()/2f);
                float unit=getResources().getDisplayMetrics().density;
                canvas.scale(unit,unit);
                paint.setColor(theme.accentIcon);
                paint.setStrokeWidth(1.5f);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                if (adjust) {
                    for (int i=-1;i<=1;i++) {
                        int x=i==0 ? -4 : 4, y=i*6;
                        canvas.drawLine(-10,y,x-2,y,paint);
                        canvas.drawLine(x+2,y,10,y,paint);
                        canvas.drawCircle(x,y,2,paint);
                    }
                } else {
                    canvas.drawRoundRect(-11,-10,11,3,2,2,paint);
                    paint.setStrokeWidth(1.7f);
                    for (int y=-7;y<=-1;y+=3) {
                        for (int x=-8;x<=8;x+=4) canvas.drawPoint(x,y,paint);
                    }
                    canvas.drawLine(-5,6,0,9,paint);
                    canvas.drawLine(0,9,5,6,paint);
                }
                canvas.restore();
            }
        };
        icon.setContentDescription(description);
        icon.setOnClickListener(v -> action.run());
        icon.setFocusable(true);
        actions.addView(icon,dp(42),-1);
        return icon;
    }

    private void addStripCandidate(TextView item) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(34));
        lp.setMargins(dp(2),0,dp(2),0);
        strip.addView(item,lp);
    }

    private TextView candidate(String text,boolean current,boolean inGrid) {
        int bg=current ? theme.candidateCurrentBg : inGrid ? theme.candidateGridBg : 0x00000000;
        int fg=current ? theme.candidateCurrentText : theme.ink;
        TextView button=tile(bg,fg,16);
        button.setText(text);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setMaxWidth(inGrid ? Integer.MAX_VALUE : Math.max(dp(36),board.getWidth()-dp(64)));
        button.setPadding(dp(10),0,dp(10),0);
        if (inGrid) button.setAutoSizeTextTypeUniformWithConfiguration(12,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setTypeface(android.graphics.Typeface.DEFAULT,current ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        button.setSelected(current);
        return button;
    }

    private void turnPage(int next) {
        forgetting=null;
        page=next;
        refresh();
    }

    private void toggleCandidates() {
        forgetting=null;
        expanded=!expanded;
        if (expanded && !allLoaded && !clauseBusy && clauseIndex<0 && !privateField && word.length()<=80 &&
                !readingCorrections.containsKey(choices.get(selected))) {
            allLoaded=true;
            nano.allOptions(context,word,choices.get(selected),results -> {
                String current=choices.get(selected);
                List<String> combined=new ArrayList<>(rawChoices);
                for (String text:results) {
                    if (!text.isEmpty() && !combined.contains(text) && !readingCorrections.containsKey(text))
                        combined.add(text);
                }
                rawChoices=combined;
                setConversionChoices();
                selected=Math.max(0,choices.indexOf(current));
                if (selected==0 && clauseCorrections.isEmpty()) requestClauseCorrections();
                page=selected/PAGE_SIZE;
                refresh();
            });
        }
        refresh();
    }

    private void showCandidates() {
        int first=page*PAGE_SIZE, end=Math.min(first+PAGE_SIZE,choices.size());
        boolean predicts=!privateField && clauseIndex<0 && first==0;
        List<Learning.Word> predictions=predicts ? userDictionary.predictions(word,choices.get(0),choices) :
                Collections.emptyList();
        int predictionPosition=predicts ? Math.min(choices.size(),userDictionary.predictionPosition(word,choices)+surroundingBoostCount) : -1;
        if (choices.size()>3 || expanded) {
            addChip(actions,expanded ? "⌃" : "⌄",0x00000000,theme.ink,20,dp(36),this::toggleCandidates)
                    .setContentDescription(expanded ? "候補一覧を閉じる" : "すべての候補を表示");
        }
        if (first>0) chip("‹ 前",false,() -> turnPage(page-1));
        for (int i=first;i<end;i++) {
            int index=i;
            TextView item=candidate(choices.get(i),i==selected,false);
            item.setOnClickListener(v -> choose(index));
            attachHold(item,learnedForChoice(index));
            addStripCandidate(item);
            if (i==selected && i>first) scroll.post(() -> {
                if (item.getParent()==strip && (item.getLeft()<scroll.getScrollX() ||
                        item.getRight()>scroll.getScrollX()+scroll.getWidth()))
                    scroll.smoothScrollTo(Math.max(0,item.getLeft()-scroll.getWidth()/3),0);
            });
            if (i+1==predictionPosition) {
                Set<String> shown=new HashSet<>(choices);
                for (Learning.Word prediction:predictions) {
                    shown.add(prediction.text);
                    addPrediction(prediction,true);
                }
                for (Learning.Word prediction:learning.predictions(word,choices.get(0),context)) {
                    if (shown.add(prediction.text)) addPrediction(prediction,false);
                }
            }
        }
        if (end<choices.size()) chip("続き ›",false,() -> turnPage(page+1));
        if (!expanded) return;
        int columns=Math.max(1,board.getWidth()/dp(84));
        candidateGrid.removeAllViews();
        candidateScroll.scrollTo(0,0);
        for (int start=first;start<end;start+=columns) {
            LinearLayout row=new LinearLayout(this);
            row.setWeightSum(columns);
            candidateGrid.addView(row,-1,dp(42));
            for (int i=start;i<Math.min(start+columns,end);i++) {
                int index=i;
                TextView item=candidate(choices.get(i),i==selected,true);
                item.setOnClickListener(v -> choose(index));
                attachHold(item,learnedForChoice(index));
                LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(0,dp(38),1);
                layout.setMargins(dp(2),0,dp(2),0);
                row.addView(item,layout);
            }
        }
        if (panel.getChildCount()>1) panel.removeViewAt(1);
        LinearLayout footer=new LinearLayout(this);
        footer.setGravity(Gravity.CENTER);
        panel.addView(footer,-1,dp(38));
        if (first>0) addChip(footer,"‹ 前",theme.chip,theme.ink,14,-2,() -> turnPage(page-1));
        addChip(footer,"キーボードに戻る",theme.chip,theme.ink,14,-2,this::toggleCandidates);
        if (end<choices.size()) addChip(footer,"続き ›",theme.chip,theme.ink,14,-2,() -> turnPage(page+1));
    }

    private void addPrediction(Learning.Word prediction, boolean registered) {
        addPrediction(prediction,registered,prediction.text);
    }

    private void addPrediction(Learning.Word prediction,boolean picked,String label) {
        TextView completion=candidate(label,false,false);
        completion.setOnClickListener(v -> acceptPrediction(prediction,picked));
        attachHold(completion,privateField ? null : learning.learnedWord(prediction.text,prediction));
        addStripCandidate(completion);
    }

    private boolean qwertyEnabled() {
        return prefs!=null && prefs.getBoolean("qwerty",false);
    }

    private boolean isQwertyActive() {
        return mode==1 && qwertyEnabled();
    }

    private void ensureQwertyBoard() {
        if (qwertyBoard!=null || board==null) return;
        qwertyBoard=new QwertyBoard(this,new QwertyBoard.Listener() {
            @Override public void onFeedback(View view) {
                stopForgetting();
                feedback(view);
            }
            @Override public void onKey(QwertyLayout.Key key) { handleQwertyKey(key); }
            @Override public void onSlideCursor(int delta) { move(delta,true); }
            @Override public void onEraseStart() { if (ic()!=null) startErase(); }
            @Override public void onEraseProgress(View key,float startX,float currentX) {
                float density=getResources().getDisplayMetrics().density;
                int count=Engine.eraseCount(startX/density,currentX/density);
                // 欄が変わって取り消されたら、指を離すまで何もしない
                if (erasing==null) return;
                chooseErase(count);
                if (erasing!=null) qwertyBoard.showErase(key,startX,currentX);
            }
            @Override public void onEraseEnd(boolean commit) { endErase(commit); }
        });
        qwertyBoard.setTheme(theme);
        qwertyBoard.setVisibility(View.GONE);
        int height=grid.getLayoutParams()!=null ? grid.getLayoutParams().height : dp(240);
        board.addView(qwertyBoard,board.indexOfChild(grid)+1,new LinearLayout.LayoutParams(-1,height));
    }

    private void refresh() {
        if (board==null) return;
        closeSymbols();
        boolean qwerty=isQwertyActive();
        if (qwerty && grid.shaping) {
            grid.reload();
            changingHeight=false;
        }
        if (qwerty) ensureQwertyBoard();
        keys.forEach((id,key) -> key.setText(label(id)));
        keys.get(13).setEnabled(active());
        keys.get(13).setAlpha(active() ? 1 : .4f);
        undoButton=null;
        strip.removeAllViews();
        actions.removeAllViews();
        closeButton=null;
        inputSwitcher=null;
        scroll.scrollTo(0,0);
        grid.setVisibility(!expanded && !qwerty ? View.VISIBLE : View.GONE);
        if (expanded || qwerty || grid.shaping) hideFlickGuide();
        if (qwertyBoard!=null) {
            qwertyBoard.setVisibility(!expanded && qwerty ? View.VISIBLE : View.GONE);
            if (qwerty) {
                qwertyBoard.pictureOpacity=grid.pictureOpacity;
                qwertyBoard.render(QwertyLayout.keys(qwertyNumber,qwertyNumberShift,shift,active()),
                        qwertyNumber ? 0 : shift);
            }
        }
        panel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        boolean adjusting=!active() && grid.shaping;
        // 尋ねている間に候補が変わったら、尋ねるのをやめる
        if (forgetting!=null && (adjusting || erasing!=null || !isCandidateVisible(forgetting))) forgetting=null;
        int adjustVisibility=adjusting ? View.VISIBLE : View.GONE;
        int heightVisibility=adjusting && changingHeight ? View.VISIBLE : View.GONE;
        boolean controlsChanged=adjustActions.getVisibility()!=adjustVisibility ||
                heightControl.getVisibility()!=heightVisibility;
        toolbar.setVisibility(adjusting || erasing!=null || forgetting!=null ? View.GONE : View.VISIBLE);
        forgetBar.setVisibility(forgetting!=null ? View.VISIBLE : View.GONE);
        if (forgetting!=null) forgetBar.show(forgetting.words());
        adjustActions.setVisibility(adjustVisibility);
        adjustTools.setVisibility(adjustVisibility);
        heightControl.setVisibility(heightVisibility);
        if (controlsChanged) updateHeight();
        if (!active()) {
            if (adjusting) {
                adjustActions.removeAllViews();
                adjustTools.removeAllViews();
                adjustChip(adjustActions,"保存",true,() -> { grid.save(); changingHeight=false; refresh(); });
                adjustChip(adjustActions,"取消",false,() -> { grid.reload(); changingHeight=false; refresh(); });
                undoButton=adjustChip(adjustActions,"戻す",false,() -> {
                    grid.undo();
                    heightSlider.setProgress(grid.heightPercent-70);
                    updateHeight();
                });
                undoButton.setContentDescription("直前の調整を戻す");
                updateUndo();
                adjustChip(adjustActions,grid.individual?"盤面へ":"キー別",false,() -> {
                    grid.toggleMode();
                    refresh();
                });
                adjustChip(adjustActions,"初期化",false,() -> {
                    grid.resetShape();
                    heightSlider.setProgress(grid.heightPercent-70);
                    updateHeight();
                });
                TextView heightButton=adjustChip(adjustTools,"↕高さ",changingHeight,() -> {
                    changingHeight=!changingHeight;
                    heightSlider.setProgress(grid.heightPercent-70);
                    refresh();
                });
                heightButton.setContentDescription("高さを調整");
                dragHeight(heightButton);
                TextView moveButton=adjustChip(adjustTools,"✥移動",false,() -> {});
                moveButton.setContentDescription("ドラッグして盤面全体を移動");
                dragBoard(moveButton);
                if (grid.individual) {
                    adjustChip(adjustTools,"−",false,() -> grid.resize(-.1f))
                            .setContentDescription("選んだキーを小さくする");
                    adjustChip(adjustTools,"＋",false,() -> grid.resize(.1f))
                            .setContentDescription("選んだキーを大きくする");
                }
                return;
            }
            idleBar();
        } else if (editing) {
            for (int i=0;i<=engine.reading.length();i++) {
                int pos=i;
                boolean atCaret=i==engine.cursor;
                TextView item=addChip(strip,i==engine.reading.length()?"末":engine.reading.substring(i,i+1),
                        atCaret ? theme.accent : theme.chip,
                        atCaret ? theme.accentText : theme.ink,17,-2,() -> placeReadingCaret(pos));
                if (atCaret) scroll.post(() -> {
                    if (item.getParent()==strip && item.getRight()>scroll.getWidth())
                        scroll.scrollTo(item.getRight()-scroll.getWidth(),0);
                });
            }
        } else {
            showCandidates();
        }
    }

    private void openSymbols(boolean emoji) {
        if (readingField) return;
        hideFlickGuide();
        forgetting=null;
        finishAll();
        symbolsOpen=true;
        grid.setVisibility(View.GONE);
        if (qwertyBoard!=null) qwertyBoard.setVisibility(View.GONE);
        panel.setVisibility(View.GONE);
        symbolPicker.open(engine,emoji,!privateField,board.getWidth());
    }

    private void closeSymbols() {
        symbolsOpen=false;
        symbolPicker.close();
    }

    private void insertSymbol(String symbol) {
        if (ic()==null) return;
        boolean refreshBar=!privateField && continuationEnabled() && !learning.continuations().isEmpty();
        learning.breakChain();
        ic().commitText(symbol,1);
        if (refreshBar) {
            strip.removeAllViews();
            actions.removeAllViews();
            scroll.scrollTo(0,0);
            idleBar();
        }
    }

    @Override public void onDestroy() {
        stopWatchingNavigation();
        flickGuide=null;
        board=null;
        // 親の onDestroy が onFinishInput を呼び、文節の後片付けを nano に頼む。nano を止めるのはその後
        super.onDestroy();
        nano.destroy(engine);
    }

    private void convert() {
        convert("");
    }

    private void convert(String preview) {
        nano.cancel();
        clauseCorrections=Collections.emptyList();
        rawChoices=engine.candidates(word,Collections.emptyMap());
        if (!preview.isEmpty()) {
            rawChoices.remove(preview);
            rawChoices.add(0,preview);
        }
        setConversionChoices();
        display();
        if (privateField || editing || word.length()>80) return;
        nano.request(context,word,results -> {
            if (ic()==null || !active() || choiceMade || editing) return;
            rawChoices=Engine.merge(word,Collections.emptyMap(),results,rawChoices);
            setConversionChoices();
            requestClauseCorrections();
            display();
            refresh();
        });
    }

    private void requestClauseCorrections() {
        List<ReadingCorrections.ClauseMatch> matches=learning.clauseCorrectionMatches(word);
        matches.addAll(ReadingCorrections.clauseMatches(engine,word));
        if (matches.isEmpty()) return;
        String reading=word, converted=choices.get(0);
        nano.splitClauses(context,reading,converted,true,segments -> {
            if (ic()==null || !active() || privateField || editing || choiceMade || selected!=0 ||
                    clauseIndex>=0 || clauseBusy || !word.equals(reading) || !choices.get(0).equals(converted)) return;
            ReadingCorrections found=ReadingCorrections.inClauses(matches,reading,converted,segments);
            clauseCorrections=found.likely;
            int at=Math.min(choices.size(),userDictionary.predictionPosition(reading,choices));
            Map<String,Learning.Word> added=found.addTo(choices,at);
            if (added.isEmpty()) return;
            readingCorrections.putAll(added);
            refresh();
        });
    }

    private void setConversionChoices() {
        choices=ranked(word,rawChoices);
        readingCorrections=Collections.emptyMap();
        if (privateField || editing || word.length()>80) return;
        ReadingCorrections found=ReadingCorrections.forConversion(engine,learning,word,choices.get(0));
        found.likely.addAll(clauseCorrections);
        int afterRegistered=Math.min(choices.size(),userDictionary.predictionPosition(word,choices)+surroundingBoostCount);
        readingCorrections=found.addTo(choices,afterRegistered);
    }

    private void compose() {
        leaveClauses();
        expanded=allLoaded=false;
        choiceMade=false;
        page=selected=0;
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
        // 消す範囲を選んでいる間に届いた変換結果は、戻したときに見せる
        if (erasing!=null && erased>0) return;
        if (clauseIndex>=0) {
            StringBuilder text=new StringBuilder();
            int start=0;
            for (int i=0;i<clauseTexts.size();i++) {
                if (i==clauseIndex) start=text.length();
                text.append(clauseTexts.get(i));
            }
            SpannableString highlighted=new SpannableString(text);
            highlighted.setSpan(new BackgroundColorSpan(theme.clauseHighlight),start,
                    start+clauseTexts.get(clauseIndex).length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ic().setComposingText(highlighted,1);
        } else if (editing) {
            InputConnection connection=ic();
            connection.beginBatchEdit();
            try {
                if (!connection.setComposingText(engine.reading.toString(),1)) return;
                if (composingStart<0) {
                    ExtractedTextRequest request=new ExtractedTextRequest();
                    request.hintMaxChars=engine.reading.length();
                    ExtractedText text=connection.getExtractedText(request,0);
                    if (text!=null && text.selectionStart>=0 && text.selectionStart==text.selectionEnd)
                        composingStart=text.startOffset+text.selectionStart-engine.reading.length();
                }
                if (engine.cursor!=engine.reading.length()) selectReadingCaret(connection);
            } finally {
                connection.endBatchEdit();
            }
        } else {
            ic().setComposingText(choices.get(selected),1);
        }
    }

    private void selectReadingCaret(InputConnection connection) {
        if (composingStart>=0) {
            int caret=composingStart+engine.cursor;
            connection.setSelection(caret,caret);
        }
    }

    private void placeReadingCaret(int position) {
        InputConnection connection=ic();
        if (connection==null || !editing) return;
        engine.cursor=Math.max(0,Math.min(engine.reading.length(),position));
        selectReadingCaret(connection);
        refresh();
    }

    private void editReading(int delta) {
        if (!active() || ic()==null) return;
        if (editing) {
            if (delta!=0) placeReadingCaret(engine.cursor+delta);
        } else {
            engine.cursor=Math.max(0,Math.min(engine.reading.length(),engine.cursor+delta));
            editing=true;
            compose();
        }
    }

    private boolean continuationEnabled() {
        return prefs.getBoolean("predict.continuation",true);
    }

    private String beforeCursor() {
        CharSequence before=ic()==null ? null : ic().getTextBeforeCursor(96,0);
        return before==null ? "" : before.toString();
    }

    private void captureContext() {
        surroundingBefore="";
        surroundingAfter="";
        surroundingBoostCount=0;
        context="";
        if (privateField || readingField) return;
        InputConnection connection=ic();
        if (connection==null) return;
        if (Build.VERSION.SDK_INT >= 31) {
            SurroundingText surrounding=connection.getSurroundingText(
                    SurroundingBoost.MAX_WINDOW,SurroundingBoost.MAX_WINDOW,0);
            if (surrounding!=null) {
                CharSequence text=surrounding.getText();
                int a=surrounding.getSelectionStart(), b=surrounding.getSelectionEnd();
                if (a>=0 && b>=0) {
                    int selStart=Math.max(0,Math.min(Math.min(a,b),text.length()));
                    int selEnd=Math.max(selStart,Math.min(Math.max(a,b),text.length()));
                    surroundingBefore=SurroundingBoost.clipBefore(text.subSequence(0,selStart));
                    surroundingAfter=SurroundingBoost.clipAfter(text.subSequence(selEnd,text.length()));
                    context=surroundingBefore.length()<=96 ? surroundingBefore
                            : surroundingBefore.substring(surroundingBefore.length()-96);
                    return;
                }
            }
        }
        surroundingBefore=SurroundingBoost.clipBefore(connection.getTextBeforeCursor(SurroundingBoost.MAX_WINDOW,0));
        surroundingAfter=SurroundingBoost.clipAfter(connection.getTextAfterCursor(SurroundingBoost.MAX_WINDOW,0));
        context=surroundingBefore.length()<=96 ? surroundingBefore
                : surroundingBefore.substring(surroundingBefore.length()-96);
    }

    private void undoLearning(String before,int length) {
        if (privateField || !continuationEnabled()) return;
        String trimmed=Learning.withoutMarks(before);
        if (length>before.length()-trimmed.length()) learning.undo(trimmed);
    }

    private void record(String reading,String text,String plain,boolean picked,List<Learning.Word> parts) {
        if (privateField || reading.isEmpty()) return;
        Learning.Commit commit=learning.commit(reading,text,plain,picked,continuationEnabled(),parts);
        learning.useDomains(reading,text,context);
        if (parts.isEmpty() && reading.length()>=3 && reading.length()<=Learning.MAX_READING) {
            int stamp=learning.generation();
            nano.splitClauses(context,reading,text,false,segments -> {
                List<Learning.Word> split=new ArrayList<>();
                int start=0;
                for (int i=0;i<segments.length;i+=2) {
                    int end=start+Integer.parseInt(segments[i]);
                    if (end>reading.length() || end<=start) return;
                    split.add(new Learning.Word(reading.substring(start,end),segments[i+1],segments[i+1],false,false));
                    start=end;
                }
                if (start==reading.length()) learning.addParts(reading,text,split,commit,stamp);
                if (!active() && !privateField && board!=null && !grid.shaping && !symbolsOpen) refresh();
            });
        }
    }

    private List<Learning.Word> selectedParts(int count) {
        List<Learning.Word> parts=new ArrayList<>();
        int start=0;
        for (int i=0;i<count;i++) {
            int end=start+clauseLengths.get(i);
            String text=clauseTexts.get(i), plain=chosenClauses.get(i);
            String reading=correctedClauseReadings.getOrDefault(i,engine.reading.substring(start,end));
            parts.add(new Learning.Word(reading,text,plain==null ? text : plain,
                    plain!=null,false));
            start=end;
        }
        return parts;
    }

    private String readingForParts(List<Learning.Word> parts) {
        StringBuilder reading=new StringBuilder();
        for (Learning.Word part:parts) reading.append(part.reading);
        return reading.toString();
    }

    private void acceptPrediction(Learning.Word prediction) {
        acceptPrediction(prediction,false);
    }

    private void acceptPrediction(Learning.Word prediction,boolean registered) {
        if (ic()==null || privateField) return;
        forgetting=null;
        if (!active()) {
            context=beforeCursor();
            learning.checkCursor(context);
        }
        if (ic().commitText(prediction.text,1))
            record(prediction.reading,prediction.text,prediction.text,registered,Collections.emptyList());
        reset();
        refresh();
    }

    private void commit(boolean picked) {
        if (!active()) return;
        if (clauseIndex<0) {
            String value=editing ? engine.reading.toString() : choices.get(selected);
            Learning.Word corrected=editing ? null : readingCorrections.get(value);
            if (ic().commitText(value,1)) {
                if (corrected==null) record(word,value,rawChoices.get(0),picked,Collections.emptyList());
                else record(corrected.reading,value,corrected.plain,picked,Collections.emptyList());
            }
            reset();
            refresh();
            return;
        }
        StringBuilder head=new StringBuilder(), tail=new StringBuilder();
        int end=0;
        List<Learning.Word> parts=selectedParts(clauseIndex+1);
        for (int i=0;i<clauseTexts.size();i++) {
            String text=clauseTexts.get(i);
            if (i<=clauseIndex) {
                end+=clauseLengths.get(i);
                head.append(text);
            } else tail.append(text);
        }
        String rest=engine.reading.substring(end);
        String preceding=context+head;
        String nextBefore=privateField || readingField ? "" : SurroundingBoost.clipBefore(surroundingBefore+head);
        String nextAfter=privateField || readingField ? "" : surroundingAfter;
        InputConnection connection=ic();
        connection.beginBatchEdit();
        try {
            if (connection.commitText(head,1))
                record(readingForParts(parts),head.toString(),head.toString(),false,parts);
            reset();
            if (!rest.isEmpty()) {
                if (!privateField) {
                    context=preceding.substring(Math.max(0,preceding.length()-96));
                    surroundingBefore=nextBefore;
                    surroundingAfter=nextAfter;
                }
                for (char c:rest.toCharArray()) engine.insert(c);
                word=rest;
                convert(tail.toString());
            }
        } finally {
            connection.endBatchEdit();
        }
        refresh();
    }

    private void choose(int index) {
        if (ic()==null || !active() || clauseBusy || index>=choices.size()) return;
        forgetting=null;
        selected=index;
        if (clauseIndex<0) {
            commit(true);
            return;
        }
        pickClause(choices.get(index));
        expanded=false;
        if (clauseIndex+1<clauseTexts.size()) {
            display();
            move(1,true);
        } else {
            finishAll();
        }
    }

    private void finishAll() {
        if (!active()) return;
        if (clauseIndex<0) {
            commit(editing || choiceMade);
        } else {
            String text=String.join("",clauseTexts);
            if (ic().commitText(text,1)) {
                List<Learning.Word> parts=selectedParts(clauseTexts.size());
                record(readingForParts(parts),text,text,false,parts);
            }
            reset();
            refresh();
        }
    }

    private void leaveClauses() {
        if (nativeClauses || clauseBusy) nano.clearClauses();
        else nano.cancel();
        clauseIndex=-1;
        clauseLengths.clear();
        clauseTexts.clear();
        clauseOptions=Collections.emptyList();
        chosenClauses.clear();
        correctedClauseReadings.clear();
        clauseActions.clear();
        nativeClauses=clauseBusy=false;
    }

    private void move(int delta,boolean focus) {
        if (!active()) {
            learning.breakChain();
            for (int i=0;i<Math.abs(delta);i++)
                sendDownUpKeyEvents(delta<0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
            refresh();
        } else if (editing) {
            placeReadingCaret(engine.cursor+delta);
        } else {
            if (delta==0) return;
            clauseActions.add(new ClauseAction(delta,focus));
            nextClauseAction();
        }
    }

    private void nextClauseAction() {
        if (clauseBusy || clauseActions.isEmpty()) return;
        ClauseAction action=clauseActions.remove();
        String reading=engine.reading.toString();
        String current=choices.get(selected);
        String shown=clauseIndex<0 && readingCorrections.containsKey(current) ? choices.get(0) : current;
        if (privateField || reading.length()>80 || (clauseIndex>=0 && !nativeClauses)) {
            editDictionaryClauses(action,reading,shown);
            return;
        }
        clauseBusy=true;
        nano.editClauses(context,reading,shown,clauseIndex,action.delta,action.focus,result -> {
            clauseBusy=false;
            if (ic()==null || !active()) return;
            if (result==null) {
                editDictionaryClauses(action,reading,shown);
                return;
            }
            List<Integer> lengths=new ArrayList<>();
            List<String> texts=new ArrayList<>();
            int edited=clauseIndex;
            boolean samePrefix=true;
            for (int i=0;i<result.segments.length/2;i++) {
                int length=Integer.parseInt(result.segments[i*2]);
                lengths.add(length);
                samePrefix &= i<clauseLengths.size() && length==clauseLengths.get(i);
                boolean keep=samePrefix && (action.focus || i<=edited);
                if (!keep) {
                    chosenClauses.remove(i);
                    correctedClauseReadings.remove(i);
                }
                texts.add(keep ? clauseTexts.get(i) : result.segments[i*2+1]);
            }
            chosenClauses.keySet().removeIf(i -> i>=texts.size());
            correctedClauseReadings.keySet().removeIf(i -> i>=texts.size());
            if (clauseIndex<0 && texts.size()==1) texts.set(0,shown);
            nativeClauses=true;
            showClauses(result.index,lengths,texts,Arrays.asList(result.options));
            nextClauseAction();
        });
    }

    private void editDictionaryClauses(ClauseAction action,String reading,String shown) {
        List<Integer> lengths=new ArrayList<>(clauseLengths);
        List<String> texts=new ArrayList<>(clauseTexts);
        int index=clauseIndex;
        if (index<0) {
            lengths.add(reading.length());
            texts.add(shown);
            index=0;
        }
        if (action.focus) {
            index=Math.max(0,Math.min(lengths.size()-1,index+action.delta));
        } else {
            int start=clauseStart(lengths,index);
            int length=Math.max(1,Math.min(reading.length()-start,lengths.get(index)+action.delta));
            if (length!=lengths.get(index)) {
                int changed=index;
                chosenClauses.keySet().removeIf(i -> i>=changed);
                correctedClauseReadings.keySet().removeIf(i -> i>=changed);
                lengths.subList(index,lengths.size()).clear();
                texts.subList(index,texts.size()).clear();
                lengths.add(length);
                texts.add(dictionary(reading.substring(start,start+length)).get(0));
                if (start+length<reading.length()) {
                    lengths.add(reading.length()-start-length);
                    texts.add(dictionary(reading.substring(start+length)).get(0));
                }
            }
        }
        showClauses(index,lengths,texts,Collections.emptyList());
        nextClauseAction();
    }

    private int clauseStart(List<Integer> lengths,int index) {
        int start=0;
        for (int i=0;i<index;i++) start+=lengths.get(i);
        return start;
    }

    private List<String> dictionary(String reading) {
        List<String> ranked=engine.candidates(reading,Collections.emptyMap());
        return privateField ? ranked : learning.apply(reading,ranked);
    }

    private List<String> boostSurrounding(String reading,List<String> list) {
        surroundingBoostCount=0;
        if (privateField || readingField || list.isEmpty()) return list;
        List<String> ordered=userDictionary.ranked(reading,list);
        if (surroundingBefore.isEmpty() && surroundingAfter.isEmpty()) return ordered;
        int anchor=Math.max(1,userDictionary.predictionPosition(reading,ordered));
        List<String> extras=engine.lexiconSurfaces(reading);
        SurroundingBoost.Result result=SurroundingBoost.boostWithExtras(ordered,extras,anchor,surroundingBefore,surroundingAfter);
        surroundingBoostCount=result.promotedCount;
        return result.candidates;
    }

    private List<String> ranked(String reading,List<String> candidates) {
        return privateField || readingField ? candidates : boostSurrounding(reading,learning.apply(reading,candidates));
    }

    private void showClauses(int index,List<Integer> lengths,List<String> texts,List<String> options) {
        int start=clauseStart(lengths,index);
        word=engine.reading.substring(start,start+lengths.get(index));
        clauseIndex=index;
        readingCorrections=Collections.emptyMap();
        clauseLengths.clear();
        clauseLengths.addAll(lengths);
        clauseTexts.clear();
        clauseTexts.addAll(texts);
        clauseOptions=new ArrayList<>(options);
        LinkedHashSet<String> available=new LinkedHashSet<>();
        available.add(texts.get(index));
        available.addAll(options);
        available.addAll(dictionary(word));
        choices=boostSurrounding(word,new ArrayList<>(available));
        addClauseCorrections();
        page=selected=0;
        display();
        refresh();
    }

    private void addClauseCorrections() {
        readingCorrections=Collections.emptyMap();
        if (privateField) return;
        ReadingCorrections found=clauseLengths.size()==1 && !rawChoices.isEmpty()
                ? ReadingCorrections.forWhole(engine,word,ranked(word,rawChoices).get(0),clauseCorrections)
                : ReadingCorrections.forClause(engine,word);
        found.likely.addAll(found.others);
        found.others.clear();
        int at=Math.min(choices.size(),userDictionary.predictionPosition(word,choices));
        readingCorrections=found.addTo(choices,at);
    }

    private void pickClause(String text) {
        String previous=clauseTexts.get(clauseIndex);
        if (!text.equals(previous)) {
            Learning.Word correction=readingCorrections.get(text);
            if (correction==null) correctedClauseReadings.remove(clauseIndex);
            else correctedClauseReadings.put(clauseIndex,correction.reading);
        }
        chosenClauses.putIfAbsent(clauseIndex,previous);
        clauseTexts.set(clauseIndex,text);
    }

    private void modifyReadingField(int direction) {
        InputConnection connection=ic();
        CharSequence selection=connection.getSelectedText(0);
        if (selection!=null && selection.length()>0) return;
        CharSequence before=connection.getTextBeforeCursor(1,0);
        if (before==null || before.length()==0) return;
        char previous=before.charAt(0), modified=Engine.modified(previous,direction);
        if (previous==modified) return;
        connection.beginBatchEdit();
        try {
            if (connection.deleteSurroundingText(1,0)) connection.commitText(String.valueOf(modified),1);
        } finally {
            connection.endBatchEdit();
        }
    }

    private void press(int id,int dir) {
        press(id,dir,null);
    }

    private void inputCharacter(char c,boolean kana,int id,int dir,KeyBoundary neighbor) {
        if (clauseIndex>=0 || (!editing && choiceMade)) finishAll();
        boolean alphanumeric=textField && !password && !readingField && Engine.isAsciiAlphanumeric(c);
        // 英数字からも未確定を始める。記号だけなら、文の途中で未確定に加える
        if (kana || alphanumeric || active() || startsDomain(c)) {
            if (shift==1) shift=0;
            if (!active() && !privateField) {
                captureContext();
                learning.checkCursor(context);
            }
            char alternative='\0';
            if (kana && neighbor!=null && !privateField) {
                String near=Engine.KEYS[0][neighbor.key];
                if (dir<near.length()) alternative=near.charAt(dir);
            }
            if ((alternative>='ぁ' && alternative<='ゖ') || alternative=='ー')
                engine.insert(c,alternative,neighbor.weight);
            else engine.insert(c);
            compose();
        } else {
            if (mode!=0 || id!=11) learning.breakChain();
            ic().commitText(String.valueOf(c),1);
            if (shift==1) { shift=0; refresh(); }
        }
    }

    /** 先に確定した名前に続く「@」。ドメインの候補を出せるように、未確定を始める。 */
    private boolean startsDomain(char c) {
        return c=='@' && textField && !privateField && !readingField && MailDomain.endsWithName(beforeCursor());
    }

    private void handleDelete() {
        if (active()) { engine.delete(); compose(); }
        else { undoLearning(beforeCursor(),1); sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); refresh(); }
    }

    private void handleSpace() {
        if (clauseBusy) return;
        if (editing) { editing=false; engine.cursor=engine.reading.length(); compose(); }
        else if (active()) {
            nano.cancel();
            selected=(selected+1)%choices.size();
            page=selected/PAGE_SIZE;
            if (clauseIndex>=0) {
                pickClause(choices.get(selected));
            } else choiceMade=true;
            display();
            refresh();
        }
        else { learning.breakChain(); ic().commitText(" ",1); refresh(); }
    }

    private void handleEnter() {
        if (active()) commit(editing || choiceMade);
        else if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        else { learning.breakChain(); refresh(); }
    }

    private void handleQwertyKey(QwertyLayout.Key key) {
        if (ic()==null) return;
        stopForgetting();
        switch (key.kind) {
            case TEXT:
                if (!key.text.isEmpty()) inputCharacter(key.text.charAt(0),false,-1,0,null);
                break;
            case SHIFT:
                if (qwertyNumber) {
                    qwertyNumberShift=!qwertyNumberShift;
                } else {
                    long now=SystemClock.uptimeMillis();
                    shift=shift==0 ? 1 : shift==1 && now-lastShift<=300 ? 2 : 0;
                    lastShift=now;
                }
                refresh();
                break;
            case DELETE:
                handleDelete();
                break;
            case KANA:
                if (!active()) learning.breakChain();
                mode=0;
                shift=0;
                qwertyNumber=false;
                qwertyNumberShift=false;
                refresh();
                break;
            case MODE:
                qwertyNumber=!qwertyNumber;
                shift=0;
                qwertyNumberShift=false;
                refresh();
                break;
            case SPACE:
                handleSpace();
                break;
            case ENTER:
                handleEnter();
                break;
        }
    }

    private void press(int id,int dir,KeyBoundary neighbor) {
        if (ic()==null || grid.shaping) return;
        stopForgetting();
        if (id<12) {
            String set=Engine.KEYS[mode][id];
            if (set.isEmpty()) {
                if (mode==0) {
                    if (readingField) { modifyReadingField(dir); return; }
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
            if (shift!=0) c=Character.toUpperCase(c);
            boolean kana=mode==0 && !password && !readingField && ((c>='ぁ' && c<='ゖ') || c=='ー');
            inputCharacter(c,kana,id,dir,neighbor);
            return;
        }
        switch (id) {
            case 12:
                int target=layoutTarget(dir);
                if (target==mode) break;
                if (!active()) learning.breakChain();
                mode=target;
                shift=0;
                qwertyNumber=false;
                qwertyNumberShift=false;
                refresh();
                break;
            case 13:
                if (dir==0 || dir==1 || dir==3) editReading(dir==1 ? -1 : dir==3 ? 1 : 0);
                break;
            case 14: openSymbols(true); break;
            case 15: openSymbols(false); break;
            case 16: handleDelete(); break;
            case 17:
                if (dir==1 || dir==3) { move(dir==1 ? -1 : 1,true); break; }
                handleSpace();
                break;
            case 18: case 19: move(id==18 ? -1 : 1,false); break;
            case 20: handleEnter(); break;
        }
    }
}
