package com.gathin.tvhome;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;

/** One small, softly blurred wallpaper texture, sampled in screen coordinates. No per-frame blur. */
final class AdaptiveGlass {
    private final Paint texturePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Paint tint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private final int[] rootPosition=new int[2],targetPosition=new int[2];
    private Bitmap last;
    private BitmapShader shader;
    private int brightness=96;
    private int localTint=0x18181b;
    private int localSample=-1;
    private static final java.util.Map<Bitmap,Integer> brightnessCache=java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static int brightness(Bitmap b){
        Integer cached=brightnessCache.get(b);if(cached!=null)return cached;
        int sum=0,count=0;
        for(int y=2;y<b.getHeight();y+=5)for(int x=2;x<b.getWidth();x+=5){
            int c=b.getPixel(x,y);sum+=(77*((c>>16)&255)+150*((c>>8)&255)+29*(c&255))>>8;count++;
        }
        int value=count==0?96:sum/count;brightnessCache.put(b,value);return value;
    }
    int readableTint(int strength){
        int tint=contrastTint(strength);
        int minAlpha=Math.min(210,Math.max(82,brightness-35));
        return (Math.max(minAlpha,Color.alpha(tint))<<24)|(tint&0x00ffffff);
    }
    int contrastTint(int strength){
        int alpha=(Math.max(28,Math.min(135,brightness/2+22))*Math.max(0,Math.min(100,strength)))/100;
        return (alpha<<24)|localTint;
    }
    static Bitmap prepare(Bitmap source){
        int w=64,h=36;
        Bitmap tiny=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        float scale=Math.max(w/(float)source.getWidth(),h/(float)source.getHeight());
        float sw=w/scale,sh=h/scale;
        int x=Math.max(0,Math.round((source.getWidth()-sw)/2)),y=Math.max(0,Math.round((source.getHeight()-sh)/2));
        Rect src=new Rect(x,y,Math.min(source.getWidth(),x+Math.max(1,Math.round(sw))),Math.min(source.getHeight(),y+Math.max(1,Math.round(sh))));
        new Canvas(tiny).drawBitmap(source,src,new Rect(0,0,w,h),new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] pixels=new int[w*h],tmp=new int[w*h];
        tiny.getPixels(pixels,0,w,0,0,w,h);
        for(int i=0;i<2;i++){pass(pixels,tmp,w,h,true);pass(tmp,pixels,w,h,false);}
        tiny.setPixels(pixels,0,w,0,0,w,h);return tiny;
    }
    private static void pass(int[] from,int[] to,int w,int h,boolean horizontal){
        final int radius=3;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int r=0,g=0,b=0;
            for(int d=-radius;d<=radius;d++){
                int xx=horizontal?Math.max(0,Math.min(w-1,x+d)):x;
                int yy=horizontal?y:Math.max(0,Math.min(h-1,y+d));
                int c=from[yy*w+xx];r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;
            }
            int n=radius*2+1;to[y*w+x]=0xff000000|(r/n<<16)|(g/n<<8)|b/n;
        }
    }
    boolean draw(Canvas canvas,View target,View root,RectF rect,float radius,int strength){
        if(root==null||Boolean.TRUE.equals(root.getTag(R.id.unvrsl_low_power))||Boolean.TRUE.equals(root.getTag(R.id.unvrsl_oled_mode))||root.getWidth()<=0||root.getHeight()<=0||strength<=0)return false;
        Object value=root.getTag(R.id.unvrsl_frost_texture);
        if(!(value instanceof Bitmap)||((Bitmap)value).isRecycled())return false;
        Bitmap bitmap=(Bitmap)value;
        if(last!=bitmap){last=bitmap;brightness=brightness(bitmap);localSample=-1;shader=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);}
        root.getLocationOnScreen(rootPosition);target.getLocationOnScreen(targetPosition);
        // The live editor scales the full Home hierarchy. Convert screen offsets back to Home coordinates.
        float sx=Math.max(.01f,root.getScaleX()),sy=Math.max(.01f,root.getScaleY());
        targetPosition[0]=rootPosition[0]+Math.round((targetPosition[0]-rootPosition[0])/sx);
        targetPosition[1]=rootPosition[1]+Math.round((targetPosition[1]-rootPosition[1])/sy);
        int x=Math.max(0,Math.min(bitmap.getWidth()-1,Math.round((targetPosition[0]-rootPosition[0]+rect.centerX())*bitmap.getWidth()/root.getWidth())));
        int y=Math.max(0,Math.min(bitmap.getHeight()-1,Math.round((targetPosition[1]-rootPosition[1]+rect.centerY())*bitmap.getHeight()/root.getHeight())));
        // Quantize the sample so slow focus motion does not introduce color flicker.
        x=Math.min(bitmap.getWidth()-1,(x/4)*4+2);y=Math.min(bitmap.getHeight()-1,(y/4)*4+2);
        int sample=y*bitmap.getWidth()+x;
        if(localSample!=sample){
            localSample=sample;int color=bitmap.getPixel(x,y);
            int r=(color>>16)&255,g=(color>>8)&255,b=color&255;
            brightness=(brightness(bitmap)+(77*r+150*g+29*b)/256)/2;
            localTint=((16+r/18)<<16)|((16+g/18)<<8)|(16+b/18);
        }
        matrix.setScale(root.getWidth()/(float)bitmap.getWidth(),root.getHeight()/(float)bitmap.getHeight());
        matrix.postTranslate(rootPosition[0]-targetPosition[0],rootPosition[1]-targetPosition[1]);
        shader.setLocalMatrix(matrix);texturePaint.setShader(shader);texturePaint.setAlpha(Math.min(235,Math.max(0,strength*235/100)));
        canvas.drawRoundRect(rect,radius,radius,texturePaint);
        return true;
    }
    static void invalidateTree(View view){
        view.invalidate();
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)invalidateTree(group.getChildAt(i));}
    }
    static final class Surface extends Drawable {
        private final View target,root;
        private final int strength,accent;
        private final Design theme;
        private final float radius;
        private final AdaptiveGlass glass=new AdaptiveGlass();
        private final RectF rect=new RectF();
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private int alpha=255;
        private LinearGradient highlight,rim,accentLight;
        private final RectF edge=new RectF();
        private float highlightTop=Float.NaN,highlightBottom=Float.NaN;
        Surface(View target,View root,int strength,float radius){this.target=target;this.root=root;this.strength=strength;this.radius=radius;theme=new Design(target.getContext());this.accent=theme.accent&0xffffff;}
        @Override public void draw(@NonNull Canvas canvas){
            rect.set(getBounds());
            boolean frosted=glass.draw(canvas,target,root,rect,radius,strength*alpha/255);
            paint.setStyle(Paint.Style.FILL);paint.setShader(null);
            int base=frosted?glass.readableTint(strength):Math.max(130,strength+75)<<24;
            paint.setColor(theme.shade(base));
            paint.setAlpha(paint.getAlpha()*alpha/255);
            canvas.drawRoundRect(rect,radius,radius,paint);
            if(rect.height()>0&&strength>0&&root!=null&&!Boolean.TRUE.equals(root.getTag(R.id.unvrsl_oled_mode))&&!Boolean.TRUE.equals(root.getTag(R.id.unvrsl_low_power))){
                if(highlightTop!=rect.top||highlightBottom!=rect.bottom){
                    highlightTop=rect.top;highlightBottom=rect.bottom;
                    highlight=new LinearGradient(0,rect.top,0,rect.bottom,new int[]{0x24ffffff,0x03ffffff,0x0dffffff},new float[]{0f,.29f,1f},Shader.TileMode.CLAMP);
                    rim=new LinearGradient(0,rect.top,0,rect.bottom,new int[]{0x48ffffff,0x13ffffff,0x29ffffff},new float[]{0f,.55f,1f},Shader.TileMode.CLAMP);
                    if(accent!=0)accentLight=new LinearGradient(0,rect.top,0,rect.bottom,new int[]{0x10000000|accent,accent,0x0b000000|accent},new float[]{0f,.48f,1f},Shader.TileMode.CLAMP);
                }
                paint.setColor(Color.WHITE);paint.setAlpha(alpha*strength/100);paint.setShader(highlight);
                canvas.drawRoundRect(rect,radius,radius,paint);paint.setShader(null);
                if(accentLight!=null){paint.setColor(Color.WHITE);paint.setAlpha(alpha*strength/100);paint.setShader(accentLight);canvas.drawRoundRect(rect,radius,radius,paint);paint.setShader(null);}
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(1,target.getResources().getDisplayMetrics().density));paint.setColor(0x25ffffff);
            boolean decorative=root!=null&&strength>0&&!Boolean.TRUE.equals(root.getTag(R.id.unvrsl_low_power))&&!Boolean.TRUE.equals(root.getTag(R.id.unvrsl_oled_mode));
            if(decorative&&rim!=null){paint.setColor(Color.WHITE);paint.setAlpha(alpha*Math.max(30,strength)/100);paint.setShader(rim);}
            edge.set(rect);float inset=paint.getStrokeWidth()/2f;edge.inset(inset,inset);canvas.drawRoundRect(edge,Math.max(0,radius-inset),Math.max(0,radius-inset),paint);paint.setShader(null);
        }
        @Override public void setAlpha(int a){alpha=a;invalidateSelf();}
        @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}