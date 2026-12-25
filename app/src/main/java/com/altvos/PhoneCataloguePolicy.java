package com.altvos;

import java.util.HashSet;
import java.util.Set;

/** Reject malformed phone drafts before the render-thread mailbox. Native State
 * must independently validate revision, exact visible membership and commit. */
final class PhoneCataloguePolicy {
    static final int MAX_BYTES=65536, MAX_APPS=256, MAX_FAVORITES=6;
    private static boolean pkg(String value) {
        return value.length()<=255 && value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*");
    }
    static boolean validWrite(String raw) {
        if(raw==null||raw.length()>MAX_BYTES)return false;
        String[] parts=raw.split("\n",-1);
        if(parts.length<2||parts.length>MAX_APPS+2
                ||!parts[0].matches("[0-9a-f]{16}-[0-9a-f]{16}")
                ||!parts[1].matches("[0-6]"))return false;
        int pinned=parts[1].charAt(0)-'0';
        if(pinned>parts.length-2||pinned>MAX_FAVORITES)return false;
        Set<String> seen=new HashSet<>();
        for(int i=2;i<parts.length;i++)if(!pkg(parts[i])||!seen.add(parts[i]))return false;
        return true;
    }
}
