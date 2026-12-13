package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.view.View;
import android.view.KeyEvent;
import android.widget.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Five-point skyline editor, scoped to a wallpaper, not a general foreground segmentation tool. */
final class DepthMaskEditor {
    private static final String STORE="unvrsl_depth_masks";
    private static long revision;
    static long revision(){return revision;}
    private DepthMaskEditor(){}
    static String key(File f){return f.getAbsolutePath()+"|"+f.length()+"|"+f.lastModified();}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static float[] line(Context c,String key){return key==null?null:DepthMaskPolicy.interpolate(DepthMaskPolicy.parse(prefs(c).getString(key,null)));}
    static void open(Activity a,Runnable changed){
        Config cfg=Config.load(a);List<File> files=new ArrayList<>(cfg.wallpapers);
        if(files.isEmpty()&&cfg.wallpaper!=null)files.add(cfg.wallpaper);
        if(files.isEmpty()){Toast.makeText(a,"Сначала выберите обои",Toast.LENGTH_SHORT).show();return;}
        String[] labels=new String[files.size()];for(int i=0;i<labels.length;i++)labels[i]=files.get(i).getName();
        new AlertDialog.Builder(a).setTitle("Ручная глубина · выберите обои").setItems(labels,(d,i)->edit(a,files.get(i),changed)).setNegativeButton("Назад",null).show();
    }
    private static void edit(Activity a,File file,Runnable changed){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<=0||o.outHeight<=0){Toast.makeText(a,"Изображение недоступно",Toast.LENGTH_SHORT).show();return;}
        o.inSampleSize=1;while(o.outWidth/o.inSampleSize>960||o.outHeight/o.inSampleSize>540)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;
        Bitmap image;
        try{image=BitmapFactory.decodeFile(file.getPath(),o);}catch(RuntimeException|OutOfMemoryError e){image=null;}
        if(image==null){Toast.makeText(a,"Не удалось открыть обои",Toast.LENGTH_SHORT).show();return;}
        String key=key(file);int[] saved=DepthMaskPolicy.parse(prefs(a).getString(key,null));
        final int[] points=saved==null?new int[]{50,50,50,50,50}:saved;
        final Bitmap previewImage=image;
        LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);int pad=dp(a,14);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(a);help.setText("← / → выберите точку · ↑ / ↓ меняйте высоту. OK сохраняет. Линия отделяет передний план.");help.setTextSize(15);body.addView(help);
        Preview preview=new Preview(a,previewImage,points);body.addView(preview,new LinearLayout.LayoutParams(-1,dp(a,230)));
        TextView note=new TextView(a);note.setText("Обрезается только нижняя часть часов Cinema. Слишком сильное перекрытие автоматически игнорируется.");note.setTextSize(13);body.addView(note);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Настройка глубины").setView(body)
            .setPositiveButton("Сохранить",(d,n)->save(a,key,points,changed))
            .setNeutralButton("Авто",(d,n)->{prefs(a).edit().remove(key).apply();revision++;changed.run();})
            .setNegativeButton("Отмена",null).create();
        preview.setOnKeyListener((v,code,event)->{
            if(code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER){
                if(event.getAction()==KeyEvent.ACTION_UP){save(a,key,points,changed);dialog.dismiss();}return true;
            }
            if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT||code==KeyEvent.KEYCODE_DPAD_UP||code==KeyEvent.KEYCODE_DPAD_DOWN){
                if(event.getAction()==KeyEvent.ACTION_DOWN){
                    if(code==KeyEvent.KEYCODE_DPAD_LEFT)preview.selected=Math.max(0,preview.selected-1);
                    if(code==KeyEvent.KEYCODE_DPAD_RIGHT)preview.selected=Math.min(4,preview.selected+1);
                    if(code==KeyEvent.KEYCODE_DPAD_UP)points[preview.selected]=Math.max(10,points[preview.selected]-1);
                    if(code==KeyEvent.KEYCODE_DPAD_DOWN)points[preview.selected]=Math.min(90,points[preview.selected]+1);
                    preview.invalidate();
                }return true;
            }return false;
        });
        // Dialog buttons remain reachable with Back to exit; Auto is also available on the editor menu.
        dialog.show();preview.requestFocus();
    }
    private static void save(Activity a,String key,int[] values,Runnable changed){
        prefs(a).edit().putString(key,DepthMaskPolicy.encode(values)).apply();revision++;
        a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE).edit().putBoolean("scene_depth",true).apply();
        changed.run();Toast.makeText(a,"Линия глубины сохранена",Toast.LENGTH_SHORT).show();
    }
    static void clear(Activity a,Runnable changed){
        new AlertDialog.Builder(a).setTitle("Удалить все ручные линии глубины?").setPositiveButton("Удалить",(d,n)->{prefs(a).edit().clear().apply();revision++;changed.run();}).setNegativeButton("Отмена",null).show();
    }
    private static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    private static final class Preview extends View {
        final Bitmap image;final int[] points;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);int selected=2;
        Preview(Context c,Bitmap image,int[] points){super(c);this.image=image;this.points=points;setFocusable(true);setFocusableInTouchMode(true);setContentDescription("Линия глубины");}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float w=getWidth(),h=Math.min(getHeight(),w*9/16f),width=h*16/9f,left=(w-width)/2,top=(getHeight()-h)/2;
            if(width<=0||h<=0)return;
            RectF dst=new RectF(left,top,left+width,top+h);
            float scale=Math.max(width/image.getWidth(),h/image.getHeight());
            int sw=Math.min(image.getWidth(),Math.max(1,Math.round(width/scale))),sh=Math.min(image.getHeight(),Math.max(1,Math.round(h/scale)));
            int x=(image.getWidth()-sw)/2,y=(image.getHeight()-sh)/2;
            paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.FILL);canvas.drawBitmap(image,new Rect(x,y,x+sw,y+sh),dst,paint);
            Path line=new Path();for(int i=0;i<5;i++){float px=left+i*width/4,py=top+h*points[i]/100f;if(i==0)line.moveTo(px,py);else line.lineTo(px,py);}
            paint.setColor(0xffa6e4ff);paint.setStrokeWidth(dp(getContext(),2));paint.setStyle(Paint.Style.STROKE);canvas.drawPath(line,paint);paint.setStyle(Paint.Style.FILL);
            for(int i=0;i<5;i++){paint.setColor(i==selected?Color.WHITE:0xffa6e4ff);canvas.drawCircle(left+i*width/4,top+h*points[i]/100f,dp(getContext(),i==selected?5:3),paint);}
        }
    }
}