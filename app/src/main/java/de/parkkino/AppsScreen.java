package de.parkkino;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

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

    public AppsScreen(@NonNull CarContext ctx, BrowserSurface browser) {
        super(ctx);
        this.browser = browser;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder list = new ItemList.Builder();

        boolean mirror = MirrorManager.get().isActive();
        list.addItem(new GridItem.Builder()
                .setTitle(mirror ? "Spiegeln aus" : "Handy spiegeln")
                .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_cast), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> {
                    if (MirrorManager.get().isActive()) {
                        MirrorManager.get().stop();
                    } else {
                        MenuScreen.askPhoneForMirror(getCarContext());
                    }
                    getScreenManager().pop();
                })
                .build());

        for (Prefs.Fav f : browser.prefs().favorites()) {
            list.addItem(tile(f.title, 0xFFFFA000, () -> browser.open(f.url, null)));
        }
        for (Services.Service s : Services.ALL) {
            list.addItem(tile(s.name, s.color, () -> browser.open(s.url, s.desktop)));
        }

        return new GridTemplate.Builder()
                .setTitle("Apps")
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }

    private GridItem tile(String name, int color, Runnable open) {
        return new GridItem.Builder()
                .setTitle(name)
                .setImage(letterIcon(name, color), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> {
                    if (MirrorManager.get().isActive()) {
                        CarToast.makeText(getCarContext(), "Spiegeln ist an – zuerst \"Spiegeln aus\"",
                                CarToast.LENGTH_LONG).show();
                        return;
                    }
                    open.run();
                    getScreenManager().pop();
                })
                .build();
    }

    /** Runde Kachel mit Anfangsbuchstabe (keine Markenlogos). */
    static CarIcon letterIcon(String name, int color) {
        int size = 128;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        String letters = name.length() > 1 && name.endsWith("+")
                ? name.substring(0, 1) + "+" : name.substring(0, 1).toUpperCase();
        p.setTextSize(letters.length() > 1 ? 54 : 64);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(letters, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        return new CarIcon.Builder(IconCompat.createWithBitmap(b)).build();
    }
}
