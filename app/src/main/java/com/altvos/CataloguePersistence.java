package com.altvos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A resolved PackageManager catalogue is a projection, not a deletion ledger.
 * Preserve missing keys/hidden markers/favorite ordering across incomplete scans.
 * Explicit new visible pins take priority if the six reserved slots are full. */
final class CataloguePersistence {
    static final int CAPACITY=6;
    static final class Change {
        final String order,favorites;
        Change(List<String> order,List<String> favorites) {
            this.order=String.join("\n",order);
            this.favorites=String.join("\n",favorites);
        }
    }

    private static String key(String line){return line.startsWith("!")?line.substring(1):line;}
    private static List<String> lines(String raw) {
        List<String> out=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        if(raw!=null)for(String line:raw.split("\n",-1))
            if(!key(line).isEmpty()&&!"-".equals(line)&&seen.add(key(line)))out.add(line);
        return out;
    }
    private static Set<String> keys(List<String> values){
        Set<String> out=new HashSet<>();
        for(String line:values)out.add(key(line));
        return out;
    }
    // Reserve missing entries at their previous slots. Current resolved order
    // remains intact; an explicit hide/restore marker wins for a present key.
    private static List<String> merge(List<String> old,List<String> current,Set<String> observed) {
        List<String> out=new ArrayList<>(current);
        Set<String> currentKeys=keys(current);
        int slot=0;
        for(String line:old) {
            String item=key(line);
            if(!observed.contains(item)){out.add(Math.min(slot,out.size()),line);slot++;}
            else if(currentKeys.contains(item))slot++;
            // An explicit unpin removes a slot; later absences move up with it.
        }
        return out;
    }

    static Change initialize(String oldOrder,String currentOrder,String defaultFavorites) {
        List<String> old=lines(oldOrder), current=lines(currentOrder);
        List<String> order=merge(old,current,keys(current));
        // Respect native default/settings placement when no legacy saved slots
        // exist; otherwise old order may reserve a temporarily unresolved tile.
        List<String> favorites=lines(defaultFavorites);
        if(!old.isEmpty()) {
            List<String> legacyFavorites=new ArrayList<>();
            for(String line:old)if(!line.startsWith("!")&&legacyFavorites.size()<CAPACITY)
                legacyFavorites.add(line);
            favorites=merge(legacyFavorites,favorites,keys(current));
        }
        if(favorites.size()>CAPACITY)favorites=new ArrayList<>(favorites.subList(0,CAPACITY));
        return new Change(order,favorites);
    }

    static Change edit(String oldOrder,String oldFavorites,String newOrder,String newFavorites) {
        List<String> current=lines(newOrder), pinned=lines(newFavorites);
        Set<String> observed=keys(current);
        List<String> order=merge(lines(oldOrder),current,observed);
        List<String> favorites=merge(lines(oldFavorites),pinned,observed);
        // An explicitly added pin may consume a previously reserved absent slot.
        // Never evict a visible pin chosen by the user; remove missing tail first.
        for(int i=favorites.size()-1;i>=0&&favorites.size()>CAPACITY;i--)
            if(!observed.contains(key(favorites.get(i))))favorites.remove(i);
        if(favorites.size()>CAPACITY)favorites=new ArrayList<>(favorites.subList(0,CAPACITY));
        return new Change(order,favorites);
    }

    private CataloguePersistence(){}
}
