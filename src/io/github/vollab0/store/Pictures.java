package io.github.vollab0.store;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The screenshots of an app: the pictures of its README, kept until its repository changes. */
final class Pictures {
    private static final Pattern IMAGE = Pattern.compile("<img[^>]*?\\ssrc=[\"']([^\"']+)[\"']|!\\[[^\\]]*\\]\\(([^)\\s]+)");
    private Pictures() {}

    /** Paths inside the repository. Badges and other outside pictures are left out. */
    static List<String> find(String readme) {
        Set<String> out = new LinkedHashSet<>();
        for (Matcher m = IMAGE.matcher(readme); m.find() && out.size() < 12; ) {
            String p = (m.group(1) != null ? m.group(1) : m.group(2)).replaceFirst("^\\./", "").replaceFirst("[?#].*$", "");
            if (!p.contains(":") && !p.startsWith("/") && !p.contains("..") && p.matches("(?i).*\\.(png|jpe?g|webp)")) out.add(p);
        }
        return new ArrayList<>(out);
    }

    static List<File> load(GitHub gh, Item app, File cache) throws IOException {
        File dir = new File(cache, "pictures/" + app.repo + "/" + app.pushed.replaceAll("\\W", ""));
        File list = new File(dir, "list");
        if (!list.exists()) {
            File[] old = dir.getParentFile().listFiles();
            if (old != null) for (File d : old) { File[] in = d.listFiles(); if (in != null) for (File f : in) f.delete(); d.delete(); }
            dir.mkdirs();
            String readme;
            try { readme = new String(file(gh, app, "README.md"), StandardCharsets.UTF_8); }
            catch (GitHub.Refused e) { if (e.code != 404) throw e; readme = ""; }
            Files.write(list.toPath(), find(readme));
        }
        List<File> out = new ArrayList<>();
        int i = 0;
        for (String path : Files.readAllLines(list.toPath())) {
            File f = new File(dir, "" + i++);
            if (!f.exists()) {
                try {
                    File part = new File(dir, "part");
                    Files.write(part.toPath(), file(gh, app, path));
                    if (!part.renameTo(f)) continue;
                } catch (GitHub.Refused e) { if (e.code == 404) continue; throw e; }
            }
            out.add(f);
        }
        return out;
    }

    private static byte[] file(GitHub gh, Item app, String path) throws IOException {
        StringBuilder p = new StringBuilder();
        for (String s : path.split("/")) p.append('/').append(URLEncoder.encode(java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"), "UTF-8").replace("+", "%20"));
        return app.secret ? gh.get(GitHub.api + "/repos/" + app.fullName + "/contents" + p, GitHub.RAW) : gh.get(GitHub.raw + "/" + app.fullName + "/HEAD" + p, "*/*");
    }
}
