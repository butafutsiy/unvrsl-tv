package com.altvos;
public final class PhoneCataloguePolicyTest {
    private static int n;
    private static void check(boolean value){if(!value)throw new AssertionError("case "+n);n++;}
    public static void main(String[] args) {
        String r="1234567890abcdef-0123456789abcdef";
        check(PhoneCataloguePolicy.validWrite(r+"\n0"));
        check(PhoneCataloguePolicy.validWrite(r+"\n1\ncom.one\ncom.two"));
        check(PhoneCataloguePolicy.validWrite(r+"\n0\ncom.one"));
        check(PhoneCataloguePolicy.validWrite(r+"\n1\nandroid"));
        for(String invalid:new String[]{
            r+"\n7\ncom.one",r+"\n2\ncom.one",r+"\n1\n!com.one",
            r+"\n0\ncom.one\ncom.one",r+"\n0\ncom..one",r+"\n0\ncom.one\n",
            r+"\n01\ncom.one",r+"\n-1\ncom.one",r+"\n0\nandroid/../a",
            r+"\n0\ncom. one",r+"\n0\ncom.1one",r+"\n0\ncom.one\r",
            "bad\n0\ncom.one","\n0","",null})check(!PhoneCataloguePolicy.validWrite(invalid));
        StringBuilder all=new StringBuilder(r+"\n6");
        for(int i=0;i<256;i++)all.append("\ncom.app").append(i);
        check(PhoneCataloguePolicy.validWrite(all.toString()));
        all.append("\ncom.over");check(!PhoneCataloguePolicy.validWrite(all.toString()));
        StringBuilder giant=new StringBuilder(r+"\n0\ncom.");
        for(int i=0;i<256;i++)giant.append('a');
        check(!PhoneCataloguePolicy.validWrite(giant.toString()));
        System.out.println("Phone catalogue policy checks: "+n+" PASS");
    }
}
