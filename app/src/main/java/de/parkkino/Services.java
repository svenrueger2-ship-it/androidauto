package de.parkkino;

/** Vorgegebene Streaming-Dienste für das Kachel-Menü im Auto. */
final class Services {

    static final class Service {
        final String name, url;
        final int color;
        final boolean desktop;
        Service(String name, String url, int color, boolean desktop) {
            this.name = name; this.url = url; this.color = color; this.desktop = desktop;
        }
    }

    static final Service[] ALL = {
            new Service("YouTube", "https://m.youtube.com/", 0xFFE53935, false),
            new Service("Netflix", "https://www.netflix.com/browse", 0xFFB71C1C, true),
            new Service("Prime Video", "https://www.primevideo.com/", 0xFF1E88E5, true),
            new Service("Disney+", "https://www.disneyplus.com/", 0xFF283593, true),
            new Service("Twitch", "https://m.twitch.tv/", 0xFF7E57C2, false),
            new Service("Spotify", "https://open.spotify.com/", 0xFF1DB954, true),
            new Service("ARD", "https://www.ardmediathek.de/", 0xFF0D47A1, false),
            new Service("ZDF", "https://www.zdf.de/", 0xFFF57C00, false),
            new Service("Joyn", "https://www.joyn.de/", 0xFF212121, false),
            new Service("RTL+", "https://plus.rtl.de/", 0xFF424242, true),
            new Service("Google", "https://www.google.de/", 0xFF4285F4, false),
    };

    private Services() { }
}
