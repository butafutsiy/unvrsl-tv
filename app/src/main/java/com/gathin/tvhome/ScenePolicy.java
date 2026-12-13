package com.gathin.tvhome;

import java.util.Arrays;

/** Pure layout rules. A widget belongs to exactly one zone. */
final class ScenePolicy {
    static final String[] KEYS={"weather","notes","fx","spotify"};
    static final String[] NAMES={"Погода","Заметки","Курсы валют","Spotify"};
    static final String[] PLACES={"auto","left","right","bottom","hub","off"};
    static final String[] PLACE_NAMES={"По композиции","Слева","Справа","Под часами","Нижний экран","Скрыть"};
    static final String[] STYLES={"bare","glass","solid"};
    static final String[] STYLE_NAMES={"Без фона","Стекло","Плотный фон"};
    private ScenePolicy(){}
    static String valid(String value,String[] options,String fallback){return Arrays.asList(options).contains(value)?value:fallback;}
    static String place(String layout,String selected,boolean enabled){
        if(!enabled)return "off";
        selected=valid(selected,PLACES,"hub");
        if(!"auto".equals(selected))return selected;
        switch(layout){
            case "studio_left":return "left";
            case "studio_right":return "right";
            case "compact":return "bottom";
            default:return "hub";
        }
    }
    static String anchor(String layout,String selected){
        if(!"auto".equals(selected))return valid(selected,new String[]{"left","center","right"},"center");
        if("studio_left".equals(layout)||"ambient".equals(layout))return "right";
        if("horizon".equals(layout)||"studio_right".equals(layout))return "left";
        return "center";
    }
    static boolean home(String zone){return "left".equals(zone)||"right".equals(zone)||"bottom".equals(zone);}
}