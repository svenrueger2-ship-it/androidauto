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

/** Parkuhr stellen: Erinnerung 10 Minuten vor Ablauf, auch am Handy. */
public class ParkTimerScreen extends Screen {

    static final int[] MINUTES = {30, 60, 90, 120, 180, 240};
    private final int offset;

    public ParkTimerScreen(@NonNull CarContext ctx, int offset) {
        super(ctx);
        this.offset = offset;
    }

    static String label(int min) {
        if (min < 60) return min + " Minuten";
        if (min % 60 == 0) return min / 60 + (min == 60 ? " Stunde" : " Stunden");
        return String.format(java.util.Locale.GERMANY, "%.1f Stunden", min / 60f).replace('.', ',');
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        String state = ParkTimer.text(getCarContext());
        List<Row> rows = new ArrayList<>();
        if (state != null) {
            rows.add(new Row.Builder().setTitle("Parkuhr aus").addText("Läuft gerade: " + state)
                    .setImage(NeonIcons.res(getCarContext(), R.drawable.ic_close, NeonIcons.RED), Row.IMAGE_TYPE_SMALL)
                    .setOnClickListener(() -> {
                        ParkTimer.set(getCarContext(), 0);
                        CarToast.makeText(getCarContext(), "Parkuhr aus", CarToast.LENGTH_SHORT).show();
                        getScreenManager().pop();
                    }).build());
        }
        for (int m : MINUTES) {
            rows.add(new Row.Builder().setTitle(label(m))
                    .setImage(NeonIcons.glyph(m < 60 ? m + "'" : m % 60 == 0 ? (m / 60) + "h" : (m / 60) + "½h", NeonIcons.AMBER), Row.IMAGE_TYPE_SMALL)
                    .addText("Erinnerung " + ParkTimer.WARN_MIN + " Min. vorher – im Auto und am Handy")
                    .setOnClickListener(() -> {
                        ParkTimer.set(getCarContext(), m);
                        CarToast.makeText(getCarContext(), "Parkuhr: " + label(m), CarToast.LENGTH_SHORT).show();
                        getScreenManager().pop();
                    }).build());
        }
        return new ListTemplate.Builder()
                .setTitle("Parkuhr")
                .setHeaderAction(Action.BACK)
                .setSingleList(Paging.rows(rows, offset, Paging.list(getCarContext()), next -> {
                    getScreenManager().pop();
                    getScreenManager().push(new ParkTimerScreen(getCarContext(), next));
                }))
                .build();
    }
}
