package com.gathin.tvhome;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** Local Spotify session only. No account credentials, network requests or notification storage. */
public final class SpotifyWidget extends LinearLayout {
    public static final class AccessService extends NotificationListenerService {}
    private static final String TV="com.spotify.tv.android", MOBILE="com.spotify.music";
    private final Activity activity;
    private final MediaSessionManager manager;
    private final ComponentName access;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final TextView track, artist, open, previous, play, next;
    private final TextView elapsed, remaining;
    private final LinearLayout timeRow;
    private final ImageView art;
    private final ProgressBar progress;
    private boolean started, denied;
    private MediaController controller;
    private MediaMetadata displayed;
    private final Runnable tick=new Runnable(){public void run(){updateProgress();}};
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions=this::select;
    private final MediaController.Callback callback=new MediaController.Callback(){
        @Override public void onMetadataChanged(MediaMetadata m){render();}
        @Override public void onPlaybackStateChanged(PlaybackState s){render();}
        @Override public void onSessionDestroyed(){detachController();readSessions();}
    };

    SpotifyWidget(Activity a, boolean interactive, int height){
        super(a);activity=a;
        manager=(MediaSessionManager)a.getSystemService(Context.MEDIA_SESSION_SERVICE);
        access=new ComponentName(a,AccessService.class);
        setOrientation(VERTICAL);setGravity(Gravity.CENTER_VERTICAL);
        TextView header=text("Spotify",12,new Design(activity).accent);header.setTypeface(new Design(activity).face);
        android.graphics.drawable.Drawable mark=a.getDrawable(R.drawable.spotify_mark);if(mark!=null){mark.setBounds(0,0,dp(15),dp(15));header.setCompoundDrawablesRelative(mark,null,null,null);header.setCompoundDrawablePadding(dp(5));}
        addView(header,new LayoutParams(-1,-2));
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        art=new ImageView(a);art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable cover=new GradientDrawable();cover.setColor(0xff36363c);cover.setCornerRadius(dp(9));
        art.setBackground(cover);art.setClipToOutline(true);
        int edge=dp(interactive?48:Math.max(28,Math.min(42,height-30)));
        LayoutParams artParams=new LayoutParams(edge,edge);artParams.rightMargin=dp(8);row.addView(art,artParams);
        LinearLayout info=new LinearLayout(a);info.setOrientation(VERTICAL);
        track=text("Нет воспроизведения",interactive?16:14,Color.WHITE);
        track.setTypeface(new Design(activity).face);
        artist=text("Откройте Spotify",12,0xffc7c7cc);
        info.addView(track);info.addView(artist);row.addView(info,new LayoutParams(0,-2,1));
        LayoutParams rowParams=new LayoutParams(-1,-2);rowParams.topMargin=dp(4);addView(row,rowParams);
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff83dba9));progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33ffffff));
        LayoutParams progressParams=new LayoutParams(-1,dp(4));progressParams.topMargin=dp(4);addView(progress,progressParams);
        timeRow=new LinearLayout(a);timeRow.setGravity(Gravity.CENTER_VERTICAL);
        elapsed=text("0:00",10,0xffc4c4cc);remaining=text("−0:00",10,0xffc4c4cc);remaining.setGravity(Gravity.END);
        timeRow.addView(elapsed,new LayoutParams(0,-2,1));timeRow.addView(remaining,new LayoutParams(0,-2,1));
        if(interactive)addView(timeRow,new LayoutParams(-1,-2));
        previous=button("","Предыдущий трек",()->command(0));icon(previous,R.drawable.media_previous);
        play=button("","Воспроизведение или пауза",()->command(1));icon(play,R.drawable.media_play);
        next=button("","Следующий трек",()->command(2));icon(next,R.drawable.media_next);
        open=button("Открыть","Открыть Spotify",()->{if(denied)openAccess(a);else openSpotify(a);});
        if(interactive){
            LinearLayout buttons=new LinearLayout(a);buttons.setGravity(Gravity.CENTER_VERTICAL);
            for(TextView b:new TextView[]{previous,play,next,open}){
                LayoutParams lp=new LayoutParams(0,dp(32),b==open?1.7f:1f);lp.setMargins(dp(2),dp(2),dp(2),0);buttons.addView(b,lp);
            }addView(buttons,new LayoutParams(-1,-2));
        }
        render();
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp,int color){
        TextView t=new TextView(activity);t.setText(value);t.setTextSize(sp);t.setTypeface(new Design(activity).face);t.setTextColor(color==Color.WHITE?new Design(activity).text:color);
        t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);t.setIncludeFontPadding(false);return t;
    }
    private TextView button(String title,String description,Runnable click){
        TextView t=text(title,13,Color.WHITE);t.setGravity(Gravity.CENTER);t.setContentDescription(description);
        t.setBackground(new Design(activity).row(activity,14));t.setTextColor(new Design(activity).ink());t.setFocusable(true);t.setClickable(true);
        t.setOnClickListener(v->click.run());return t;
    }
    private void icon(TextView button,int id){
        android.graphics.drawable.Drawable glyph=activity.getDrawable(id);
        if(glyph==null)return;glyph=glyph.mutate();glyph.setBounds(0,0,dp(19),dp(19));
        button.setCompoundDrawables(null,glyph,null,null);button.setCompoundDrawableTintList(new Design(activity).ink());
    }
    private static String time(long millis){long s=Math.max(0,millis/1000);return String.format(java.util.Locale.ROOT,"%d:%02d",s/60,s%60);}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(getWindowVisibility()==VISIBLE)start();}
    @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(track==null)return;
        if(visibility==VISIBLE&&isAttachedToWindow())start();else stop();
    }
    private void start(){
        if(started||manager==null)return;
        try{
            manager.addOnActiveSessionsChangedListener(sessions,access,handler);
            started=true;denied=false;readSessions();
        }catch(SecurityException e){denied=true;render();}
    }
    private void stop(){
        handler.removeCallbacks(tick);
        if(started&&manager!=null)try{manager.removeOnActiveSessionsChangedListener(sessions);}catch(RuntimeException ignored){}
        started=false;detachController();displayed=null;art.setImageDrawable(null);
    }
    private void readSessions(){
        if(!started||manager==null)return;
        try{denied=false;select(manager.getActiveSessions(access));}
        catch(SecurityException e){denied=true;detachController();render();}
    }
    private void select(List<MediaController> list){
        if(!started)return;
        MediaController selected=null;
        if(list!=null)for(MediaController c:list){
            if(!TV.equals(c.getPackageName())&&!MOBILE.equals(c.getPackageName()))continue;
            if(selected==null)selected=c;
            PlaybackState state=c.getPlaybackState();
            if(state!=null&&state.getState()==PlaybackState.STATE_PLAYING){selected=c;break;}
        }
        if(controller!=null&&selected!=null&&controller.getSessionToken().equals(selected.getSessionToken())){render();return;}
        detachController();controller=selected;
        if(controller!=null)controller.registerCallback(callback,handler);
        render();
    }
    private void detachController(){
        if(controller!=null){try{controller.unregisterCallback(callback);}catch(RuntimeException ignored){}controller=null;}
        displayed=null;handler.removeCallbacks(tick);
    }
    private static String value(MediaMetadata m,String key,String fallback){
        String s=m==null?null:m.getString(key);return TextUtils.isEmpty(s)?fallback:s;
    }
    private PlaybackState state(){return controller==null?null:controller.getPlaybackState();}
    private static boolean playing(PlaybackState s){return s!=null&&s.getState()==PlaybackState.STATE_PLAYING;}
    private void availability(TextView t,boolean enabled){t.setEnabled(enabled);t.setFocusable(enabled);t.setAlpha(enabled?1f:.38f);}
    private void render(){
        if(track==null||progress==null||open==null)return;
        MediaMetadata m=controller==null?null:controller.getMetadata();
        PlaybackState s=state();boolean active=controller!=null;
        track.setText(value(m,MediaMetadata.METADATA_KEY_TITLE,denied?"Нужен доступ к медиа":"Нет воспроизведения"));
        artist.setText(value(m,MediaMetadata.METADATA_KEY_ARTIST,denied?"В настройках уведомлений":"Откройте Spotify"));
        if(displayed!=m||m==null){
            Bitmap bitmap=m==null?null:m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if(bitmap==null&&m!=null)bitmap=m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            art.setImageBitmap(bitmap);displayed=m;
        }
        long actions=s==null?0:s.getActions();
        availability(previous,active&&(actions&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0);
        availability(next,active&&(actions&PlaybackState.ACTION_SKIP_TO_NEXT)!=0);
        availability(play,active&&(actions&(PlaybackState.ACTION_PLAY_PAUSE|(playing(s)?PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY)))!=0);
        icon(play,playing(s)?R.drawable.media_pause:R.drawable.media_play);play.setContentDescription(playing(s)?"Пауза":"Воспроизвести");open.setText(denied?"Доступ":"Открыть");
        open.setContentDescription(denied?"Разрешить доступ к медиа Spotify":"Открыть Spotify");
        updateProgress();
    }
    private void updateProgress(){
        handler.removeCallbacks(tick);
        MediaMetadata m=displayed;PlaybackState s=state();
        long duration=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if(duration<=0||s==null||s.getPosition()<0){progress.setVisibility(GONE);timeRow.setVisibility(GONE);return;}
        double position=s.getPosition();
        if(playing(s)&&s.getLastPositionUpdateTime()>0){
            position+=Math.max(0,SystemClock.elapsedRealtime()-s.getLastPositionUpdateTime())*(double)s.getPlaybackSpeed();
        }
        position=Math.max(0,Math.min(duration,position));
        progress.setVisibility(VISIBLE);timeRow.setVisibility(VISIBLE);
        elapsed.setText(time((long)position));remaining.setText("−"+time(duration-(long)position));
        progress.setProgress((int)(position/duration*1000));
        if(started&&playing(s)&&getWindowVisibility()==VISIBLE)handler.postDelayed(tick,1000);
    }
    private void command(int action){
        MediaController c=controller;PlaybackState s=state();if(c==null||s==null)return;
        try{
            MediaController.TransportControls t=c.getTransportControls();
            if(action==0)t.skipToPrevious();else if(action==2)t.skipToNext();
            else if(playing(s))t.pause();else t.play();
        }catch(RuntimeException e){Toast.makeText(activity,"Spotify недоступен",Toast.LENGTH_SHORT).show();}
    }
    static void openAccess(Activity a){
        try{a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(RuntimeException e){Toast.makeText(a,"Телевизор не открыл настройки доступа к уведомлениям",Toast.LENGTH_LONG).show();}
    }
    static void openSpotify(Activity a){
        for(String pkg:new String[]{TV,MOBILE}){
            Intent i=a.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if(i==null)i=a.getPackageManager().getLaunchIntentForPackage(pkg);
            if(i!=null)try{a.startActivity(i);return;}catch(RuntimeException ignored){}
        }
        Toast.makeText(a,"Spotify не установлен",Toast.LENGTH_SHORT).show();
    }
}
