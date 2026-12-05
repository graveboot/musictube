package retrotls.crypto;

/**
 * The single entry point the TLS layer uses for randomness.
 *
 * Design contract:
 *   - No output is produced until the target entropy has been credited from
 *     health-tested raw samples (or a stored seed has been restored AND rotated).
 *   - If the target cannot be reached within the deadline, nextBytes() throws
 *     and the caller must NOT connect. There is no weak fallback.
 *   - Health-test failures are permanent for the life of the instance.
 *   - Every failure path leaves the DRBG uninstantiated: no partially seeded
 *     state can ever produce output.
 *   - Thread-safe: one instance is shared by every connection in the process
 *     (compat.SecureRandom has a single static source), so all state changes
 *     are synchronized. Unsynchronized use produced duplicate outputs.
 *   - Every reseed gathers the full target of FRESH entropy into a new pool.
 *
 * Typical use:
 *     RetroRandom rng = new RetroRandom(new EntropySource[]{ new JitterEntropySource() });
 *     rng.setSeedStore(store);          // optional, see SeedStore
 *     rng.nextBytes(random);            // throws if entropy is unavailable
 *     // after a restore, from a background thread:
 *     rng.reseedFromSources();          // mixes in fresh entropy without blocking TLS
 */
public final class RetroRandom
{
    /** Target true entropy for initial seeding: 256 bits. */
    public static final int DEFAULT_TARGET_BITS = 256;

    /** SP 800-90A recommended reseed interval for SHA-256. */
    public static final int DEFAULT_RESEED_INTERVAL = 10000;

    private static final int STORED_SEED_LEN = 48;
    private static final byte[] RESTORE_LABEL = "retrotls seed-file restore".getBytes();
    private static final byte[] SAVE_LABEL = "retrotls seed-file save".getBytes();
    private static final byte[] RESEED_LABEL = "retrotls reseed".getBytes();
    private static final byte[] SECRET_LABEL = "retrotls authenticated secret".getBytes();

    /** Serialises restore+rotate across instances sharing one store. */
    private static final Object STORE_LOCK = new Object();
    private static int instanceCounter;

    private final EntropySource[] sources;
    private final int targetBits;
    private final HmacDrbg drbg;
    private final long gatherDeadlineMillis;
    private final int instanceId;

    private SeedStore seedStore;
    private boolean restoredFromStore;
    private boolean reseedRequested;
    private boolean failedPermanently;
    private String failure;
    private int creditedBits;
    /** One continuous health test per source, for the life of this instance. */
    private final HealthTest[] health;
    private int nonceCounter;

    public RetroRandom(EntropySource[] sources)
    {
        this(sources, DEFAULT_TARGET_BITS, 30000L, DEFAULT_RESEED_INTERVAL);
    }

    /**
     * @param targetBits true entropy required before first use and per reseed
     * @param deadlineMillis how long to gather before failing closed
     * @param reseedInterval generate() calls allowed before a reseed is forced
     */
    public RetroRandom(EntropySource[] sources, int targetBits,
        long deadlineMillis, int reseedInterval)
    {
        if (sources == null || sources.length == 0)
        {
            throw new IllegalArgumentException("at least one entropy source is required");
        }
        this.sources = sources;
        this.targetBits = targetBits;
        this.drbg = new HmacDrbg(reseedInterval);
        this.gatherDeadlineMillis = deadlineMillis;
        this.health = new HealthTest[sources.length];
        for (int i = 0; i < sources.length; i++)
        {
            health[i] = new HealthTest(sources[i].getBitsPerSample());
        }
        synchronized (STORE_LOCK)
        {
            this.instanceId = ++instanceCounter;
        }
    }

    /** Optional persistence (see SeedStore). Must be set before first use. */
    public synchronized void setSeedStore(SeedStore store)
    {
        this.seedStore = store;
    }

    public synchronized boolean isSeeded()
    {
        return drbg.isInstantiated();
    }

    /** True when this instance was seeded from the store rather than by gathering. */
    public synchronized boolean isRestoredFromStore()
    {
        return restoredFromStore;
    }

    /** Bits credited by the most recent successful gather (0 if only restored). */
    public synchronized int getCreditedBits()
    {
        return creditedBits;
    }

