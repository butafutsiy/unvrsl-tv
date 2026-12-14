package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Draws the tvOS style lighter band behind the first (dock) row and adds a gap below it. */
public class DockDecoration extends RecyclerView.ItemDecoration {

    private final int dockSize;
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF(), rimRect = new RectF();
    private final AdaptiveGlass frost = new AdaptiveGlass();
    private Design design;
    void setDesign(Design value){design=value;}
    private int tint(int color){return design==null?color:design.shade(color);}
    private int glassStrength=65;
    private String shape="soft",surface="glass";
    private final Paint shading=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusLight=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix lightMatrix=new Matrix();
    private final RadialGradient focusShader=new RadialGradient(0,0,1,new int[]{0x29ffffff,0x0bffffff,0x00ffffff},new float[]{0f,.45f,1f},Shader.TileMode.CLAMP);
    private float focusX=Float.NaN;
    private LinearGradient sheenShader;
    private float sheenTop=Float.NaN,sheenBottom=Float.NaN;
    private boolean lowPower;
    void setLowPower(boolean value){lowPower=value;}
    void setOptions(DockOptions options){shape=options.shape();surface=options.surface();namesRoom="always".equals(options.names())?22*density:0;}
    void setGlassStrength(int strength){glassStrength=Math.max(0,Math.min(100,strength));}

    /** Extra band below the tiles for their names (always_show_names), in px. */
    private float namesRoom;
    /** Light glass like the top bar's pills (config.xml dock_glass): a white tint that fades downwards. */
    private final boolean lightGlass;
    /** Padding all round the tiles equal to the gap between them (config.xml dock_even_padding). */
    private final boolean evenPadding;
    /** The band's top and bottom the glass gradient was made for; it is remade when they move. */
    private float shaderTop = Float.NaN, shaderBottom = Float.NaN;
    /** Draw the band and its edge (config.xml dock_band); false leaves the tiles floating on the wallpaper. */
    private final boolean bandVisible;
    /** single_row: the tiles after the dock share its row, so they take the same offsets to stay level with it. */
    private final boolean singleRow;
    /** dock_band_all: in a single row, the band runs behind every app instead of the dock apps only. */
    private final boolean bandAll;

    /**
     * @param translucent the cinematic shelf's band: the artwork and the glow show through it.
     * @param names       the dock tiles show their names, so the band reaches down over them.
     * @param opacity     the plain band's opacity in percent (dock_opacity), so a wallpaper can show through it.
     * @param lightGlass  a light frosted band like the pills, for a sky or wallpaper behind it.
     * @param evenPadding the band's padding is the gap between the tiles on all four sides (dock_even_padding).
     * @param bandVisible false skips the band and its edge, so the tiles float on the wallpaper (dock_band).
     * @param singleRow   every app sits in the dock's row (single_row); the band covers the dock apps only, unless bandAll.
     * @param bandAll     with singleRow, the band runs behind every app in the row (dock_band_all).
     */
    DockDecoration(int dockSize, float density, boolean translucent, boolean names, int opacity, boolean lightGlass,
                   boolean evenPadding, boolean bandVisible, boolean singleRow, boolean bandAll) {
        this.dockSize = dockSize;
        this.singleRow = singleRow;
        this.bandAll = singleRow; // entire visible favorites shelf
        this.density = density;
        this.namesRoom = names ? 22 * density : 0;
        this.lightGlass = lightGlass;
        this.evenPadding = evenPadding;
        this.bandVisible = bandVisible;
        band.setColor(translucent ? 0x8C121014 : (Math.round(opacity * 2.55f) << 24) | 0x141416);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(lightGlass ? 0x38FFFFFF : translucent ? 0x26FFFFFF : 0x1FFFFFFF);
    }

    /** Concentric corners: the band's radius is the tiles' radius plus the band's padding around them. */
    static float radiusPx(float tileRadiusPx, float paddingPx) {
        return tileRadiusPx + paddingPx;
    }

