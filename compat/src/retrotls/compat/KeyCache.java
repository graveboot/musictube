package retrotls.compat;

import java.util.Hashtable;

/**
 * Parsed public keys by exact SubjectPublicKeyInfo DER, shared by the X.509
 * validator and BC's TLS certificate code.
 *
 * Why: a fresh EC key object rebuilds its scalar-multiplication tables on every
 * verification (P-384: 45 ms fresh vs 18 ms reused, host interpreter; ~2.5x on the
 * 9720). Issuer and server keys repeat across sites and reconnects.
 *
 * Safety: the lookup key is the complete SPKI encoding, so a different key can
 * never map to a cached entry; values are immutable parse results (BC key
 * parameters); memory only, bounded. Values are typed Object because compat sits
 * below the BC fork.
 */
public final class KeyCache
{
    private static final Hashtable KEYS = new Hashtable();
    private static final int MAX = 32;
    private static final int MAX_SPKI = 2048;

    private KeyCache()
    {
    }

    public static Object get(byte[] spki)
    {
        synchronized (KEYS)
        {
            return KEYS.get(key(spki));
        }
    }

    public static void put(byte[] spki, Object parsed)
    {
        if (spki.length > MAX_SPKI)
        {
            return; // real keys are < 1.2 KB (RSA-8192); don't let a peer park huge blobs
        }
        synchronized (KEYS)
        {
            if (KEYS.size() >= MAX)
            {
                KEYS.clear(); // ponytail: clear-all eviction; LRU if 32 distinct keys churn
            }
            KEYS.put(key(spki), parsed);
        }
    }

    public static void clear()
    {
        synchronized (KEYS)
        {
            KEYS.clear();
        }
    }

    private static String key(byte[] spki)
    {
        char[] k = new char[spki.length];
        for (int i = 0; i < spki.length; i++)
        {
            k[i] = (char)(spki[i] & 0xFF);
        }
        return new String(k);
    }
}
