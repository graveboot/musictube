package retrotls.crypto;

/**
 * Persistent storage for a DRBG seed, so the ~10 s entropy gather is paid once
 * per install rather than once per app start (device: 10.7 s on the 9720).
 *
 * The store must be private to the application (RMS record store on MIDP).
 * RetroRandom guarantees a stored seed is consumed at most once: it is replaced
 * with fresh DRBG output before any output is released, and a store that cannot
 * be overwritten causes the restored seed to be discarded.
 */
public interface SeedStore
{
    /** @return the saved seed, or null if none */
    byte[] load();

    /** @return true only if the seed is durably written */
    boolean save(byte[] seed);
}
