package dev.reviewlens.core.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Small text helpers shared by plugins. */
public final class Text {

    private Text() {}

    /**
     * First meaningful line of a (markdown) comment, with leading markdown markers and bold/italic
     * markers removed, cut to {@code maxLength} characters. Returns "" for null or blank input.
     */
    public static String summary(String body, int maxLength) {
        if (body == null) {
            return "";
        }
        for (String raw : body.split("\\R")) {
            String line = raw.strip()
                    .replaceAll("^[#>*\\-+\\s]+", "")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("`", "")
                    .strip();
            if (line.isEmpty() || line.startsWith("<!--") || line.startsWith("<details") || line.startsWith("<summary")) {
                continue;
            }
            return line.length() <= maxLength ? line : line.substring(0, Math.max(0, maxLength - 1)).strip() + "…";
        }
        return "";
    }

    /** Stable short id from parts, for outputs (like annotations) that have no id of their own. */
    public static String stableId(String... parts) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (String p : parts) {
                sha.update((p == null ? "\u0000" : p).getBytes(StandardCharsets.UTF_8));
                sha.update((byte) 0x1f);
            }
            return HexFormat.of().formatHex(sha.digest(), 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
