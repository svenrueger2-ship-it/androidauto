package de.parkkino;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.ArrayList;
import java.util.List;

/** Folgen eines Podcasts; Antippen spielt die Folge im Park-Kino-Player. */
public class EpisodesScreen extends Screen {

    private final BrowserSurface browser;
    private final String name, feed;
    private final int offset;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Podcasts.Feed data;
    private String error;

    public EpisodesScreen(@NonNull CarContext ctx, BrowserSurface browser, String name, String feed, int offset) {
        super(ctx);
        this.browser = browser;
        this.name = name;
        this.feed = feed;
        this.offset = offset;
        new Thread(() -> {
            Podcasts.Feed f = null;
            String err = null;
            try {
                f = Podcasts.load(feed);
            } catch (Exception e) {
                err = "Folgen gerade nicht ladbar – Internet prüfen";
            }
            final Podcasts.Feed ff = f;
            final String fe = err;
            main.post(() -> {
                data = ff;
                error = fe;
                invalidate();
            });
        }).start();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ListTemplate.Builder t = new ListTemplate.Builder()
                .setTitle(offset == 0 ? name : name + " (weiter)")
                .setHeaderAction(Action.BACK);
        if (data == null && error == null) return t.setLoading(true).build();

        Prefs p = browser.prefs();
        boolean sub = p.hasPodcast(feed);
        List<Row> rows = new ArrayList<>();
        if (offset == 0) {
            rows.add(new Row.Builder()
                    .setTitle(sub ? "Abo beenden" : "Abonnieren")
                    .setImage(sub ? NeonIcons.res(getCarContext(), R.drawable.ic_close, NeonIcons.RED)
                            : NeonIcons.res(getCarContext(), R.drawable.ic_star, NeonIcons.AMBER), Row.IMAGE_TYPE_SMALL)
                    .addText(sub ? "Aus \"Meine Podcasts\" entfernen" : "Erscheint dann direkt unter Podcasts")
                    .setOnClickListener(() -> {
                        if (sub) p.removePodcast(feed);
                        else p.addPodcast(data != null && data.title != null && !data.title.isEmpty() ? data.title : name, feed);
                        CarToast.makeText(getCarContext(), sub ? "Abo beendet" : "Abonniert", CarToast.LENGTH_SHORT).show();
                        invalidate();
                    })
                    .build());
        }
        if (data != null) {
            for (Podcasts.Episode e : data.episodes) {
                String info = e.date + (e.date.isEmpty() || e.duration.isEmpty() ? "" : " · ") + e.duration;
                Row.Builder r = new Row.Builder().setTitle(e.title.isEmpty() ? "Folge" : e.title)
                        .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_play, NeonIcons.VIOLET), Row.IMAGE_TYPE_SMALL)
                        .setOnClickListener(() -> {
                            if (MirrorManager.get().isActive()) MirrorManager.get().stop();
                            browser.open(Podcasts.playerUrl(e.audio, e.title, name), null);
                            getScreenManager().popToRoot();
                        });
                if (!info.isEmpty()) r.addText(info);
                rows.add(r.build());
            }
        }
        if (data == null || data.episodes.isEmpty()) {
            rows.add(new Row.Builder().setTitle(error != null ? error : "Keine Folgen gefunden").build());
        }
        ItemList list = Paging.rows(rows, offset, Paging.list(getCarContext()), next -> {
            getScreenManager().pop();
            getScreenManager().push(new EpisodesScreen(getCarContext(), browser, name, feed, next));
        });
        return t.setSingleList(list).build();
    }
}
