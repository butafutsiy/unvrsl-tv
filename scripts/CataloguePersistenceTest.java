package com.altvos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class CataloguePersistenceTest {
    private static void eq(String expected,String actual){
        if(!expected.equals(actual))throw new AssertionError("Expected "+expected+"; got "+actual);
    }
    private static void expect(String order,String favorites,CataloguePersistence.Change change){
        eq(order,change.order);eq(favorites,change.favorites);
    }
    public static void main(String[] args) {
        String order="a\nb\n!hidden\nc\nd\ne\nf\ng";
        String fav="a\nb\nc\nd\ne\nf";
        // Cold scan missing b and hidden; read-only refresh does not write.
        // Explicit reorder edits only observed membership and keeps both absent slots.
        expect("f\nb\n!hidden\na\nc\nd\ne\ng","f\nb\na\nc\nd\ne",
                CataloguePersistence.edit(order,fav,"f\na\nc\nd\ne\ng","f\na\nc\nd\ne"));
        // Unpin one visible favorite; the missing favorite remains reserved.
        expect("a\nb\n!hidden\nc\nd\ne\nf\ng","a\nb\nc\nd\ne",
                CataloguePersistence.edit(order,fav,"a\nc\nd\ne\nf\ng","a\nc\nd\ne"));
        // Explicitly filling the visible gap can replace an absent reservation,
        // never a visible user-chosen pin and never produce seven favorites.
        expect("a\nb\n!hidden\nc\nd\ne\nf\ng","a\nc\nd\ne\nf\ng",
                CataloguePersistence.edit(order,fav,"a\nc\nd\ne\nf\ng","a\nc\nd\ne\nf\ng"));
        // Actual explicit hidden marker wins for present keys (not resurrected).
        expect("!a\nb\n!hidden\nc\nd\ne\nf\ng","b\nc\nd\ne\nf",
                CataloguePersistence.edit(order,fav,"!a\nc\nd\ne\nf\ng","c\nd\ne\nf"));
        expect("a\nb\nhidden\nc\nd\ne\nf\ng",fav,
                CataloguePersistence.edit(order,fav,"a\nb\nhidden\nc\nd\ne\nf\ng",fav));
        // Old first-open layout and missing hidden markers survive migration.
        expect(order,fav,CataloguePersistence.initialize(order,"a\nc\nd\ne\nf\ng","a\nc\nd\ne\nf\ng"));
        expect("a\nb","a\nb",CataloguePersistence.initialize("","a\nb","a\nb"));
        expect("a\nb","",CataloguePersistence.edit("a\nb","a","a\nb",""));
        // Exhaustive: every subset of an eight-key catalogue, keeping current
        // visible order explicit; missing keys cannot disappear from saved order.
        List<String> all=Arrays.asList("a","b","c","d","e","f","g","h");
        for(int mask=0;mask<256;mask++){
            List<String> present=new ArrayList<>(),pins=new ArrayList<>();
            for(int i=0;i<8;i++)if((mask&(1<<i))!=0){present.add(all.get(i));if(i<6)pins.add(all.get(i));}
            String whole=String.join("\n",all), wanted=String.join("\n",all.subList(0,6));
            CataloguePersistence.Change c=CataloguePersistence.edit(whole,wanted,String.join("\n",present),String.join("\n",pins));
            eq(whole,c.order);eq(wanted,c.favorites);
        }
        // VPN opt-in with a missing stored favorite: no seventh pin, no
        // displacement; reserved sentinel is removed by explicit opt-out only.
        VpnTilePolicy.Change on=VpnTilePolicy.toggle(false,order,fav);
        eq(fav,on.favorites);
        String tile=VpnTilePolicy.KEY;
        expect(on.order,fav,CataloguePersistence.edit(on.order,fav,"a\nc\nd\ne\nf\ng\n"+tile,"a\nc\nd\ne\nf"));
        VpnTilePolicy.Change off=VpnTilePolicy.toggle(true,on.order,on.favorites);
        eq(order,off.order);eq(fav,off.favorites);
        System.out.println("CataloguePersistenceTest passed");
    }
}
