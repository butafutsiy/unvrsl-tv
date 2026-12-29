package com.altvos;

/** Two visible slots. Lead with a recommendation and a resume item when present. */
final class MediaWindow {
    private MediaWindow() {}
    static int[] visible(int count,int offset,int recommendation,int resume) {
        int start=Math.max(0,Math.min(offset,count-2));
        int[] out={-1,-1};
        int position=0;
        for(int k=-2;k<count && position<start+2;k++){
            int index=k==-2?recommendation:k==-1?resume:k;
            if(index<0||index>=count||k>=0&&(index==recommendation||index==resume))continue;
            if(position>=start)out[position-start]=index;
            position++;
        }
        return out;
    }
}
