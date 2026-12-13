package com.gathin.tvhome;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.view.View;
import android.widget.TextClock;

/** Clips only the bottom of the clock glyphs, never the date or controls. */
final class DepthTextClock extends TextClock {
    private final View root;
    private final SceneSettings settings;
    private final int[] a=new int[2],b=new int[2];
    private final Path clip=new Path();
    private Object cachedIdentity;
    private float[] cachedManual;
    private long cachedRevision=-1;
    DepthTextClock(Context c,View root,SceneSettings settings){super(c);this.root=root;this.settings=settings;}
    @Override protected void onDraw(Canvas canvas){
        Object tag=root.getTag(R.id.unvrsl_depth_line);
        if(Boolean.TRUE.equals(root.getTag(R.id.unvrsl_low_power))||!settings.depth()||(!"cinema".equals(settings.layout())&&!"horizon".equals(settings.layout()))||getHeight()==0||root.getWidth()==0){super.onDraw(canvas);return;}
        Object identity=root.getTag(R.id.unvrsl_wallpaper_identity);
        long revision=DepthMaskEditor.revision();
        if(!java.util.Objects.equals(cachedIdentity,identity)||cachedRevision!=revision){
            cachedIdentity=identity;cachedRevision=revision;
            cachedManual=identity instanceof String?DepthMaskEditor.line(getContext(),(String)identity):null;
        }
        float[] line=cachedManual!=null?cachedManual:tag instanceof float[]?(float[])tag:null;
        if(line==null||line.length<2){super.onDraw(canvas);return;}
        root.getLocationOnScreen(a);getLocationOnScreen(b);
        float offsetX=a[0]-b[0],offsetY=a[1]-b[1];
        float step=root.getWidth()/(float)(line.length-1);
        float coverage=0;int count=0;
        for(int i=0;i<line.length;i++){
            float x=offsetX+i*step;
            if(x<0||x>getWidth())continue;
            float y=offsetY+line[i]*root.getHeight();
            coverage+=Math.max(0,Math.min(1,1-y/getHeight()));count++;
        }
        if(count==0||coverage/count<.025f||coverage/count>.24f){super.onDraw(canvas);return;}
        clip.reset();clip.moveTo(offsetX,-getHeight());
        clip.lineTo(offsetX,offsetY+line[0]*root.getHeight());
        for(int i=1;i<line.length;i++)clip.lineTo(offsetX+i*step,offsetY+line[i]*root.getHeight());
        clip.lineTo(offsetX+root.getWidth(),-getHeight());clip.close();
        int save=canvas.save();canvas.clipPath(clip);super.onDraw(canvas);canvas.restoreToCount(save);
    }
}