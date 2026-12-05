package retrotls.crypto;

/**
 * NIST SP 800-90B health tests: the Repetition Count Test (4.4.1) and the
 * Adaptive Proportion Test (4.4.2).
 *
 * These exist because the dangerous failure is not "too little entropy" - it is
 * a source that silently gets stuck and returns a constant or slowly varying
 * value. Such a source looks fine to any functional test and is only caught by
 * continuous statistical monitoring.
 *
 * Parameters follow SP 800-90B with alpha = 2^-20:
 *   RCT cutoff  C = 1 + ceil(20 / H)
 *   APT window  W = 1024, cutoff from the binomial upper tail
 *
 * Once a test fails the instance is permanently unhealthy. There is no reset:
 * a device that fails a health test must obtain a fresh source, not retry the
 * broken one.
 */
public final class HealthTest
{
    /** Adaptive Proportion Test window, per SP 800-90B. */
    public static final int APT_WINDOW = 1024;

    /**
     * APT cutoffs for H = 1..8 bits per sample, W = 1024, alpha = 2^-20,
     * computed from the binomial distribution (see tools/entropy/reference_drbg.py).
     */
    private static final int[] APT_CUTOFFS = { 589, 325, 182, 105, 63, 39, 26, 18 };

    private final int bitsPerSample;
    private final int rctCutoff;
    private final int aptCutoff;

    private boolean healthy = true;
    private String failure;

    // RCT state
    private int lastSample = -1;
    private int runLength;

    // APT state: circular window of samples plus a histogram for O(1) updates
    private final byte[] window = new byte[APT_WINDOW];
    private final short[] counts = new short[256];
    private int windowPos;
    private int windowFilled;

    public HealthTest(int bitsPerSample)
    {
        if (bitsPerSample < 1)
        {
            bitsPerSample = 1;
        }
        if (bitsPerSample > 8)
        {
            bitsPerSample = 8;
        }
        this.bitsPerSample = bitsPerSample;
        this.rctCutoff = 1 + (20 + bitsPerSample - 1) / bitsPerSample; // ceil(20/H)
        this.aptCutoff = APT_CUTOFFS[bitsPerSample - 1];
    }

    public int getRctCutoff()
    {
        return rctCutoff;
    }

    public int getAptCutoff()
    {
        return aptCutoff;
    }

    public boolean isHealthy()
    {
        return healthy;
    }

    /** Human-readable reason, or null when healthy. Never contains sample data. */
    public String getFailure()
    {
        return failure;
    }

    /** Feeds one sample. Returns false once the test has failed. */
    public boolean addSample(int sample)
    {
        if (!healthy)
        {
            return false;
        }
        int v = sample & 0xFF;

        // --- Repetition Count Test ---
        if (v == lastSample)
        {
            runLength++;
            if (runLength >= rctCutoff)
            {
                return fail("RCT: " + runLength + " identical samples");
            }
        }
        else
        {
            lastSample = v;
            runLength = 1;
        }

        // --- Adaptive Proportion Test ---
        if (windowFilled == APT_WINDOW)
        {
            int old = window[windowPos] & 0xFF;
            counts[old]--;
        }
        else
        {
            windowFilled++;
        }
        window[windowPos] = (byte)v;
        windowPos = (windowPos + 1) % APT_WINDOW;

        counts[v]++;
        if ((counts[v] & 0xFFFF) >= aptCutoff)
        {
            return fail("APT: sample value appeared " + (counts[v] & 0xFFFF)
                + " times in " + windowFilled + " samples");
        }
        return true;
    }

    private boolean fail(String reason)
    {
        healthy = false;
        failure = reason;
        return false;
    }
}
