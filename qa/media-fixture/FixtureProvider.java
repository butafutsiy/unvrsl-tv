package com.vk.tv;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.util.HashMap;
import java.util.Map;

/** Synthetic read-only TvContract stand-in ONLY on phone AVDs with no system
 * TvProvider. It exposes the same public projection, not a production bypass. */
public final class FixtureProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        if(projection==null)projection=new String[]{"_id","package_name","title","display_name"};
        MatrixCursor c=new MatrixCursor(projection);
        String pkg=uri.getQueryParameter("package");
        if(pkg==null)pkg="com.vk.tv";if(!"com.vk.tv".equals(pkg)&&!FixtureActivity.youtube(pkg))return c;
        String table=uri.getPathSegments().isEmpty()?"":uri.getPathSegments().get(0);
        Map<String,Object> row=new HashMap<>();row.put("package_name",pkg);row.put("searchable",1);row.put("browsable",1);
        if("channel".equals(table)){row.put("_id",1);row.put("display_name","QA CHANNEL");row.put("type","TYPE_PREVIEW");append(c,projection,row);}
        if("preview_program".equals(table))for(int n=0;n<4;n++){
            row.put("_id",n+10);row.put("title",FixtureActivity.title(pkg,n));row.put("intent_uri",FixtureActivity.deepLink(pkg,n));row.put("thumbnail_uri",FixtureActivity.art(pkg,n));row.put("poster_art_uri",FixtureActivity.art(pkg,n));row.put("searchable",n==3?0:1);append(c,projection,row);
        }
        return c;
    }
    private static void append(MatrixCursor c,String[] projection,Map<String,Object> row){Object[] fields=new Object[projection.length];for(int i=0;i<projection.length;i++)fields[i]=row.get(projection[i]);c.addRow(fields);}
    @Override public String getType(Uri uri){return "vnd.android.cursor.dir/vnd.android.tv.synthetic";}
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
}
