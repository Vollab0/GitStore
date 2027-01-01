package io.github.vollab0.store;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.util.List;

/** Looks for updates about four times a day and tells about each one once. */
public final class CheckJob extends JobService {
    private static final int ID = 1;

    static void plan(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(ID) != null) return;
        js.schedule(new JobInfo.Builder(ID, new ComponentName(c, CheckJob.class)).setPeriodic(6 * Catalog.HOUR)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        Store store = Store.get(this);
        store.refresh(false, ok -> {
            if (ok) announce(this, store);
            jobFinished(p, !ok);
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return true; }

    private static void announce(Context c, Store store) {
        List<Item> updates = store.model.updates();
        StringBuilder names = new StringBuilder(), ids = new StringBuilder();
        for (Item a : updates) {
            names.append(names.length() == 0 ? "" : ", ").append(a.label).append(' ').append(a.name);
            ids.append(a.pkg).append(':').append(a.code).append(' ');
        }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (updates.isEmpty()) { nm.cancel(ID); return; }
        if (!store.model.notify || ids.toString().equals(store.prefs.getString("told", ""))) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        nm.createNotificationChannel(new NotificationChannel("updates", "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(ID, new Notification.Builder(c, "updates").setSmallIcon(R.drawable.download).setColor(c.getColor(R.color.accent))
                .setContentTitle(updates.size() == 1 ? "1 mise à jour disponible" : updates.size() + " mises à jour disponibles").setContentText(names)
                .setStyle(new Notification.BigTextStyle().bigText(names)).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
        store.prefs.edit().putString("told", ids.toString()).apply();
    }

    static void clear(Context c) { c.getSystemService(NotificationManager.class).cancel(ID); }
}
