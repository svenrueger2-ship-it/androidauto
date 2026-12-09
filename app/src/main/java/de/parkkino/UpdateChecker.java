package de.parkkino;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

/** Sucht auf GitHub nach neuen Park-Kino-Versionen und lädt sie herunter. */
final class UpdateChecker {

    static final String REPO = "svenrueger2-ship-it/androidauto";
    /** Versionsdatei im Repo: {"versionCode":5,"versionName":"2.1","apk":"...","notes":"..."} */
    static final String VERSION_URL =
            "https://raw.githubusercontent.com/" + REPO + "/main/update/version.json";

    static final class Info {
        int code;
        String name, apkUrl, notes;
    }

    interface Progress { void onProgress(int percent); }

    private UpdateChecker() { }

    static int currentCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return (int) (Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Neueste Version laut update/version.json im GitHub-Repo, oder null. */
    static Info fetchLatest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(VERSION_URL + "?t="
                + (System.currentTimeMillis() / 60000)).openConnection();
        c.setUseCaches(false);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream()) {
            JSONObject o = new JSONObject(new String(readAll(in), "UTF-8"));
            Info info = new Info();
            info.code = o.getInt("versionCode");
            info.name = o.optString("versionName", String.valueOf(info.code));
            info.apkUrl = o.getString("apk");
            info.notes = o.optString("notes", "");
            if (!info.apkUrl.startsWith("https://")) return null;
            return info;
        } finally {
            c.disconnect();
        }
    }

    static File updateFile(Context ctx) {
        return new File(ctx.getCacheDir(), "update.apk");
    }

    static File download(Context ctx, String url, Progress progress) throws Exception {
        File out = updateFile(ctx);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        int total = c.getContentLength();
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            long done = 0;
            int n, last = -1;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                done += n;
                if (total > 0) {
                    int pct = (int) (done * 100 / total);
                    if (pct != last) { last = pct; progress.onProgress(pct); }
                }
            }
        } finally {
            c.disconnect();
        }
        out.setReadable(true, false);
        return out;
    }

    /** Prüft, dass die Datei wirklich ein neueres Park-Kino mit demselben Schlüssel ist. */
    static String verify(Context ctx, File apk) {
        PackageManager pm = ctx.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo neu = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (neu == null) return "Die heruntergeladene Datei ist keine gültige App.";
        if (!ctx.getPackageName().equals(neu.packageName)) return "Falsche App im Update.";
        long newCode = Build.VERSION.SDK_INT >= 28 ? neu.getLongVersionCode() : neu.versionCode;
        if (newCode <= currentCode(ctx)) return "Du hast bereits die neueste Version.";
        try {
            PackageInfo alt = pm.getPackageInfo(ctx.getPackageName(), flags);
            if (!Arrays.equals(signers(alt), signers(neu))) {
                return "Signatur passt nicht – Update aus Sicherheitsgründen abgelehnt.";
            }
        } catch (Exception e) {
            return "Signatur konnte nicht geprüft werden.";
        }
        return null;
    }

    private static Signature[] signers(PackageInfo pi) {
        if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
            return pi.signingInfo.getApkContentsSigners();
        }
        return pi.signatures;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        return bo.toByteArray();
    }
}
