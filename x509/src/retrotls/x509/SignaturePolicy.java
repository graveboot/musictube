package retrotls.x509;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.pkcs.RSASSAPSSparams;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.crypto.CipherParameters;
import org.bouncycastle.crypto.Digest;
import org.bouncycastle.crypto.digests.SHA1Digest;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.digests.SHA384Digest;
import org.bouncycastle.crypto.digests.SHA512Digest;
import org.bouncycastle.crypto.engines.RSABlindedEngine;
import org.bouncycastle.crypto.signers.DSADigestSigner;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.PSSSigner;
import org.bouncycastle.crypto.signers.RSADigestSigner;

/**
 * Signature algorithm allowlist and verification.
 *
 * Policy, not capability: MD5 and SHA-1 verification remain implementable but
 * are refused by default. Legacy anchors still in trust stores are trusted by
 * their bytes, so refusing to *verify* their self-signature costs nothing,
 * while refusing to verify a SHA-1 *intermediate* closes a real attack.
 */
public final class SignaturePolicy
{
    private static final String SHA256_RSA = "1.2.840.113549.1.1.11";
    private static final String SHA384_RSA = "1.2.840.113549.1.1.12";
    private static final String SHA512_RSA = "1.2.840.113549.1.1.13";
    private static final String PSS = "1.2.840.113549.1.1.10";
    private static final String ECDSA_SHA256 = "1.2.840.10045.4.3.2";
    private static final String ECDSA_SHA384 = "1.2.840.10045.4.3.3";
    private static final String ECDSA_SHA512 = "1.2.840.10045.4.3.4";
    private static final String SHA1_RSA = "1.2.840.113549.1.1.5";
    private static final String ECDSA_SHA1 = "1.2.840.10045.4.1";
    private static final String MD5_RSA = "1.2.840.113549.1.1.4";

    private final boolean allowLegacySha1;

    public SignaturePolicy(boolean allowLegacySha1)
    {
        this.allowLegacySha1 = allowLegacySha1;
    }

    public boolean isAllowed(ASN1ObjectIdentifier oid)
    {
        String id = oid.getId();
        if (SHA256_RSA.equals(id) || SHA384_RSA.equals(id) || SHA512_RSA.equals(id)
            || PSS.equals(id)
            || ECDSA_SHA256.equals(id) || ECDSA_SHA384.equals(id) || ECDSA_SHA512.equals(id))
        {
            return true;
        }
        if (allowLegacySha1 && (SHA1_RSA.equals(id) || ECDSA_SHA1.equals(id)))
        {
            return true;
        }
        return false;
    }

    /**
     * Verifies a certificate signature.
     *
     * @param tbs the DER of the TBS certificate
     * @param signature the signature bits
     * @param issuerKey the issuer's public key
     * @param algorithm the signature AlgorithmIdentifier, needed for PSS params
     */
    public boolean verify(byte[] tbs, byte[] signature, CipherParameters issuerKey,
        AlgorithmIdentifier algorithm) throws X509Exception
    {
        String id = algorithm.getAlgorithm().getId();

        try
        {
            if (SHA256_RSA.equals(id))
            {
                return verifyRsa(tbs, signature, issuerKey, new SHA256Digest());
            }
            if (SHA384_RSA.equals(id))
            {
                return verifyRsa(tbs, signature, issuerKey, new SHA384Digest());
            }
            if (SHA512_RSA.equals(id))
            {
                return verifyRsa(tbs, signature, issuerKey, new SHA512Digest());
            }
            if (SHA1_RSA.equals(id))
            {
                if (!allowLegacySha1)
                {
                    throw new X509Exception(X509Exception.UNSUPPORTED_ALGORITHM,
                        "SHA-1 signature refused by policy");
                }
                return verifyRsa(tbs, signature, issuerKey, new SHA1Digest());
            }
            if (ECDSA_SHA256.equals(id))
            {
                return verifyEcdsa(tbs, signature, issuerKey, new SHA256Digest());
            }
            if (ECDSA_SHA384.equals(id))
            {
                return verifyEcdsa(tbs, signature, issuerKey, new SHA384Digest());
            }
            if (ECDSA_SHA512.equals(id))
            {
                return verifyEcdsa(tbs, signature, issuerKey, new SHA512Digest());
            }
            if (ECDSA_SHA1.equals(id))
            {
                if (!allowLegacySha1)
                {
                    throw new X509Exception(X509Exception.UNSUPPORTED_ALGORITHM,
                        "SHA-1 signature refused by policy");
                }
                return verifyEcdsa(tbs, signature, issuerKey, new SHA1Digest());
            }
            if (PSS.equals(id))
            {
                return verifyPss(tbs, signature, issuerKey, algorithm);
            }
            if (MD5_RSA.equals(id))
            {
                throw new X509Exception(X509Exception.UNSUPPORTED_ALGORITHM,
                    "MD5 signature refused");
            }
            throw new X509Exception(X509Exception.UNSUPPORTED_ALGORITHM,
                "unrecognised signature algorithm " + id);
        }
        catch (X509Exception e)
        {
            throw e;
        }
        catch (Exception e)
        {
            return false;
        }
    }

    private static boolean verifyRsa(byte[] tbs, byte[] sig, CipherParameters key, Digest digest)
    {
        RSADigestSigner v = new RSADigestSigner(digest);
        v.init(false, key);
        v.update(tbs, 0, tbs.length);
        return v.verifySignature(sig);
    }

    private static boolean verifyEcdsa(byte[] tbs, byte[] sig, CipherParameters key, Digest digest)
    {
        DSADigestSigner v = new DSADigestSigner(new ECDSASigner(), digest);
        v.init(false, key);
        v.update(tbs, 0, tbs.length);
        return v.verifySignature(sig);
    }

    private static boolean verifyPss(byte[] tbs, byte[] sig, CipherParameters key,
        AlgorithmIdentifier algorithm) throws Exception
    {
        // Default to SHA-256 with a salt the same size as the digest, which is
        // the common profile. Explicit parameter parsing beyond that is out of
        // scope for the MVP and is documented as a limitation.
        int saltLen = 32;
        Digest digest = new SHA256Digest();
        if (algorithm.getParameters() != null)
        {
            RSASSAPSSparams params = RSASSAPSSparams.getInstance(algorithm.getParameters());
            String hashOid = params.getHashAlgorithm().getAlgorithm().getId();
            if ("2.16.840.1.101.3.4.2.2".equals(hashOid)) // SHA-384
            {
                digest = new SHA384Digest();
                saltLen = 48;
            }
            else if ("2.16.840.1.101.3.4.2.3".equals(hashOid)) // SHA-512
            {
                digest = new SHA512Digest();
                saltLen = 64;
            }
            if (params.getSaltLength() != null)
            {
                saltLen = params.getSaltLength().intValue();
            }
        }
        PSSSigner v = new PSSSigner(new RSABlindedEngine(), digest, saltLen);
        v.init(false, key);
        v.update(tbs, 0, tbs.length);
        return v.verifySignature(sig);
    }
}
