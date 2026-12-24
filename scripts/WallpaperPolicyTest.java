package com.altvos;

public final class WallpaperPolicyTest {
    public static void main(String[] args) {
        assert WallpaperPolicy.width(3840, 2160) == 1920;
        assert WallpaperPolicy.width(1280, 720) == 1280;
        assert WallpaperPolicy.width(1920, 720) == 1280;
        assert WallpaperPolicy.sample(3840, 2160, 1920) == 2;
        assert WallpaperPolicy.sample(1920, 1080, 1920) == 1;
        for (int w : new int[]{1280, 1920}) {
            for (int x : new int[]{1, 1200, 4096, 65535}) {
                for (int y : new int[]{1, 720, 2160, 65536}) {
                    int n = WallpaperPolicy.sample(x, y, w);
                    assert (n & (n - 1)) == 0;
                    assert (long)((x+n-1)/n) * ((y+n-1)/n) <= w*w*9/8;
                }
            }
        }
        try {
            WallpaperPolicy.sample(-1, 0, 1280);
            throw new AssertionError("Invalid image accepted");
        } catch (IllegalArgumentException expected) { }
        long[] intervals = {0, 900000, 3600000, 21600000, 86400000};
        assert !WallpaperPolicy.due(0, Long.MAX_VALUE);
        for (int i = 1; i < intervals.length; i++) {
            assert !WallpaperPolicy.due(i, intervals[i]-1);
            assert WallpaperPolicy.due(i, intervals[i]);
        }
        for (int i = 0; i < WallpaperPolicy.CATEGORIES.length; i++) {
            String url = WallpaperPolicy.search(i, 1920);
            assert url.contains("purity=100") && url.contains("ratios=16x9");
            assert url.contains("atleast=1920x1080");
            assert url.contains("&q=") == (i != 0);
        }
        assert WallpaperPolicy.search(2, 1280).endsWith("1280x720&q=mountains");
        System.out.println("Wallpaper policy tests passed");
    }
}
