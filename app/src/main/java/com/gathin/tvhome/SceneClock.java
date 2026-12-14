package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Bounded, non-focusable information layout. The upstream app grid is never reparented. */
final class SceneClock {
    private final Activity activity;
    private final FrameLayout root;
    private final SceneSettings settings;
    private final HubData data;
    private final SharedPreferences preferences;
    private final LinearLayout layer,clockBox,mainRow,bottom;
    private final View oledBackground;
    private final TextClock clock,date;
    private final TextView greeting,weatherBrief;
    private boolean horizon;
    private final Runnable greetingTick=new Runnable(){
        public void run(){
            if(!running||!horizon)return;
            updateGreeting();
            handler.postDelayed(this,60000-System.currentTimeMillis()%60000);
        }
    };
    void updateGreeting(){
        if(!horizon)return;
        int p=data.profile();
        greeting.setText(Horizon.greeting(java.time.LocalTime.now().getHour(),data.get(p,"greetingName")));
        String z=data.zone(p,"weather","horizon");
        String w="hub".equals(z)&&data.fresh(p,"weather",1800000L)?Horizon.brief(data.get(p,"weather")):"";
        w=w.replace("Переменная облачность","Облачно");
        weatherBrief.setText(w.isEmpty()?"":"  ·  "+w);
        weatherBrief.setVisibility(w.isEmpty()?View.GONE:View.VISIBLE);
        boolean light=false;
        Object texture=root.getTag(R.id.unvrsl_frost_texture);
        if(texture instanceof android.graphics.Bitmap){
            android.graphics.Bitmap b=(android.graphics.Bitmap)texture;
            if(!b.isRecycled()){
                int x="left".equals(settings.position())||"auto".equals(settings.position())?1:"right".equals(settings.position())?3:2;
                float sum=0;
                for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
                    int px=(4*x+dx*2)*b.getWidth()/16,py=(5+dy)*b.getHeight()/16;
                    sum+=Color.luminance(b.getPixel(px,py));
                }
                light=sum/9>.34f;
            }
        }
        Integer curated=BuiltinWallpapers.clockColor(activity,root.getTag(R.id.unvrsl_wallpaper_identity));
        if(curated!=null)light=Color.luminance(curated)<.25f;
        clock.setTextColor(curated!=null?curated:light?0xc21b3044:0xe6ffffff);
        clock.setShadowLayer(4,0,2,light?0x24ffffff:0x55000000);
        for(TextView t:new TextView[]{greeting,date,weatherBrief}){
            t.setTextColor(curated!=null?curated:light?0xff243345:0xfff7f9ff);
            t.setShadowLayer(3,0,1,light?0x40ffffff:0x80000000);
        }
    }
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->schedule();
    private final Runnable redraw=()->render();
    private int step;
    private String renderedLayout="";
    boolean scheduleChanged(){return !settings.layout().equals(renderedLayout);}
    private boolean running,timeValid=true;
    private final Runnable tick=new Runnable(){public void run(){
        if(!running)return;
        int[][] offsets={{0,0},{4,0},{4,4},{0,4},{-4,4},{-4,0},{-4,-4},{0,-4},{4,-4}};
        int[] p=offsets[++step%offsets.length];clockBox.setTranslationX(p[0]);clockBox.setTranslationY(p[1]);handler.postDelayed(this,90000);
    }};
    SceneClock(Activity a,FrameLayout root,String format){
        activity=a;this.root=root;settings=new SceneSettings(a);data=new HubData(a);
        preferences=a.getSharedPreferences("unvrsl_hub",Context.MODE_PRIVATE);
        oledBackground=new View(a);oledBackground.setBackgroundColor(Color.BLACK);
        oledBackground.setTag("unvrsl_fixed_wallpaper");oledBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        View scrim=root.findViewById(R.id.heroScrim);
        root.addView(oledBackground,Math.max(0,root.indexOfChild(scrim)+1),new FrameLayout.LayoutParams(-1,-1));
        layer=new LinearLayout(a);layer.setOrientation(LinearLayout.VERTICAL);layer.setGravity(Gravity.CENTER_HORIZONTAL);
        layer.setFocusable(false);layer.setClickable(false);layer.setClipChildren(false);
        mainRow=new LinearLayout(a);mainRow.setGravity(Gravity.CENTER_VERTICAL);mainRow.setOrientation(LinearLayout.HORIZONTAL);mainRow.setClipChildren(false);
        bottom=new LinearLayout(a);bottom.setGravity(Gravity.CENTER);bottom.setOrientation(LinearLayout.HORIZONTAL);
        clockBox=new LinearLayout(a);clockBox.setOrientation(LinearLayout.VERTICAL);clockBox.setGravity(Gravity.CENTER);
        clock=new DepthTextClock(a,root,settings);clock.setFormat12Hour("h:mm a");clock.setFormat24Hour("HH:mm");
        if("12".equals(format))clock.setFormat24Hour("h:mm a");
        if("24".equals(format))clock.setFormat12Hour("HH:mm");
        clock.setTypeface(LocalClockFont.face(activity,settings.font()));clock.setTextColor(Color.WHITE);
        clock.setIncludeFontPadding(false);clock.setSingleLine(true);clock.setGravity(Gravity.CENTER);
        clock.setShadowLayer(5,0,2,0x66000000);
        date=new TextClock(a);date.setFormat12Hour("EEEE, d MMMM");date.setFormat24Hour("EEEE, d MMMM");date.setTextColor(0xffe6edf2);date.setTextSize(18);date.setGravity(Gravity.CENTER);
        date.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));date.setLetterSpacing(.035f);date.setIncludeFontPadding(false);
        clock.setLetterSpacing(-.045f);
        date.setSingleLine(true);date.setEllipsize(android.text.TextUtils.TruncateAt.END);
        greeting=new TextView(a);greeting.setGravity(Gravity.CENTER);
        greeting.setIncludeFontPadding(false);greeting.setSingleLine();greeting.setEllipsize(android.text.TextUtils.TruncateAt.END);
        clockBox.addView(greeting,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout caption=new LinearLayout(a);caption.setGravity(Gravity.CENTER);
        weatherBrief=new TextView(a);weatherBrief.setSingleLine();weatherBrief.setIncludeFontPadding(false);
        caption.addView(date,new LinearLayout.LayoutParams(-2,-2));
        caption.addView(weatherBrief,new LinearLayout.LayoutParams(-2,-2));
        clockBox.addView(caption,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams timeParams=new LinearLayout.LayoutParams(-1,-2);timeParams.topMargin=dp(3);clockBox.addView(clock,timeParams);
        LinearLayout.LayoutParams underParams=new LinearLayout.LayoutParams(-1,-2);underParams.topMargin=dp(8);clockBox.addView(bottom,underParams);
        float height=a.getResources().getConfiguration().screenHeightDp;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,dp((int)(height*.48f)),Gravity.TOP);
        lp.setMargins(dp(52),dp((int)Math.max(54,height*.14f)),dp(52),0);
        // Added after the native layout; no touch or focus target overlays the app grid.
        root.addView(layer,lp);
        layer.addView(mainRow,new LinearLayout.LayoutParams(-1,0,1));
        // Under-clock widgets stay inside the clock column, not in a separate full-width row.
        clock.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->depthChanged());
        render();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private void schedule(){handler.removeCallbacks(redraw);handler.post(redraw);}
    private LinearLayout zone(){LinearLayout z=new LinearLayout(activity);z.setOrientation(LinearLayout.VERTICAL);z.setGravity(Gravity.CENTER_VERTICAL);return z;}
    private LinearLayout widget(String key,int p,boolean under,int height){
        Design theme=new Design(activity);
        LinearLayout tile=zone();
        tile.setGravity(under?Gravity.TOP|Gravity.CENTER_HORIZONTAL:Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(10),dp(5),dp(10),dp(5));
        String style=data.style(p,key);
        if("glass".equals(style))tile.setBackground(new AdaptiveGlass.Surface(tile,root,settings.glass(),dp(18)));
        else if("solid".equals(style)){
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff000000|theme.tint,0xff19191e});
            bg.setCornerRadius(dp(18));bg.setStroke(dp(1),0x2affffff);tile.setBackground(bg);
        }
        if("spotify".equals(key)){
            tile.addView(new SpotifyWidget(activity,false,height),new LinearLayout.LayoutParams(-1,-1));
            return tile;
        }
        int gravity=under?Gravity.CENTER:Gravity.START|Gravity.CENTER_VERTICAL;
        TextView title=new TextView(activity);
        title.setTypeface(theme.face);
        if(height>=82){
            int icon="weather".equals(key)?R.drawable.hub_weather:"notes".equals(key)?R.drawable.hub_note:R.drawable.hub_rates;
            android.graphics.drawable.Drawable glyph=activity.getDrawable(icon);
            if(glyph!=null){
                glyph.mutate().setTint(theme.accent);glyph.setBounds(0,0,dp(16),dp(16));title.setCompoundDrawablesRelative(glyph,null,null,null);
                title.setCompoundDrawablePadding(dp(5));
            }
        }
        String label=ScenePolicy.NAMES[SceneSettings.index(key,ScenePolicy.KEYS)];
        boolean rates="fx".equals(key);
        String summary=rates?RateOptions.display(data,p,false,true):data.summary(p,key);
        if(rates&&!data.get(p,"fx_optin").isEmpty()&&RateOptions.stale(data,p))label+=" · не обновлено";
        if(rates&&label.contains(" · "))label="Курсы · кэш";
        title.setText(label);
        title.setTextColor(0xffe5e5ea);title.setGravity(gravity);title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);title.setShadowLayer(2,0,1,0x55000000);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.min(13,height*.19f));
        tile.addView(title,new LinearLayout.LayoutParams(under?-2:-1,-2));
        TextView body=new TextView(activity);
        body.setText(rates?RateOptions.styled(activity,summary,12):summary);body.setTypeface(theme.face);body.setTextColor(theme.text);
        body.setGravity(under?Gravity.TOP|Gravity.CENTER_HORIZONTAL:gravity);body.setIncludeFontPadding(false);body.setShadowLayer(2,0,1,0x55000000);
        body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.setMaxLines(height<76?2:3);
        int max=Math.max(12,Math.round(("weather".equals(key)?21:"fx".equals(key)?15:17)*data.sizeFactor(p,key)));
        body.setAutoSizeTextTypeUniformWithConfiguration(11,max,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        LinearLayout.LayoutParams detail=new LinearLayout.LayoutParams(-1,0,1);detail.topMargin=dp(3);
        tile.addView(body,detail);
        return tile;
    }
    private void render(){
        Design design=new Design(activity);
        date.setTypeface(design.face);
        greeting.setTypeface(design.face);
        weatherBrief.setTypeface(design.face);
        mainRow.removeAllViews();bottom.removeAllViews();
        int p=data.profile();String layout=settings.layout();renderedLayout=layout;
        boolean oled="oled".equals(layout);
        oledBackground.setVisibility(oled?View.VISIBLE:View.GONE);root.setTag(R.id.unvrsl_oled_mode,oled);
        clock.setTextColor(oled?0xffb0b0b0:design.text);date.setTextColor(oled?0xff8a8a8a:0xffe6edf2);
        LinearLayout left=zone(),right=zone();
        int l=0,r=0,n=0;
        for(String key:ScenePolicy.KEYS){
            switch(data.zone(p,key,layout)){
                case "left":l++;break;
                case "right":r++;break;
                case "bottom":n++;break;
            }
        }
        boolean custom=replacesHeader();
        View nativeHeader=root.findViewById(R.id.leftBlock);
        if(nativeHeader!=null)nativeHeader.setAlpha(custom?0f:1f);
        String anchor=ScenePolicy.anchor(layout,settings.position());
        android.content.res.Configuration config=activity.getResources().getConfiguration();
        int h=config.screenHeightDp;
        SceneGeometry g=new SceneGeometry(config.screenWidthDp-104,h,anchor,l>0,r>0,n);
        for(String key:ScenePolicy.KEYS){
            String z=data.zone(p,key,layout);
            if(!ScenePolicy.home(z))continue;
            boolean under="bottom".equals(z);
            LinearLayout parent=under?bottom:"left".equals(z)?left:right;
            int count=under?n:parent==left?l:r;
            int height=under?g.cardHeight:Math.min(134,(int)(h*.48f/count)-8);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(under?0:-1,dp(height),under?1:0);
            if(under)lp.leftMargin=parent.getChildCount()==0?0:dp(8);
            else lp.setMargins(dp(4),dp(4),dp(4),dp(4));
            parent.addView(widget(key,p,under,height),lp);
        }
        horizon="horizon".equals(layout);
        handler.removeCallbacks(greetingTick);
        greeting.setVisibility(horizon?View.VISIBLE:View.GONE);
        weatherBrief.setVisibility(View.GONE);
        if(horizon){
            updateGreeting();
            if(running)handler.postDelayed(greetingTick,60000-System.currentTimeMillis()%60000);
        }else{
            date.setShadowLayer(0,0,0,0);
            clock.setShadowLayer(5,0,2,0x66000000);
        }
        clock.setTextScaleX(horizon&&!"dot".equals(settings.font())?.76f:1f);
        clock.setLetterSpacing("dot".equals(settings.font())?.025f:horizon?-.035f:-.045f);
        int nominal=horizon?178:"ambient".equals(layout)?48:"compact".equals(layout)?88:"oled".equals(layout)?78:layout.startsWith("studio")?110:145;
        float cap=Math.min(nominal*settings.size()/100f,h*(n>0?.19f:horizon?.34f:.31f));
        android.text.TextPaint measure=new android.text.TextPaint(clock.getPaint());
        measure.setTextSize(100);
        float ratio=Math.max(horizon?1.95f:2.6f,measure.measureText((clock.is24HourModeEnabled()?clock.getFormat24Hour():clock.getFormat12Hour()).toString().contains("a")?"12:58 PM":"20:58")/100);
        float size=Math.min(cap,(g.column-12)/ratio);
        int unit=android.util.TypedValue.COMPLEX_UNIT_DIP;
        android.graphics.Paint.FontMetrics fm=measure.getFontMetrics();
        float captionSize=Math.min(16,Math.max(10,(g.column-20)/25f));
        greeting.setTextSize(unit,captionSize);
        weatherBrief.setTextSize(unit,captionSize);
        float remaining=h*.48f-(horizon?captionSize*1.3f:0)-(n>0?g.cardHeight+8:0)-Math.max(20,Math.min(30,size*.24f))-6;
        size=Math.max(12,Math.min(size,remaining*100f/Math.max(100f,fm.descent-fm.ascent)));
        clock.setTextSize(unit,size);
        date.setTextSize(unit,horizon?captionSize:Math.max(13,Math.min(22,size*.17f)));
        int block=Math.min(g.column,Math.max(g.strip,Math.max(240,(int)Math.ceil(size*ratio)+12)));
        if(horizon)block=Math.min(g.column,Math.max(block,388));
        date.setMaxWidth(dp(horizon&&weatherBrief.getVisibility()==View.VISIBLE?(int)(block*.57f):block));
        weatherBrief.setMaxWidth(dp((int)(block*.42f)));
        weatherBrief.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int align="left".equals(anchor)?Gravity.LEFT:"right".equals(anchor)?Gravity.RIGHT:Gravity.CENTER_HORIZONTAL;
        // Anchor the entire stack. Children share its centre even with mixed widget sizes.
        int ink=horizon&&n==0?align:Gravity.CENTER_HORIZONTAL;
        greeting.setGravity(ink);clock.setGravity(ink);
        ((LinearLayout)date.getParent()).setGravity(ink|Gravity.CENTER_VERTICAL);
        mainRow.setGravity(align|Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams strip=new LinearLayout.LayoutParams(dp(g.strip),dp(g.cardHeight));
        strip.topMargin=dp(8);bottom.setLayoutParams(strip);
        bottom.setVisibility(n>0?View.VISIBLE:View.GONE);
        clockBox.setVisibility(custom&&timeValid?View.VISIBLE:View.INVISIBLE);
        if(g.reserveLeft)mainRow.addView(left,new LinearLayout.LayoutParams(dp(g.side),-1));
        if("right".equals(anchor))mainRow.addView(new View(activity),new LinearLayout.LayoutParams(0,1,1));
        mainRow.addView(clockBox,new LinearLayout.LayoutParams(dp(block),-1));
        if("left".equals(anchor))mainRow.addView(new View(activity),new LinearLayout.LayoutParams(0,1,1));
        if(g.reserveRight)mainRow.addView(right,new LinearLayout.LayoutParams(dp(g.side),-1));
        layer.setVisibility(custom||l+r>0?View.VISIBLE:View.GONE);
        depthChanged();
    }
    private final Runnable alignDepth=this::alignDepthNow;
    private void alignDepthNow(){
        if(!"oled".equals(settings.layout())&&!horizon){
            Integer curated=BuiltinWallpapers.clockColor(activity,root.getTag(R.id.unvrsl_wallpaper_identity));
            if(curated!=null){clock.setTextColor(curated);date.setTextColor(curated);clock.setShadowLayer(3,0,1,Color.luminance(curated)<.25f?0x24ffffff:0x66000000);}
            else{clock.setTextColor(new Design(activity).text);date.setTextColor(0xffe6edf2);clock.setShadowLayer(5,0,2,0x66000000);}
        }
        if(clock instanceof DepthTextClock)((DepthTextClock)clock).alignStack(clockBox,bottom);
    }
    void depthChanged(){clock.removeCallbacks(alignDepth);clock.post(alignDepth);}
    void refreshAppearance(){
        String format=activity.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE).getString(Config.CLOCK_FORMAT_KEY,"system");
        clock.setFormat12Hour("24".equals(format)?"HH:mm":"h:mm a");
        clock.setFormat24Hour("12".equals(format)?"h:mm a":"HH:mm");
        clock.setTypeface(LocalClockFont.face(activity,settings.font()));
        handler.removeCallbacks(tick);clockBox.setTranslationX(0);clockBox.setTranslationY(0);
        render();
        if(running&&"oled".equals(settings.layout()))handler.postDelayed(tick,90000);
    }
    boolean replacesHeader(){
        if(!"native".equals(settings.layout()))return true;
        if(!StartupGuard.active(activity))
            for(String key:ScenePolicy.KEYS)if("bottom".equals(data.zone(data.profile(),key,"native")))return true;
        return false;
    }
    void setTimeValid(boolean v){timeValid=v;clockBox.setVisibility(v&&replacesHeader()?View.VISIBLE:View.INVISIBLE);}
    void start(){
        if(running)return;running=true;preferences.registerOnSharedPreferenceChangeListener(listener);render();
        if("oled".equals(settings.layout()))handler.postDelayed(tick,90000);
    }
    void stop(){running=false;clock.removeCallbacks(alignDepth);handler.removeCallbacks(greetingTick);preferences.unregisterOnSharedPreferenceChangeListener(listener);handler.removeCallbacks(tick);handler.removeCallbacks(redraw);clockBox.setTranslationX(0);clockBox.setTranslationY(0);}
}
