package com.sanasoftware.zamangames;

/** Pure path helper (unit-testable): file path from the folder scan -> document id inside the picked tree. */
final class PlayerActivityPaths {
    private PlayerActivityPaths() { }
    static String docId(String path) {
        if (path == null) return null;
        if (path.startsWith("/storage/emulated/0/")) return "primary:" + path.substring(20);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.*)$").matcher(path);
        return m.find() ? m.group(1) + ":" + m.group(2) : null;
    }
}
