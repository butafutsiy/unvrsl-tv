package com.altvos;

/** Public links to publisher uploads and catalogue entries for the media desktop. */
final class MediaCollections {
    static final class Pick {
        final String title, group, detail, link, artwork;

        Pick(String title, String group, String detail, String link, String artwork) {
            this.title = title;
            this.group = group;
            this.detail = detail;
            this.link = link;
            this.artwork = artwork;
        }
    }

    private static final Pick[][] PICKS = {
        {
            trailer("Интерстеллар", "Warner Bros.", "zSWdZVtXT7E"),
            youtube("Джентльмены удачи", "Советское кино", "Фильм · Мосфильм", "8tJPKSz6Gaw"),
            trailer("Начало", "Rotten Tomatoes", "YoHD9XEInc0"),
            trailer("Дюна: Часть вторая", "Warner Bros.", "Way9Dexny3w"),
            trailer("Аватар: Путь воды", "20th Century Studios", "d9MyW72ELq0"),
        },
        {
            catalogue("Дюна: Часть вторая", "Научная фантастика", "Фильм · 2024", "movie/693134", "24Ov8wnusgnzXwjV1eDm0Lzo5da.jpg"),
            catalogue("Разделение", "Сериалы", "Сериал · 2022", "tv/95396", "ixgFmf1X59PUZam2qbAfskx2gQr.jpg"),
            catalogue("Интерстеллар", "Научная фантастика", "Фильм · 2014", "movie/157336", "xJHokMbljvjADYdit5fK5VQsXEG.jpg"),
            catalogue("Начало", "Научная фантастика", "Фильм · 2010", "movie/27205", "8ZTVqvKDQ8emSGUEMjsS4yHAwrp.jpg"),
        },
        {
            vk("Иван Васильевич меняет профессию", "Советское кино", "Фильм · Мосфильм", "-20286388_456239940",
                    "2835879/293adccffc9ceb5ca61485f53e6e95ec"),
            vk("Простоквашино: Операция ДРВП", "Семейное", "Мультсериал · Союзмультфильм", "-73154028_456244933",
                    "367257/426f9b718b758f55da2143aee43ada73"),
            vk("Новогодняя сказка", "Семейное", "Мультфильм · Союзмультфильм", "-229152244_456240308",
                    "762530/8f666d3afe52cf5829bdf3339f6af0a7"),
        },
        {
            rutube("Чебурашка", "Семейное", "Трейлер · PREMIER", "video/f8543c3e858898d7200773b42269b00e",
                    "2e/74/2e74bf4fc9c774f193cf8dc7f6269ce2.jpg"),
            rutube("Ирония судьбы, или С лёгким паром!", "Советское кино", "1-я серия · Мосфильм", "video/e2628b79e5da7c04c3a955db1cc28dae",
                    "2026-12-17/9f/ee/9fee10502acdb3643cb85a1edb9cb160.jpg"),
            rutube("Чебурашка 2", "Семейное", "Трейлер · START", "video/cfe325752a21689ed2e24d3311f85eb0",
                    "2026-02-27/5d/23/5d23f7d0bc624a8ddc3be38bd9e63935.jpg"),
            rutube("Комедии Мосфильма", "Советское кино", "Плейлист · Мосфильм", "plst/145465", ""),
        },
    };

    static Pick[] forProvider(int provider) {
        return PICKS[provider];
    }

    private static Pick trailer(String title, String publisher, String videoId) {
        return youtube(title, "Трейлеры", "Трейлер · " + publisher, videoId);
    }

    private static Pick youtube(String title, String group, String detail, String videoId) {
        return new Pick(title, group, detail, "https://www.youtube.com/watch?v=" + videoId,
                "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg");
    }

    private static Pick catalogue(String title, String group, String detail, String id, String artwork) {
        return new Pick(title, group, detail, "https://www.themoviedb.org/" + id,
                "https://image.tmdb.org/t/p/w500/" + artwork);
    }

    private static Pick vk(String title, String group, String detail, String id, String artwork) {
        return new Pick(title, group, detail, "https://vkvideo.ru/video" + id,
                "https://avatars.mds.yandex.net/get-vthumb/" + artwork + "/564x318_1");
    }

    private static Pick rutube(String title, String group, String detail, String path, String artwork) {
        return new Pick(title, group, detail, "https://rutube.ru/" + path + "/",
                artwork.isEmpty() ? "" : "https://pic.rtbcdn.ru/video/" + artwork);
    }
}
