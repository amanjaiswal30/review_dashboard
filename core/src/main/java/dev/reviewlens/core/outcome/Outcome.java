package dev.reviewlens.core.outcome;

/** What happened to an AI reviewer's finding. Shared by every reviewer and every code host. */
public enum Outcome {
    /** Still open on an open PR. */
    OPEN,
    /** The flagged code changed after the finding (GitHub: thread outdated), or an annotation disappeared. */
    FIXED,
    /** A human rejected it: disagreeing reply or thumbs-down reaction. */
    DISMISSED,
    /** Resolved without a code change or an objection. */
    ACKNOWLEDGED,
    /** The PR was merged while the finding was still open and untouched. */
    IGNORED,
    /** The PR was closed without merging; not counted in rates. */
    ABANDONED,
    /**
     * Was ignored, dismissed or acknowledged without a change, and a later bug-fix PR changed the same
     * file's lines that this PR introduced: the reviewer was probably right. Set by escape detection, never
     * by the classifier, and never overwritten by later syncs.
     */
    ESCAPED;

    /** Outcomes that count as "closed" for rate calculations. */
    public boolean countsAsClosed() {
        return this == FIXED || this == DISMISSED || this == ACKNOWLEDGED || this == IGNORED || this == ESCAPED;
    }
}
