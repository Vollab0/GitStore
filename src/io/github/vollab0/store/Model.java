package io.github.vollab0.store;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the screens show. Only touched on the main thread. */
final class Model {
    enum State { NEW, UPDATE, CURRENT, OTHER_KEY, TOO_OLD_ANDROID }
    enum Step { WAITING, DOWNLOADING, INSTALLING }

    static final class Installed { long code; String name, cert; boolean opens; }
    static final class Work { Step step = Step.WAITING; float progress; }

    List<Item> items = new ArrayList<>();
    final Map<String, Installed> installed = new HashMap<>();
    final Map<String, Work> work = new HashMap<>();
    final Map<String, String> errors = new HashMap<>();
    int sdk;
    long checked;
    boolean looking, signedIn, keyRefused, notify = true, draftSecret = true, canSign;
    String trouble, self = "io.github.vollab0.store", version = "";

    State state(Item a) {
        Installed i = installed.get(a.pkg);
        if (i != null && a.code <= i.code) return State.CURRENT;
        if (a.minSdk > sdk) return i == null ? State.TOO_OLD_ANDROID : State.CURRENT;
        if (i == null) return State.NEW;
        // Android refuses an update signed with another key
        return i.cert.isEmpty() || a.cert.isEmpty() || i.cert.equals(a.cert) ? State.UPDATE : State.OTHER_KEY;
    }

    List<Item> updates() {
        List<Item> out = new ArrayList<>();
        for (Item a : items) if (state(a) == State.UPDATE) out.add(a);
        out.sort((a, b) -> Boolean.compare(a.pkg.equals(self), b.pkg.equals(self))); // the store last: updating it closes it
        return out;
    }
}
