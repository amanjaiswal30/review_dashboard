package dev.reviewlens.core.escape;

import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a unified diff patch (as GitHub returns per file) and returns the line numbers in the OLD
 * version that the change touched. Deleted/modified lines count directly. For hunks that only add
 * lines (e.g. a missing null check), the old line just above the insertion is used, since that is
 * the code the fix is patching (a common SZZ variant).
 */
public final class DiffLines {

    private static final Pattern HUNK = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@");

    private DiffLines() {}

    public static TreeSet<Integer> oldChangedLines(String patch) {
        TreeSet<Integer> out = new TreeSet<>();
        if (patch == null || patch.isEmpty()) {
            return out;
        }
        int oldLine = 0;
        boolean inHunk = false;
        boolean hunkDeleted = false;
        int lastOldContext = 0;
        Integer insertionAnchor = null;
        for (String line : patch.split("\n", -1)) {
            Matcher m = HUNK.matcher(line);
            if (m.find()) {
                if (inHunk && !hunkDeleted && insertionAnchor != null) {
                    out.add(insertionAnchor);
                }
                oldLine = Integer.parseInt(m.group(1));
                inHunk = true;
                hunkDeleted = false;
                insertionAnchor = null;
                lastOldContext = oldLine - 1;
                continue;
            }
            if (!inHunk || line.startsWith("\\")) {
                continue; // header lines, "\ No newline at end of file"
            }
            if (line.startsWith("-")) {
                out.add(oldLine);
                oldLine++;
                hunkDeleted = true;
            } else if (line.startsWith("+")) {
                if (insertionAnchor == null && lastOldContext > 0) {
                    insertionAnchor = lastOldContext;
                }
            } else {
                lastOldContext = oldLine;
                oldLine++;
            }
        }
        if (inHunk && !hunkDeleted && insertionAnchor != null) {
            out.add(insertionAnchor);
        }
        return out;
    }
}
