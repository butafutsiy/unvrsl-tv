package com.gathin.tvhome;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.view.View;
import android.widget.TextClock;

/** Clip the clock glyphs along the image skyline, in unscaled Home coordinates. */
final class DepthTextClock extends TextClock {
    private final View root;
    private final SceneSettings settings;
    private final Path clip=new Path();
    private Object cachedIdentity;
    private float[] cachedManual;
    private long cachedRevision=-1;
    DepthTextClock(Context c,View root,SceneSettings settings){super(c);this.root=root;this.settings=settings;}
    private boolean enabled(){
        String layout=settings.layout();
        return settings.depth()&&("cinema".equals(layout)||"horizon".equals(layout));
    }
    private float[] line(){
        Object identity=root.getTag(R.id.unvrsl_wallpaper_identity);
        long revision=DepthMaskEditor.revision();
        if(!java.util.Objects.equals(cachedIdentity,identity)||cachedRevision!=revision){
            cachedIdentity=identity;cachedRevision=revision;
            cachedManual=identity instanceof String?DepthMaskEditor.line(getContext(),(String)identity):null;
        }
        Object tag=root.getTag(R.id.unvrsl_depth_line);
        return cachedManual!=null?cachedManual:tag instanceof float[]?(float[])tag:null;
    }
    private boolean packaged(){
        Object tag=root.getTag(R.id.unvrsl_depth_line);
        return tag instanceof float[]&&((float[])tag).length==193;
    }
    // Root itself may be scaled and translated by the live editor. Its transform is deliberately excluded.
    private float position(View view,boolean horizontal){
        float p=0;View v=view;
        while(v!=root&&v.getParent() instanceof View){
            View parent=(View)v.getParent();
            p+=horizontal?v.getX()-parent.getScrollX():v.getY()-parent.getScrollY();
            v=parent;
        }
        return p;
    }
    private float imageWidth(){return Math.max(root.getWidth(),root.getHeight()*16f/9f);}
    private float imageHeight(){return Math.max(root.getHeight(),root.getWidth()*9f/16f);}
    private float imageLeft(){return (root.getWidth()-imageWidth())/2f;}
    private float imageTop(){return (root.getHeight()-imageHeight())/2f;}
    private float skyline(float[] line,float x){
        float at=Math.max(0,Math.min(line.length-1,(x-imageLeft())/imageWidth()*(line.length-1)));
        int i=Math.min(line.length-2,(int)at);float f=at-i;
        return imageTop()+imageHeight()*(line[i]*(1-f)+line[i+1]*f);
    }
    /** For the curated wallpapers, gently align the complete clock stack to the actual ridge. */
    void alignStack(View stack,View widgets){
        if(!enabled()||!packaged()){if(!"oled".equals(settings.layout()))stack.setTranslationY(0);return;}
        float[] line=line();if(line==null||getWidth()==0||getHeight()==0||root.getHeight()==0)return;
        float x=position(this,true), y=position(this,false)-stack.getTranslationY();
        float sum=0;
        for(int i=0;i<17;i++)sum+=skyline(line,x+getWidth()*(i+.5f)/17f);
        float shift=sum/17-y-getHeight()*.84f;
        float topLimit=root.getHeight()*.085f-y;
        float base=widgets.getVisibility()==View.VISIBLE?position(widgets,false)-stack.getTranslationY()+widgets.getHeight():y+getHeight();
        float bottomLimit=root.getHeight()*.69f-base;
        float bound=root.getHeight()*.16f;
        float low=Math.max(-bound,topLimit),high=Math.min(bound,bottomLimit);
        stack.setTranslationY(low<=high?Math.max(low,Math.min(high,shift)):0);
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        if(!enabled()||getHeight()==0||root.getWidth()==0||(!packaged()&&Boolean.TRUE.equals(root.getTag(R.id.unvrsl_low_power)))){super.onDraw(canvas);return;}
        float[] line=line();
        if(line==null||line.length<2){super.onDraw(canvas);return;}
        float x=position(this,true),y=position(this,false);
        float coverage=0;
        for(int i=0;i<25;i++){
            float local=skyline(line,x+getWidth()*(i+.5f)/25f)-y;
            coverage+=Math.max(0,Math.min(1,1-local/getHeight()));
        }
        coverage/=25;
        if(coverage<.025f||coverage>(packaged()?.38f:.24f)){super.onDraw(canvas);return;}
        clip.reset();clip.moveTo(0,-getHeight());
        clip.lineTo(0,skyline(line,x)-y);
        for(int i=1;i<=128;i++){
            float px=getWidth()*i/128f;
            clip.lineTo(px,skyline(line,x+px)-y);
        }
        clip.lineTo(getWidth(),-getHeight());clip.close();
        int save=canvas.save();canvas.clipPath(clip);super.onDraw(canvas);canvas.restoreToCount(save);
    }
}