    /** Continuous health test of the first source. */
    public synchronized HealthTest getHealthTest()
    {
        return health[0];
    }

    /**
     * Fills the buffer, instantiating or reseeding the DRBG as required.
     *
     * @throws EntropyException when insufficient entropy was collected, a
     *         health test failed, or a reseed is due and no fresh entropy is
     *         available. Callers must treat all of these as fatal to the
     *         connection attempt.
     */
    public synchronized void nextBytes(byte[] out) throws EntropyException
    {
        if (failedPermanently)
        {
            throw new EntropyException(EntropyException.HEALTH_TEST_FAILED,
                "entropy source failed earlier: " + failure);
        }
        try
        {
            if (!drbg.isInstantiated())
            {
                instantiate();
            }
            else if (reseedRequested || drbg.getReseedCounter() > drbg.getReseedInterval())
            {
                byte[] seed = gatherFreshSeed();
                try
                {
                    drbg.reseed(seed, RESEED_LABEL);
                }
                finally
                {
                    wipe(seed);
                }
                reseedRequested = false;
            }
            drbg.generate(out, 0, out.length, null, false);
        }
        catch (EntropyException e)
        {
            fail(e);
            throw e;
        }
    }

    /**
     * Gathers a full target of fresh entropy and reseeds. Intended for a
     * background thread after a restore (SeedStore): the gather runs WITHOUT
     * holding the lock, so concurrent nextBytes() callers are not blocked.
     * Sources must tolerate concurrent use (JitterEntropySource does: each
     * sample is a self-contained measurement).
     */
    public void reseedFromSources() throws EntropyException
    {
        byte[] seed;
        try
        {
            seed = gatherFreshSeed();
        }
        catch (EntropyException e)
        {
            synchronized (this)
            {
                // A health failure is permanent and destroys the state. A mere
                // timeout leaves the current (restored and rotated) state intact:
                // it is no weaker than before the attempt.
                if (e.getReason() == EntropyException.HEALTH_TEST_FAILED)
                {
                    fail(e);
                }
            }
            throw e;
        }
        synchronized (this)
        {
            if (failedPermanently)
            {
                wipe(seed);
                throw new EntropyException(EntropyException.HEALTH_TEST_FAILED,
                    "entropy source failed earlier: " + failure);
            }
            try
            {
                if (drbg.isInstantiated())
                {
                    drbg.reseed(seed, RESEED_LABEL);
                }
                else
                {
                    drbg.instantiate(seed, nonce(), null);
                }
                reseedRequested = false;
                if (seedStore != null)
                {
                    persistNextSeed(); // best effort; the in-memory state is already fresh
                }
            }
            catch (EntropyException e)
            {
                fail(e);
                throw e;
            }
            finally
            {
                wipe(seed);
            }
        }
    }

    /**
     * Mixes a secret from a completed authenticated handshake into the DRBG
     * state as additional input. It is never credited and never resets the
     * reseed counter, so it cannot stand in for fresh entropy (D7).
     */
    public synchronized void addAuthenticatedSecret(byte[] secret, int bits)
    {
        if (secret == null || secret.length == 0 || !drbg.isInstantiated() || failedPermanently)
        {
            return;
        }
        byte[] scratch = new byte[1];
        byte[] in = new byte[SECRET_LABEL.length + secret.length];
        System.arraycopy(SECRET_LABEL, 0, in, 0, SECRET_LABEL.length);
        System.arraycopy(secret, 0, in, SECRET_LABEL.length, secret.length);
        try
        {
            drbg.generate(scratch, 0, 1, in, false);
        }
        catch (EntropyException e)
        {
            // reseed due: the next nextBytes() handles it
        }
        finally
        {
            wipe(in);
            wipe(scratch);
        }
    }

    /** Requests a reseed (with a full fresh gather) before the next output. */
    public synchronized void requestReseed()
    {
        reseedRequested = true;
    }

    // ------------------------------------------------------------- internals

    private void instantiate() throws EntropyException
    {
        if (seedStore != null && restoreFromStore())
        {
            return;
        }
        byte[] seed = gatherFreshSeed();
        try
        {
            drbg.instantiate(seed, nonce(), null);
        }
        finally
        {
            wipe(seed);
        }
        reseedRequested = false;
        restoredFromStore = false;
        if (seedStore != null)
        {
            persistNextSeed(); // best effort: a failure only costs the next start a gather
        }
    }

