package retrotls.crypto;

import org.bouncycastle.crypto.digests.SHA256Digest;

/**
 * Mixes raw samples from several sources into a fixed-size pool and keeps an
 * honest running estimate of how much min-entropy has actually been credited.
 *
 * Mixing is a SHA-256 construction over (state || sample || counter), so a
 * compromised or biased source cannot reduce the entropy already accumulated:
 * it would have to invert SHA-256 to do so.
 *
 * The pool does not pretend to estimate entropy by itself. It credits exactly
 * what each source declares, and refuses to produce a seed until the target is
 * met. Calibration of those declarations is a device measurement task, not a
 * runtime guess (see tools/entropy/analyze.py).
 */
public final class EntropyPool
{
    private static final int STATE_LEN = 32;

    private final byte[] state = new byte[STATE_LEN];
    private final HealthTest health;
    private final int targetBits;

    private long counter;
    private int creditedBits;

    public EntropyPool(int bitsPerSample, int targetBits)
    {
        this(new HealthTest(bitsPerSample), targetBits);
    }

    /**
     * Uses a caller-owned HealthTest, so testing is continuous across pools for
     * the life of a source (SP 800-90B 4.4). A per-pool test never accumulates
     * past one gather, which made the APT unreachable for short gathers.
     */
    public EntropyPool(HealthTest health, int targetBits)
    {
        this.health = health;
        this.targetBits = targetBits;
        // Distinct starting state; the counter makes every mix unique even for
        // an identical sample sequence.
        counter = 0x12345678L;
    }

    public HealthTest getHealthTest()
    {
        return health;
    }

    public int getCreditedBits()
    {
        return creditedBits;
    }

    public int getTargetBits()
    {
        return targetBits;
    }

    public boolean isReady()
    {
        return creditedBits >= targetBits;
    }

    /** Adds one sample from a source, enforcing health tests as it goes. */
    public void addSample(EntropySource source) throws EntropyException
    {
        addSample(source, health);
    }

    /** Adds one sample, health-tested by the given source's own continuous test. */
    public void addSample(EntropySource source, HealthTest health) throws EntropyException
    {
        int sample;
        try
        {
            sample = source.nextSample();
        }
        catch (RuntimeException e)
        {
            // A source that cannot measure is a failed source: permanent, like a
            // health-test failure, never a retryable condition.
            throw new EntropyException(EntropyException.HEALTH_TEST_FAILED,
                source.getName() + " failed: " + e.getMessage());
        }
        if (!health.addSample(sample))
        {
            throw new EntropyException(EntropyException.HEALTH_TEST_FAILED,
                source.getName() + ": " + health.getFailure());
        }
        mix(sample);
        creditedBits += source.getBitsPerSample();
    }

    /**
     * Adds entropy that is already trusted but not measured per sample, such as
     * a secret derived from a completed authenticated TLS handshake.
     *
     * This is the ONLY legitimate way network material enters the pool, and it
     * can never bootstrap the first connection because it requires a completed
     * handshake to exist in the first place.
     */
    public void addTrustedSecret(byte[] secret, int bits)
    {
        if (secret == null || secret.length == 0)
        {
            return;
        }
        for (int i = 0; i < secret.length; i++)
        {
            mix(secret[i] & 0xFF);
        }
        if (bits > 0)
        {
            creditedBits += bits;
        }
    }

    /**
     * Produces the current pool state as a DRBG seed.
     *
     * Deliberately does not reset the pool: continued gathering keeps improving
     * the state, and a later reseed benefits from it.
     */
    public void extractSeed(byte[] out) throws EntropyException
    {
        if (!isReady())
        {
            throw new EntropyException(EntropyException.INSUFFICIENT_ENTROPY,
                "only " + creditedBits + " of " + targetBits + " bits credited");
        }
        System.arraycopy(state, 0, out, 0, STATE_LEN);
    }

    private void mix(int sample)
    {
        byte[] counterBytes = new byte[8];
        long c = counter++;
        for (int i = 7; i >= 0; i--)
        {
            counterBytes[i] = (byte)(c & 0xFF);
            c >>>= 8;
        }

        SHA256Digest d = new SHA256Digest();
        d.update(state, 0, STATE_LEN);
        d.update((byte)sample);
        d.update(counterBytes, 0, counterBytes.length);
        d.doFinal(state, 0);
    }
}