    /**
     * The band's padding on every side for dock_even_padding: the gap between two dock tiles (a cell minus its tile, as
     * AppAdapter.tileWidthPx lays them out), capped by the room the grid leaves at its edges.
     */
    static float evenPaddingPx(int innerWidthPx, int columns, int tileWidthPx, float roomPx) {
        float gap = columns > 0 ? innerWidthPx / (float) columns - tileWidthPx : 0f;
        return Math.max(0f, Math.min(gap, roomPx));
    }

    static int centerSpace(int inner,int cell,int count){
        if(inner<=0||cell<=0||count<=0)return 0;
        return (int)Math.max(0L,((long)inner-(long)cell*count)/2);
    }
    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        int pos = parent.getChildAdapterPosition(view);
        if (pos >= 0 && (singleRow || pos < dockSize)) {
            outRect.top = (int) (6 * density);
            outRect.bottom = (int) (12 * density);
            if(singleRow&&parent.getAdapter()!=null&&!state.isPreLayout()){
                int inner=parent.getWidth()-parent.getPaddingLeft()-parent.getPaddingRight();
                int count=parent.getAdapter().getItemCount();
                int visibleCount=parent.getAdapter() instanceof AppAdapter?Math.max(1,((AppAdapter)parent.getAdapter()).appCount()):count;
                int cell=Math.max(1,inner/Math.max(1,dockSize));
                int remaining=(int)Math.max(0L,(long)inner-(long)cell*count);
                // Reserve the hidden library cell before focus changes. Center the favorites when room permits.
                int leading=Math.min(centerSpace(inner,cell,visibleCount),remaining);
                int trailing=remaining-leading;
                boolean rtl=parent.getResources().getBoolean(R.bool.rtl_app_grid);
                if(pos==0){if(rtl)outRect.right=leading;else outRect.left=leading;}
                if(pos==count-1){if(rtl)outRect.left=trailing;else outRect.right=trailing;}
            }
        }
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (!bandVisible||"floating".equals(surface)) return;
        boolean any = false;
        int cardWidth = 0;
        focusX=Float.NaN;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int pos = parent.getChildAdapterPosition(child);
            if (pos < 0 || (!bandAll && pos >= dockSize)) continue;
            if(singleRow&&parent.getAdapter() instanceof AppAdapter){
                AppAdapter adapter=(AppAdapter)parent.getAdapter();
                if(adapter.appCount()>0&&adapter.isLibraryAt(pos))continue;
            }
            RecyclerView.ViewHolder vh = parent.getChildViewHolder(child);
            View card = vh instanceof AppAdapter.Holder ? ((AppAdapter.Holder) vh).card : child.findViewById(R.id.card);
            if (card == null) card=child.findViewById(R.id.btnLibrary);
            if (card == null||card.getWidth()<=0||card.getHeight()<=0||card.getVisibility()!=View.VISIBLE||card.getAlpha()==0f) continue;
            float l = child.getLeft() + card.getLeft();
            float t = child.getTop() + card.getTop() + child.getTranslationY();
            float r = l + card.getWidth();
            float b = t + card.getHeight();
            if(card.hasFocus()||child.hasFocus())focusX=(l+r)/2;
            if(vh instanceof AppAdapter.Holder||cardWidth==0)cardWidth=card.getWidth();
            if (!any) {
                rect.set(l, t, r, b);
                any = true;
            } else {
                rect.union(l, t, r, b);
            }
        }
        if (!any) return;
        float pad = 10 * density;
        // The band can only draw inside the grid, and the first and last dock tiles sit 12dp in from its
        // edges: a full 14dp at the sides sliced the rounded ends flat (#454). Keep the sides, with the
        // 1dp edge line, inside the grid; the top and bottom have room.
        // 22dp at the sides (the grid's 10dp padding makes room): a focused first or last tile grows about 7dp
        // outwards and still keeps about the band's top margin from its rounded end.
        float sidePad = 18 * density;
        float side = Math.max(0f, Math.min(sidePad, Math.min(rect.left, parent.getWidth() - rect.right) - density));
        float radius = AppAdapter.cornerRadius(cardWidth, density);
        if (evenPadding) {
            // The same padding on all four sides, so the band's corners are concentric with the tiles' everywhere.
            int inner = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            // A single row's tiles can run off the screen, so only its top limits the padding; its ends are clamped below.
            float room = (singleRow ? rect.top : Math.min(rect.top, Math.min(rect.left, parent.getWidth() - rect.right))) - density;
            float even = Math.min(20*density,evenPaddingPx(inner, dockSize, cardWidth, room));
            rect.inset(-even, -even);
            radius = radiusPx(radius, even);
        } else {
            // dock_even_padding off: the band as before, with its fixed 26 dp corners.
            rect.inset(singleRow ? -sidePad : -side, -pad);
            radius = 24 * density;
        }
        if (singleRow) {
            // Tiles past the screen's edge: the band stops at the grid's edge with its rounded end instead of being
            // sliced square there.
            rect.left = Math.max(rect.left, density);
            rect.right = Math.min(rect.right, parent.getWidth() - density);
        }
        rect.bottom += namesRoom;
        if(rect.width()<=0||rect.height()<=0)return;
        radius=DockOptions.radius(shape,radius,rect.height(),density);
        if("solid".equals(surface)){
            shading.setColor(tint(0xe629292e));c.drawRoundRect(rect,radius,radius,shading);
            c.drawRoundRect(rect,radius,radius,edge);return;
        }
        if (lightGlass && (rect.top != shaderTop || rect.bottom != shaderBottom)) {
            // The pills' glass (pill_bg: white, 18% fading to 8%), a little fainter over this much larger area.
            band.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, 0x24FFFFFF, 0x0DFFFFFF,
                    Shader.TileMode.CLAMP));
            shaderTop = rect.top;
            shaderBottom = rect.bottom;
        }
        View home=parent.getRootView().findViewById(R.id.root);
        boolean oled=home!=null&&Boolean.TRUE.equals(home.getTag(R.id.unvrsl_oled_mode));
        boolean frosted=!lowPower&&!oled&&frost.draw(c,parent,home,rect,radius,glassStrength);
        if(frosted){
            shading.setColor(tint(frost.readableTint(glassStrength)));c.drawRoundRect(rect,radius,radius,shading);
        }else{
            shading.setColor(oled?0xe5101012:tint(0xb8212125));c.drawRoundRect(rect,radius,radius,shading);
        }
        if(!lowPower&&!oled&&glassStrength>0){
            if(sheenShader==null||sheenTop!=rect.top||sheenBottom!=rect.bottom){
                sheenTop=rect.top;sheenBottom=rect.bottom;
                sheenShader=new LinearGradient(0,rect.top,0,rect.bottom,new int[]{0x30ffffff,0x08ffffff,0x02ffffff,0x14ffffff},new float[]{0f,.17f,.78f,1f},Shader.TileMode.CLAMP);
            }
            sheen.setShader(sheenShader);sheen.setAlpha(glassStrength*255/100);c.drawRoundRect(rect,radius,radius,sheen);
            if(!Float.isNaN(focusX)){
                lightMatrix.setScale(Math.max(rect.height(),cardWidth*1.35f),rect.height()*.82f);
                lightMatrix.postTranslate(Math.max(rect.left,Math.min(rect.right,focusX)),rect.top);
                focusShader.setLocalMatrix(lightMatrix);focusLight.setShader(focusShader);focusLight.setAlpha(glassStrength*255/100);
                c.drawRoundRect(rect,radius,radius,focusLight);
            }
        }
        edge.setColor(oled||design==null?0x22ffffff:0x54000000|(design.accent&0xffffff));
        rimRect.set(rect);rimRect.inset(density/2f,density/2f);
        c.drawRoundRect(rimRect, Math.max(0,radius-density/2f), Math.max(0,radius-density/2f), edge);
    }
}
