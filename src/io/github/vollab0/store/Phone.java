package io.github.vollab0.store;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;

/** What Android knows: the installed apps, and what is written inside an APK. */
final class Phone implements Catalog.Reader {
    private static final int FLAGS = PackageManager.GET_SIGNING_CERTIFICATES;
    private final PackageManager pm;
    Phone(Context c) { pm = c.getPackageManager(); }

    Model.Installed installed(String pkg) {
        try {
            PackageInfo p = pm.getPackageInfo(pkg, FLAGS);
            Model.Installed i = new Model.Installed();
            i.code = p.getLongVersionCode(); i.name = p.versionName == null ? "" : p.versionName; i.cert = cert(p);
            i.opens = pm.getLaunchIntentForPackage(pkg) != null;
            return i;
        } catch (PackageManager.NameNotFoundException e) { return null; }
    }

    @Override public JSONObject read(File apk, File icon) throws IOException, JSONException {
        PackageInfo p = pm.getPackageArchiveInfo(apk.getPath(), FLAGS);
        if (p == null || p.applicationInfo == null) { apk.delete(); throw new IOException("Unreadable APK"); }
        ApplicationInfo a = p.applicationInfo;
        a.sourceDir = a.publicSourceDir = apk.getPath(); // where to find its name and icon
        if (icon != null) {
            Drawable d = a.loadIcon(pm);
            Bitmap b = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 216, 216);
            d.draw(new Canvas(b));
            try (FileOutputStream out = new FileOutputStream(icon)) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
        }
        return new JSONObject().put("pkg", p.packageName).put("code", p.getLongVersionCode()).put("name", p.versionName == null ? "" : p.versionName)
                .put("label", a.loadLabel(pm).toString()).put("min", a.minSdkVersion).put("cert", cert(p));
    }

    private static String cert(PackageInfo p) {
        if (p.signingInfo == null) return "";
        Signature[] s = p.signingInfo.getApkContentsSigners();
        if (s == null || s.length == 0) return "";
        try { return GitHub.hex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray())); }
        catch (java.security.NoSuchAlgorithmException e) { return ""; }
    }
}
