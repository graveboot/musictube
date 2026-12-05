package retrotls.compat;

/**
 * SecureRandom for the fork, with a pluggable entropy source.
 *
 * Why this exists: Bouncy Castle's portable back-end takes a
 * java.security.SecureRandom, which CLDC does not have. Rather than emulate a
 * weak generator, this class forwards to whatever source the application
 * installs - in RetroTLS that is the audited HMAC_DRBG fed by the jitter pool.
 *
 * Fail-closed contract:
 *   - With no source installed, nextBytes() throws. It never invents output.
 *   - setSeed() accepts calls for API compatibility but ignores them, so no
 *     caller can weaken the generator by reseeding it with a timestamp.
 */
public class SecureRandom extends Random
{
    /** Implemented by the application's RNG (e.g. RetroRandom). */
    public interface Source
    {
        void nextBytes(byte[] bytes) throws IllegalStateException;
    }

    private static Source source;

    public SecureRandom()
    {
    }

    public SecureRandom(byte[] seed)
    {
        // Seed intentionally ignored; see class comment.
    }

    /** Installs the application RNG. Must be called before any TLS use. */
    public static void setSource(Source s)
    {
        source = s;
    }

    public static boolean isInstalled()
    {
        return source != null;
    }

    public void nextBytes(byte[] bytes)
    {
        if (source == null)
        {
            throw new IllegalStateException(
                "retrotls: no entropy source installed; refusing to generate randomness");
        }
        source.nextBytes(bytes);
    }

    /**
     * Every inherited nextInt/nextLong/nextBoolean/nextInt(n) funnels through
     * here. Without this override they would silently use the superclass's
     * time-seeded LCG and bypass the installed source entirely.
     */
    protected int next(int bits)
    {
        byte[] b = new byte[4];
        nextBytes(b);
        int v = ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
        return bits >= 32 ? v : v >>> (32 - bits);
    }

    public void setSeed(long seed)
    {
        // Intentionally ignored: a caller must not be able to weaken the RNG.
    }

    public void setSeed(byte[] seed)
    {
        // Intentionally ignored.
    }

    public byte[] generateSeed(int numBytes)
    {
        byte[] out = new byte[numBytes];
        nextBytes(out);
        return out;
    }
}
