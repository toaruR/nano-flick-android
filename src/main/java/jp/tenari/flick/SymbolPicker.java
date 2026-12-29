package jp.tenari.flick;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.*;
import java.util.function.Consumer;

/** 盤面の場所に出す、最近使った項目と種類別の一覧。 */
final class SymbolPicker extends LinearLayout {
    private static final int INK=0xff152a40, SELECTED=0xff145997, TILE=0xffeaf1f9;
    private static final int RECENT_LIMIT=32;
    private static final String[] EMOJI_KEYS={"0","1","3","4","5","6","7","8","9"};
    private static final String[] EMOJI_ICONS={"😀","👋","🐻","🍔","🚗","⚽️","💡","❤️","🏁"};
    private static final String[] EMOJI_LABELS={"顔","人と体","動物と自然","食べ物","旅行と場所","活動","物","記号","旗"};
    private static final String[][] FACE_GROUPS={
        {"笑う","にこにこ","にこっ","わーい","うれしい","ばんざい","ぶい"},
        {"照れる","てれ","ぽっ","はーと"},
        {"泣く","なみだ","なく","しくしく","えーん","しょぼーん"},
        {"焦る","あせ","ぎくっ","えーと","うーん"},
        {"驚く","びっくり","びくっ","めがてん","ぽかーん"},
        {"怒る","むか","ぷんぷん","いかり","むきー","じとっ"},
        {"挨拶","ぺこり","おじぎ","ごめん","ばいばい","はーい","おーい","けいれい"},
        {"動物","どうぶつ","ねこ"},
        {"すべて","かおもじ"}
    };

    private static final class Group {
        final String title, description;
        final List<String> items;

        Group(String title,String description,List<String> items) {
            this.title=title;
            this.description=description;
            this.items=items;
        }
    }

    private static final class Row {
        final int group, first;

        Row(int group,int first) {
            this.group=group;
            this.first=first;
        }
    }

    private final ListView list;
    private final HorizontalScrollView tabScroll;
    private final LinearLayout tabs;
    private final TextView delete;
    private final SharedPreferences recentStore;
    private final List<Group> groups=new ArrayList<>();
    private final List<Row> rows=new ArrayList<>();
    private final List<Integer> starts=new ArrayList<>();
    private final List<String> recent=new ArrayList<>();
    private final Consumer<String> choose;
    private final Runnable erase;
    private boolean emoji, recordRecent, userScrolling;
    private int columns, current=-1;
    private final Runnable repeat=new Runnable() {
        @Override public void run() {
            if (!delete.isPressed() || !isShown()) return;
            erase.run();
            delete.postDelayed(this,75);
        }
    };

