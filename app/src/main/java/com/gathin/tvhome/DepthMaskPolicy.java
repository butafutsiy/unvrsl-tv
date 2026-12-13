package com.gathin.tvhome;

final class DepthMaskPolicy {
    static final int POINTS=5;
    private DepthMaskPolicy(){}
    static int[] parse(String raw){
        if(raw==null||raw.length()>30)return null;
        String[] parts=raw.split(",",-1);if(parts.length!=POINTS)return null;
        int[] values=new int[POINTS];
        try{for(int i=0;i<POINTS;i++){values[i]=Integer.parseInt(parts[i]);if(values[i]<10||values[i]>90)return null;}}
        catch(NumberFormatException e){return null;}return values;
    }
    static String encode(int[] values){
        if(values==null||values.length!=POINTS)throw new IllegalArgumentException("Mask");
        StringBuilder out=new StringBuilder();for(int i=0;i<POINTS;i++){if(values[i]<10||values[i]>90)throw new IllegalArgumentException("Mask");if(i>0)out.append(',');out.append(values[i]);}
        return out.toString();
    }
    static float[] interpolate(int[] values){
        if(values==null||values.length!=POINTS)return null;
        float[] line=new float[97];for(int i=0;i<line.length;i++){
            float pos=i*4f/(line.length-1);int left=Math.min(3,(int)pos);float f=pos-left;
            line[i]=(values[left]*(1-f)+values[left+1]*f)/100f;
        }return line;
    }
}