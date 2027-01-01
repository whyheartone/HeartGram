package app.heartgram.settings;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.UnderlineSpan;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SectionsScrollView;
import java.io.File;
import java.util.ArrayList;
import java.util.Locale;
import app.heartgram.HeartGramPrefs;
import app.heartgram.settings.FontLibrary.Family;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.TypefaceSpan;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import tw.nekomimi.nekogram.NekoConfig;
import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

public final class FontsActivity extends BaseFragment implements org.telegram.ui.ActionBar.ActionBarLayout.SharedGlassBackTransition {
    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    private static final int PICK = 4821;
    private static final int MAIN=0, GOOGLE=1, FALLBACK=2, DETAIL=3;
    private final int page;
    private final Family family;
    private final ArrayList<Family> installed = new ArrayList<>();
    private final ArrayList<Family> visible = new ArrayList<>();
    private LinearLayout body;
    private Typeface builtIn;
    private RecyclerListView list;
    private SectionsScrollView pageScroll;
    private ChatPreviewSource.Line[] conversation;
    private boolean showTypeSpecimen;

    @Override protected RecyclerListView getListViewForSimpleGlass() { return list; }
    @Override protected SectionsScrollView getScrollViewForSimpleGlass() { return pageScroll; }
    private String query="";
    private int filter;
    private ActionBarMenuItem filterButton;
    private boolean loading;
    private final String[] filters={tr("Все","All"),tr("Кириллица","Cyrillic"),tr("Установленные","Installed"),
            category("Sans Serif"),category("Serif"),category("Monospace"),category("Display"),category("Handwriting")};

    public FontsActivity() { this(MAIN,null); }
    private FontsActivity(int page,Family family) { this.page=page; this.family=family; }

