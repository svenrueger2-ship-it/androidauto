package de.parkkino;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Liefert (nur lesend) die eigene installierte APK aus, damit der System-Installer
 * Park-Kino mit der Kennzeichnung "aus Google Play" neu installieren kann.
 * Die APK ist ohnehin für jede App lesbar – hier wird nichts Privates freigegeben.
 */
public class SelfApkProvider extends ContentProvider {

    static final String AUTHORITY = "de.parkkino.selfapk";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/ParkKino.apk");
    static final Uri UPDATE_URI = Uri.parse("content://" + AUTHORITY + "/update.apk");
    static final String MIME = "application/vnd.android.package-archive";

    private File apk(Uri uri) {
        if (uri != null && "/update.apk".equals(uri.getPath())) {
            return UpdateChecker.updateFile(getContext());
        }
        return new File(getContext().getApplicationInfo().sourceDir);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return MIME;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && mode.contains("w")) throw new FileNotFoundException("read-only");
        return ParcelFileDescriptor.open(apk(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = "ParkKino.apk";
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = apk(uri).length();
        }
        c.addRow(row);
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
