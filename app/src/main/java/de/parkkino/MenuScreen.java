package de.parkkino;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;

/** Einstellungen im Auto. */
public class MenuScreen extends Screen {

    private final BrowserSurface browser;

    public MenuScreen(@NonNull CarContext ctx, BrowserSurface browser) {
        super(ctx);
        this.browser = browser;
    }

    /** Spiegeln muss am Handy bestätigt werden (Android verlangt das jedes Mal). */
    static void askPhoneForMirror(CarContext ctx) {
        try {
            Intent i = new Intent(ctx, MainActivity.class)
                    .setAction(MainActivity.ACTION_MIRROR)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) { }
        CarToast.makeText(ctx, "Am Handy bestätigen: \"Jetzt starten\" (ganzer Bildschirm)",
                CarToast.LENGTH_LONG).show();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        Prefs p = browser.prefs();
        String url = browser.currentUrl();
        boolean fav = p.isFavorite(url);
        boolean mirror = MirrorManager.get().isActive();

        ItemList list = new ItemList.Builder()
                .addItem(new Row.Builder()
                        .setTitle(mirror ? "Spiegeln beenden" : "Handy-Bildschirm spiegeln")
                        .addText(mirror ? "Zurück zum Browser" : "Echte Apps im Auto nutzen (YouTube-App, Spotify …)")
                        .setOnClickListener(() -> {
                            if (mirror) MirrorManager.get().stop();
                            else askPhoneForMirror(getCarContext());
                            getScreenManager().pop();
                        })
                        .build())
                .addItem(new Row.Builder()
                        .setTitle(fav ? "Favorit entfernen" : "Als Favorit speichern")
                        .addText(browser.currentTitle() != null ? browser.currentTitle() : "Aktuelle Seite")
                        .setOnClickListener(() -> {
                            if (url == null) return;
                            if (fav) p.removeFavorite(url);
                            else p.addFavorite(browser.currentTitle(), url);
                            CarToast.makeText(getCarContext(), fav ? "Favorit entfernt" : "Favorit gespeichert",
                                    CarToast.LENGTH_SHORT).show();
                            invalidate();
                        })
                        .build())
                .addItem(new Row.Builder()
                        .setTitle("Größer  (Zoom " + p.zoom() + " %)")
                        .setOnClickListener(() -> { browser.changeZoom(10); invalidate(); })
                        .build())
                .addItem(new Row.Builder()
                        .setTitle("Kleiner")
                        .setOnClickListener(() -> { browser.changeZoom(-10); invalidate(); })
                        .build())
                .addItem(new Row.Builder()
                        .setTitle("Desktop-Modus")
                        .addText("Für Netflix, Prime, Spotify-Web …")
                        .setToggle(new Toggle.Builder(checked -> {
                            browser.setDesktop(checked);
                            invalidate();
                        }).setChecked(p.desktop()).build())
                        .build())
                .addItem(new Row.Builder()
                        .setTitle("YouTube-Werbung überspringen")
                        .setToggle(new Toggle.Builder(checked -> {
                            p.adSkip(checked);
                            invalidate();
                        }).setChecked(p.adSkip()).build())
                        .build())
                .addItem(new Row.Builder()
                        .setTitle("Seite neu laden")
                        .setOnClickListener(() -> { browser.reload(); getScreenManager().pop(); })
                        .build())
                .build();

        return new ListTemplate.Builder()
                .setTitle("Menü")
                .setHeaderAction(Action.BACK)
                .setSingleList(list)
                .build();
    }
}