    @Override public View createView(Context context) {
        builtIn=tw.nekomimi.nekogram.helpers.TypefaceHelper.createTypefaceFromAsset(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(switch(page) {
            case GOOGLE -> "Google Fonts";
            case FALLBACK -> tr("Запасные шрифты","Fallback fonts");
            case DETAIL -> family.name();
            default -> tr("Шрифты","Fonts");
        });
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){
            @Override public void onItemClick(int id) {
                if (id==-1) finishFragment();
                if (id==3 && page==FALLBACK) saveFallbacks();
                if (id==2 && filterButton != null) app.exteraless.appearance.GlassMenuHelper.showChoices(
                        FontsActivity.this, filterButton, filters, filter, i -> {filter=i; refreshList();}, false);
            }
        });
        if (page==FALLBACK) {
            simpleActionBar.createMenu().addItem(3, R.drawable.ic_ab_done).setContentDescription(tr("Применить", "Apply"));
        }
        if (page==GOOGLE) {
            var menu=simpleActionBar.createMenu();
            menu.addItem(1,R.drawable.outline_header_search).setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener(){
                    @Override public void onSearchCollapse(){query=""; refreshList();}
                    @Override public void onTextChanged(EditText field){query=field.getText().toString().trim().toLowerCase(Locale.ROOT);refreshList();}
                }).setSearchFieldHint(tr("Поиск шрифтов","Search fonts"));
            filterButton=menu.addItem(2,R.drawable.msg_customize);
            list = new RecyclerListView(context);
            list.setLayoutManager(new LinearLayoutManager(context));
            list.setVerticalScrollBarEnabled(false);
            list.setAdapter(new RecyclerListView.SelectionAdapter() {
                @Override public int getItemCount() { return visible.size(); }
                @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return false; }
                @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    FrameLayout wrapper = new FrameLayout(context);
                    wrapper.setPadding(dp(12), 0, dp(12), 0);
                    wrapper.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                    return new RecyclerListView.Holder(wrapper);
                }
                @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int i) {
                    Family f = visible.get(i);
                    boolean local = has(f.id());
                    FrameLayout wrapper = (FrameLayout) holder.itemView;
                    wrapper.removeAllViews();
                    wrapper.addView(row(f.name(), local ? tr("Установлен","Installed") : category(f.category()),
                            local ? preview(f) : Typeface.DEFAULT, null, i == 0, i == getItemCount()-1, () -> {
                            if (!local) showInstallSheet(f);
                            else if (onFallbackPicked != null) returnFallback(f.id());
                            else presentFragment(new FontsActivity(DETAIL, f));
                            }), new FrameLayout.LayoutParams(-1, -2));
                }
            });
            fragmentView = list;
        } else {
            body = column();
            // The font rows and chat sample already own their corners. Don't frame the inner bubbles.
            body.setTag(RecyclerListView.TAG_NOT_SECTION);
            pageScroll = new SectionsScrollView(context, body, getResourceProvider());
            pageScroll.setDrawBackground(false);
            body.setPadding(dp(12), dp(18), dp(12), dp(20));
            pageScroll.setVerticalScrollBarEnabled(false);
            pageScroll.addView(body);
            fragmentView = pageScroll;
        }
        FrameLayout host = new FrameLayout(context);
        host.setBackgroundColor(color(Theme.key_windowBackgroundGray));
        host.addView(fragmentView, new FrameLayout.LayoutParams(-1, -1));
        return fragmentView = host;
    }

    private String category(String key) {
        return switch (key) {
            case "Sans Serif" -> tr("Без засечек","Sans Serif");
            case "Serif" -> tr("С засечками","Serif");
            case "Monospace" -> tr("Моноширинный","Monospace");
            case "Display" -> tr("Декоративный","Display");
            case "Handwriting" -> tr("Рукописный","Handwriting");
            default -> key;
        };
    }

    private int color(int key){return Theme.getColor(key,getResourceProvider());}
    private LinearLayout column(){
        LinearLayout l=new LinearLayout(getParentActivity());
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private TextView text(String value,int sp,int key){
        return text(value,sp,key,AndroidUtilities.regular());
    }
    private TextView text(String value,int sp,int key,Typeface face){
        TextView t=new TextView(getParentActivity());
        t.setTypeface(face);
        t.setTextSize(sp);
        SettingsLabel.set(t, value);
        t.setTextColor(color(key));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }
    private GradientDrawable shape(int color,int top,int bottom){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        float a=dp(top), b=dp(bottom);
        bg.setCornerRadii(new float[]{a,a,a,a,b,b,b,b});
        return bg;
    }
    private void heading(String title){
        TextView t=text(title,14,Theme.key_windowBackgroundWhiteBlueText);
        t.setTag(RecyclerListView.TAG_NOT_SECTION);
        t.setPadding(dp(12),dp(20),dp(12),dp(8));
        body.addView(t);
    }
    private View row(String title,String subtitle,Typeface face,Boolean selected,boolean first,boolean last,Runnable click){
        return row(title, subtitle, face, selected, first, last, click, null);
    }
    private View row(String title,String subtitle,Typeface face,Boolean selected,boolean first,boolean last,Runnable click,
                     java.util.function.Consumer<View> chooseValue){
        LinearLayout line=new LinearLayout(getParentActivity());
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(60));
        line.setPadding(dp(12),dp(10),dp(16),dp(10));
        line.setBackground(shape(color(Theme.key_windowBackgroundWhite),first?22:4,last?22:4));
        TextView icon=text(face==null?"＋":"Aa",face==null?23:17,Theme.key_windowBackgroundWhiteBlackText,face);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(Theme.multAlpha(color(Theme.key_windowBackgroundWhiteBlackText),.07f),13,13));
        line.addView(icon,dp(38),dp(38));
        LinearLayout labels=column();
        labels.setPadding(dp(12),0,dp(8),0);
        labels.addView(text(title,16,face==null ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText,
                face==null ? AndroidUtilities.regular() : face));
        if (subtitle!=null) {
            TextView value = text(subtitle,13,page == GOOGLE && face != Typeface.DEFAULT
                    ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteGrayText);
            labels.addView(value);
            if (chooseValue != null) line.setOnClickListener(v -> chooseValue.accept(value));
        }
        line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (selected!=null) {
            RadioButton radio=new RadioButton(getParentActivity());
            radio.setButtonTintList(android.content.res.ColorStateList.valueOf(color(selected?Theme.key_windowBackgroundWhiteBlueText:Theme.key_windowBackgroundWhiteGrayText)));
            radio.setChecked(selected);
            radio.setClickable(false);
            radio.setFocusable(false);
            line.addView(radio);
        }
        if (click != null) line.setOnClickListener(v -> click.run());
        LinearLayout wrapper=column();
        wrapper.addView(line);
        wrapper.setPadding(0,0,0,dp(2));
        return wrapper;
    }

    private final android.util.LruCache<Integer,Typeface> samples=new android.util.LruCache<>(24);
    private Typeface preview(Family f){
        Typeface t=samples.get(f.id());
        if (t==null) {
            t=FontLibrary.preview(f.id(),java.util.Collections.emptyList());
            if (t==null) return Typeface.DEFAULT;
            samples.put(f.id(),t);
        }
        return t;
    }
    private static void style(SpannableString text, String word, Object span) {
        int start = text.toString().indexOf(word);
        if (start >= 0) text.setSpan(span, start, start + word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void bubbles(Typeface face, boolean active) {
        Typeface bold = active ? AndroidUtilities.bold() : Build.VERSION.SDK_INT >= 28
                ? Typeface.create(face, 500, false) : Typeface.create(face, Typeface.BOLD);
        Typeface italic = active ? AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_RITALIC) : Build.VERSION.SDK_INT >= 28
                ? Typeface.create(face, 400, true) : Typeface.create(face, Typeface.ITALIC);
        // Keep the sample local. The chat text paint is shared by all open chats.
        SpannableString incoming = new SpannableString(tr(
                "Как тебе новый шрифт? Вот жирный, вот курсив, а вот ссылка\nt.me/HeartGramSettings",
                "How do you like the new font? Here is bold, italic and a link\nt.me/HeartGramSettings"));
        SpannableString outgoing = new SpannableString(tr(
                "Съешь ещё этих мягких французских булок\n0123456789",
                "The quick brown fox jumps over the lazy dog\n0123456789"));
        for (SpannableString sample : new SpannableString[]{incoming, outgoing}) {
            sample.setSpan(new TypefaceSpan(face), 0, sample.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        style(incoming, tr("жирный", "bold"), new TypefaceSpan(bold));
        style(incoming, tr("курсив", "italic"), new TypefaceSpan(italic));
        String link = "t.me/HeartGramSettings";
        style(incoming, link, new TypefaceSpan(null, 0, Theme.key_chat_messageLinkIn, getResourceProvider()));
        style(incoming, link, new UnderlineSpan());
        ThemePreviewMessagesCell chat = new ThemePreviewMessagesCell(getParentActivity(), parentLayout,
                BubbleColors.themePreview(getResourceProvider()), currentAccount, incoming, outgoing);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color(Theme.key_windowBackgroundWhite));
        background.setCornerRadius(dp(22));
        chat.setBackground(background);
        chat.setClipToOutline(true);
        chat.setTag(RecyclerListView.TAG_NOT_SECTION);
        body.addView(chat);
        TextView swap = text("", 14, Theme.key_windowBackgroundWhiteBlueText, AndroidUtilities.bold());
        swap.setTag(RecyclerListView.TAG_NOT_SECTION);
        swap.setGravity(Gravity.CENTER);
        swap.setMinHeight(dp(44));
        swap.setPadding(dp(8), dp(6), dp(8), dp(6));
        swap.setBackground(Theme.createSelectorDrawable(color(Theme.key_listSelector)));
        swap.setVisibility(View.GONE);
        body.addView(swap, -1, -2);
        // Keep a typography specimen available even if the cached lines contain no numbers or emphasis.
        Runnable render = () -> {
            if (conversation == null) return;
            int now = (int) (System.currentTimeMillis() / 1000L);
            for (int i = 0; i < 2; i++) {
                ChatPreviewSource.Line line = conversation[i];
                SpannableString value;
                if (showTypeSpecimen) {
                    value = i == 0 ? incoming : outgoing;
                } else {
                    value = new SpannableString(line.text());
                    value.setSpan(new TypefaceSpan(face), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                chat.getCells()[i].setMessageObject(ThemePreviewMessagesCell.createTextSample(currentAccount, value,
                        showTypeSpecimen ? i == 1 : line.outgoing(), showTypeSpecimen ? now - (1 - i) * 60 : line.date()),
                        null, false, false, false);
            }
            chat.requestLayout();
            SettingsLabel.set(swap, showTypeSpecimen ? tr("Показать переписку", "Show chat messages")
                    : tr("Проверить начертания и цифры", "Show font styles and digits"));
            swap.setVisibility(View.VISIBLE);
        };
        swap.setOnClickListener(v -> {
            showTypeSpecimen = !showTypeSpecimen;
            render.run();
        });
        if (conversation != null) {
            render.run();
        } else {
            chat.post(() -> ChatPreviewSource.load(chat, currentAccount, lines -> {
                int pair = ChatPreviewSource.pair(lines);
                if (pair < 0 || chat.getParent() != body) return;
                conversation = new ChatPreviewSource.Line[]{lines.get(pair), lines.get(pair + 1)};
                render.run();
            }));
        }
    }

    @Override public void onResume(){
        super.onResume();
        if (fragmentView==null) return;
        readInstalled();
        if (page != GOOGLE) {
            refresh();
            ArrayList<Integer> missing = new ArrayList<>();
            for (Family installedFont : installed) {
                if (FontLibrary.styleCount(installedFont.id()) < 0) missing.add(installedFont.id());
            }
            if (!missing.isEmpty()) Utilities.globalQueue.postRunnable(() -> {
                boolean updated = false;
                for (int id : missing) updated |= FontLibrary.indexStyles(id);
                if (updated) AndroidUtilities.runOnUIThread(() -> {
                    if (missing.contains(FontLibrary.choice()) || !java.util.Collections.disjoint(missing, FontLibrary.fallbacks(FontLibrary.choice()))) FontLibrary.reset();
                    if (getParentActivity() == null || body == null) return;
                    samples.evictAll();
                    readInstalled();
                    refresh();
                });
            });
        }
        else Utilities.globalQueue.postRunnable(()->{
            try { FontLibrary.readCatalog(); }
            catch(Exception e){AndroidUtilities.runOnUIThread(this::error);return;}
            AndroidUtilities.runOnUIThread(()->{if(getParentActivity()!=null) refreshList();});
        });
    }
    private static String[] legacyFontNames() {
        return new String[]{"",tr("Импортированный шрифт","Imported font"),"Inter","Roboto","Montserrat","Open Sans","Nunito","Lobster","Rubik","Oswald","Raleway","Manrope"};
    }

    public static String activeFontName() {
        int id = FontLibrary.effectiveChoice();
        if (id > 0) {
            String[] legacy = legacyFontNames();
            if (id < legacy.length) return legacy[id];
            String name = HeartGramPrefs.prefs().getString("font_name_" + id, "");
            if (!name.isEmpty()) return name;
        }
        return NekoConfig.typeface.Bool() ? tr("Системный","System") : tr("Встроенный","Built-in");
    }

    private void readInstalled(){
        installed.clear();
        var prefs=HeartGramPrefs.prefs();
        String[] old=legacyFontNames();
        for(int i=1;i<old.length;i++) if(FontLibrary.file(i,0).exists())
            installed.add(new Family(i,old[i],"",false,null));
        for(String key:prefs.getAll().keySet()) if(key.startsWith("font_name_")){
            try {
                int id=Integer.parseInt(key.substring(10));
                if(id>11 && FontLibrary.file(id,0).exists()) installed.add(new Family(id,prefs.getString(key,""),"",false,null));
            } catch(NumberFormatException ignored){}
        }
        installed.sort((a,b)->a.name().compareToIgnoreCase(b.name()));
    }
    private boolean has(int id){
        for(Family f:installed) if(f.id()==id) return true;
        return false;
    }
    private void refreshList(){
        if (list==null) return;
        visible.clear();
        for(Family f:FontLibrary.catalog){
            if(!f.name().toLowerCase(Locale.ROOT).contains(query)) continue;
            if(filter==1&&!f.cyrillic() || filter==2&&!has(f.id()) || filter>=3&&!category(f.category()).equals(filters[filter])) continue;
            visible.add(f);
        }
        simpleActionBar.setTitle(filter==0 ? "Google Fonts" : filters[filter]+" · "+visible.size());
        list.getAdapter().notifyDataSetChanged();
        list.scrollToPosition(0);
    }
    private void refresh(){
        body.removeAllViews();
        int id=FontLibrary.effectiveChoice();
        if (page == FALLBACK) {
            fallbackPage(id);
            return;
        }
        if(page==DETAIL){
            boolean local=has(family.id());
            if (!local) return;
            bubbles(id == family.id() ? FontLibrary.face(400, false) : preview(family), id == family.id());
            heading(tr("Начертания","Styles"));
            for (var entry : FontLibrary.styles(family.id()).entrySet()) {
                int weight = entry.getKey() / 2;
                String label = switch (weight) {
                    case 300 -> "Light";
                    case 400 -> "Regular";
                    case 500 -> "Medium";
                    case 600 -> "SemiBold";
                    case 700 -> "Bold";
                    case 800 -> "ExtraBold";
                    default -> String.valueOf(weight);
                };
                if (entry.getValue().isItalic()) label = weight == 400 ? "Italic" : label + " Italic";
            TextView t = text(label + "  Aa Бб 字 あ 0123", 19, Theme.key_windowBackgroundWhiteBlackText, entry.getValue());
                t.setPadding(dp(16), dp(10), dp(16), dp(10));
                body.addView(t);
            }
            body.addView(row(tr("Применить","Apply"),null,preview(family),id==family.id(),true,false,()->choose(family.id(),false)));
            body.addView(row(tr("Удалить","Remove"),null,preview(family),null,false,true,this::remove));
            return;
        }
        if(page==MAIN){
            bubbles(AndroidUtilities.regular(), true);
            heading(tr("Шрифт приложения","App font"));
            boolean system=NekoConfig.typeface.Bool();
            body.addView(row(tr("Встроенный","Built-in"),null,builtIn,id==0&&!system,true,false,()->choose(0,false)));
            body.addView(row(tr("Системный","System"),null,Typeface.DEFAULT,id==0&&system,false,true,()->choose(0,true)));
        }
        heading(tr("Свои шрифты","Custom fonts"));
        for(Family f:installed){
            int count=FontLibrary.styleCount(f.id());
            View v=row(f.name(),count < 0 ? null : tr("Начертаний · ","Styles · ")+count,preview(f),id==f.id(),f==installed.get(0),false,()->{
                if(id==f.id()) presentFragment(new FontsActivity(DETAIL,f));
                else choose(f.id(),false);
            });
            ((ViewGroup)v).getChildAt(0).setOnLongClickListener(x->{presentFragment(new FontsActivity(DETAIL,f));return true;});
            body.addView(v);
        }
        addFontRow(installed.isEmpty());
        TextView help=text(tr("Выберите до 8 файлов одного семейства за раз. Удерживайте шрифт, чтобы посмотреть начертания или удалить его.","Pick up to 8 styles from one family at a time. Hold a font to view styles or remove it."),13,Theme.key_windowBackgroundWhiteGrayText);
        help.setTag(RecyclerListView.TAG_NOT_SECTION);
        help.setPadding(dp(12),dp(8),dp(12),0);
        body.addView(help);
        if(page==MAIN && id>0){
            heading(tr("Отображение","Rendering"));
            int weight = HeartGramPrefs.prefs().getInt("font_weight",400);
            View weightRow = row(tr("Насыщенность","Weight"), String.valueOf(weight), Typeface.DEFAULT, null,
                    true, Build.VERSION.SDK_INT<29, null,
                    value -> app.exteraless.appearance.GlassMenuHelper.showChoices(this, value,
                    new String[]{"Light · 300","Regular · 400","Medium · 500","SemiBold · 600","Bold · 700"},
                    (weight-300)/100, i -> {
                        HeartGramPrefs.prefs().edit().putInt("font_weight",300+i*100).apply();
                        changed();
                    }, false));
            body.addView(weightRow);
            if(Build.VERSION.SDK_INT>=29) body.addView(row(tr("Запасные шрифты","Fallback fonts"),fallbackSummary(id),Typeface.DEFAULT,null,false,true,()->presentFragment(new FontsActivity(FALLBACK,null))));
        }
    }

    private int fallbackPrimary;
    private ArrayList<Integer> draft;
    private volatile int previewGeneration;
    private java.util.function.IntConsumer onFallbackPicked;

    private void appendFallback(int id) {
        if (draft != null && id != fallbackPrimary && !draft.contains(id) && draft.size() < FontFallbacks.LIMIT) {
            draft.add(id);
        }
    }

    private void returnFallback(int id) {
        onFallbackPicked.accept(id);
        finishFragment();
    }

    private void saveFallbacks() {
        if (draft != null && fallbackPrimary > 0 && fallbackPrimary == FontLibrary.effectiveChoice()
                && !draft.equals(FontLibrary.fallbacks(fallbackPrimary))) {
            var editor = HeartGramPrefs.prefs().edit();
            FontLibrary.rememberFallbacks(editor, fallbackPrimary, draft);
            editor.apply();
            changed();
        }
        finishFragment();
    }

    private String fallbackSummary(int primary) {
        ArrayList<String> names = new ArrayList<>();
        for (int id : FontLibrary.fallbacks(primary)) {
            for (Family f : installed) if (f.id() == id) names.add(f.name());
        }
        names.add(tr("Системный", "System"));
        return android.text.TextUtils.join(" → ", names);
    }

    private void fallbackPage(int primary) {
        if (primary <= 0) {
            heading(tr("Сначала выберите свой шрифт", "Choose a custom font first"));
            return;
        }
        if (draft == null || fallbackPrimary != primary) {
            fallbackPrimary = primary;
            draft = FontLibrary.fallbacks(primary);
        }
        draft.removeIf(id -> !has(id));
        TextView sample = text("Аа Бб · Aa Bb · 日本語 あいう · 中文 汉字", 18,
                Theme.key_windowBackgroundWhiteBlackText, AndroidUtilities.regular());
        sample.setPadding(dp(16), dp(12), dp(16), dp(12));
        sample.setBackground(shape(color(Theme.key_windowBackgroundWhite), 18, 18));
        body.addView(sample);
        int generation = ++previewGeneration;
        var order = new ArrayList<>(draft);
        Utilities.globalQueue.postRunnable(() -> {
            if (generation != previewGeneration) return;
            Typeface face = FontLibrary.styled(FontLibrary.preview(primary, order), 400, false);
            AndroidUtilities.runOnUIThread(() -> {
                if (face != null && generation == previewGeneration && sample.getParent() == body) sample.setTypeface(face);
            });
        });
        TextView note = text(tr("Если в основном шрифте нет символа, его ищем по списку сверху вниз, затем в системных шрифтах. Нажмите галочку, чтобы сохранить порядок.",
                "Missing characters are looked up in order, then in system fonts. Tap the checkmark to save."),
                14, Theme.key_windowBackgroundWhiteGrayText);
        note.setTag(RecyclerListView.TAG_NOT_SECTION);
        note.setPadding(dp(12), dp(8), dp(12), dp(4));
        body.addView(note);
        if (!draft.isEmpty()) heading(tr("Порядок подстановки", "Fallback order"));
        for (int i = 0; i < draft.size(); i++) {
            int id = draft.get(i);
            for (Family f : installed) if (f.id() == id) fallbackRow(f, i, i == 0, i == draft.size() - 1);
        }
        if (draft.size() == FontFallbacks.LIMIT) return;
        heading(tr("Добавить в список", "Add to list"));
        boolean first = true;
        for (Family f : installed) {
            if (f.id() == primary || draft.contains(f.id())) continue;
            fallbackRow(f, -1, first, false);
            first = false;
        }
        addFontRow(first);
    }

    private void fallbackRow(Family f, int index, boolean first, boolean last) {
        LinearLayout line = new LinearLayout(getParentActivity());
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(56));
        line.setPadding(dp(12), dp(4), dp(4), dp(4));
        line.setBackground(shape(color(Theme.key_windowBackgroundWhite), first ? 22 : 4, last ? 22 : 4));
        TextView label = text((index < 0 ? "" : (index + 1) + ". ") + f.name(), 16, Theme.key_windowBackgroundWhiteBlackText);
        line.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (index < 0) {
            line.setOnClickListener(v -> {
                appendFallback(f.id());
                refresh();
            });
            ImageView add = new ImageView(getParentActivity());
            add.setImageResource(R.drawable.msg_add);
            add.setColorFilter(color(Theme.key_windowBackgroundWhiteBlueText));
            line.addView(add, dp(48), dp(48));
        } else {
            if (index > 0) fallbackAction(line, R.drawable.msg_go_up, tr("Выше", "Move up"), f,
                    () -> java.util.Collections.swap(draft, index, index - 1));
            if (index + 1 < draft.size()) fallbackAction(line, R.drawable.msg_go_down, tr("Ниже", "Move down"), f,
                    () -> java.util.Collections.swap(draft, index, index + 1));
            fallbackAction(line, R.drawable.msg_delete, tr("Убрать из списка", "Remove from list"), f,
                    () -> draft.remove(index));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(2);
        body.addView(line, params);
    }

    private void fallbackAction(LinearLayout line, int icon, String description, Family f, Runnable action) {
        ImageView button = new ImageView(getParentActivity());
        button.setImageResource(icon);
        button.setContentDescription(description + " · " + f.name());
        button.setBackground(Theme.createRadSelectorDrawable(color(Theme.key_listSelector), 24, 24));
        button.setColorFilter(color(Theme.key_windowBackgroundWhiteBlueText));
        button.setOnClickListener(v -> {
            if (line.getParent() != body) return;
            action.run();
            refresh();
        });
        line.addView(button, dp(48), dp(48));
    }

    private void addFontRow(boolean first) {
        View addFont = row(tr("Добавить шрифт","Add font"),null,null,null,first,true,null);
        ((ViewGroup) addFont).getChildAt(0).setOnClickListener(this::showAddFont);
        body.addView(addFont);
    }

    private void showAddFont(View anchor) {
        ItemOptions.makeOptions(this, anchor)
                .add(R.drawable.msg2_folder, tr("Из файла", "From file"), "TTF · OTF", () -> startActivityForResult(
                        new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK))
                .add(R.drawable.hg_fonts, tr("Из Google Fonts", "From Google Fonts"),
                        () -> {
                            FontsActivity catalog = new FontsActivity(GOOGLE, null);
                            if (page == FALLBACK) catalog.onFallbackPicked = this::appendFallback;
                            presentFragment(catalog);
                        })
                .show();
    }

    private void showInstallSheet(Family f) {
        if (loading || getParentActivity() == null) return;
        LinearLayout content = column();
        content.setPadding(dp(16), dp(12), dp(16), dp(4));
        LinearLayout sample = column();
        sample.setGravity(Gravity.CENTER);
        sample.setPadding(dp(12), dp(18), dp(12), dp(18));
        sample.setBackground(shape(Theme.multAlpha(color(Theme.key_windowBackgroundWhiteBlackText), .06f), 18, 18));
        TextView letters = text("Aa", 40, Theme.key_windowBackgroundWhiteBlackText);
        TextView phrase = text(tr("Съешь ещё этих мягких французских булок, да выпей чаю. 0123456789",
                "The quick brown fox jumps over the lazy dog. 0123456789"), 15, Theme.key_windowBackgroundWhiteBlackText);
        phrase.setGravity(Gravity.CENTER);
        sample.addView(letters, -2, -2);
        sample.addView(phrase);
        content.addView(sample);
        TextView name = text(f.name(), 20, Theme.key_windowBackgroundWhiteBlackText, AndroidUtilities.bold());
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(14), 0, dp(6));
        content.addView(name);
        TextView styles = text(tr("Начертаний · ", "Styles · ") + FontLibrary.styleCount(f), 14, Theme.key_windowBackgroundWhiteGrayText);
        styles.setGravity(Gravity.CENTER);
        styles.setPadding(0, 0, 0, dp(20));
        content.addView(styles);
        ButtonWithCounterView button = new ButtonWithCounterView(getParentActivity(), getResourceProvider());
        button.setText(tr("Установить шрифт", "Install font"));
        button.setLoading(true);
        content.addView(button, -1, dp(48));
        CheckBoxCell apply = new CheckBoxCell(getParentActivity(), CheckBoxCell.TYPE_CHECK_BOX_ROUND, 16, getResourceProvider());
        apply.setText(tr("Применить после установки", "Apply after installation"), "", true, false);
        apply.setOnClickListener(v -> apply.setChecked(!apply.isChecked(), true));
        if (onFallbackPicked == null) content.addView(apply);
        ScrollView scroll = new ScrollView(getParentActivity());
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        BottomSheet sheet = new BottomSheet.Builder(getParentActivity(), true, getResourceProvider())
                .setCustomView(scroll).create();
        showDialog(sheet);
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                File file = FontLibrary.readFont(f, null, 0);
                Typeface face = Typeface.createFromFile(file);
                AndroidUtilities.runOnUIThread(() -> {
                    if (!sheet.isShowing() || getParentActivity() == null) {
                        file.delete();
                        return;
                    }
                    letters.setTypeface(face);
                    phrase.setTypeface(face);
                    button.setLoading(false);
                    sheet.setOnHideListener(dialog -> file.delete());
                    button.setOnClickListener(v -> {
                        if (loading) return;
                        sheet.setOnHideListener(null);
                        sheet.dismiss();
                        install(f, null, file, apply.isChecked());
                    });
                });
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (!sheet.isShowing()) return;
                    sheet.dismiss();
                    error();
                });
            }
        });
    }

    private void choose(int id,boolean system){
        int previous = FontLibrary.choice();
        boolean wasSystem = NekoConfig.typeface.Bool();
        if (previous == id && system == wasSystem) return;
        applyChoice(id, system);
        BulletinFactory.of(this).createUndoBulletin(tr("Шрифт изменён", "Font changed"), () -> {
            if (previous != 0 && !FontLibrary.file(previous, 0).isFile()) return;
            applyChoice(previous, wasSystem);
        }, null).show();
    }

    private void applyChoice(int id, boolean system) {
        NekoConfig.typeface.setConfigBool(system);
        var editor=HeartGramPrefs.prefs().edit().putInt("font_choice",id);
        if (Build.VERSION.SDK_INT >= 29 && HeartGramPrefs.prefs().contains("font_fallback")) {
            int previous = FontLibrary.choice();
            FontLibrary.rememberFallbacks(editor, previous, FontLibrary.fallbacks(previous));
        }
        editor.apply();
        changed();
    }
    private void changed(){
        FontLibrary.reset();
        FontLibrary.prepareActiveMetrics(() -> {
            samples.evictAll();
            if (getParentActivity() == null) return;
            if (page != GOOGLE) refresh();
            if (parentLayout != null) parentLayout.rebuildAllFragmentViews(false, false);
        });
        if (getParentActivity() == null) return;
        if (page != GOOGLE) refresh();
        if (parentLayout != null) parentLayout.rebuildAllFragmentViews(false, false);
    }
    private void remove(){
        showDialog(new AlertDialog.Builder(getParentActivity(),getResourceProvider()).setTitle(family.name())
            .setMessage(tr("Удалить семейство с устройства?","Remove family from device?"))
            .setPositiveButton(tr("Удалить","Remove"),(d,w)->{
                int id=family.id();
                FontLibrary.removeFiles(id);
                var editor=HeartGramPrefs.prefs().edit().remove("font_name_"+id).remove("font_axes_"+id).remove("font_style_count_"+id);
                if(FontLibrary.choice()==id) editor.remove("font_choice");
                FontLibrary.forgetFamily(editor, id);
                editor.apply();
                samples.remove(id);
                FontLibrary.reset();
                if (parentLayout != null) parentLayout.rebuildAllFragmentViews(false, false);
                finishFragment();
            }).setNegativeButton(tr("Отмена","Cancel"),null).create());
    }
    @Override public void onActivityResultFragment(int request,int result,Intent data){
        if(request!=PICK){super.onActivityResultFragment(request,result,data);return;}
        if(result!=android.app.Activity.RESULT_OK || data==null) return;
        ArrayList<Uri> uris=new ArrayList<>();
        if(data.getClipData()!=null){
            for(int i=0;i<data.getClipData().getItemCount();i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if(data.getData()!=null) uris.add(data.getData());
        if(uris.isEmpty() || uris.size()>8){error();return;}
        for(Uri uri:uris) if(uri==null || !"content".equals(uri.getScheme())){error();return;}
        int id=900000100+new java.util.Random().nextInt(1000000000);
        while(FontLibrary.file(id,0).exists()) id++;
        String name=uris.get(0).getLastPathSegment();
        String key=android.provider.OpenableColumns.DISPLAY_NAME;
        try (android.database.Cursor cursor=getParentActivity().getContentResolver().query(uris.get(0),new String[]{key},null,null,null)) {
            if (cursor!=null && cursor.moveToFirst()) name=cursor.getString(0);
        } catch (RuntimeException ignored) {}
        if(name==null) name="Font";
        name=name.substring(name.lastIndexOf('/')+1).replaceFirst("(?i)[.](otf|ttf)$","");
        install(new Family(id,name,"",false,null), uris, null, false);
    }

    private void install(Family f, ArrayList<Uri> uris, File sample, boolean apply) {
        if (loading) return;
        loading = true;
        Utilities.externalNetworkQueue.postRunnable(()->{
            try{
                FontLibrary.install(f, uris, sample);
                AndroidUtilities.runOnUIThread(()->{
                    loading=false;
                    if(getParentActivity()==null) return;
                    readInstalled();
                    if (page == FALLBACK) {
                        appendFallback(f.id());
                        refresh();
                    } else if (onFallbackPicked != null) {
                        returnFallback(f.id());
                    } else if (page == GOOGLE) {
                        list.getAdapter().notifyDataSetChanged();
                        if (apply) choose(f.id(), false);
                        else BulletinFactory.of(this).createSimpleBulletin(R.raw.info, tr("Шрифт установлен", "Font installed")).show();
                    } else {
                        refresh();
                        presentFragment(new FontsActivity(DETAIL, f));
                    }
                });
            }catch(Exception e){AndroidUtilities.runOnUIThread(this::error);}
        });
    }
    private void error(){
        loading=false;
        if(getParentActivity()==null) return;
        if(body!=null) refresh();
        Toast.makeText(getParentActivity(),tr("Не удалось загрузить шрифт","Could not load font"),Toast.LENGTH_SHORT).show();
    }
}
