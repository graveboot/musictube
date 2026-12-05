package retrotls.x509;

import java.util.Vector;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.KeyUsage;

/**
 * Builds and validates a certificate path from a server-supplied chain.
 *
 * This is the module Bouncy Castle cannot provide on CLDC: its PKIX validator
 * depends on java.security.cert, which does not exist there.
 *
 * Design points forced by real-world chains (feasibility report F5/F6):
 *   - The supplied chain is an unordered bag, not a sequence. Servers send
 *     multiple cross-signed variants of the same intermediate.
 *   - The path may terminate at a trust anchor the server never sent.
 *   - Every candidate issuer is tried. A failure on one branch must not abort
 *     the search, because another branch may be valid.
 *
 * Deliberately not implemented yet: revocation (CRL/OCSP), name constraints,
 * policy constraints. Documented gaps, not silent ones.
 */
public final class PathValidator
{
    /** Upper bound on path length; also bounds DFS cost. */
    public static final int MAX_DEPTH = 6;

    /**
     * Memo of signatures already verified: SHA-256(issuer SPKI || child DER).
     * A signature check is a pure function of those bytes, so a hit is exactly
     * as trustworthy as re-verifying. Only successes are cached; validity,
     * hostname, constraints and algorithm policy are still checked every time.
     * Intermediates are shared across many sites (e.g. Let's Encrypt), so this
     * removes most of the 0.6-2.5 s per-site validation cost on the device.
     */
    private static final java.util.Hashtable VERIFIED = new java.util.Hashtable();
    private static final int VERIFIED_MAX = 256;

    /**
     * Intermediate preloading (as Firefox does): edges intermediate->issuer whose
     * signatures were verified AT BUILD TIME against the bundled roots, shipped
     * with the trust bundle (same trust level as the roots themselves). A hit
     * needs the exact issuer key and exact certificate bytes, so it grants nothing
     * a fresh verification would not; validity, constraints, EKU and hostname are
     * still checked on every connection. Never evicted.
     */
    private static final java.util.Hashtable PRELOADED = new java.util.Hashtable();

    /** Loads preloaded edge keys (32-byte SHA-256 values from tools/x509/PreloadBuilder). */
    public static void preloadVerifiedEdges(byte[][] keys)
    {
        synchronized (PRELOADED)
        {
            for (int i = 0; i < keys.length; i++)
            {
                if (keys[i] != null && keys[i].length == 32)
                {
                    char[] k = new char[32];
                    for (int j = 0; j < 32; j++)
                    {
                        k[j] = (char)(keys[i][j] & 0xFF);
                    }
                    String s = new String(k);
                    PRELOADED.put(s, s);
                }
            }
        }
    }

    /** Clears the runtime signature memo (not the preload). For measurement and tests. */
    public static void clearVerifiedCache()
    {
        synchronized (VERIFIED)
        {
            VERIFIED.clear();
        }
    }

    public static int preloadedEdgeCount()
    {
        return PRELOADED.size();
    }

    /** The edge key as raw bytes (used by the build-time preload tool). */
    public static byte[] edgeKey(X509Certificate issuer, X509Certificate child) throws X509Exception
    {
        String k = cacheKey(issuer, child);
        byte[] b = new byte[32];
        for (int i = 0; i < 32; i++)
        {
            b[i] = (byte)k.charAt(i);
        }
        return b;
    }

    static String cacheKey(X509Certificate issuer, X509Certificate child) throws X509Exception
    {
        org.bouncycastle.crypto.digests.SHA256Digest d = new org.bouncycastle.crypto.digests.SHA256Digest();
        byte[] spki = issuer.getSubjectPublicKeyInfoEncoded();
        byte[] c = child.getEncoded();
        d.update(spki, 0, spki.length);
        d.update(c, 0, c.length);
        byte[] h = new byte[32];
        d.doFinal(h, 0);
        char[] k = new char[32];
        for (int i = 0; i < 32; i++)
        {
            k[i] = (char)(h[i] & 0xFF);
        }
        return new String(k);
    }

    /** Signature verifications allowed per validate() call (see Search.verifySignature). */
    public static final int MAX_VERIFICATIONS = 24;

    /** CA/B Forum and browser floor; 1024-bit RSA is factorable by well-funded attackers. */
    public static final int MIN_RSA_BITS = 2048;

    private static boolean weakRsa(X509Certificate c) throws X509Exception
    {
        org.bouncycastle.crypto.CipherParameters k = c.getPublicKey();
        return k instanceof org.bouncycastle.crypto.params.RSAKeyParameters
            && ((org.bouncycastle.crypto.params.RSAKeyParameters)k).getModulus().bitLength() < MIN_RSA_BITS;
    }

    private final TrustAnchorStore anchors;
    private final SignaturePolicy policy;
    private final TimeSource clock;
    private final boolean checkAnchorValidity;

