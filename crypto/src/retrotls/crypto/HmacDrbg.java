package retrotls.crypto;

import org.bouncycastle.crypto.digests.SHA256Digest;

/**
 * HMAC_DRBG with SHA-256, per NIST SP 800-90A section 10.1.2.
 *
 * A deterministic random bit generator is the correct way to satisfy the large
 * random-byte demand of TLS from a small amount of real entropy: the device
 * needs roughly 256 bits of true randomness once, and this stretches it.
 *
 * Not thread-safe. One instance per client is expected; CLDC has no concurrency
 * primitives worth the footprint here.
 *
 * HMAC is the standard construction over a vetted SHA-256 implementation; this
 * class does not introduce new cryptography.
 */
public final class HmacDrbg
{
    /** Security strength of HMAC-SHA256 per SP 800-90A. */
    public static final int SECURITY_STRENGTH = 256;

    private static final int OUTLEN = 32;
    private static final int BLOCKLEN = 64;

    private final byte[] k = new byte[OUTLEN];
    private final byte[] v = new byte[OUTLEN];
    private final int reseedInterval;
    private int reseedCounter;
    private boolean instantiated;

    /**
     * @param reseedInterval maximum number of generate() calls before a reseed
     *        is required; 10000 is the SP 800-90A recommendation for SHA-256
     */
    public HmacDrbg(int reseedInterval)
    {
        if (reseedInterval < 1)
        {
            reseedInterval = 1;
        }
        this.reseedInterval = reseedInterval;
    }

    public boolean isInstantiated()
    {
        return instantiated;
    }

    /**
     * Instantiates the DRBG. entropy, nonce and personalization must together
     * carry at least 256 bits of min-entropy for full security strength.
     */
    public void instantiate(byte[] entropy, byte[] nonce, byte[] personalization)
        throws EntropyException
    {
        if (entropy == null || entropy.length < 16)
        {
            throw new EntropyException(EntropyException.INSUFFICIENT_ENTROPY,
                "DRBG instantiation entropy too short");
        }
        for (int i = 0; i < k.length; i++)
        {
            k[i] = 0x00;
        }
        for (int i = 0; i < v.length; i++)
        {
            v[i] = 0x01;
        }

        byte[] seed = concat(entropy, nonce, personalization);
        update(seed);
        reseedCounter = 1;
        instantiated = true;
    }

    /** Mixes fresh entropy into the state, per SP 800-90A 10.1.2.3. */
    public void reseed(byte[] entropy, byte[] additionalInput)
        throws EntropyException
    {
        if (!instantiated)
        {
            throw new EntropyException(EntropyException.NOT_SEEDED,
                "reseed before instantiate");
        }
        if (entropy == null || entropy.length < 16)
        {
            throw new EntropyException(EntropyException.INSUFFICIENT_ENTROPY,
                "reseed entropy too short");
        }
        update(concat(entropy, additionalInput, null));
        reseedCounter = 1;
    }

    /** Destroys the working state (SP 800-90A uninstantiate). Generate fails until re-instantiated. */
    public void uninstantiate()
    {
        for (int i = 0; i < OUTLEN; i++)
        {
            k[i] = 0;
            v[i] = 0;
        }
        reseedCounter = 0;
        instantiated = false;
    }

    public int getReseedCounter()
    {
        return reseedCounter;
    }

    public int getReseedInterval()
    {
        return reseedInterval;
    }

    /**
     * Fills the buffer per SP 800-90A 10.1.2.5.
     *
     * @param additionalInput may be null
     * @param predictionResistance when true, the caller asserts freshness; the
     *        caller is responsible for having reseeded first
     */
    public void generate(byte[] out, int offset, int length,
        byte[] additionalInput, boolean predictionResistance)
        throws EntropyException
    {
        if (!instantiated)
        {
            throw new EntropyException(EntropyException.NOT_SEEDED,
                "generate before instantiate");
        }
        if (reseedCounter > reseedInterval)
        {
            throw new EntropyException(EntropyException.RESEED_REQUIRED,
                "reseed interval exceeded");
        }
        if (additionalInput != null && additionalInput.length > 0)
        {
            update(additionalInput);
        }

        int produced = 0;
        while (produced < length)
        {
            hmac(k, v, 0, v.length, null, 0, 0, v, 0);
            int n = length - produced;
            if (n > OUTLEN)
            {
                n = OUTLEN;
            }
            System.arraycopy(v, 0, out, offset + produced, n);
            produced += n;
        }

        update(additionalInput);
        reseedCounter++;
    }

    /**
     * HMAC_DRBG_Update (SP 800-90A 10.1.2.2).
     *
     * K = HMAC(K, V || 0x00 || provided)
     * V = HMAC(K, V)
     * if provided: K = HMAC(K, V || 0x01 || provided); V = HMAC(K, V)
     */
    private void update(byte[] provided)
    {
        byte[] tmp = new byte[v.length + 1 + (provided == null ? 0 : provided.length)];
        System.arraycopy(v, 0, tmp, 0, v.length);
        tmp[v.length] = 0x00;
        if (provided != null && provided.length > 0)
        {
            System.arraycopy(provided, 0, tmp, v.length + 1, provided.length);
        }
        hmac(k, tmp, 0, tmp.length, null, 0, 0, k, 0);

        hmac(k, v, 0, v.length, null, 0, 0, v, 0);

        if (provided != null && provided.length > 0)
        {
            tmp = new byte[v.length + 1 + provided.length];
            System.arraycopy(v, 0, tmp, 0, v.length);
            tmp[v.length] = 0x01;
            System.arraycopy(provided, 0, tmp, v.length + 1, provided.length);
            hmac(k, tmp, 0, tmp.length, null, 0, 0, k, 0);

            hmac(k, v, 0, v.length, null, 0, 0, v, 0);
        }
    }

    /**
     * HMAC-SHA256 with a key of at most one block and up to two message
     * segments, writing into out at outOff.
     */
    private static void hmac(byte[] key, byte[] msg1, int off1, int len1,
        byte[] msg2, int off2, int len2, byte[] out, int outOff)
    {
        byte[] ipad = new byte[BLOCKLEN];
        byte[] opad = new byte[BLOCKLEN];
        for (int i = 0; i < BLOCKLEN; i++)
        {
            ipad[i] = 0x36;
            opad[i] = 0x5C;
        }
        for (int i = 0; i < key.length && i < BLOCKLEN; i++)
        {
            ipad[i] ^= key[i];
            opad[i] ^= key[i];
        }

        SHA256Digest d = new SHA256Digest();
        d.update(ipad, 0, BLOCKLEN);
        if (len1 > 0)
        {
            d.update(msg1, off1, len1);
        }
        if (len2 > 0)
        {
            d.update(msg2, off2, len2);
        }
        byte[] inner = new byte[OUTLEN];
        d.doFinal(inner, 0);

        d.reset();
        d.update(opad, 0, BLOCKLEN);
        d.update(inner, 0, OUTLEN);
        d.doFinal(out, outOff);
    }

    private static byte[] concat(byte[] a, byte[] b, byte[] c)
    {
        int la = a == null ? 0 : a.length;
        int lb = b == null ? 0 : b.length;
        int lc = c == null ? 0 : c.length;
        byte[] r = new byte[la + lb + lc];
        int p = 0;
        if (la > 0)
        {
            System.arraycopy(a, 0, r, p, la);
            p += la;
        }
        if (lb > 0)
        {
            System.arraycopy(b, 0, r, p, lb);
            p += lb;
        }
        if (lc > 0)
        {
            System.arraycopy(c, 0, r, p, lc);
        }
        return r;
    }
}
