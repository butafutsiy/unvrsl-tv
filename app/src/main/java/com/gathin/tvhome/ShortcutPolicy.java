package com.gathin.tvhome;

/** Only explicit extra TV/media-app keys and vendor-specific codes; standard controls are excluded. */
final class ShortcutPolicy {
    private ShortcutPolicy(){}
    static boolean allowed(int code){
        return (code>=183&&code<=186)||(code>=188&&code<=203)||code==229||code==232||code==233||code==234||code==235||code==236||code==237||code==238||code==239||code==240||code>=1000&&code<=65535;
    }
}