package com.gathin.tvhome;

final class Horizon {
    private Horizon(){}
    static String greeting(int hour,String name){
        String phrase=hour<5?"Доброй ночи":hour<12?"Доброе утро":hour<18?"Добрый день":hour<23?"Добрый вечер":"Доброй ночи";
        return name.trim().isEmpty()?phrase:phrase+", "+name.trim();
    }
    static String brief(String value){
        int degree=value.indexOf('°');
        if(degree<0)return "";
        String[] parts=value.split("\\n");
        return value.substring(0,degree+1)+(parts.length>1?" "+parts[1]:"");
    }
}
