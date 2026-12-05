package retrotls.crypto;

/**
 * Timing/jitter entropy source usable from CLDC 1.1 with no privileged APIs.
 *
 * This is the fallback that makes an UNSIGNED BlackBerry build possible. The
 * platform CSPRNG (net.rim.device.api.crypto.RandomSource) is restricted to
 * signed applications, and BlackBerry's signing authority was decommissioned,
 * so no new application can obtain the keys required to reach it. An SDK that
 * depended on it would be unusable.
 *
 * Why timing: on a real device, scheduler decisions, interrupt arrival and
 * cache behaviour perturb execution by intervals that no attacker can predict
 * without being on the CPU. The measured quantity is the variation, not the
 * clock value - a constant offset contributes nothing.
 *
 * The declared bits-per-sample is intentionally pessimistic and MUST be
 * calibrated on hardware. It defaults to 1, which means 256 samples are needed
 * for the default 256-bit target. A device that turns out to deliver less than
 * that will simply fail to reach the target and fail closed, which is the
 * correct behaviour.
 */
public final class JitterEntropySource implements EntropySource
{
    private final int bitsPerSample;
    private int sampleCount;
    private int capHits;

    /** Iteration ceiling per sample; reached only if the clock never advances. */
    public static final int ITERATION_CAP = 200000;

    public JitterEntropySource()
    {
        this(1);
    }

    /**
     * @param bitsPerSample conservative min-entropy per sample, 1..4; values
     *        above 1 require measurement on the target device before use
     */
    public JitterEntropySource(int bitsPerSample)
    {
        this(bitsPerSample, SYSTEM_CLOCK);
    }

    /** For tests and alternative tick sources. */
    public JitterEntropySource(int bitsPerSample, MillisClock clock)
    {
        if (bitsPerSample < 1)
        {
            bitsPerSample = 1;
        }
        if (bitsPerSample > 4)
        {
            bitsPerSample = 4;
        }
        this.bitsPerSample = bitsPerSample;
        this.clock = clock;
    }

    public int getBitsPerSample()
    {
        return bitsPerSample;
    }

    public String getName()
    {
        return "jitter";
    }

    /** Diagnostics: how many samples have been produced. */
    public int getSampleCount()
    {
        return sampleCount;
    }

    /**
     * Diagnostics: how many samples ran into the iteration ceiling instead of
     * being terminated by a clock tick. A high count means the clock is coarse
     * or the work quantum is too small, and the samples are then dominated by
     * deterministic work rather than timing.
     */
    public int getIterationCapHits()
    {
        return capHits;
    }

    public int nextSample()
    {
        /*
         * Clock-tick race: count how much work completes before the millisecond
         * clock advances. The iteration count varies with interrupt arrival,
         * scheduler preemption and cache state, so the variation carries the
         * entropy.
         *
         * The sample is the RAW count's low byte, nothing else. Health tests and
         * the entropy credit are only meaningful on raw noise (SP 800-90B); an
         * earlier version XORed in an LCG seeded from the sample index, which
         * made a stuck clock look perfectly random (context.md s6 item 23).
         * Conditioning is the pool's SHA-256 job, after the health tests.
         */
        // A measurement that hits the cap was not ended by a clock tick: it is a
        // constant and carries no entropy, so it is never output (it used to be,
        // and was credited). Retry; if the clock never advances, fail.
        for (int attempt = 0; attempt < MAX_CAPPED_ATTEMPTS; attempt++)
        {
            long start = clock.currentTimeMillis();
            int iterations = 0;
            int spin = 0;
            while (iterations < ITERATION_CAP)
            {
                for (int i = 0; i < 16; i++)
                {
                    spin = spin * 1103515245 + 12345; // work quantum only; never output
                }
                iterations++;
                if (clock.currentTimeMillis() != start)
                {
                    break;
                }
            }
            sink ^= spin; // keep the work observable so it cannot be optimised away
            if (iterations < ITERATION_CAP)
            {
                sampleCount++;
                return iterations & 0xFF;
            }
            capHits++;
        }
        throw new RuntimeException("jitter: clock did not advance in "
            + MAX_CAPPED_ATTEMPTS + " x " + ITERATION_CAP + " iterations");
    }

    /**
     * Credit policy for the BlackBerry 9720 (context.md s5, raw capture
     * 2026-11-12): ~1.3 ms/sample, values clustered in ~10 levels, MCV 2.09
     * bits/sample (iid assumption) with lag-1 0.10 and lag-64 0.39 dependence
     * (periodic interrupt). Credit 1 bit per this many samples, i.e. 0.25
     * bit/sample, ~8x below the MCV figure: construct the source with
     * bitsPerSample = 1 and RetroRandom with targetBits = 256 * this.
     */
    public static final int SAMPLES_PER_CREDITED_BIT = 4;

    /** Consecutive capped measurements tolerated before the source reports failure. */
    public static final int MAX_CAPPED_ATTEMPTS = 64; // spans a 15.6 ms Windows tick on a fast JIT host

    /** Clock seam so a stuck or coarse clock can be tested. */
    public interface MillisClock
    {
        long currentTimeMillis();
    }

    private static final MillisClock SYSTEM_CLOCK = new MillisClock()
    {
        public long currentTimeMillis()
        {
            return System.currentTimeMillis();
        }
    };

    private final MillisClock clock;
    private int sink;
}
