package de.parkkino;

import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;

/** Wie viele Zeilen/Kacheln das Auto pro Seite erlaubt. */
final class Paging {
    private Paging() { }

    static int limit(CarContext ctx, int type, int fallback) {
        try {
            return Math.max(3, ctx.getCarService(ConstraintManager.class).getContentLimit(type));
        } catch (Exception e) {
            return fallback;
        }
    }

    static int list(CarContext ctx) { return limit(ctx, ConstraintManager.CONTENT_LIMIT_TYPE_LIST, 6); }

    static int grid(CarContext ctx) { return limit(ctx, ConstraintManager.CONTENT_LIMIT_TYPE_GRID, 6); }

    /**
     * Eine Seite Zeilen ab offset; passt nicht alles drauf, wird die letzte Zeile "Weitere …".
     * more bekommt den Start der nächsten Seite (Bildschirm dann per pop + push ersetzen,
     * weil Android Auto nur wenige Bildschirme übereinander erlaubt).
     */
    static androidx.car.app.model.ItemList rows(java.util.List<androidx.car.app.model.Row> rows, int offset,
                                                int limit, java.util.function.IntConsumer more) {
        androidx.car.app.model.ItemList.Builder out = new androidx.car.app.model.ItemList.Builder();
        int end = rows.size();
        boolean hasMore = end - offset > limit;
        if (hasMore) end = offset + limit - 1;
        for (int i = Math.max(0, offset); i < end; i++) out.addItem(rows.get(i));
        if (hasMore) {
            final int next = end;
            out.addItem(new androidx.car.app.model.Row.Builder().setTitle("Weitere …")
                    .setOnClickListener(() -> more.accept(next)).build());
        }
        return out.build();
    }
}
