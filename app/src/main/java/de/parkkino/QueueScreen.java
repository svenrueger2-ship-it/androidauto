package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.ArrayList;
import java.util.List;

/** Warteschlange: Videos/Folgen für später; läuft eins zu Ende, startet das nächste. */
public class QueueScreen extends Screen {

    private final BrowserSurface browser;
    private final int offset;

    public QueueScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        Prefs p = browser.prefs();
        List<Prefs.Fav> q = p.queue();
        String url = browser.currentPersistUrl();
        List<Row> rows = new ArrayList<>();
        if (url != null && url.startsWith("http") && !p.inQueue(url)) {
            String t = browser.currentTitle();
            rows.add(new Row.Builder().setTitle("Aktuelle Seite anhängen")
                    .setImage(NeonIcons.glyph("+", NeonIcons.INDIGO), Row.IMAGE_TYPE_SMALL)
                    .addText(t != null ? t : url)
                    .setOnClickListener(() -> {
                        p.addQueue(browser.currentTitle(), url);
                        CarToast.makeText(getCarContext(), "Zur Warteschlange hinzugefügt", CarToast.LENGTH_SHORT).show();
                        invalidate();
                    })
                    .build());
        }
        for (int i = 0; i < q.size(); i++) {
            Prefs.Fav f = q.get(i);
            rows.add(new Row.Builder().setTitle((i + 1) + ". " + f.title)
                    .setImage(NeonIcons.site(getCarContext(), f.title, f.url), Row.IMAGE_TYPE_SMALL)
                    .addText(i == 0 ? "Kommt als Nächstes · antippen = jetzt abspielen" : "Antippen = jetzt abspielen")
                    .setOnClickListener(() -> {
                        p.removeQueue(f.url);
                        if (MirrorManager.get().isActive()) MirrorManager.get().stop();
                        browser.open(f.url, null);
                        getScreenManager().popToRoot();
                    })
                    .build());
        }
        if (q.isEmpty()) {
            rows.add(new Row.Builder().setTitle("Noch leer")
                    .addText("Video öffnen, dann hier \"Aktuelle Seite anhängen\"").build());
        } else {
            rows.add(new Row.Builder().setTitle("Warteschlange leeren")
                    .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_close, NeonIcons.RED), Row.IMAGE_TYPE_SMALL)
                    .setOnClickListener(() -> {
                p.clearQueue();
                CarToast.makeText(getCarContext(), "Warteschlange geleert", CarToast.LENGTH_SHORT).show();
                invalidate();
            }).build());
        }
        return new ListTemplate.Builder()
                .setTitle(offset == 0 ? "Warteschlange" : "Warteschlange (weiter)")
                .setHeaderAction(Action.BACK)
                .setSingleList(Paging.rows(rows, offset, Paging.list(getCarContext()), next -> {
                    getScreenManager().pop();
                    getScreenManager().push(new QueueScreen(getCarContext(), browser, next));
                }))
                .build();
    }
}
