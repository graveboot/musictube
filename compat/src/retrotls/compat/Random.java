package retrotls.compat;

/**
 * Non-cryptographic PRNG for the few places the fork uses java.util.Random
 * (curve helpers, test scaffolding).
 *
 * Deliberately NOT suitable for key material. SecureRandom is the type used for
 * anything security-relevant, and it refuses to operate until a real source is
 * installed.
 */
public class Random
{
    private long seed;

    public Random()
    {
        this(System.currentTimeMillis());
    }

    public Random(long seed)
    {
        setSeed(seed);
    }

    public void setSeed(long seed)
    {
        this.seed = (seed ^ 0x5DEECE66DL) & ((1L << 48) - 1);
    }

    protected int next(int bits)
    {
        seed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
        return (int)(seed >>> (48 - bits));
    }

    public int nextInt()
    {
        return next(32);
    }

    public int nextInt(int n)
    {
        if (n <= 0)
        {
            throw new IllegalArgumentException("n must be positive");
        }
        int bound = n;
        if ((bound & -bound) == bound)
        {
            return (int)((n * (long)next(31)) >> 31);
        }
        int bits;
        int val;
        do
        {
            bits = next(31);
            val = bits % bound;
        }
        while (bits - val + (bound - 1) < 0);
        return val;
    }

    public long nextLong()
    {
        return ((long)next(32) << 32) + next(32);
    }

    public boolean nextBoolean()
    {
        return next(1) != 0;
    }

    public void nextBytes(byte[] bytes)
    {
        int i = 0;
        while (i < bytes.length)
        {
            for (int rnd = nextInt(), n = Math.min(bytes.length - i, 4); n-- > 0; rnd >>= 8)
            {
                bytes[i++] = (byte)rnd;
            }
        }
    }
}
