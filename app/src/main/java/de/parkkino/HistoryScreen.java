package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.List;

/** Verlauf: zuletzt besuchte Seiten, mit einem Tipp wieder offen. */
public class HistoryScreen extends Screen {

    private final BrowserSurface browser;
    private final int offset;

    public HistoryScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        List<Prefs.Fav> h = browser.prefs().history();
        int limit = Paging.list(getCarContext());
        ItemList.Builder list = new ItemList.Builder();
        if (h.isEmpty()) {
            list.setNoItemsMessage("Noch kein Verlauf");
        } else {
            // erste Seite: letzte Zeile = "Verlauf löschen"; jede Seite ggf. "Weitere …"
            int room = limit - (offset == 0 ? 1 : 0);
            boolean more = h.size() - offset > room;
            int end = more ? offset + room - 1 : h.size();
            for (int i = offset; i < end; i++) {
                Prefs.Fav f = h.get(i);
                list.addItem(new Row.Builder()
                        .setTitle(f.title)
                        .setImage(NeonIcons.site(getCarContext(), f.title, f.url), Row.IMAGE_TYPE_SMALL)
                        .addText(Radio.isRadio(f.url) ? "Radio" : Podcasts.isPodcast(f.url) ? "Podcast" : f.url)
                        .setOnClickListener(() -> {
                            browser.open(f.url, null);
                            getScreenManager().popToRoot();
                        })
                        .build());
            }
            if (more) {
                final int next = end;
                list.addItem(new Row.Builder().setTitle("Weitere …").setOnClickListener(() ->
                        { getScreenManager().pop(); getScreenManager().push(new HistoryScreen(getCarContext(), browser, next)); }).build());
            }
            if (offset == 0) {
                list.addItem(new Row.Builder().setTitle("Verlauf löschen")
                        .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_close, NeonIcons.RED), Row.IMAGE_TYPE_SMALL)
                        .setOnClickListener(() -> {
                    browser.prefs().clearHistory();
                    CarToast.makeText(getCarContext(), "Verlauf gelöscht", CarToast.LENGTH_SHORT).show();
                    invalidate();
                }).build());
            }
        }
        return new ListTemplate.Builder()
                .setTitle("Verlauf")
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }
}
