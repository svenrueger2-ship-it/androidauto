package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.ArrayList;
import java.util.List;

/** Meine Podcasts + Suche + Vorschläge. */
public class PodcastScreen extends Screen {

    static final String[] TOPICS = {"Nachrichten", "Comedy", "True Crime", "Wissen", "Fußball", "Hörspiel"};

    private final BrowserSurface browser;
    private final int offset;

    public PodcastScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Builder().setTitle("Podcast suchen")
                .addText("Name oder Thema eingeben (nur im Stand)")
                .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_search, NeonIcons.BLUE), Row.IMAGE_TYPE_SMALL)
                .setOnClickListener(() -> getScreenManager().push(new PodcastSearchScreen(getCarContext(), browser, null)))
                .build());
        List<Prefs.Fav> mine = browser.prefs().podcasts();
        for (Prefs.Fav f : mine) {
            rows.add(new Row.Builder().setTitle(f.title).addText("Abonniert · neueste Folgen")
                    .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_podcast, NeonIcons.VIOLET), Row.IMAGE_TYPE_SMALL)
                    .setOnClickListener(() -> getScreenManager().push(
                            new EpisodesScreen(getCarContext(), browser, f.title, f.url, 0)))
                    .build());
        }
        for (String t : TOPICS) {
            rows.add(new Row.Builder().setTitle("Entdecken: " + t)
                    .setImage(NeonIcons.glyph(t.substring(0, 1), NeonIcons.PINK), Row.IMAGE_TYPE_SMALL)
                    .setOnClickListener(() -> getScreenManager().push(new PodcastSearchScreen(getCarContext(), browser, t)))
                    .build());
        }
        return new ListTemplate.Builder()
                .setTitle(offset == 0 ? "Podcasts" : "Podcasts (weiter)")
                .setHeaderAction(Action.BACK)
                .setSingleList(Paging.rows(rows, offset, Paging.list(getCarContext()), next -> {
                    getScreenManager().pop();
                    getScreenManager().push(new PodcastScreen(getCarContext(), browser, next));
                }))
                .build();
    }
}
