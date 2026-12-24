import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Run from the repository root with Java 17 on Windows: java scripts/Branding.java
class Branding {
    static final String RES = "app/src/main/res/", PACK = "assets/branding/";
    static final int SCALE = 4;
    static BufferedImage canvas;

    static Graphics2D start(int w, int h) {
        canvas = new BufferedImage(w*SCALE, h*SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        g.scale(SCALE, SCALE);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    static void export(Graphics2D g, String path) throws Exception {
        g.dispose();
        int w = canvas.getWidth()/SCALE, h = canvas.getHeight()/SCALE;
        BufferedImage out = new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = out.createGraphics();
        graphics.drawImage(canvas.getScaledInstance(w,h,Image.SCALE_AREA_AVERAGING),0,0,null);
        graphics.dispose();
        File file = new File(path+".png");
        file.getParentFile().mkdirs();
        ImageIO.write(out,"png",file);
    }

    static LinearGradientPaint gradient(float x,float y,float endX,float endY,int... colors) {
        float[] stops = new float[colors.length];
        Color[] shades = new Color[colors.length];
        for(int i=0;i<colors.length;i++) {
            stops[i]=(float)i/(colors.length-1);
            shades[i]=new Color(colors[i],true);
        }
        return new LinearGradientPaint(x,y,endX,endY,stops,shades);
    }

    static void surface(Graphics2D g, Shape shape, int w, int h) {
        g.setPaint(gradient(0,0,w/4,h,0xff38393e,0xff1a1b20,0xff0a0a0d));
        g.fill(shape);
    }

    static void pearl(Graphics2D g, Shape shape, int width, int height) {
        g.setPaint(gradient(0,height,width,height*0.68f,0xffa07cff,0xffa4caff,
                0xff89faea,0xffffef9c,0xffffa7ba,0xffc7b1ff,0xff99ecff));
        g.fill(shape);
        g.setPaint(gradient(0,0,0,height,0xfffbfbff,0xeaffffff,0x00ffffff));
        g.fill(shape);
    }

    static void robot(Graphics2D parent, double centerX, double centerY, double width, boolean mono) {
        Graphics2D g = (Graphics2D) parent.create();
        g.translate(centerX-width/2,centerY-width*0.32);
        g.scale(width/200,width/200);
        Area head = new Area(new Arc2D.Double(0,30,200,196,0,180,Arc2D.CHORD));
        BasicStroke antenna = new BasicStroke(11,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND);
        for (int side : new int[]{-1,1}) {
            head.add(new Area(antenna.createStrokedShape(new Line2D.Double(100+side*64,6,100+side*40,48))));
            head.subtract(new Area(new Ellipse2D.Double(100+side*45-11,77,22,22)));
        }
        if (mono) {
            g.setColor(Color.WHITE);
            g.fill(head);
        } else {
            pearl(g,head,200,128);
            Area rim = new Area(head);
            rim.subtract(head.createTransformedArea(AffineTransform.getTranslateInstance(0,3)));
            g.setColor(new Color(255,255,255,170));
            g.fill(rim);
        }
        g.dispose();
    }

    static void icon(int size, boolean round, String path) throws Exception {
        Graphics2D g = start(size,size);
        g.scale(size/512.,size/512.);
        Shape edge = round ? new Ellipse2D.Double(4,4,504,504)
                : new RoundRectangle2D.Double(4,4,504,504,244,244);
        surface(g,edge,512,512);
        g.setPaint(gradient(90,0,390,512,0xffaaaab0,0x18555566,0x88787981));
        g.setStroke(new BasicStroke(6));
        g.draw(edge);
        robot(g,256,247,340,false);
        export(g,path);
    }

    public static void main(String[] args) throws Exception {
        String[] densities = {"mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"};
        int[] sizes = {48,72,96,144,192};
        for(int i=0;i<sizes.length;i++) {
            String path = RES+"mipmap-"+densities[i]+"/ic_launcher";
            icon(sizes[i],false,path);
            icon(sizes[i],true,path+"_round");
        }
        icon(512,false,PACK+"altvOS-square");
        icon(512,true,PACK+"altvOS-round");
        for(boolean mono : new boolean[]{false,true}) {
            Graphics2D g = start(432,432);
            robot(g,216,212,220,mono);
            export(g,RES+"drawable-xxxhdpi/altvos_"+(mono?"mono":"foreground"));
        }
        for(int scale : new int[]{1,4}) {
            Graphics2D g = start(320*scale,180*scale);
            g.scale(scale,scale);
            surface(g,new Rectangle(0,0,320,180),320,180);
            robot(g,70,89,80,false);
            Shape word = new Font("Segoe UI Semibold",Font.PLAIN,60)
                    .createGlyphVector(g.getFontRenderContext(),"altvOS").getOutline();
            Rectangle2D box = word.getBounds2D();
            g.translate(124,90-box.getHeight()/2);
            g.scale(166/box.getWidth(),1);
            word = AffineTransform.getTranslateInstance(-box.getX(),-box.getY()).createTransformedShape(word);
            pearl(g,word,(int)box.getWidth(),(int)box.getHeight());
            export(g,scale==1?RES+"drawable-xhdpi/tv_banner":PACK+"altvOS-tv");
        }
    }
}
