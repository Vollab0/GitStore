package io.github.vollab0.store;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/** Hands an APK over to Android, which has the last word and asks the user when it has to. */
final class Installer {
    private static final Map<Integer, CompletableFuture<String>> waiting = new ConcurrentHashMap<>();
    static final String CANCELLED = "";
    private Installer() {}

    /** Blocks until Android has answered. Returns null if installed, CANCELLED, or what went wrong. */
    static String run(Context c, Item app, File apk, java.util.function.IntConsumer started) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(app.pkg);
        p.setSize(apk.length());
        p.setInstallReason(PackageManager.INSTALL_REASON_USER);
        p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED); // Android still asks when it must
        if (Build.VERSION.SDK_INT >= 33) p.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE);
        int id = pi.createSession(p);
        CompletableFuture<String> answer = new CompletableFuture<>();
        waiting.put(id, answer);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                s.fsync(out);
            }
            started.accept(id);
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Result.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender());
            return answer.get().equals("ok") ? null : answer.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new IOException(e);
        } catch (IOException | RuntimeException e) {
            drop(c, id);
            throw e;
        } finally { waiting.remove(id); }
    }

    static void cancel(Context c, int id) {
        drop(c, id);
        CompletableFuture<String> f = waiting.get(id);
        if (f != null) f.complete(CANCELLED);
    }

    /** What a closed app may have left behind. */
    static void clean(Context c) {
        for (PackageInstaller.SessionInfo s : c.getPackageManager().getPackageInstaller().getMySessions())
            if (!waiting.containsKey(s.getSessionId())) drop(c, s.getSessionId());
    }

    private static void drop(Context c, int id) {
        try { c.getPackageManager().getPackageInstaller().abandonSession(id); } catch (RuntimeException e) { /* already over */ }
    }

    private static String explain(int status, String detail) {
        switch (status) {
            case PackageInstaller.STATUS_SUCCESS: return "ok";
            case PackageInstaller.STATUS_FAILURE_ABORTED: return detail != null && detail.toLowerCase(java.util.Locale.ROOT).contains("verif") ? "Android a bloqué l'installation : " + detail : CANCELLED;
            case PackageInstaller.STATUS_FAILURE_BLOCKED: return "Installation bloquée par le téléphone (Play Protect ou un réglage).";
            case PackageInstaller.STATUS_FAILURE_CONFLICT: return "Une version signée avec une autre clé est déjà installée.";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE: return "Cette app n'est pas compatible avec ce téléphone.";
            case PackageInstaller.STATUS_FAILURE_STORAGE: return "Il n'y a pas assez de place sur le téléphone.";
            default: return "Android a refusé l'installation" + (detail == null ? "." : " : " + detail);
        }
    }

    public static final class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null && waiting.containsKey(id)) Store.get(c).confirm(ask);
                return;
            }
            CompletableFuture<String> f = waiting.get(id);
            if (f != null) f.complete(explain(status, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
        }
    }
}
