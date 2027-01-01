package io.github.vollab0.store;

/** Release notes written for GitHub, turned into plain text for a phone. */
final class Notes {
    private Notes() {}

    /** What changed: no download instructions, no links, no markup. Empty if the release says nothing. */
    static String clean(String body) {
        if (body == null) return "";
        StringBuilder out = new StringBuilder();
        boolean skip = false;
        for (String raw : body.replace("\r", "").replaceAll("(?s)<!--.*?-->", "").split("\n")) {
            String line = raw.trim();
            if (line.startsWith("#")) {
                String title = line.replaceFirst("^#+\\s*", "");
                skip = title.matches("(?i)new contributors.*");
                if (skip || title.matches("(?i)(what.s changed|changes since .*|changes|changelog)")) continue;
                out.append('\n').append(inline(title)).append('\n');
                continue;
            }
            if (skip || line.matches("(?i)\\*{0,2}full changelog.*") || line.matches("(?i)download \\*\\*.*")) continue;
            if (line.matches("[-*+] .*")) {
                line = line.substring(2).replaceFirst("\\s+by @\\S+ in https?://\\S+$", "");
                out.append("• ").append(inline(line)).append('\n');
            } else out.append(inline(line)).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    private static String inline(String s) {
        return s.replaceAll("<[^>]+>", "").replaceAll("!?\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                .replaceAll("\\*\\*|__|`", "").trim();
    }
}
