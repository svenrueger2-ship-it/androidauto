package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;

/** Kachel-Menü: Spiegeln, Favoriten und Streaming-Dienste. */
public class AppsScreen extends Screen {

    private final BrowserSurface browser;
    private final int offset;

    public AppsScreen(@NonNull CarContext ctx, BrowserSurface browser) {
        this(ctx, browser, 0);
    }

    private AppsScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        java.util.List<GridItem> all = new java.util.ArrayList<>();

        boolean mirror = MirrorManager.get().isActive();
        all.add(new GridItem.Builder()
                .setTitle(mirror ? "Spiegeln aus" : "Handy spiegeln")
                .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_cast), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> {
                    if (MirrorManager.get().isActive()) {
                        MirrorManager.get().stop();
                    } else {
                        MenuScreen.askPhoneForMirror(getCarContext());
                    }
                    getScreenManager().popToRoot();
                })
                .build());
        all.add(new GridItem.Builder()
                .setTitle("Radio")
                .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_radio), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> getScreenManager().push(new RadioScreen(getCarContext(), browser, 0)))
                .build());
        all.add(new GridItem.Builder()
                .setTitle("Podcasts")
                .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_podcast), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> getScreenManager().push(new PodcastScreen(getCarContext(), browser, 0)))
                .build());

        for (Prefs.Fav f : browser.prefs().favorites()) {
            all.add(tile(f.title, 0xFFFFA000, f.url, () -> browser.open(f.url, null)));
        }
        for (Services.Service s : Services.ALL) {
            all.add(tile(s.name, s.color, s.url, () -> browser.open(s.url, s.desktop)));
        }

        // Nur so viele Kacheln, wie das Auto erlaubt – Rest auf der nächsten Seite
        int limit = Paging.grid(getCarContext());
        ItemList.Builder list = new ItemList.Builder();
        int end = all.size();
        boolean more = end - offset > limit;
        if (more) end = offset + limit - 1;
        for (int i = offset; i < end; i++) list.addItem(all.get(i));
        if (more) {
            final int next = end;
            list.addItem(new GridItem.Builder()
                    .setTitle("Mehr …")
                    .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_more), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener(() -> { getScreenManager().pop(); getScreenManager().push(new AppsScreen(getCarContext(), browser, next)); })
                    .build());
        }

        return new GridTemplate.Builder()
                .setTitle(offset == 0 ? "Apps" : "Apps (weiter)")
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }

    private boolean refreshPosted;

    /** Ein Symbol ist fertig geladen – Kacheln einmal (gebündelt) neu zeichnen. */
    private void iconArrived() {
        if (refreshPosted) return;
        refreshPosted = true;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            refreshPosted = false;
            invalidate();
        }, 700);
    }

    private GridItem tile(String name, int color, String url, Runnable open) {
        android.graphics.Bitmap real = SiteIcons.cached(getCarContext(), url);
        if (real == null) SiteIcons.fetch(getCarContext(), url, this::iconArrived);
        return new GridItem.Builder()
                .setTitle(name)
                .setImage(siteIcon(name, color, url, real), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> {
                    if (MirrorManager.get().isActive()) {
                        CarToast.makeText(getCarContext(), "Spiegeln ist an – zuerst \"Spiegeln aus\"",
                                CarToast.LENGTH_LONG).show();
                        return;
                    }
                    open.run();
                    getScreenManager().popToRoot();
                })
                .build();
    }

    private static final java.util.Map<String, CarIcon> ICONS = new java.util.HashMap<>();

    /** Buchstaben-Kachel in der Markenfarbe (z. B. für Radiosender), zwischengespeichert. */
    static CarIcon letterIcon(String name, int color) {
        return siteIcon(name, color, null, null);
    }

    /** Echtes Seiten-Symbol, falls schon geladen – sonst die Buchstaben-Kachel. */
    static CarIcon siteIcon(String name, int color, String url, android.graphics.Bitmap real) {
        String key = name + "#" + color + "#" + (real != null ? SiteIcons.key(url) + "@" + System.identityHashCode(real) : "-");
        CarIcon cached = ICONS.get(key);
        if (cached != null) return cached;
        CarIcon icon = new CarIcon.Builder(IconCompat.createWithBitmap(SiteIcons.tile(name, color, real))).build();
        ICONS.put(key, icon);
        return icon;
    }
}
