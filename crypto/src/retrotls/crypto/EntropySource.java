package retrotls.crypto;

/**
 * A source of raw, unprocessed samples for the entropy pool.
 *
 * Implementations must NOT claim more entropy than they can defend. The
 * declared value is used for credit accounting and must be calibrated by
 * measurement on the target device (see tools/entropy/analyze.py); guessing
 * high is a security defect, guessing low is merely slow.
 */
public interface EntropySource
{
    /**
     * Produce one raw sample. Samples are expected to be small integers;
     * the pool treats them as opaque values.
     *
     * @return a non-negative sample value
     */
    int nextSample();

    /**
     * Conservative min-entropy contributed by one sample, in bits.
     *
     * A timing source that returns the low byte of a millisecond counter does
     * not contribute 8 bits; it contributes however much an attacker cannot
     * predict, which for such a source is a small fraction of one bit.
     */
    int getBitsPerSample();

    /** Stable name for diagnostics; must not contain sensitive data. */
    String getName();
}