    public PathValidator(TrustAnchorStore anchors, SignaturePolicy policy, TimeSource clock)
    {
        this(anchors, policy, clock, true);
    }

    public PathValidator(TrustAnchorStore anchors, SignaturePolicy policy, TimeSource clock,
        boolean checkAnchorValidity)
    {
        this.anchors = anchors;
        this.policy = policy;
        this.clock = clock;
        this.checkAnchorValidity = checkAnchorValidity;
    }

    /**
     * @param chainDer server-supplied certificates, leaf first
     * @param host hostname to match, or null to skip hostname checking
     */
    public ValidationResult validate(byte[][] chainDer, String host) throws X509Exception
    {
        if (chainDer == null || chainDer.length == 0)
        {
            return ValidationResult.fail(X509Exception.MALFORMED, "empty chain");
        }

        X509Certificate[] certs = new X509Certificate[chainDer.length];
        for (int i = 0; i < chainDer.length; i++)
        {
            certs[i] = X509Certificate.parse(chainDer[i]);
        }

        X509Certificate leaf = certs[0];
        long now = clock.currentTimeMillis();

        if (!leaf.isValidAt(now))
        {
            return ValidationResult.fail(
                now < leaf.getNotBefore() ? X509Exception.NOT_YET_VALID : X509Exception.EXPIRED,
                "leaf not valid at " + now);
        }
        try
        {
            leaf.checkExtensionsStrict(); // before hostname matching: a malformed SAN must not fall back to CN
        }
        catch (X509Exception e)
        {
            return ValidationResult.fail(e.getReason(), e.getMessage());
        }
        if (!leaf.allowsServerAuth())
        {
            return ValidationResult.fail(X509Exception.UNSUPPORTED_ALGORITHM,
                "leaf extendedKeyUsage does not permit TLS server authentication");
        }
        try
        {
            if (weakRsa(leaf))
            {
                return ValidationResult.fail(X509Exception.UNSUPPORTED_ALGORITHM,
                    "leaf RSA key below " + MIN_RSA_BITS + " bits");
            }
        }
        catch (X509Exception e)
        {
            return ValidationResult.fail(e.getReason(), e.getMessage());
        }
        if (host != null && !HostnameMatcher.matches(leaf, host))
        {
            return ValidationResult.fail(X509Exception.HOSTNAME_MISMATCH,
                "certificate does not cover " + host);
        }
        if (leaf.hasKeyUsage() && !leaf.hasKeyUsageBit(KeyUsage.digitalSignature)
            && !leaf.hasKeyUsageBit(KeyUsage.keyEncipherment))
        {
            return ValidationResult.fail(X509Exception.UNSUPPORTED_ALGORITHM,
                "leaf key usage unsuitable for TLS");
        }

        Search search = new Search(certs, now);
        X509Certificate[] path = search.run();
        if (path != null)
        {
            return ValidationResult.ok(path, true);
        }
        if (search.firstFailure != null)
        {
            return search.firstFailure;
        }
        return ValidationResult.fail(X509Exception.UNTRUSTED, "no path to a trust anchor");
    }

    private final class Search
    {
        private final X509Certificate[] certs;
        private final long now;
        private final Vector stack = new Vector();
        private X509Certificate[] found;
        private ValidationResult firstFailure;
        private int verifications;
        private boolean aborted;

        Search(X509Certificate[] certs, long now)
        {
            this.certs = certs;
            this.now = now;
        }

        X509Certificate[] run()
        {
            build(0, new boolean[certs.length], 0);
            return found;
        }

        private void recordFailure(int reason, String message)
        {
            if (firstFailure == null)
            {
                firstFailure = ValidationResult.fail(reason, message);
            }
        }

