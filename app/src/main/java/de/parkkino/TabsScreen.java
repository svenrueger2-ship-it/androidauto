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

import java.util.ArrayList;
import java.util.List;

/** Offene Tabs: wechseln, neu öffnen, schließen. */
public class TabsScreen extends Screen {

    private final BrowserSurface browser;
    private final int offset;

    public TabsScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    private static String host(String url) {
        if (url == null) return "";
        if (Radio.isRadio(url)) return "Radio";
        if (Podcasts.isPodcast(url)) return "Podcast";
        try {
            String h = android.net.Uri.parse(url).getHost();
            return h == null ? url : h.replaceFirst("^(www|m)\\.", "");
        } catch (Exception e) {
            return url;
        }
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        List<Row> rows = new ArrayList<>();
        int cur = browser.currentTab();
        for (int i = 0; i < browser.tabCount(); i++) {
            final int idx = i;
            rows.add(new Row.Builder()
                    .setTitle((i == cur ? "▶ " : "") + browser.tabTitle(i))
                    .setImage(NeonIcons.site(getCarContext(), browser.tabTitle(i), browser.tabUrl(i)), Row.IMAGE_TYPE_SMALL)
                    .addText(i == cur ? "Aktueller Tab · " + host(browser.tabUrl(i)) : host(browser.tabUrl(i)))
                    .setOnClickListener(() -> {
                        browser.switchTab(idx);
                        getScreenManager().popToRoot();
                    })
                    .build());
        }
        rows.add(new Row.Builder()
                .setTitle("Neuer Tab")
                .setImage(NeonIcons.glyph("+", NeonIcons.CYAN), Row.IMAGE_TYPE_SMALL)
                .addText(browser.tabCount() >= BrowserSurface.MAX_TABS
                        ? "Maximal " + BrowserSurface.MAX_TABS + " Tabs – erst einen schließen" : "Danach App wählen")
                .setOnClickListener(() -> {
                    if (browser.newTab(null)) {
                        getScreenManager().popToRoot();
                        getScreenManager().push(new AppsScreen(getCarContext(), browser));
                    } else {
                        CarToast.makeText(getCarContext(), "Schon " + BrowserSurface.MAX_TABS + " Tabs offen",
                                CarToast.LENGTH_SHORT).show();
                    }
                })
                .build());
        rows.add(new Row.Builder()
                .setTitle("Aktuellen Tab schließen")
                .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_close, NeonIcons.RED), Row.IMAGE_TYPE_SMALL)
                .setOnClickListener(() -> {
                    browser.closeTab(browser.currentTab());
                    invalidate();
                })
                .build());

        int limit = Paging.list(getCarContext());
        ItemList.Builder list = new ItemList.Builder();
        int end = rows.size();
        boolean more = end - offset > limit;
        if (more) end = offset + limit - 1;
        for (int i = offset; i < end; i++) list.addItem(rows.get(i));
        if (more) {
            final int next = end;
            list.addItem(new Row.Builder().setTitle("Weitere …").setOnClickListener(() ->
                    { getScreenManager().pop(); getScreenManager().push(new TabsScreen(getCarContext(), browser, next)); }).build());
        }
        return new ListTemplate.Builder()
                .setTitle("Tabs")
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }
}
