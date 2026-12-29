package com.altvos;

import org.json.JSONObject;

public final class DeskBackupTest {
    private static void rejects(JSONObject doc)throws Exception {
        try{DeskBackup.validate(doc);throw new AssertionError();}
        catch(java.io.IOException|org.json.JSONException expected){}
    }
    public static void main(String[] args)throws Exception {
        JSONObject layout=new JSONObject().put("order","weather,rates").put("clock",true).put("preset",2);
        JSONObject doc=new JSONObject().put("layout",layout).put("dim",2).put("favorites","a\nb");
        rejects(doc);
        rejects(doc.put("version",2));
        rejects(doc.put("version","1"));
        DeskBackup.validate(doc.put("version",1));
        rejects(doc.put("favorites","a\nb\nc\nd\ne\nf\ng"));
        rejects(doc.put("favorites","").put("dim",6));
        rejects(doc.put("dim",0).put("grid_slot_1",new JSONObject()));
        DeskBackup.validate(doc.put("grid_slot_1",layout));
        layout.put("preset",6);
        rejects(doc);
    }
}
