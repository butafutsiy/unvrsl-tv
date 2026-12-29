package com.altvos;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Optional metadata-only shelf using the Android TV public provider.
 *  Call query on a background worker, only after the user enables this shelf.
 *  No network, private storage, account, cookie, media playback, or provider writes. */
final class MediaShelf {
    static final String YOUTUBE = "com.google.android.youtube.tv";
    static final String LAMPA = "top.rootu.lampa";
    static final String VK = "com.vk.tv";
    static final String RUTUBE = "ru.rutube.app.tv";
    static final String[] PACKAGES = {YOUTUBE, LAMPA, VK, RUTUBE};
    static final String[] NAMES = {"YouTube", "LAMPA", "VK Видео", "RUTUBE"};
    // Only vendor-published package names: mobile apps are a fallback if the
    // exact TV package is unavailable on an Android TV sideload installation.
    private static final String[][] VARIANTS={ {YOUTUBE},{LAMPA},{VK,"com.vk.vkvideo"},{RUTUBE,"ru.rutube.app","rtb.mobile.android"} };
    static int providerIndex(String pkg){for(int i=0;i<VARIANTS.length;i++)for(String v:VARIANTS[i])if(v.equals(pkg))return i;return -1;}
    static String installedPackage(Context ctx,int index){for(String pkg:VARIANTS[index])if(installed(ctx,pkg))return pkg;return PACKAGES[index];}
    static String name(String pkg){int i=providerIndex(pkg);return i<0?"":NAMES[i];}
    static final String PERMISSION = "android.permission.READ_TV_LISTINGS";

    enum Status { AVAILABLE, EMPTY, NOT_INSTALLED, PERMISSION_REQUIRED, UNAVAILABLE, CANCELLED }
    enum Kind { RECOMMENDATION, CONTINUE, COLLECTION }

    static final class Card {
        final String packageName, title, section, detail, artworkUri, alternateArtworkUri;
        final Kind kind;
        // Never expose or execute the original publisher-supplied serialized Intent.
        private final Intent target;
        private final String key;
        String stableKey(){return key;}
        Card(String pkg, String title, String section, String detail,
             String artworkUri, String alternateArtworkUri, Kind kind, Intent target) {
            this.packageName = pkg;
            this.title = title;
            this.section = section;
            this.detail = detail;
            this.artworkUri = artworkUri;
            this.alternateArtworkUri = alternateArtworkUri;
            this.kind = kind;
            this.target = target;
            this.key = target.toUri(Intent.URI_INTENT_SCHEME);
        }
    }

    static final class Result {
        final String packageName;
        final Status status;
        final Card[] cards;
        Result(String pkg, Status status, ArrayList<Card> rows) {
            packageName = pkg;
            this.status = status;
            cards = rows.toArray(new Card[0]);
        }
    }

    private static final int MAX_ROWS = 128, MAX_CHANNELS = 16, MAX_CARDS = 12;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern NUMERIC_ID = Pattern.compile("[0-9]{1,14}");
    private static final Pattern TMDB_PATH =
            Pattern.compile("^/(movie|tv)/([0-9]{1,14})(?:-[A-Za-z0-9-]+)?/?$");
    private static final Pattern TMDB_ART =
            Pattern.compile("(?:^|/)t/p/(?:original|w[0-9]{2,4})/([A-Za-z0-9]{20,48}\\.(?:jpg|jpeg|png|webp))$");
    private static final ComponentName LAMPA_MAIN = new ComponentName(LAMPA, LAMPA + ".MainActivity");

    private static boolean allowed(String pkg) { return providerIndex(pkg)>=0; }
    static boolean installed(Context ctx,String pkg){return shortcut(ctx,pkg)!=null;}

