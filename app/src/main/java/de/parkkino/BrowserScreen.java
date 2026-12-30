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
    private final CarData carData;

    public BrowserScreen(@NonNull CarContext carContext) {
        super(carContext);
        browser = new BrowserSurface(carContext);
        browser.setStateListener(this::invalidate);
        carData = new CarData(carContext, browser::carDataChanged);
        browser.setCarData(carData);
        guard = new ParkGuard(carContext, new ParkGuard.Listener() {
            @Override
            public void onLockChanged(boolean locked) { browser.setLocked(locked); }

            @Override
            public void onSpeedInfo(String info) { browser.setSpeedInfo(info); }

            @Override
            public void onSpeed(int kmh, float trueKmh, String source) {
                carData.onSpeed(kmh, trueKmh);
                browser.setSpeed(kmh, source);
            }

            @Override
            public void onLocation(android.location.Location loc) { carData.onLocation(loc); }

        });
        carContext.getCarService(AppManager.class).setSurfaceCallback(this);

        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onCreate(@NonNull LifecycleOwner owner) {
                guard.start();
                carData.start();
                UpdateJob.schedule(getCarContext());
                new Thread(() -> {
                    try {
                        UpdateChecker.Info i = UpdateChecker.fetchLatest();
                        UpdateJob.notifyIfNew(getCarContext(), i);
                        if (i != null && i.code > UpdateChecker.currentCode(getCarContext())) {
                            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                                try {
                                    androidx.car.app.CarToast.makeText(getCarContext(),
                                            "Park-Kino-Update verfügbar – am Handy aktualisieren",
                                            androidx.car.app.CarToast.LENGTH_LONG).show();
                                } catch (Exception ignored) { }
                            });
                        }
                    } catch (Exception ignored) { }
                }).start();
            }

            @Override
            public void onDestroy(@NonNull LifecycleOwner owner) {
                ui.removeCallbacks(hideControls);
                guard.stop();
                carData.stop();
                browser.release();
            }
        });
    }

    static CarIcon icon(CarContext ctx, int res) {
        return new CarIcon.Builder(IconCompat.createWithResource(ctx, res)).build();
    }

    private Action action(int res, Runnable r) {
        return new Action.Builder().setIcon(icon(getCarContext(), res))
                .setOnClickListener(() -> {
                    r.run();
                    if (fullscreen() && controlsShown()) showControls();   // Bedienen hält die Knöpfe offen
                }).build();
    }

    private Action playPause() {
        return action(browser.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play, browser::playPause);
    }

    /** Vollbild: Knöpfe sind versteckt und erscheinen beim Antippen für ein paar Sekunden. */
    private static final long CONTROLS_MS = 7000;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private long controlsUntil;
    private final Runnable hideControls = this::invalidate;

    private boolean fullscreen() {
        return browser.prefs().fullscreen() || browser.inKino();
    }

    private boolean controlsShown() {
        return android.os.SystemClock.uptimeMillis() < controlsUntil;
    }

    /** Knöpfe zeigen (bzw. länger zeigen). @return true, wenn sie vorher versteckt waren */
    private boolean showControls() {
        boolean wasHidden = !controlsShown();
        controlsUntil = android.os.SystemClock.uptimeMillis() + CONTROLS_MS;
        ui.removeCallbacks(hideControls);
        ui.postDelayed(hideControls, CONTROLS_MS + 50);
        if (wasHidden) invalidate();
        return wasHidden;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        if (fullscreen() && !controlsShown()) {
            // Vollbild, Knöpfe versteckt: nur ein kleines ⋮ (Android Auto verlangt mindestens einen Knopf)
            ActionStrip mini = new ActionStrip.Builder()
                    .addAction(action(R.drawable.ic_more, () ->
                            getScreenManager().push(new MenuScreen(getCarContext(), browser))))
                    .build();
            return new NavigationTemplate.Builder().setActionStrip(mini).build();
        }
        ActionStrip strip = new ActionStrip.Builder()
                .addAction(action(R.drawable.ic_apps, () ->
                        getScreenManager().push(new AppsScreen(getCarContext(), browser))))
                .addAction(action(R.drawable.ic_search, () ->
                        getScreenManager().push(new SearchScreen(getCarContext(), browser))))
                .addAction(action(R.drawable.ic_back, browser::goBack))
                .addAction(action(R.drawable.ic_more, () ->
                        getScreenManager().push(new MenuScreen(getCarContext(), browser))))
                .build();

        ActionStrip mapStrip;
        if (browser.hasMedia()) {          // Video/Radio läuft: Wiedergabe-Knöpfe statt Pfeile
            mapStrip = new ActionStrip.Builder()
                    .addAction(action(R.drawable.ic_rewind, () -> browser.seek(-10)))
                    .addAction(playPause())
                    .addAction(action(R.drawable.ic_forward, () -> browser.seek(10)))
                    .addAction(Action.PAN)
                    .build();
        } else {
            mapStrip = new ActionStrip.Builder()
                    .addAction(action(R.drawable.ic_up, () -> browser.scrollPage(-1)))
                    .addAction(action(R.drawable.ic_down, () -> browser.scrollPage(1)))
                    .addAction(Action.PAN)
                    .build();
        }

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
        // Im Vollbild holt das erste Antippen nur die Knöpfe hervor
        if (fullscreen() && !browser.welcomeVisible() && showControls()) return;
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
