package app.heartgram.settings;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.*;
import android.widget.*;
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
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

public final class FontsActivity extends BaseFragment {
    private static final int PICK = 4821;
    private static final int MAIN=0, GOOGLE=1, FALLBACK=2, DETAIL=3;
    private final int page;
    private final Family family;
    private final ArrayList<Family> installed = new ArrayList<>();
    private final ArrayList<Family> visible = new ArrayList<>();
    private LinearLayout body;
    private Typeface builtIn;
    private ListView list;
    private String query="";
    private int filter;
    private boolean loading;
    private final String[] filters={tr("Все","All"),tr("Кириллица","Cyrillic"),tr("Установленные","Installed"),"Sans Serif","Serif","Monospace","Display","Handwriting"};

    public FontsActivity() { this(MAIN,null); }
    private FontsActivity(int page,Family family) { this.page=page; this.family=family; }

    @Override public View createView(Context context) {
        builtIn=tw.nekomimi.nekogram.helpers.TypefaceHelper.createTypefaceFromAsset(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(switch(page) {
            case GOOGLE -> "Google Fonts";
            case FALLBACK -> tr("Запасной шрифт","Fallback font");
            case DETAIL -> family.name();
            default -> tr("Шрифты","Fonts");
        });
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){
            @Override public void onItemClick(int id) {
                if (id==-1) finishFragment();
                if (id==2) showDialog(new AlertDialog.Builder(getParentActivity(),getResourceProvider())
                    .setTitle(tr("Фильтр","Filter")).setItems(filters,(d,i)->{filter=i; refreshList();}).create());
            }
        });
        if (page==GOOGLE) {
            var menu=actionBar.createMenu();
            menu.addItem(1,R.drawable.outline_header_search).setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener(){
                    @Override public void onSearchCollapse(){query=""; refreshList();}
                    @Override public void onTextChanged(EditText field){query=field.getText().toString().trim().toLowerCase(Locale.ROOT);refreshList();}
                }).setSearchFieldHint(tr("Поиск шрифтов","Search fonts"));
            menu.addItem(2,R.drawable.msg_customize);
            list=new ListView(context);
            list.setDivider(null);
            list.setSelector(android.R.color.transparent);
            list.setAdapter(new BaseAdapter(){
                public int getCount(){return visible.size();}
                public Family getItem(int i){return visible.get(i);}
                public long getItemId(int i){return getItem(i).id();}
                public View getView(int i,View recycled,ViewGroup parent){
                    Family f=getItem(i);
                    boolean local=has(f.id());
                    return row(f.name(),local ? tr("Установлен","Installed") : f.category(),local ? preview(f) : Typeface.DEFAULT,
                        null,i==0,i==getCount()-1,()->presentFragment(new FontsActivity(DETAIL,f)));
                }
            });
            fragmentView=list;
        } else {
            ScrollView scroll=new ScrollView(context);
            body=column();
            scroll.addView(body);
            fragmentView=scroll;
        }
        fragmentView.setBackgroundColor(color(Theme.key_windowBackgroundGray));
        fragmentView.setPadding(dp(12),dp(8),dp(12),dp(20));
        return fragmentView;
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
        t.setPadding(dp(12),dp(20),dp(12),dp(8));
        body.addView(t);
    }
    private View row(String title,String subtitle,Typeface face,Boolean selected,boolean first,boolean last,Runnable click){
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
        if (subtitle!=null) labels.addView(text(subtitle,13,Theme.key_windowBackgroundWhiteGrayText));
        line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (selected!=null) {
            RadioButton radio=new RadioButton(getParentActivity());
            radio.setButtonTintList(android.content.res.ColorStateList.valueOf(color(selected?Theme.key_windowBackgroundWhiteBlueText:Theme.key_windowBackgroundWhiteGrayText)));
            radio.setChecked(selected);
            radio.setClickable(false);
            radio.setFocusable(false);
            line.addView(radio);
        }
        line.setOnClickListener(v->click.run());
        LinearLayout wrapper=column();
        wrapper.addView(line);
        wrapper.setPadding(0,0,0,dp(2));
        return wrapper;
    }

    private final android.util.LruCache<Integer,Typeface> samples=new android.util.LruCache<>(24);
    private Typeface preview(Family f){
        Typeface t=samples.get(f.id());
        if (t==null) {
            t=FontLibrary.preview(f.id(),0);
            if (t==null) return Typeface.DEFAULT;
            samples.put(f.id(),t);
        }
        return t;
    }
    private void bubbles(Typeface face){
        LinearLayout chat=column();
        chat.setBackground(shape(color(Theme.key_windowBackgroundWhite),22,22));
        chat.setPadding(dp(10),dp(10),dp(10),dp(10));
        for (int i=0;i<2;i++) {
            boolean out=i==1;
            String value=out ? tr("Съешь ещё этих мягких французских булок  12:48","The quick brown fox jumps over the lazy dog  12:48")
                : tr("Как тебе новый шрифт? Здесь есть жирный, курсив и ссылка.","How do you like the new font? Here is bold, italic and a link.");
            android.text.SpannableString span=new android.text.SpannableString(value);
            if (!out) {
                String[] words={tr("жирный","bold"),tr("курсив","italic"),tr("ссылка","link")};
                for(int j=0;j<3;j++){
                    int start=value.indexOf(words[j]);
                    if(start>=0) span.setSpan(j==2 ? new android.text.style.UnderlineSpan() : new android.text.style.StyleSpan(j+1),start,start+words[j].length(),33);
                }
            }
            TextView t=text("",16,out?Theme.key_chat_messageTextOut:Theme.key_chat_messageTextIn);
            if (out) span=new android.text.SpannableString(value.replace("  12:48","\n0123456789"));
            t.setText(span);
            t.setTypeface(face);
            t.setPadding(dp(12),dp(7),dp(12),dp(7));
            FrameLayout bubble=new FrameLayout(getParentActivity());
            bubble.setBackground(shape(color(out?Theme.key_chat_outBubble:Theme.key_chat_inBubble),15,15));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.gravity=out?Gravity.RIGHT:Gravity.LEFT;
            lp.setMargins(out?dp(30):0,out?dp(5):0,out?0:dp(30),0);
            android.text.SpannableStringBuilder message=new android.text.SpannableStringBuilder(t.getText());
            int end=message.length();
            message.append("\uFFFC");
            android.graphics.drawable.ColorDrawable spacer=new android.graphics.drawable.ColorDrawable(0);
            spacer.setBounds(0,0,dp(out?54:39),1);
            message.setSpan(new android.text.style.ImageSpan(spacer),end,end+1,33);
            SettingsLabel.set(t, message);
            bubble.addView(t,new FrameLayout.LayoutParams(-2,-2));
            TextView time=text(out?"23:09 ✓✓":"23:08",11,out?Theme.key_chat_messageTextOut:Theme.key_chat_messageTextIn);
            time.setAlpha(.72f);
            time.setPadding(0,0,dp(9),dp(5));
            bubble.addView(time,new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.RIGHT));
            chat.addView(bubble,lp);
        }
        body.addView(chat);
    }

    @Override public void onResume(){
        super.onResume();
        if (fragmentView==null) return;
        readInstalled();
        if(page!=GOOGLE) refresh();
        else Utilities.globalQueue.postRunnable(()->{
            try { FontLibrary.readCatalog(); }
            catch(Exception e){AndroidUtilities.runOnUIThread(this::error);return;}
            AndroidUtilities.runOnUIThread(()->{if(getParentActivity()!=null) refreshList();});
        });
    }
    private void readInstalled(){
        installed.clear();
        var prefs=HeartGramPrefs.prefs();
        String[] old={"",tr("Импортированный шрифт","Imported font"),"Inter","Roboto","Montserrat","Open Sans","Nunito","Lobster","Rubik","Oswald","Raleway","Manrope"};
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
            if(filter==1&&!f.cyrillic() || filter==2&&!has(f.id()) || filter>=3&&!f.category().equals(filters[filter])) continue;
            visible.add(f);
        }
        actionBar.setTitle(filter==0 ? "Google Fonts" : filters[filter]+" · "+visible.size());
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
        list.setSelection(0);
    }
    private void refresh(){
        body.removeAllViews();
        int id=FontLibrary.choice();
        int fallback=FontLibrary.fallback();
        if(page==DETAIL){
            boolean local=has(family.id());
            if(local) bubbles(preview(family));
            heading(tr("Начертания","Styles"));
            if(local){
                for(int i=0;i<8;i++){
                    java.io.File file=FontLibrary.file(family.id(),i);
                    if(!file.exists()) continue;
                    try{
                        Typeface style=Typeface.createFromFile(file);
                        String label=style.isBold() ? (style.isItalic() ? "Bold Italic" : "Bold") : (style.isItalic() ? "Italic" : "Regular");
                        TextView t=text(label+"  Aa Бб 0123",19,Theme.key_windowBackgroundWhiteBlackText,style);
                        t.setPadding(dp(16),dp(10),dp(16),dp(10));
                        body.addView(t);
                        if(Build.VERSION.SDK_INT>=26 && FontLibrary.variable(family.id(),i)){
                            Typeface bold=new Typeface.Builder(file).setFontVariationSettings("'wght' 700").setWeight(700).setItalic(style.isItalic()).build();
                            TextView b=text((style.isItalic()?"Bold Italic":"Bold")+"  Aa Бб 0123",19,Theme.key_windowBackgroundWhiteBlackText,bold);
                            b.setPadding(dp(16),dp(10),dp(16),dp(10));
                            body.addView(b);
                        }
                    }catch(RuntimeException ignored){}
                }
                body.addView(row(tr("Применить","Apply"),null,preview(family),id==family.id(),true,false,()->choose(family.id(),false)));
                body.addView(row(tr("Удалить","Remove"),null,preview(family),null,false,true,this::remove));
            } else {
                for(String path:family.paths()){
                    TextView t=text(path.contains("Italic") ? (path.contains("Bold") ? "Bold Italic" : "Italic") : path.contains("Bold") ? "Bold" : path.contains("wght") ? "Regular · Bold" : "Regular",15,Theme.key_windowBackgroundWhiteBlackText);
                    t.setPadding(dp(12),dp(8),dp(12),dp(8));
                    body.addView(t);
                }
                body.addView(row(loading?tr("Загрузка…","Downloading…"):tr("Установить","Install"),"Google Fonts",null,null,true,true,()->install(family,null)));
            }
            return;
        }
        if(page==MAIN){
            bubbles(id==0 ? (NekoConfig.typeface.Bool()?Typeface.DEFAULT:builtIn) : FontLibrary.face(400,false));
            heading(tr("Шрифт приложения","App font"));
            boolean system=NekoConfig.typeface.Bool();
            body.addView(row(tr("Встроенный","Built-in"),null,builtIn,id==0&&!system,true,false,()->choose(0,false)));
            body.addView(row(tr("Системный","System"),null,Typeface.DEFAULT,id==0&&system,false,true,()->choose(0,true)));
        } else body.addView(row(tr("Системный","System"),null,Typeface.DEFAULT,fallback==0,true,true,()->backup(0)));
        heading(tr("Мои шрифты","My fonts"));
        String backupName=tr("Системный","System");
        for(Family f:installed){
            if(f.id()==fallback) backupName=f.name();
            if(page==FALLBACK && f.id()==id) continue;
            int count=FontLibrary.styleCount(f.id());
            View v=row(f.name(),tr("Начертаний · ","Styles · ")+count,preview(f),(page==FALLBACK?fallback:id)==f.id(),f==installed.get(0),false,()->{
                if(page==FALLBACK) backup(f.id());
                else if(id==f.id()) presentFragment(new FontsActivity(DETAIL,f));
                else choose(f.id(),false);
            });
            ((ViewGroup)v).getChildAt(0).setOnLongClickListener(x->{presentFragment(new FontsActivity(DETAIL,f));return true;});
            body.addView(v);
        }
        body.addView(row(tr("Добавить шрифт","Add font"),"TTF · OTF",null,null,installed.isEmpty(),false,()->startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),PICK)));
        body.addView(row("Google Fonts",tr("Выбрать из каталога","Browse catalog"),null,null,false,true,()->presentFragment(new FontsActivity(GOOGLE,null))));
        TextView help=text(tr("Выберите до 8 файлов одного семейства за раз. Удерживайте шрифт, чтобы посмотреть начертания или удалить его.","Pick up to 8 styles from one family at a time. Hold a font to view styles or remove it."),13,Theme.key_windowBackgroundWhiteGrayText);
        help.setPadding(dp(12),dp(8),dp(12),0);
        body.addView(help);
        if(page==MAIN && id>0){
            heading(tr("Отображение","Rendering"));
            body.addView(row(tr("Насыщенность","Weight"),String.valueOf(HeartGramPrefs.prefs().getInt("font_weight",400)),Typeface.DEFAULT,null,true,Build.VERSION.SDK_INT<29,()->{
                showDialog(new AlertDialog.Builder(getParentActivity(),getResourceProvider()).setTitle(tr("Насыщенность","Weight"))
                    .setItems(new String[]{"Light · 300","Regular · 400","Medium · 500","SemiBold · 600","Bold · 700"},(d,i)->{
                        HeartGramPrefs.prefs().edit().putInt("font_weight",300+i*100).apply();
                        changed();
                    }).create());
            }));
            if(Build.VERSION.SDK_INT>=29) body.addView(row(tr("Запасной шрифт","Fallback font"),backupName,Typeface.DEFAULT,null,false,true,()->presentFragment(new FontsActivity(FALLBACK,null))));
        }
    }

    private void choose(int id,boolean system){
        NekoConfig.typeface.setConfigBool(system);
        var editor=HeartGramPrefs.prefs().edit().putInt("font_choice",id);
        if(id==FontLibrary.fallback()) editor.remove("font_fallback");
        editor.apply();
        changed();
    }
    private void backup(int id){
        HeartGramPrefs.prefs().edit().putInt("font_fallback",id).apply();
        changed();
    }
    private void changed(){
        FontLibrary.reset();
        refresh();
        BulletinFactory.of(this).createSimpleBulletin(R.raw.info,org.telegram.messenger.LocaleController.getString(R.string.OEAppearanceNeedRestart),
                org.telegram.messenger.LocaleController.getString(R.string.OEAppearanceRestartNow),()->{
                    var activity=getParentActivity();
                    if(activity!=null) AppRestartHelper.triggerRebirth(activity,new Intent(activity,LaunchActivity.class));
                }).show();
    }
    private void remove(){
        showDialog(new AlertDialog.Builder(getParentActivity(),getResourceProvider()).setTitle(family.name())
            .setMessage(tr("Удалить семейство с устройства?","Remove family from device?"))
            .setPositiveButton(tr("Удалить","Remove"),(d,w)->{
                int id=family.id();
                for(int i=0;i<8;i++) FontLibrary.file(id,i).delete();
                var editor=HeartGramPrefs.prefs().edit().remove("font_name_"+id).remove("font_axes_"+id);
                if(FontLibrary.choice()==id) editor.remove("font_choice");
                if(FontLibrary.fallback()==id) editor.remove("font_fallback");
                editor.apply();
                FontLibrary.reset();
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
        install(new Family(id,name,"",false,null),uris);
    }
    private void install(Family f,ArrayList<Uri> uris){
        if(loading) return;
        loading=true;
        refresh();
        Utilities.externalNetworkQueue.postRunnable(()->{
            try{
                FontLibrary.install(f,uris);
                AndroidUtilities.runOnUIThread(()->{
                    loading=false;
                    if(getParentActivity()==null) return;
                    readInstalled();
                    refresh();
                    if(page!=DETAIL) presentFragment(new FontsActivity(DETAIL,f));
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
