package com.altvos;

public final class BannerFitTest {
    static int at(int[] p,int w,int x,int y){return p[y*w+x];}
    static void testVertical(int topColor,int bottomColor,int logo){
        int w=300,h=180,cw=300,ch=130,l=0,t=25;
        int[] p=new int[w*h];
        for(int y=t;y<t+ch;y++)for(int x=l;x<l+cw;x++)
            p[y*w+x]=y<t+ch/2?topColor:bottomColor;
        for(int y=72;y<108;y++)for(int x=60;x<240;x++)p[y*w+x]=logo;
        BannerFit.fill(p,w,h,l,t,cw,ch);
        for(int x=0;x<w;x++){
            assert at(p,w,x,0)==topColor && at(p,w,x,24)==topColor;
            assert at(p,w,x,155)==bottomColor && at(p,w,x,179)==bottomColor;
        }
        assert at(p,w,100,90)==logo;
        for(int color:p)assert (color>>>24)==255;
    }
    static void sideEdges(){
        int w=30,h=18,cw=27,ch=18,l=1,t=0;
        int[] p=new int[w*h];
        for(int y=0;y<h;y++)for(int x=l;x<l+cw;x++)
            p[y*w+x]=0xff113355+((y&15)<<8)+(x<<16);
        int left=at(p,w,l,10),right=at(p,w,l+cw-1,10);
        BannerFit.fill(p,w,h,l,t,cw,ch);
        assert at(p,w,0,10)==left;
        assert at(p,w,28,10)==right&&at(p,w,29,10)==right;
    }
    static void transparent(){
        int[] p=new int[30*18];
        p[9*30+15]=0xffff1818;
        p[9*30+14]=0x80ff0000;
        BannerFit.fill(p,30,18,0,3,30,12);
        assert at(p,30,14,0)==0xff252e3a;
        assert at(p,30,15,9)==0xffff1818;
        assert (at(p,30,14,9)>>>24)==255;
    }
    public static void main(String[] args){
        testVertical(0xfff4f4f4,0xffe6e6e6,0xffff0010);
        testVertical(0xff202229,0xff131419,0xffff1888);
        testVertical(0xff205b88,0xff174972,0xff21c8ed);
        sideEdges();transparent();
        System.out.println("Opaque banner aspect-fit edge extrusion, seam colors and alpha tests passed.");
    }
}
