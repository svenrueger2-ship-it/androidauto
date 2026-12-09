package de.parkkino;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.List;

import rikka.shizuku.Shizuku;

/** Handy-Bildschirm: Freischaltung für Android Auto, Berechtigungen, Anleitung. */
public class MainActivity extends Activity {

    private static final String VENDING = "com.android.vending";
    private static final int REQ_SHIZUKU = 42;
    private static final int REQ_CAPTURE = 43;
    static final String ACTION_MIRROR = "de.parkkino.MIRROR";

    private TextView status;
    private TextView log;
    private TextView updateStatus;
    private Button updateButton;
    private UpdateChecker.Info latest;
    private Uri pendingInstallUri = SelfApkProvider.URI;

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
        @Override
        public void onRequestPermissionResult(int requestCode, int grantResult) {
            if (requestCode != REQ_SHIZUKU) return;
            Shizuku.removeRequestPermissionResultListener(this);
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(MainActivity.this::startReinstall);
            } else {
                say("Shizuku-Erlaubnis abgelehnt. Nochmal tippen und \"Immer erlauben\" wählen.");
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(20);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad * 2, pad, pad);

        TextView title = text("Park-Kino", 26);
        layout.addView(title);

        status = text("", 18);
        status.setPadding(0, dp(12), 0, dp(12));
        layout.addView(status);

        updateStatus = text("Suche nach Updates …", 15);
        updateStatus.setPadding(0, 0, 0, dp(4));
        layout.addView(updateStatus);
        updateButton = button("Nach Updates suchen", v -> onUpdateButton());
        layout.addView(updateButton);