    private static Intent shortcut(Context ctx, String pkg) {
        if (!allowed(pkg)) return null;
        PackageManager pm = ctx.getPackageManager();
        try {
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            // Reconstruct rather than trusting any selector or extras.
            if (i == null) return null;
            Intent safe = new Intent(Intent.ACTION_MAIN).setPackage(pkg)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.getComponent() != null && pkg.equals(i.getComponent().getPackageName()))
                safe.setComponent(i.getComponent());
            else return null;
            return resolved(ctx, pkg, safe);
        } catch (RuntimeException unavailable) { return null; }
    }

    private static Intent resolved(Context ctx, String pkg, Intent intent) {
        if (!allowed(pkg) || !pkg.equals(intent.getPackage())) return null;
        try {
            PackageManager pm = ctx.getPackageManager();
            ResolveInfo r = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            ActivityInfo info = r == null ? null : r.activityInfo;
            if (info == null || !pkg.equals(info.packageName) || !info.exported || !info.enabled
                    || !info.applicationInfo.enabled) return null;
            if (info.permission != null && pm.checkPermission(info.permission, ctx.getPackageName())
                    != PackageManager.PERMISSION_GRANTED) return null;
            return new Intent(intent).setComponent(new ComponentName(info.packageName, info.name));
        } catch (RuntimeException unavailable) { return null; }
    }

    static boolean openApp(Context ctx, String pkg) {
        Intent safe = shortcut(ctx, pkg);
        return start(ctx, pkg, safe);
    }

    static boolean openCard(Context ctx, Card card) {
        if (card == null || !allowed(card.packageName)) return false;
        // Revocation hides the shelf and stops metadata-based launches.
        if (card.kind != Kind.COLLECTION
                && ctx.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) return false;
        return start(ctx, card.packageName, new Intent(card.target));
    }

    /** Public editorial picks fill gaps in the media desktop. These need no TV listings access. */
    static Result withCollection(Context ctx, String pkg, Result published) {
        ArrayList<Card> rows = new ArrayList<>();
        if (published != null) java.util.Collections.addAll(rows, published.cards);
        if (YOUTUBE.equals(pkg)) {
            addCollectionCard(ctx, rows, pkg, "Интерстеллар", "Трейлер · Warner Bros.",
                    "https://www.youtube.com/watch?v=zSWdZVtXT7E",
                    "https://i.ytimg.com/vi/zSWdZVtXT7E/mqdefault.jpg");
            addCollectionCard(ctx, rows, pkg, "Начало", "Трейлер · Rotten Tomatoes",
                    "https://www.youtube.com/watch?v=YoHD9XEInc0",
                    "https://i.ytimg.com/vi/YoHD9XEInc0/mqdefault.jpg");
        } else if (LAMPA.equals(pkg)) {
            addCollectionCard(ctx, rows, pkg, "Интерстеллар", "Фильм · 2014",
                    "https://www.themoviedb.org/movie/157336",
                    "https://image.tmdb.org/t/p/w500/xJHokMbljvjADYdit5fK5VQsXEG.jpg");
            addCollectionCard(ctx, rows, pkg, "Начало", "Фильм · 2010",
                    "https://www.themoviedb.org/movie/27205",
                    "https://image.tmdb.org/t/p/w500/8ZTVqvKDQ8emSGUEMjsS4yHAwrp.jpg");
        }
        if (rows.isEmpty()) return published;
        return new Result(pkg, Status.AVAILABLE, rows);
    }

    private static void addCollectionCard(Context ctx, ArrayList<Card> rows, String pkg,
                                          String title, String detail, String link, String art) {
        Intent target = metadataIntent(ctx, pkg, link);
        if (target == null) return;
        Card card = new Card(pkg, title, "Фантастика", detail, art, "", Kind.COLLECTION, target);
        for (Card row : rows) if (row.stableKey().equals(card.stableKey())) return;
        rows.add(card);
    }

    private static boolean start(Context ctx, String pkg, Intent i) {
        if (i == null) return false;
        Intent safe = resolved(ctx, pkg, i);
        if (safe == null) return false;
        try {
            ctx.startActivity(safe);
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }

    // Public, consent-filtered provider rows only. Do not query watched_programs.
    static Result query(Context ctx, String pkg, CancellationSignal cancellation) {
        ArrayList<Card> out = new ArrayList<>();
        if (!allowed(pkg) || shortcut(ctx, pkg) == null)
            return new Result(pkg, Status.NOT_INSTALLED, out);
        if (ctx.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED)
            return new Result(pkg, Status.PERMISSION_REQUIRED, out);
        CancellationSignal signal = cancellation == null ? new CancellationSignal() : cancellation;
        Set<String> seen = new HashSet<>();
        boolean available = false;
        try {
            // Watch Next: only app-published, user-visible CONTINUE entries.
            available = readRows(ctx, pkg,
                    TvContract.WatchNextPrograms.CONTENT_URI.buildUpon()
                            .appendQueryParameter("package", pkg).build(),
                    true, "Продолжить · открыть карточку", seen, out, signal);
            if (out.size() < MAX_CARDS) {
                Uri channels = TvContract.Channels.CONTENT_URI.buildUpon()
                        .appendQueryParameter("package", pkg).build();
                String[] columns = {"package_name", "_id", "display_name",
                        "type", "searchable", "browsable"};
                try (Cursor c = ctx.getContentResolver().query(channels, columns,
                        null, null, null, signal)) {
                    if (c != null) {
                        available = true;
                        int inspected = 0, accepted = 0;
                        while (inspected++ < MAX_ROWS && accepted < MAX_CHANNELS
                                && out.size() < MAX_CARDS && c.moveToNext()) {
                            signal.throwIfCanceled();
                            if (!pkg.equals(c.getString(0)) || c.isNull(1)
                                    || !"TYPE_PREVIEW".equals(c.getString(3))
                                    || c.getInt(4) != 1 || c.getInt(5) != 1) continue;
                            accepted++;
                            String section = bounded(c.getString(2), 96);
                            if (section.isEmpty()) section = "Опубликованные подборки";
                            Uri programs = TvContract.buildPreviewProgramsUriForChannel(c.getLong(1))
                                    .buildUpon().appendQueryParameter("package", pkg).build();
                            available |= readRows(ctx, pkg, programs, false, section, seen, out, signal);
                        }
                    }
                } catch (OperationCanceledException cancel) { throw cancel; }
                catch (RuntimeException unavailable) { /* OEM provider may restrict channels. */ }
            }
        } catch (OperationCanceledException cancel) {
            return new Result(pkg, Status.CANCELLED, new ArrayList<>());
        }
        // If any permission was revoked during the query, discard even partial rows.
        if (ctx.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED)
            return new Result(pkg, Status.PERMISSION_REQUIRED, new ArrayList<>());
        if (signal.isCanceled()) return new Result(pkg, Status.CANCELLED, new ArrayList<>());
        return new Result(pkg, !out.isEmpty() ? Status.AVAILABLE
                : available ? Status.EMPTY : Status.UNAVAILABLE, out);
    }

    private static boolean readRows(Context ctx, String pkg, Uri source, boolean next,
                                    String section, Set<String> seen, ArrayList<Card> out,
                                    CancellationSignal signal) {
        String[] common = {"package_name", "title", "intent_uri", "poster_art_uri",
                "thumbnail_uri", "season_display_number", "episode_display_number",
                "searchable", "browsable"};
        String[] columns = next ? java.util.Arrays.copyOf(common, common.length + 1) : common;
        if (next) columns[common.length] = "watch_next_type";
        try (Cursor r = ctx.getContentResolver().query(source, columns,
                null, null, next ? "last_engagement_time_utc_millis DESC" : "weight DESC", signal)) {
            if (r == null) return false;
            int inspected = 0;
            while (inspected++ < MAX_ROWS && out.size() < MAX_CARDS && r.moveToNext()) {
                signal.throwIfCanceled();
                if (!pkg.equals(r.getString(0)) || r.getInt(7) != 1 || r.getInt(8) != 1
                        || next && (r.isNull(9) || r.getInt(9) !=
                        TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)) continue;
                String title = bounded(r.getString(1), 160);
                if (title.isEmpty()) continue;
                Intent safe = metadataIntent(ctx, pkg, r.getString(2));
                if (safe == null) continue;
                String detail = "";
                String season = bounded(r.getString(5), 24), episode = bounded(r.getString(6), 24);
                if (!season.isEmpty()) detail = "Сезон " + season;
                if (!episode.isEmpty()) detail += (detail.isEmpty() ? "Серия " : " · серия ") + episode;
                // Prefer landscape preview artwork to tall movie posters. A URL may only
                // be used by the bounded desktop loader after explicit consent.
                String artwork = artwork(ctx,pkg, r.getString(4));
                String poster = artwork(ctx,pkg, r.getString(3));
                Card card = new Card(pkg, title, section, detail, artwork, poster,
                        next ? Kind.CONTINUE : Kind.RECOMMENDATION, safe);
                if (seen.add(card.key)) out.add(card);
            }
            return true;
        } catch (OperationCanceledException cancel) { throw cancel; }
        catch (RuntimeException unavailable) { return false; }
    }

    /** Only explicit data contracts, no arbitrary action, type, flags, selector, grant,
     *  ClipData, lampaActivity JSON, autoplay/start-playback flag or extra forwarding. */
    private static Intent metadataIntent(Context ctx, String pkg, String encoded) {
        if (!allowed(pkg) || encoded == null || encoded.isEmpty() || encoded.length() > 32768)
            return null;
        try {
            Intent original = Intent.parseUri(encoded, Intent.URI_INTENT_SCHEME);
            ComponentName component = original.getComponent();
            if (original.getPackage() != null && !pkg.equals(original.getPackage())
                    || component != null && !pkg.equals(component.getPackageName())) return null;
            Intent safe = YOUTUBE.equals(pkg) ? youtube(original) : LAMPA.equals(pkg) ? lampa(original) : serviceVideo(pkg,original);
            if (safe == null) return null;
            Intent target = resolved(ctx, pkg, safe);
            if (target == null && YOUTUBE.equals(pkg)) {
                String id = safe.getData().getQueryParameter("v");
                target = resolved(ctx, pkg, new Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:" + id))
                        .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            return target;
        } catch (URISyntaxException | RuntimeException invalid) { return null; }
    }

    private static Intent youtube(Intent source) {
        Uri u = source.getData();
        if (u == null) return null;
        String id = null;
        String scheme = u.getScheme(), host = u.getHost();
        if ("https".equals(scheme) && u.getUserInfo() == null && u.getPort() == -1) {
            if (("www.youtube.com".equals(host) || "youtube.com".equals(host)
                    || "m.youtube.com".equals(host)) && "/watch".equals(u.getPath()))
                id = u.getQueryParameter("v");
            else if ("youtu.be".equals(host) && u.getPathSegments().size() == 1)
                id = u.getLastPathSegment();
        } else if ("vnd.youtube".equals(scheme) && !u.isHierarchical()) {
            id = u.getSchemeSpecificPart();
        }
        if (id == null || !VIDEO_ID.matcher(id).matches()) return null;
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + id))
                .setPackage(YOUTUBE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static Intent lampa(Intent source) {
        ComponentName c = source.getComponent();
        if (c != null && !LAMPA_MAIN.equals(c)) return null;
        String id = null, media = null, origin = null;
        Uri u = source.getData();
        if (u != null && "https".equals(u.getScheme()) && u.getUserInfo() == null
                && u.getPort() == -1 && ("themoviedb.org".equals(u.getHost())
                || "www.themoviedb.org".equals(u.getHost()))) {
            Matcher m = TMDB_PATH.matcher(u.getPath() == null ? "" : u.getPath());
            if (m.matches()) { media = m.group(1); id = m.group(2); origin = "tmdb"; }
        } else if (LAMPA_MAIN.equals(c) && u == null) {
            // LAMPA's actual published PreviewProgram intent carries these 3 fields.
            // MainActivity inserts them into JS strings, so reject all non-typed values.
            android.os.Bundle extra = source.getExtras();
            if (extra == null) return null;
            Object number = extra.get("id");
            if (number instanceof Integer || number instanceof Long || number instanceof String)
                id = String.valueOf(number);
            media = extra.getString("media");
            origin = extra.getString("source");
            if (origin == null || origin.isEmpty()) origin = "tmdb";
        }
        if (id == null || !NUMERIC_ID.matcher(id).matches()
                || !("movie".equals(media) || "tv".equals(media))
                || !("tmdb".equals(origin) || "cub".equals(origin))) return null;
        return new Intent(Intent.ACTION_VIEW).setPackage(LAMPA).setComponent(LAMPA_MAIN)
                .putExtra("id", id).putExtra("media", media).putExtra("source", origin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Public VK and RUTUBE video URL only. Discard arbitrary extras, flags,
     * query strings, supplied components, private-video access keys, and schemes. */
    private static Intent serviceVideo(String pkg,Intent source){
        Uri u=source.getData();
        if(u==null||!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getPort()!=-1)return null;
        String host=u.getHost(),path=u.getPath();
        if(path==null)return null;
        if(providerIndex(pkg)==2){
            if(!("vk.com".equals(host)||"www.vk.com".equals(host)||"vkvideo.ru".equals(host)||"www.vkvideo.ru".equals(host)))return null;
            if(!path.matches("/video-?[0-9]{1,14}_[0-9]{1,14}/?"))return null;
            return new Intent(Intent.ACTION_VIEW,Uri.parse("https://"+host+path)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        if(providerIndex(pkg)==3){
            if(!("rutube.ru".equals(host)||"www.rutube.ru".equals(host))||!path.matches("/video/[0-9a-fA-F]{32}/?"))return null;
            return new Intent(Intent.ACTION_VIEW,Uri.parse("https://rutube.ru"+path)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return null;
    }

    /** Allow only the actual provider's image source. No file://, arbitrary
     * hosts or opaque external intent payloads. Android continues to enforce
     * permissions on provider-owned content. */
    static String artwork(Context ctx,String pkg, String value) {
        if (!allowed(pkg)||value == null || value.length() > 2048) return "";
        try {
            Uri u = Uri.parse(value);
            String host = u.getHost();
            if("android.resource".equals(u.getScheme())&&pkg.equals(u.getAuthority()))return value;
            if("content".equals(u.getScheme())&&u.getAuthority()!=null&&u.getUserInfo()==null){
                android.content.pm.ProviderInfo p=ctx.getPackageManager().resolveContentProvider(u.getAuthority(),0);
                if(p!=null&&pkg.equals(p.packageName))return value;
            }
            // LAMPA may publish a TMDB image through its configured proxy. Keep only the
            // public image filename and request a TV-sized copy from the canonical CDN.
            if(LAMPA.equals(pkg)&&host!=null&&u.getUserInfo()==null
                    &&("https".equals(u.getScheme())||"http".equals(u.getScheme()))){
                String path=u.getPath();
                Matcher match=TMDB_ART.matcher(path==null?"":path);
                if(match.find())return "https://image.tmdb.org/t/p/w500/"+match.group(1);
            }
            if (!"https".equals(u.getScheme()) || host==null || u.getUserInfo() != null || u.getPort() != -1) return "";
            if (YOUTUBE.equals(pkg) && ("i.ytimg.com".equals(host) || "img.youtube.com".equals(host))
                    || providerIndex(pkg)==3 && "pic.rutube.ru".equals(host)
                    || providerIndex(pkg)==2 && (host.endsWith(".userapi.com")||host.endsWith(".vkuser.net")||host.endsWith(".vkuservideo.net"))) return value;
        } catch (RuntimeException invalid) { }
        return "";
    }
    private static String bounded(String value, int max) {
        if (value == null) return "";
        String clean = value.replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
        if (clean.length() > max) clean = clean.substring(0, max);
        return clean;
    }
}
