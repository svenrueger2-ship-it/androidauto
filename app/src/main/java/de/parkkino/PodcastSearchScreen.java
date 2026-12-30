package de.parkkino;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;

import java.util.List;

/** Podcast-Suche; Treffer erscheinen direkt unter dem Suchfeld. */
public class PodcastSearchScreen extends Screen {

    private final BrowserSurface browser;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String query;
    private List<Podcasts.Show> results;
    private String error;
    private boolean loading;
    private int generation;

    public PodcastSearchScreen(@NonNull CarContext ctx, BrowserSurface browser, String initial) {
        super(ctx);
        this.browser = browser;
        if (initial != null) run(initial);
    }

    private void run(String q) {
        q = q.trim();
        if (q.isEmpty()) return;
        query = q;
        loading = true;
        error = null;
        final int gen = ++generation;
        final String term = q;
        new Thread(() -> {
            List<Podcasts.Show> r = null;
            String err = null;
            try {
                r = Podcasts.search(term);
            } catch (Exception e) {
                err = "Suche gerade nicht möglich – Internet prüfen";
            }
            final List<Podcasts.Show> fr = r;
            final String fe = err;
            main.post(() -> {
                if (gen != generation) return;      // neuere Suche läuft schon
                loading = false;
                results = fr;
                error = fe;
                invalidate();
            });
        }).start();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        SearchTemplate.Builder b = new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
            @Override
            public void onSearchTextChanged(@NonNull String searchText) { }

            @Override
            public void onSearchSubmitted(@NonNull String searchText) {
                run(searchText);
                invalidate();
            }
        })
                .setHeaderAction(Action.BACK)
                .setSearchHint("Podcast suchen")
                .setShowKeyboardByDefault(query == null);
        if (query != null) b.setInitialSearchText(query);
        if (loading) return b.setLoading(true).build();

        ItemList.Builder list = new ItemList.Builder();
        if (error != null) {
            list.setNoItemsMessage(error);
        } else if (results == null) {
            list.setNoItemsMessage("Name oder Thema eingeben, z. B. \"Nachrichten\"");
        } else if (results.isEmpty()) {
            list.setNoItemsMessage("Nichts gefunden");
        } else {
            int limit = Paging.list(getCarContext());
            for (int i = 0; i < results.size() && i < limit; i++) {
                Podcasts.Show s = results.get(i);
                Row.Builder r = new Row.Builder().setTitle(s.name)
                        .setOnClickListener(() -> {
                            getScreenManager().pop();
                            getScreenManager().push(new EpisodesScreen(getCarContext(), browser, s.name, s.feed, 0));
                        });
                if (!s.author.isEmpty()) r.addText(s.author);
                list.addItem(r.build());
            }
        }
        return b.setItemList(list.build()).build();
    }
}
