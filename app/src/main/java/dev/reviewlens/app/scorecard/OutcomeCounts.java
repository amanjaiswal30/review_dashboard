package dev.reviewlens.app.scorecard;

/**
 * Finding counts per outcome for one group (a reviewer, or a reviewer's severity/category bucket),
 * with the derived rates. Rates are over closed findings (fixed + dismissed + acknowledged + ignored)
 * and are null when nothing has closed yet, so small or empty samples are never shown as 0% or 100%.
 */
public record OutcomeCounts(
        String key, long total, long open, long fixed, long dismissed, long acknowledged, long ignored, long abandoned,
        long escaped, long closed, Double fixRate, Double noiseRate, Double ignoreRate, Double acknowledgedRate,
        Double escapeRate, boolean lowSample) {

    /** Below this many closed findings a rate is flagged as low-sample in the UI. */
    public static final int LOW_SAMPLE = 10;

    public static OutcomeCounts of(String key, long open, long fixed, long dismissed, long acknowledged,
                                   long ignored, long abandoned) {
        return of(key, open, fixed, dismissed, acknowledged, ignored, abandoned, 0);
    }

    /**
     * {@code escapeRate} = escaped ÷ (ignored + dismissed + acknowledged + escaped): of the findings people
     * did not act on, how many a later bug fix suggests were right.
     */
    public static OutcomeCounts of(String key, long open, long fixed, long dismissed, long acknowledged,
                                   long ignored, long abandoned, long escaped) {
        long closed = fixed + dismissed + acknowledged + ignored + escaped;
        long total = closed + open + abandoned;
        long notActedOn = ignored + dismissed + acknowledged + escaped;
        return new OutcomeCounts(key, total, open, fixed, dismissed, acknowledged, ignored, abandoned, escaped, closed,
                rate(fixed, closed), rate(dismissed, closed), rate(ignored, closed), rate(acknowledged, closed),
                rate(escaped, notActedOn), closed < LOW_SAMPLE);
    }

    private static Double rate(long part, long whole) {
        return whole == 0 ? null : Math.round(1000.0 * part / whole) / 10.0; // percent, one decimal
    }
}
