package com.altvos;

/** Visual, bounded user choices; no Android intents or private data. */
final class MotionPolicy {
    static final String LABELS="dock_labels", ZOOM="dock_scale", MODE="motion_mode",
            AVATAR="avatar_style", SHAPE="avatar_shape";
    static final String ICONS="dock_icons", QUALITY="glass_quality";
    static final String SIZE="dock_size", GAP="dock_gap", OFFSET="dock_offset";
    private static final String[] SIZES={"100%","90%","80%"};
    private static final String[] GAPS={"Обычный","Узкий","Широкий"};
    private static final String[] OFFSETS={"Обычно","Ниже","Ещё ниже"};
    static final int PHONE_AVATAR=6;
    static final int HIDDEN_AVATAR=5;
    private static final String[] LABEL_OPTIONS={"Скрыты","При выборе","Всегда"};
    private static final String[] ZOOM_OPTIONS={"Без увеличения","+3%","+6%","+12%","+22%"};
    private static final String[] MODE_OPTIONS={"Плавный","Быстрый"};
    private static final String[] QUALITY_OPTIONS={"Автоматически","Производительность","Максимум"};
    private static final String[] AVATAR_OPTIONS={"Как сейчас / Android","Минимализм","Персонаж","Робот","Кот","Скрыть фото","Фото с телефона"};
    private static final String[] SHAPE_OPTIONS={"Круг","Скруглённый квадрат"};
    static String key(String action){
        switch(action){
            case "motion:icons":return ICONS;
            case "motion:dockSize":return SIZE;
            case "motion:dockGap":return GAP;
            case "motion:dockOffset":return OFFSET;
            case "motion:labels":return LABELS;
            case "motion:scale":return ZOOM;
            case "motion:mode":return MODE;
            case "motion:quality":return QUALITY;
            case "motion:avatar":return AVATAR;
            case "motion:shape":return SHAPE;
            default:return "";
        }
    }
    static boolean allowed(String key){return options(key).length>0;}
    static boolean actionAllowed(String action){return allowed(key(action));}
    private static String[] options(String key){
        switch(key){
            case ICONS:return new String[]{"Баннеры","Квадраты","Круги","Монохром · текст","Стекло"};
            case SIZE:return SIZES;
            case GAP:return GAPS;
            case OFFSET:return OFFSETS;
            case LABELS:return LABEL_OPTIONS;
            case ZOOM:return ZOOM_OPTIONS;
            case MODE:return MODE_OPTIONS;
            case QUALITY:return QUALITY_OPTIONS;
            case AVATAR:return AVATAR_OPTIONS;
            case SHAPE:return SHAPE_OPTIONS;
            default:return new String[0];
        }
    }
    static int defaultValue(String key){
        return LABELS.equals(key)?1:ZOOM.equals(key)?2:0;
    }
    static int value(String key,int raw){
        return raw>=0&&raw<options(key).length?raw:defaultValue(key);
    }
    static String label(String key,int raw){return options(key)[value(key,raw)];}
    static int next(String key,int raw,int direction){
        if(!allowed(key))throw new IllegalArgumentException("Invalid motion key");
        return Math.floorMod(value(key,raw)+(direction<0?-1:1),options(key).length);
    }
    // Only the effective texture budget crosses JNI. Existing bits remain stable.
    static int qualityFlags(int raw,boolean constrainedDevice){
        int mode=value(QUALITY,raw);
        return (mode==1 || (mode==0 && constrainedDevice)) ? (1<<19) : 0;
    }
    // Distinct JNI snapshot; never overload the legacy flag bits or dashboard masks.
    static int dockFlags(int size,int gap,int offset){
        return (value(SIZE,size)<<10)|(value(GAP,gap)<<12)|(value(OFFSET,offset)<<14);
    }
    static int snapshot(int labels,int zoom,int mode,int avatar,int shape){
        return value(LABELS,labels)|(value(ZOOM,zoom)<<2)|(value(MODE,mode)<<5)
                |(value(AVATAR,avatar)<<6)|(value(SHAPE,shape)<<9);
    }
}
