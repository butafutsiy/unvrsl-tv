package com.gathin.tvhome;

final class HubPolicy {
    private HubPolicy() {}
    static boolean canEnter(boolean singleRow, int position, int count, int columns, boolean library) {
        if (library) return true;
        if (position < 0 || count <= 0 || position >= count) return false;
        return singleRow || position / Math.max(1, columns) == (count - 1) / Math.max(1, columns);
    }
    static int profile(int p) { return Math.max(0, Math.min(2, p)); }
}