        private void build(int current, boolean[] used, int depth)
        {
            if (found != null || aborted)
            {
                return;
            }
            if (depth >= MAX_DEPTH) // depth 0 = leaf: at most MAX_DEPTH non-anchor certificates
            {
                recordFailure(X509Exception.PATH_TOO_LONG, "path too long");
                return;
            }

            X509Certificate cur = certs[current];
            stack.addElement(cur);

            // 1) Terminate at a configured anchor, if one issued this certificate.
            X509Certificate[] candidates = anchors.findBySubject(cur.getIssuerName());
            for (int i = 0; i < candidates.length; i++)
            {
                X509Certificate anchor = candidates[i];
                if (!verifySignature(cur, anchor))
                {
                    continue;
                }
                if (checkAnchorValidity && !anchor.isValidAt(now))
                {
                    recordFailure(X509Exception.EXPIRED, "anchor outside validity window");
                    continue;
                }
                if (!constraintsOk())
                {
                    continue;
                }
                stack.addElement(anchor);
                X509Certificate[] path = new X509Certificate[stack.size()];
                stack.copyInto(path);
                found = path;
                return;
            }

            // 2) Otherwise extend through the supplied intermediates.
            for (int i = 0; i < certs.length && found == null; i++)
            {
                if (used[i] || i == current)
                {
                    continue;
                }
                X509Certificate cand = certs[i];
                if (!cand.getSubjectName().equals(cur.getIssuerName()))
                {
                    continue;
                }
                if (!verifySignature(cur, cand))
                {
                    continue;
                }
                try
                {
                    cand.checkExtensionsStrict();
                }
                catch (X509Exception e)
                {
                    recordFailure(e.getReason(), e.getMessage());
                    continue;
                }
                if (!cand.allowsServerAuth())
                {
                    recordFailure(X509Exception.NOT_A_CA,
                        "issuer extendedKeyUsage excludes serverAuth: " + cand.getCommonName());
                    continue;
                }
                if (!cand.isCa())
                {
                    recordFailure(X509Exception.NOT_A_CA,
                        "issuer lacks CA basicConstraints: " + cand.getCommonName());
                    continue;
                }
                if (cand.hasKeyUsage() && !cand.hasKeyUsageBit(KeyUsage.keyCertSign))
                {
                    recordFailure(X509Exception.NOT_A_CA,
                        "issuer keyUsage lacks keyCertSign: " + cand.getCommonName());
                    continue;
                }
                if (!cand.isValidAt(now))
                {
                    recordFailure(
                        now < cand.getNotBefore() ? X509Exception.NOT_YET_VALID : X509Exception.EXPIRED,
                        "issuer outside validity window: " + cand.getCommonName());
                    continue;
                }
                used[i] = true;
                build(i, used, depth + 1);
                used[i] = false;
            }

            if (stack.size() > 0)
            {
                stack.removeElementAt(stack.size() - 1);
            }
        }

        /**
         * Verifies a child's signature against a candidate issuer.
         * Returns false for a wrong key so the search continues; policy
         * violations are recorded but do not stop the search either.
         */
        private boolean verifySignature(X509Certificate child, X509Certificate issuer)
        {
            // Budget: the DFS is unmemoised, so a hostile peer sending many
            // cross-signed certificates could otherwise force thousands of RSA
            // verifies (seconds each on the device). Real chains need < 10.
            if (++verifications > MAX_VERIFICATIONS)
            {
                recordFailure(X509Exception.PATH_TOO_LONG,
                    "signature verification budget (" + MAX_VERIFICATIONS + ") exhausted");
                found = null;
                aborted = true;
                return false;
            }
            try
            {
                if (!policy.isAllowed(child.getSignatureAlgorithm()))
                {
                    recordFailure(X509Exception.UNSUPPORTED_ALGORITHM,
                        "signature algorithm refused: " + child.getSignatureAlgorithm());
                    return false;
                }
                if (weakRsa(issuer))
                {
                    recordFailure(X509Exception.UNSUPPORTED_ALGORITHM,
                        "issuer RSA key below " + MIN_RSA_BITS + " bits");
                    return false;
                }
                // Invariant: a PRELOADED/VERIFIED hit skips only SignaturePolicy.verify,
                // which today enforces nothing beyond isAllowed (above). Any future
                // issuer-key rule (minimum RSA size, curve allowlist) must run before
                // this point, not inside verify, or hits would bypass it.
                String key = cacheKey(issuer, child);
                synchronized (PRELOADED)
                {
                    if (PRELOADED.containsKey(key))
                    {
                        return true;
                    }
                }
                synchronized (VERIFIED)
                {
                    if (VERIFIED.containsKey(key))
                    {
                        return true;
                    }
                }
                boolean ok = policy.verify(child.getTbsEncoded(), child.getSignature(),
                    issuer.getPublicKey(), child.getSignatureAlgorithmIdentifier());
                if (ok)
                {
                    synchronized (VERIFIED)
                    {
                        if (VERIFIED.size() >= VERIFIED_MAX)
                        {
                            VERIFIED.clear();
                        }
                        VERIFIED.put(key, key);
                    }
                }
                return ok;
            }
            catch (X509Exception e)
            {
                recordFailure(e.getReason(), e.getMessage());
                return false;
            }
        }

        /** Applies pathLenConstraint across the accumulated stack (leaf..current). */
        private boolean constraintsOk()
        {
            for (int i = 1; i < stack.size(); i++)
            {
                X509Certificate ca = (X509Certificate)stack.elementAt(i);
                int limit = ca.getPathLenConstraint();
                if (limit >= 0 && (i - 1) > limit)
                {
                    recordFailure(X509Exception.PATH_TOO_LONG,
                        "pathLenConstraint exceeded at " + ca.getCommonName());
                    return false;
                }
            }
            return true;
        }
    }
}