    /**
     * Instantiates from the stored seed and replaces it BEFORE any output is
     * released, so a stored seed never drives two runs. Any failure leaves the
     * DRBG uninstantiated. Serialised across instances by STORE_LOCK, so two
     * instances can never load the same stored seed.
     */
    private boolean restoreFromStore()
    {
        synchronized (STORE_LOCK)
        {
            byte[] saved;
            try
            {
                saved = seedStore.load();
            }
            catch (RuntimeException e)
            {
                return false;
            }
            if (saved == null || saved.length != STORED_SEED_LEN)
            {
                return false;
            }
            try
            {
                drbg.instantiate(saved, nonce(), RESTORE_LABEL);
            }
            catch (EntropyException e)
            {
                drbg.uninstantiate();
                return false;
            }
            finally
            {
                wipe(saved);
            }
            if (!persistNextSeed())
            {
                drbg.uninstantiate(); // never use a seed that could not be rotated
                return false;
            }
            restoredFromStore = true;
            reseedRequested = false;
            creditedBits = 0;
            return true;
        }
    }

    /**
     * Saves DRBG output as the next seed. The DRBG state advances past it, so
     * the stored value reveals nothing about this run's outputs; it does
     * predict the next run's until that run reseeds - the accepted cost of a
     * seed file, mitigated by reseedFromSources() after every restore.
     */
    private boolean persistNextSeed()
    {
        byte[] next = new byte[STORED_SEED_LEN];
        boolean ok;
        try
        {
            drbg.generate(next, 0, next.length, SAVE_LABEL, false);
            synchronized (STORE_LOCK)
            {
                ok = seedStore.save(next);
            }
        }
        catch (EntropyException e)
        {
            ok = false;
        }
        catch (RuntimeException e)
        {
            ok = false;
        }
        wipe(next);
        return ok;
    }

    /**
     * Gathers targetBits of fresh, health-tested entropy into a NEW pool and
     * returns its 32-byte seed. Does not touch instance state except via the
     * result, so it is safe to call without holding the lock.
     */
    private byte[] gatherFreshSeed() throws EntropyException
    {
        EntropyPool pool = new EntropyPool(health[0], targetBits);
        long start = System.currentTimeMillis();
        int i = 0;
        while (!pool.isReady())
        {
            int k = i % sources.length;
            // Each source is tested by its own continuous HealthTest and credited
            // its own bitsPerSample (multi-source accounting stays consistent).
            HealthTest h = health[k];
            synchronized (h)
            {
                pool.addSample(sources[k], h); // throws on health failure
            }
            i++;
            if ((System.currentTimeMillis() - start) > gatherDeadlineMillis)
            {
                throw new EntropyException(EntropyException.INSUFFICIENT_ENTROPY,
                    "deadline reached with " + pool.getCreditedBits()
                    + " of " + targetBits + " bits");
            }
        }
        byte[] seed = new byte[32];
        pool.extractSeed(seed);
        synchronized (this)
        {
            creditedBits = pool.getCreditedBits();
        }
        return seed;
    }

    /** Health failures are permanent; any failure destroys the DRBG state. */
    private void fail(EntropyException e)
    {
        drbg.uninstantiate();
        if (e.getReason() == EntropyException.HEALTH_TEST_FAILED)
        {
            failedPermanently = true;
            failure = e.getMessage();
        }
    }

    private byte[] nonce()
    {
        // Clock, instance id and a per-instance counter. Adds no entropy; it only
        // guarantees distinct instantiation inputs.
        byte[] nonce = new byte[16];
        long t = System.currentTimeMillis();
        for (int j = 0; j < 8; j++)
        {
            nonce[j] = (byte)(t & 0xFF);
            t >>>= 8;
        }
        nonceCounter++;
        for (int j = 0; j < 4; j++)
        {
            nonce[8 + j] = (byte)((instanceId >>> (8 * j)) & 0xFF);
            nonce[12 + j] = (byte)((nonceCounter >>> (8 * j)) & 0xFF);
        }
        return nonce;
    }

    private static void wipe(byte[] b)
    {
        for (int i = 0; i < b.length; i++)
        {
            b[i] = 0;
        }
    }
}
