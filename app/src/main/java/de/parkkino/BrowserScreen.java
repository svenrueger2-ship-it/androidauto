package de.parkkino;

import android.graphics.Rect;

import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

/** Hauptbildschirm im Auto: Vollflächiger Browser / Spiegelbild + Bedienleiste. */
public class BrowserScreen extends Screen implements SurfaceCallback {

    private final BrowserSurface browser;
    private final ParkGuard guard;

    public BrowserScreen(@NonNull CarContext carContext) {
        super(carContext);
        browser = new BrowserSurface(carContext);
        browser.setStateListener(this::invalidate);
        guard = new ParkGuard(carContext, browser::setLocked);
        carContext.getCarService(AppManager.class).setSurfaceCallback(this);

        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onCreate(@NonNull LifecycleOwner owner) {
                guard.start();
                new Thread(() -> {
                    try {
                        UpdateChecker.Info i = UpdateChecker.fetchLatest();
                        if (i != null && i.code > UpdateChecker.currentCode(getCarContext())) {
                            new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                                    androidx.car.app.CarToast.makeText(getCarContext(),
                                            "Park-Kino-Update verfügbar – am Handy aktualisieren",
                                            androidx.car.app.CarToast.LENGTH_LONG).show());
                        }
                    } catch (Exception ignored) { }
                }).start();
            }

            @Override
            public void onDestroy(@NonNull LifecycleOwner owner) {
                guard.stop();
                browser.release();
            }
        });
    }

    static CarIcon icon(CarContext ctx, int res) {
        return new CarIcon.Builder(IconCompat.createWithResource(ctx, res)).build();
    }

    private Action action(int res, Runnable r) {
        return new Action.Builder().setIcon(icon(getCarContext(), res))
                .setOnClickListener(r::run).build();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ActionStrip strip = new ActionStrip.Builder()
                .addAction(action(R.drawable.ic_apps, () ->
                        getScreenManager().push(new AppsScreen(getCarContext(), browser))))
                .addAction(action(R.drawable.ic_search, () ->
                        getScreenManager().push(new SearchScreen(getCarContext(), browser))))
                .addAction(action(R.drawable.ic_back, browser::goBack))
                .addAction(action(R.drawable.ic_more, () ->
                        getScreenManager().push(new MenuScreen(getCarContext(), browser))))
                .build();

        ActionStrip mapStrip = new ActionStrip.Builder()
                .addAction(action(R.drawable.ic_up, () -> browser.scrollPage(-1)))
                .addAction(action(R.drawable.ic_down, () -> browser.scrollPage(1)))
                .addAction(Action.PAN)
                .build();

        return new NavigationTemplate.Builder()
                .setActionStrip(strip)
                .setMapActionStrip(mapStrip)
                .build();
    }

    // ---- SurfaceCallback: Zeichenfläche + Touch vom Autodisplay ----

    @Override
    public void onSurfaceAvailable(@NonNull SurfaceContainer surfaceContainer) {
        browser.onSurfaceAvailable(surfaceContainer);
    }

    @Override
    public void onSurfaceDestroyed(@NonNull SurfaceContainer surfaceContainer) {
        browser.onSurfaceDestroyed();
    }

    @Override
    public void onStableAreaChanged(@NonNull Rect stableArea) {
        browser.onStableAreaChanged(stableArea);
    }

    @Override
    public void onClick(float x, float y) {
        browser.click(x, y);
    }

    @Override
    public void onScroll(float distanceX, float distanceY) {
        browser.scrollBy(distanceX, distanceY);
    }

    @Override
    public void onFling(float velocityX, float velocityY) {
        browser.fling(velocityX, velocityY);
    }
}
