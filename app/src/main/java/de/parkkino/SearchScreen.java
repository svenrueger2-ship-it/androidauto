package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;

/** Suche über die Android-Auto-Tastatur (nur im Stand verfügbar). */
public class SearchScreen extends Screen {

    private final BrowserSurface browser;

    public SearchScreen(@NonNull CarContext carContext, BrowserSurface browser) {
        super(carContext);
        this.browser = browser;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        return new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
            @Override
            public void onSearchTextChanged(@NonNull String searchText) { }

            @Override
            public void onSearchSubmitted(@NonNull String searchText) {
                String q = searchText.trim();
                if (!q.isEmpty()) browser.search(q);
                getScreenManager().pop();
            }
        })
                .setHeaderAction(Action.BACK)
                .setSearchHint("Suchen oder Adresse eingeben")
                .setShowKeyboardByDefault(true)
                .setItemList(new ItemList.Builder()
                        .setNoItemsMessage("Suchbegriff (YouTube/Google) oder Adresse wie netflix.com")
                        .build())
                .build();
    }
}
