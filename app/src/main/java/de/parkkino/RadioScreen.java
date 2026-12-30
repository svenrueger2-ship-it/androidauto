package de.parkkino;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Template;

/** Radiosender als Kacheln. */
public class RadioScreen extends Screen {

    private final BrowserSurface browser;
    private final int offset;

    public RadioScreen(@NonNull CarContext ctx, BrowserSurface browser, int offset) {
        super(ctx);
        this.browser = browser;
        this.offset = offset;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        int limit = Paging.grid(getCarContext());
        int n = Radio.ALL.length;
        int end = n;
        boolean more = n - offset > limit;
        if (more) end = offset + limit - 1;
        ItemList.Builder list = new ItemList.Builder();
        for (int i = offset; i < end; i++) {
            Radio.Station st = Radio.ALL[i];
            list.addItem(new GridItem.Builder()
                    .setTitle(st.name)
                    .setImage(AppsScreen.letterIcon(st.name, st.color), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener(() -> {
                        if (MirrorManager.get().isActive()) MirrorManager.get().stop();
                        browser.openRadio(st.id);
                        getScreenManager().popToRoot();
                    })
                    .build());
        }
        if (more) {
            final int next = end;
            list.addItem(new GridItem.Builder()
                    .setTitle("Mehr …")
                    .setImage(BrowserScreen.icon(getCarContext(), R.drawable.ic_more), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener(() -> { getScreenManager().pop(); getScreenManager().push(new RadioScreen(getCarContext(), browser, next)); })
                    .build());
        }
        return new GridTemplate.Builder()
                .setTitle("Radio")
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }
}
