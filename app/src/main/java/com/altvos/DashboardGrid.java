package com.altvos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded, deterministic TV home geometry. No Android APIs or I/O.
 * Values are per semantic card ID, never row index; disabled providers are
 * retained and unknown/corrupt preferences cannot create overlap.
 * Four columns, two rows. At most five visible cards.
 */
final class DashboardGrid {
    static final int COLS=4, ROWS=2;
    static final String[] PRESETS={"Классика tvOS","Минимализм","Инфопанель","Медиацентр","Большие часы","Своя сетка"};
    static final String[] SHAPES={"1×1","2×1","2×2","3×2","Во всю ширину"};
    private static final int[] WIDTHS={1,2,2,3,4};
    private static final int[] HEIGHTS={1,1,2,2,1};
    private static final String[] IDS={"notes","weather","rates","news","vpn","spotify","media","calendar","youtube","lampa","vkvideo","rutube","worldclock"};
    static int preset(int raw){return raw>=0&&raw<PRESETS.length?raw:0;}
    static int nextPreset(int raw,int delta){return Math.floorMod(preset(raw)+(delta<0?-1:1),PRESETS.length);}
    static int shape(int raw){return raw>=0&&raw<SHAPES.length?raw:0;}
    static int x(int code){return code&3;}
    static int y(int code){return(code>>2)&1;}
    static int kind(int code){return(code>>3)&7;}
    static int width(int code){return WIDTHS[shape(kind(code))];}
    static int height(int code){return HEIGHTS[shape(kind(code))];}
    static int code(int x,int y,int shape){return x|(y<<2)|(shape<<3);}
    static boolean valid(int code){return code>=0&&code<40&&kind(code)<SHAPES.length
        &&x(code)+width(code)<=COLS&&y(code)+height(code)<=ROWS;}
    static int occupied(int code){
        if(!valid(code))return 0;
        int bits=0;
        for(int r=y(code);r<y(code)+height(code);r++)
            for(int c=x(code);c<x(code)+width(code);c++)bits|=1<<(r*COLS+c);
        return bits;
    }
    private static boolean known(String id){for(String value:IDS)if(value.equals(id))return true;return false;}
    static Map<String,Integer> parse(String value){
        Map<String,Integer> out=new LinkedHashMap<>();
        if(value==null||value.length()>128)return out;
        for(String item:value.split(",",-1)){
            String[] part=item.split("=", -1);
            if(part.length!=2||!known(part[0])||out.containsKey(part[0]))continue;
            try{int code=Integer.parseInt(part[1]);if(valid(code))out.put(part[0],code);}catch(NumberFormatException ignored){}
        }
        return out;
    }
    static String encode(Map<String,Integer> cells){
        List<String> out=new ArrayList<>();
        for(String id:IDS){Integer v=cells.get(id);if(v!=null&&valid(v))out.add(id+"="+v);}
        return String.join(",",out);
    }
    private static int first(int shape,int used){
        for(int r=0;r<ROWS;r++)for(int c=0;c<COLS;c++){
            int candidate=code(c,r,shape);
            if(valid(candidate)&&(occupied(candidate)&used)==0)return candidate;
        }
        return -1;
    }
    /** Keep remembered locations and shape where possible, then fit new
     * cards. Never omit any visible card because of stale/corrupt layout.
     * Reserve one cell for every remaining card when accepting a large shape.
     */
    static Map<String,Integer> resolve(List<String> ids,String raw){
        return resolve(ids,parse(raw),null,-1,false);
    }
    private static Map<String,Integer> resolve(List<String> ids,Map<String,Integer> want,String fixed,int fixedCode,boolean strict){
        Map<String,Integer> out=new LinkedHashMap<>();
        int used=0;
        if(fixed!=null){
            if(!ids.contains(fixed)||!valid(fixedCode))return null;
            out.put(fixed,fixedCode);used=occupied(fixedCode);
        }
        for(String id:ids){
            if(out.containsKey(id))continue;
            Integer old=want.get(id);
            if(old==null||!valid(old))continue;
            int bits=occupied(old),remaining=ids.size()-out.size()-1;
            if((bits&used)==0&&8-Integer.bitCount(bits|used)>=remaining){
                out.put(id,old);used|=bits;
            }
        }
        for(String id:ids){
            if(out.containsKey(id))continue;
            Integer old=want.get(id);
            int shape=old==null?0:kind(old);
            int cell=first(shape,used);
            int remaining=ids.size()-out.size()-1;
            if(cell<0||8-Integer.bitCount(used|occupied(cell))<remaining){
                if(strict)return null;
                cell=first(0,used);
            }
            if(cell<0)return null;
            out.put(id,cell);used|=occupied(cell);
        }
        // Canonical output order follows the active, user-defined card order.
        Map<String,Integer> sorted=new LinkedHashMap<>();
        for(String id:ids)sorted.put(id,out.get(id));
        return sorted;
    }
    // Only search if first-fit failed. At most five cards and eight cells.
    private static boolean fit(List<String> ids,Map<String,Integer> prior,Map<String,Integer> out,int used,int index){
        if(index==ids.size())return true;
        String id=ids.get(index);
        if(out.containsKey(id))return fit(ids,prior,out,used,index+1);
        int old=prior.get(id);
        for(int i=-1;i<COLS*ROWS;i++){
            int candidate=i<0?old:code(i%COLS,i/COLS,kind(old));
            int bits=occupied(candidate);
            if(bits==0||(bits&used)!=0||(i>=0&&candidate==old))continue;
            out.put(id,candidate);
            if(fit(ids,prior,out,used|bits,index+1))return true;
            out.remove(id);
        }
        return false;
    }
    private static Map<String,Integer> place(List<String> ids,Map<String,Integer> prior,String id,int target){
        if(!valid(target))return null;
        Map<String,Integer> result=resolve(ids,prior,id,target,true);
        if(result!=null)return result;
        result=new LinkedHashMap<>();
        result.put(id,target);
        return fit(ids,prior,result,occupied(target),0)?result:null;
    }
    static String moveTo(List<String> ids,String raw,String id,int target){
        if(!ids.contains(id)||ids.size()>5||!valid(target))return null;
        Map<String,Integer> next=place(ids,resolve(ids,raw),id,target);
        if(next==null)return null;
        Map<String,Integer> retained=parse(raw);
        retained.putAll(next);
        return encode(retained);
    }
    static String resize(List<String> ids,String raw,String id,int shape){
        Integer old=resolve(ids,raw).get(id);
        if(old==null||shape<0||shape>2)return null;
        return moveTo(ids,raw,id,code(Math.min(x(old),COLS-WIDTHS[shape]),Math.min(y(old),ROWS-HEIGHTS[shape]),shape));
    }
    static String label(int cell){return SHAPES[shape(kind(cell))];}
    static String coordinate(int cell){return (x(cell)+1)+":"+ (y(cell)+1);}
    static int[] packed(List<String> ids,String raw){
        Map<String,Integer> resolved=resolve(ids,raw);
        int[] out={0,0,0,0,0};
        if(resolved!=null)for(int i=0;i<ids.size()&&i<out.length;i++)out[i]=resolved.get(ids.get(i));
        return out;
    }
    /** Move exact cell, allowing deterministic reflow of equal-sized others.
     * Return null if outside safe area or impossible to fit all existing sizes.
     * Changes persist all resolved slots together, keeping hidden slots intact.
     */
    static String edit(List<String> ids,String raw,String id,String axis,int direction){
        if(!ids.contains(id)||ids.size()>5)return null;
        Map<String,Integer> prior=resolve(ids,raw);
        if(prior==null)return null;
        int v=prior.get(id),step=direction<0?-1:1;
        Map<String,Integer> after=null;
        if("size".equals(axis)){
            // Skip a shape that cannot coexist with the other chosen cards.
            // A user may hide another card to make a previously blocked size.
            for(int i=1;i<SHAPES.length;i++){
                int shape=Math.floorMod(kind(v)+i*step,SHAPES.length);
                int nx=Math.min(x(v),COLS-WIDTHS[shape]),ny=Math.min(y(v),ROWS-HEIGHTS[shape]);
                after=place(ids,prior,id,code(nx,ny,shape));
                if(after!=null)break;
            }
        }else{
            int nx=x(v),ny=y(v);
            if("x".equals(axis))nx+=step;
            else if("y".equals(axis))ny+=step;
            else return null;
            if(nx<0||nx>=COLS||ny<0||ny>=ROWS)return null;
            after=place(ids,prior,id,code(nx,ny,kind(v)));
        }
        // Keep a neighboring requested shape unchanged, not merely its area.
        if(after==null)return null;
        Map<String,Integer> retained=parse(raw);
        retained.putAll(after);
        return encode(retained);
    }
    /** Convert a compact row into a deterministic editable grid. Preserve
     * S/M/L shape whenever it fits while reserving one cell for each remaining
     * visible provider; this is a preview and can be rolled back transactionally. */
    static String fromRow(List<String> ids,Map<String,Integer> shapes){
        if(ids.size()>5)throw new IllegalArgumentException("too many cards");
        Map<String,Integer> cells=new LinkedHashMap<>();
        int used=0;
        for(String id:ids){
            int shape=Math.max(0,Math.min(2,shapes.getOrDefault(id,0)));
            int cell=first(shape,used), remaining=ids.size()-cells.size()-1;
            if(cell<0||8-Integer.bitCount(used|occupied(cell))<remaining)cell=first(0,used);
            if(cell<0)throw new IllegalArgumentException("grid is full");
            cells.put(id,cell);used|=occupied(cell);
        }
        return encode(cells);
    }
    static String copyName(String raw){
        if(raw==null)return "";
        StringBuilder out=new StringBuilder();
        for(int i=0;i<raw.length()&&out.length()<24;i++){
            char c=raw.charAt(i);
            if((c>='A'&&c<='Z')||(c>='a'&&c<='z')||(c>='0'&&c<='9')||
               (c>='А'&&c<='я')||c=='Ё'||c=='ё'||c=='-'||c=='.'||c==' '){
                if(c!=' '||(out.length()>0&&out.charAt(out.length()-1)!=' '))out.append(c);
            }
        }
        return out.toString().trim();
    }
    static String presetCells(int preset){
        Map<String,Integer> out=new LinkedHashMap<>();
        if(preset==2){
            out.put("weather",code(0,0,2));out.put("rates",code(2,0,1));out.put("news",code(2,1,1));
        }else if(preset==3){
            out.put("media",code(0,0,2));out.put("spotify",code(2,0,1));out.put("news",code(2,1,1));
        }
        return encode(out);
    }
}