    SymbolPicker(Context context,Consumer<String> choose,Runnable erase,Runnable close) {
        super(context);
        this.choose=choose;
        this.erase=erase;
        recentStore=context.getSharedPreferences("recent_symbols",Context.MODE_PRIVATE);
        setOrientation(VERTICAL);
        list=new ListView(context);
        list.setDivider(null);
        list.setPadding(dp(3),dp(3),dp(3),0);
        list.setSelector(android.R.color.transparent);
        addView(list,new LayoutParams(-1,0,1));
        LinearLayout bottom=new LinearLayout(context);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(4),0,dp(4),0);
        addView(bottom,-1,dp(42));
        TextView back=button("あいう",14);
        back.setContentDescription("キーボードに戻る");
        back.setOnClickListener(v -> close.run());
        bottom.addView(back,dp(56),dp(36));
        tabScroll=new HorizontalScrollView(context);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs=new LinearLayout(context);
        tabScroll.addView(tabs);
        bottom.addView(tabScroll,new LayoutParams(0,dp(36),1));
        delete=button("⌫",17);
        delete.setContentDescription("削除");
        delete.setOnClickListener(v -> erase.run());
        delete.setOnTouchListener((v,event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    erase.run();
                    v.postDelayed(repeat,400);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    v.removeCallbacks(repeat);
                    break;
            }
            return true;
        });
        bottom.addView(delete,dp(44),dp(36));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view,int state) {
                userScrolling=state!=SCROLL_STATE_IDLE;
            }

            @Override public void onScroll(AbsListView view,int first,int visible,int total) {
                if (userScrolling && first<rows.size()) select(rows.get(first).group);
            }
        });
        setVisibility(GONE);
    }

    void open(Engine engine,boolean emojis,boolean history,int width) {
        emoji=emojis;
        recordRecent=history;
        groups.clear();
        recent.clear();
        if (history) {
            try {
                JSONArray saved=new JSONArray(recentStore.getString(recentKey(),"[]"));
                for (int i=0;i<Math.min(saved.length(),RECENT_LIMIT);i++) recent.add(saved.getString(i));
            } catch (JSONException ignored) {
                recent.clear();
            }
        }
        Paint glyph=new Paint();
        if (emoji) recent.removeIf(value -> !glyph.hasGlyph(value));
        addGroup("最近","最近使った項目",new ArrayList<>(recent));
        if (emoji) {
            for (int i=0;i<EMOJI_KEYS.length;i++) {
                List<String> items=new ArrayList<>(engine.lookup("#emoji."+EMOJI_KEYS[i]));
                items.removeIf(value -> !glyph.hasGlyph(value));
                addGroup(EMOJI_ICONS[i],EMOJI_LABELS[i],items);
            }
        } else {
            for (String[] category:FACE_GROUPS) {
                Set<String> items=new LinkedHashSet<>();
                for (int i=1;i<category.length;i++) items.addAll(engine.lookup("#face."+category[i]));
                addGroup(category[0],category[0],new ArrayList<>(items));
            }
        }
        columns=Math.max(1,(width-dp(6))/dp(emoji ? 36 : 112));
        tabs.removeAllViews();
        rows.clear();
        starts.clear();
        userScrolling=false;
        current=-1;
        for (int i=0;i<groups.size();i++) {
            int group=i;
            Group symbols=groups.get(i);
            starts.add(rows.size());
            for (int from=0;from<symbols.items.size();from+=columns) rows.add(new Row(i,from));
            TextView tab=button(symbols.title,14);
            tab.setContentDescription(symbols.description);
            tab.setPadding(dp(9),0,dp(9),0);
            tab.setOnClickListener(v -> {
                userScrolling=false;
                select(group);
                list.setSelection(starts.get(group));
            });
            LayoutParams layout=new LayoutParams(-2,-1);
            layout.setMargins(dp(3),0,0,0);
            tabs.addView(tab,layout);
        }
        list.setAdapter(new RowsAdapter());
        list.setSelection(0);
        select(0);
        setVisibility(VISIBLE);
    }

    void close() {
        if (getVisibility()==GONE) return;
        delete.removeCallbacks(repeat);
        delete.setPressed(false);
        list.setAdapter(null);
        rows.clear();
        groups.clear();
        starts.clear();
        tabs.removeAllViews();
        recent.clear();
        setVisibility(GONE);
    }

    private void addGroup(String title,String description,List<String> items) {
        if (!items.isEmpty()) groups.add(new Group(title,description,items));
    }

    private void select(int index) {
        if (index==current || index<0 || index>=tabs.getChildCount()) return;
        if (current>=0) color((TextView)tabs.getChildAt(current),false);
        current=index;
        TextView chosen=(TextView)tabs.getChildAt(index);
        color(chosen,true);
        tabScroll.post(() -> {
            if (chosen.getParent()!=tabs || current!=index) return;
            if (chosen.getLeft()<tabScroll.getScrollX())
                tabScroll.smoothScrollTo(chosen.getLeft(),0);
            else if (chosen.getRight()>tabScroll.getScrollX()+tabScroll.getWidth())
                tabScroll.smoothScrollTo(chosen.getRight()-tabScroll.getWidth(),0);
        });
    }

    private String recentKey() { return emoji ? "emoji" : "faces"; }

    private void insert(String text) {
        choose.accept(text);
        if (!recordRecent) return;
        recent.remove(text);
        recent.add(0,text);
        if (recent.size()>RECENT_LIMIT) recent.remove(recent.size()-1);
        recentStore.edit().putString(recentKey(),new JSONArray(recent).toString()).apply();
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

    private TextView button(String title,int size) {
        TextView view=new TextView(getContext());
        view.setText(title);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(7));
        view.setBackground(shape);
        color(view,false);
        return view;
    }

    private void color(TextView view,boolean selected) {
        ((GradientDrawable)view.getBackground()).setColor(selected ? SELECTED : TILE);
        view.setTextColor(selected ? 0xffffffff : INK);
        view.setSelected(selected);
    }

    /** ListView が画面に入る行だけを使い回す。種類をまたいでも連続して縦に動く。 */
    private final class RowsAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position,View recycled,ViewGroup parent) {
            LinearLayout row=(LinearLayout)recycled;
            if (row==null) {
                row=new LinearLayout(getContext());
                row.setWeightSum(columns);
                row.setLayoutParams(new AbsListView.LayoutParams(-1,dp(emoji ? 38 : 40)));
                for (int col=0;col<columns;col++) {
                    TextView cell=button("",emoji ? 21 : 15);
                    if (!emoji) cell.setAutoSizeTextTypeUniformWithConfiguration(9,15,1,TypedValue.COMPLEX_UNIT_SP);
                    LayoutParams layout=new LayoutParams(0,-1,1);
                    layout.setMargins(dp(2),0,dp(2),dp(3));
                    row.addView(cell,layout);
                }
            }
            Row entry=rows.get(position);
            List<String> items=groups.get(entry.group).items;
            for (int i=0;i<columns;i++) {
                TextView cell=(TextView)row.getChildAt(i);
                int index=entry.first+i;
                cell.setVisibility(index<items.size() ? VISIBLE : INVISIBLE);
                if (index<items.size()) {
                    String item=items.get(index);
                    cell.setText(item);
                    cell.setOnClickListener(v -> insert(item));
                }
            }
            return row;
        }
    }
}
