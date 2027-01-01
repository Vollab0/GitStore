package io.github.vollab0.store;

import java.util.ArrayList;
import java.util.List;

/** One app of the catalogue: its latest release. Never changes once built. */
final class Item {
    static final class Release { String version, notes; long date; }

    String repo, fullName, about, page, pushed;
    boolean secret; // private repository
    final List<Release> releases = new ArrayList<>();

    // the APK of the latest release
    long asset, size, date;
    String file, sha256, apiUrl, webUrl;

    // read inside the APK
    String pkg, label, name, cert, icon;
    long code;
    int minSdk;
}
