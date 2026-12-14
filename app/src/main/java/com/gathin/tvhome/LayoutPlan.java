package com.gathin.tvhome;

/** One catalog for the TV, live editor and mobile companion. */
enum LayoutPlan {
    PANORAMA("Панорама","Часы слева, погода и музыка справа. Заметки и курсы под часами.","horizon","right","bottom","bottom","right"),
    SIDES("Две колонки","Время по центру. Погода и курсы слева, заметки и музыка справа.","cinema","left","right","left","right"),
    STRIP("Лента","Компактные часы по центру и один ряд виджетов под ними.","compact","bottom","bottom","bottom","bottom"),
    CINEMA("Кино","Только часы и приложения. Виджеты доступны в центре управления.","cinema","hub","hub","hub","hub");

    final String name,description,layout;
    private final String[] zones;
    LayoutPlan(String name,String description,String layout,String... zones){
        this.name=name;
        this.description=description;
        this.layout=layout;
        this.zones=zones;
    }
    String zone(String key){
        int i=java.util.Arrays.asList(ScenePolicy.KEYS).indexOf(key);
        if(i<0)throw new IllegalArgumentException(key);
        return zones[i];
    }
}
