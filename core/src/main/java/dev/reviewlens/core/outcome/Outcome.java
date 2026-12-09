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
    ABANDONED;

    /** Outcomes that count as "closed" for rate calculations. */
    public boolean countsAsClosed() {
        return this == FIXED || this == DISMISSED || this == ACKNOWLEDGED || this == IGNORED;
    }
}