        layout.addView(button("1. Für Android Auto freischalten (Shizuku)", v -> {
            pendingInstallUri = SelfApkProvider.URI;
            unlock();
        }));
        layout.addView(button("Alternative: PC-Befehl kopieren", v -> copyPcCommand()));
        layout.addView(button("2. Berechtigungen erteilen", v -> requestPermissions(
                Build.VERSION.SDK_INT >= 33
                        ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                "com.google.android.gms.permission.CAR_SPEED",
                                Manifest.permission.POST_NOTIFICATIONS}
                        : new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                "com.google.android.gms.permission.CAR_SPEED"}, 1)));

        TextView mirrorTitle = text("\nHandy-Bildschirm im Auto (für echte Apps)", 18);
        layout.addView(mirrorTitle);
        layout.addView(button("3. Touch-Steuerung aktivieren (einmalig)", v -> openTouchSettings()));
        layout.addView(button("Bildschirm aufs Auto spiegeln", v -> startMirror()));
        layout.addView(button("Spiegeln beenden", v -> {
            startService(new Intent(this, MirrorService.class).setAction(MirrorService.ACTION_STOP));
            say("Spiegeln beendet.");
        }));

        log = text("", 14);
        log.setPadding(0, dp(8), 0, dp(8));
        log.setTextIsSelectable(true);
        layout.addView(log);

        layout.addView(text(HELP, 15));

        ScrollView sv = new ScrollView(this);
        sv.addView(layout);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        if (latest == null) checkForUpdate();
        if (ACTION_MIRROR.equals(getIntent().getAction())) {
            setIntent(new Intent(this, MainActivity.class));
            startMirror();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    // ---------------- Spiegeln ----------------

    private void startMirror() {
        if (!TouchService.isEnabled()) {
            Toast.makeText(this, "Tipp: Touch-Steuerung aktivieren, damit du im Auto tippen kannst",
                    Toast.LENGTH_LONG).show();
        }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            say("Spiegeln abgebrochen.");
            return;
        }
        Intent i = new Intent(this, MirrorService.class)
                .putExtra(MirrorService.EXTRA_CODE, resultCode)
                .putExtra(MirrorService.EXTRA_DATA, data);
        startForegroundService(i);
        say("Spiegeln läuft. Im Auto Park-Kino öffnen.\n"
                + "Tipp: Handy quer halten (Auto-Drehen an) für ein großes Bild.\n"
                + "Hinweis: Netflix, Prime und Disney+ zeigen beim Spiegeln ein schwarzes Bild (Kopierschutz).");
    }

    private void openTouchSettings() {
        say("In der Liste \"Park-Kino Touch-Steuerung\" antippen und einschalten.\n"
                + "Xiaomi: unter \"Heruntergeladene Apps\".\n"
                + "Ist der Schalter gesperrt (\"Eingeschränkte Einstellung\"): Einstellungen → Apps → "
                + "Park-Kino → ⋮ oben rechts → \"Eingeschränkte Einstellungen zulassen\", dann nochmal.");
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Bedienungshilfen bitte manuell öffnen", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- Status ----------------

    private boolean refreshStatus() {
        String installer = null, initiating = null;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo si = getPackageManager().getInstallSourceInfo(getPackageName());
                installer = si.getInstallingPackageName();
                initiating = si.getInitiatingPackageName();
            } else {
                installer = getPackageManager().getInstallerPackageName(getPackageName());
            }
        } catch (Exception ignored) { }

        boolean ok = VENDING.equals(installer)
                && (Build.VERSION.SDK_INT < 30
                    || (initiating != null && !"com.android.shell".equals(initiating)));
        if (ok) {
            status.setText("✔ Freigeschaltet – Android Auto zeigt Park-Kino an.\n"
                    + "Weiter mit Schritt 2 und dann Android Auto einrichten (siehe unten).");
            status.setTextColor(Color.rgb(0x1B, 0x7A, 0x1B));
        } else {
            status.setText("✘ Noch nicht freigeschaltet – Android Auto würde Park-Kino ausblenden.\n"
                    + "(Installiert von: " + installer + ", gestartet von: " + initiating + ")");
            status.setTextColor(Color.rgb(0xC6, 0x28, 0x28));
        }
        return ok;
    }

    // ---------------- Freischaltung über Shizuku ----------------

    private void unlock() {
        log.setText("");
        try {
            if (!Shizuku.pingBinder()) {
                say("Shizuku läuft nicht.\n→ WLAN an, Entwickleroptionen → Kabelloses Debugging an,\n"
                        + "→ Shizuku öffnen → \"Starten\" → zurück hierher und nochmal tippen.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.addRequestPermissionResultListener(permListener);
                Shizuku.requestPermission(REQ_SHIZUKU);
                say("Shizuku fragt gleich nach → \"Immer erlauben\" wählen.");
                return;
            }
            startReinstall();
        } catch (Throwable t) {
            say("Shizuku-Fehler: " + t);
        }
    }

    /** Startet den System-Installer als "shell" mit Play-Kennzeichnung (wie UnknownAuto, ohne Hilfsdienst). */
    private void startReinstall() {
        final String[] cmd = installCommand(pendingInstallUri);
        say("Starte Installer über Shizuku …\nGleich erscheint \"App aktualisieren?\" → \"Aktualisieren\"/\"Installieren\" "
                + "(bei Play Protect: \"Trotzdem installieren\").\nDanach Park-Kino wieder öffnen.");
        new Thread(() -> {
            String out;
            try {
                Method m = Shizuku.class.getDeclaredMethod("newProcess",
                        String[].class, String[].class, String.class);
                m.setAccessible(true);
                Process p = (Process) m.invoke(null, cmd, null, null);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                }
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                }
                int code = p.waitFor();
                out = sb.toString().trim() + (code != 0 ? "\n[Exit-Code " + code + "]" : "");
            } catch (Throwable t) {
                Throwable c = t.getCause() != null ? t.getCause() : t;
                out = "Fehler: " + c;
            }
            final String o = out;
            runOnUiThread(() -> {
                boolean failed = o.contains("Error") || o.contains("Fehler") || o.contains("Exception")
                        || o.contains("Exit-Code");
                say((failed ? "✘ Hat nicht geklappt:\n" : "Installer gestartet.\n") + o
                        + (failed ? "\n\n→ Screenshot davon an Claude schicken, oder den PC-Befehl nutzen." : ""));
            });
        }).start();
    }

    private String[] installCommand() {
        return installCommand(SelfApkProvider.URI);
    }

    private String[] installCommand(Uri uri) {
        return new String[]{
                "/system/bin/am", "start",
                "-n", installerComponent(),
                "-a", "android.intent.action.INSTALL_PACKAGE",
                "-d", uri.toString(),
                "-t", SelfApkProvider.MIME,
                "--es", "android.intent.extra.INSTALLER_PACKAGE_NAME", VENDING,
                "--ez", "android.intent.extra.NOT_UNKNOWN_SOURCE", "true",
                "--ei", "android.intent.extra.INSTALL_REASON", "1",
                "--es", "android.intent.extra.REFERRER_NAME", "android-app://" + VENDING
        };
    }

    /** Der System-Paketinstaller, bevorzugt der von Google. */
    private String installerComponent() {
        Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        i.setDataAndType(SelfApkProvider.URI, SelfApkProvider.MIME);
        String best = null;
        try {
            List<ResolveInfo> list = getPackageManager()
                    .queryIntentActivities(i, PackageManager.MATCH_SYSTEM_ONLY);
            for (ResolveInfo r : list) {
                String c = r.activityInfo.packageName + "/" + r.activityInfo.name;
                if ("com.google.android.packageinstaller".equals(r.activityInfo.packageName)) return c;
                if (best == null && r.activityInfo.packageName.contains("packageinstaller")) best = c;
            }
        } catch (Exception ignored) { }
        return best != null ? best
                : "com.google.android.packageinstaller/com.android.packageinstaller.InstallStart";
    }

    // ---------------- Updates ----------------

    private void checkForUpdate() {
        updateStatus.setText("Suche nach Updates …");
        new Thread(() -> {
            UpdateChecker.Info info = null;
            String err = null;
            try {
                info = UpdateChecker.fetchLatest();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final UpdateChecker.Info i = info;
            final String e = err;
            runOnUiThread(() -> showUpdate(i, e));
        }).start();
    }

    private void showUpdate(UpdateChecker.Info info, String err) {
        latest = info;
        int cur = UpdateChecker.currentCode(this);
        if (info == null) {
            updateStatus.setText(err != null ? "Update-Suche fehlgeschlagen (Internet?)." : "Keine Updates gefunden.");
            updateStatus.setTextColor(Color.GRAY);
            updateButton.setText("Nach Updates suchen");
        } else if (info.code > cur) {
            updateStatus.setText("★ Neue Version verfügbar: " + info.name
                    + (info.notes.isEmpty() ? "" : "\n" + info.notes));
            updateStatus.setTextColor(Color.rgb(0xE6, 0x51, 0x00));
            updateButton.setText("Jetzt aktualisieren");
        } else {
            updateStatus.setText("Park-Kino ist aktuell (Version " + versionName() + ").");
            updateStatus.setTextColor(Color.rgb(0x1B, 0x7A, 0x1B));
            updateButton.setText("Nach Updates suchen");
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void onUpdateButton() {
        if (latest == null || latest.code <= UpdateChecker.currentCode(this)) {
            checkForUpdate();
            return;
        }
        final UpdateChecker.Info info = latest;
        updateButton.setEnabled(false);
        updateStatus.setText("Lade Update herunter …");
        new Thread(() -> {
            String err;
            try {
                java.io.File f = UpdateChecker.download(this, info.apkUrl, pct ->
                        runOnUiThread(() -> updateStatus.setText("Lade Update herunter … " + pct + " %")));
                err = UpdateChecker.verify(this, f);
            } catch (Exception e) {
                err = "Download fehlgeschlagen: " + e.getMessage();
            }
            final String e = err;
            runOnUiThread(() -> {
                updateButton.setEnabled(true);
                if (e != null) {
                    updateStatus.setText(e);
                    return;
                }
                updateStatus.setText("Update geladen. Installation startet …");
                installUpdate();
            });
        }).start();
    }

    /** Update mit Play-Kennzeichnung über Shizuku, sonst normal (dann danach freischalten). */
    private void installUpdate() {
        boolean shizuku;
        try {
            shizuku = Shizuku.pingBinder();
        } catch (Throwable t) {
            shizuku = false;
        }
        if (shizuku) {
            pendingInstallUri = SelfApkProvider.UPDATE_URI;
            unlock();
            return;
        }
        say("Shizuku läuft gerade nicht.\n"
                + "Am besten: Shizuku starten und nochmal \"Jetzt aktualisieren\" tippen – dann bleibt "
                + "Park-Kino in Android Auto sichtbar.\n\n"
                + "Oder jetzt normal installieren und später mit Shizuku \"1. Freischalten\" tippen.");
        updateButton.setText("Normal installieren (danach freischalten)");
        updateButton.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(SelfApkProvider.UPDATE_URI, SelfApkProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
            } catch (Exception ex) {
                say("Installer konnte nicht geöffnet werden: " + ex.getMessage());
            }
            updateButton.setOnClickListener(x -> onUpdateButton());
        });
    }

    // ---------------- PC-Alternative ----------------

    private void copyPcCommand() {
        StringBuilder sb = new StringBuilder("adb shell");
        for (String a : installCommand()) sb.append(' ').append(a);
        String cmd = sb.toString();
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("adb", cmd));
        say("PC-Befehl kopiert (z. B. per WhatsApp/Mail an dich selbst schicken):\n\n" + cmd
                + "\n\nAm PC im Ordner platform-tools ausführen, Handy per USB verbunden, "
                + "USB-Debugging an. Dann am Handy \"Aktualisieren\" tippen.");
        Toast.makeText(this, "Befehl kopiert", Toast.LENGTH_SHORT).show();
    }

    // ---------------- Hilfen ----------------

    private void say(String s) {
        log.setText(s);
    }

    private TextView text(String s, int sp) {
        TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setText(s);
        return tv;
    }

    private Button button(String label, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private static final String HELP =
            "\nSo geht's:\n\n"
            + "1. Shizuku muss laufen (Shizuku öffnen → \"Starten\" → \"Shizuku läuft\").\n"
            + "2. Oben \"Für Android Auto freischalten\" tippen → Shizuku-Abfrage \"Immer erlauben\" → "
            + "im Installer \"Aktualisieren\" tippen.\n"
            + "3. Park-Kino wieder öffnen: oben muss ein grünes ✔ stehen.\n"
            + "4. \"Berechtigungen erteilen\" tippen.\n"
            + "5. Android-Auto-Einstellungen → 10× auf \"Version\" → ⋮ → Entwicklereinstellungen → "
            + "\"Unbekannte Quellen\" an. Unter \"Launcher anpassen\" Park-Kino anhaken.\n"
            + "6. Xiaomi: Für Park-Kino und Android Auto Autostart an, Akku \"Keine Einschränkungen\".\n"
            + "7. Im Auto verbinden → App-Menü → Park-Kino.\n\n"
            + "Leiste im Auto:\n"
            + "• Kacheln = Apps: YouTube, Netflix, Prime, Disney+, Twitch, Spotify, ARD, ZDF, Joyn, RTL+, "
            + "Google, deine Favoriten und \"Handy spiegeln\"\n"
            + "• Lupe = Suchen oder Adresse eingeben\n"
            + "• ← = zurück\n"
            + "• ⋮ = Menü: Favorit speichern, Zoom, Desktop-Modus, Werbung überspringen, neu laden\n"
            + "• Pfeile am Rand = Seite hoch/runter\n\n"
            + "Spiegeln: zeigt den ganzen Handy-Bildschirm im Auto – damit laufen echte Apps "
            + "(YouTube-App, Spotify-App …). Netflix/Prime/Disney+ bleiben dabei schwarz (Kopierschutz); "
            + "im Browser über die Kacheln kann es je nach Dienst klappen.\n\n"
            + "Park-Kino merkt sich die letzte Seite. Während der Fahrt: Bild aus, Ton läuft weiter.";
}
