package qa.unvrsl.filetransfer;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.*;
import android.database.MatrixCursor;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;

public class TransferProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private File checked(Uri uri){
        if(!"/candidate.apk".equals(uri.getPath()))throw new SecurityException("Unknown file");
        File f=new File(getContext().getCacheDir(),"candidate.apk");
        if(!f.isFile())throw new SecurityException("Missing file");
        return f;
    }
    @Override public String getType(Uri uri){return "application/vnd.android.package-archive";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException("Read only");
        return ParcelFileDescriptor.open(checked(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[]p,String s,String[]a,String order){
        File f=checked(uri); if(p==null)p=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(p); Object[] row=new Object[p.length];
        for(int i=0;i<p.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(p[i]))row[i]="Universal-TV-candidate.apk";
            else if(OpenableColumns.SIZE.equals(p[i]))row[i]=f.length();
        }
        c.addRow(row);return c;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[]a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[]a){throw new UnsupportedOperationException();}
}
