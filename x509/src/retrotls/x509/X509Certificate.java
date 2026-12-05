package retrotls.x509;


import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.AuthorityKeyIdentifier;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Certificate;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectKeyIdentifier;
import org.bouncycastle.crypto.CipherParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.RSAKeyParameters;
import org.bouncycastle.crypto.util.PublicKeyFactory;

/**
 * A parsed X.509 certificate with the accessors the validator needs.
 *
 * Parsing is delegated to Bouncy Castle's ASN.1 layer, which is portable to
 * CLDC. Nothing here touches java.security.cert, which does not exist on CLDC
 * and is the reason Bouncy Castle's own PKIX validator cannot be reused.
 */
public final class X509Certificate
{
    private final Certificate cert;
    private final byte[] encoded;
    private final Extensions extensions;

    private X509Certificate(Certificate cert, byte[] encoded)
    {
        this.cert = cert;
        this.encoded = encoded;
        this.extensions = cert.getTBSCertificate().getExtensions();
    }

    /** Parses a DER-encoded certificate. */
    public static X509Certificate parse(byte[] der) throws X509Exception
    {
        if (der == null || der.length < 32)
        {
            throw new X509Exception(X509Exception.MALFORMED, "certificate too short");
        }
        try
        {
            return new X509Certificate(Certificate.getInstance(der), der);
        }
        catch (Exception e)
        {
            throw new X509Exception(X509Exception.MALFORMED, "not a DER certificate");
        }
    }

    public byte[] getEncoded()
    {
        return encoded;
    }

    public String getSubject()
    {
        return cert.getSubject().toString();
    }

    public String getIssuer()
    {
        return cert.getIssuer().toString();
    }

    public String getCommonName()
    {
        RDN[] rdn = cert.getSubject().getRDNs(BCStyle.CN);
        if (rdn.length == 0 || rdn[0].getFirst() == null)
        {
            return null;
        }
        return rdn[0].getFirst().getValue().toString();
    }

    public long getNotBefore()
    {
        return cert.getStartDate().getDate().getTime();
    }

    public long getNotAfter()
    {
        return cert.getEndDate().getDate().getTime();
    }

    public boolean isValidAt(long timeMillis)
    {
        return timeMillis >= getNotBefore() && timeMillis <= getNotAfter();
    }

    /** True when basicConstraints marks this as a CA. */
    public boolean isCa()
    {
        BasicConstraints bc = getBasicConstraints();
        return bc != null && bc.isCA();
    }

    /** pathLenConstraint, or -1 when absent or not a CA. */
    public int getPathLenConstraint()
    {
        BasicConstraints bc = getBasicConstraints();
        if (bc == null || !bc.isCA())
        {
            return -1;
        }
        // Type deliberately not named: it is java.math.BigInteger on stock BC and
        // retrotls.compat.BigInteger on the CLDC fork.
        return bc.getPathLenConstraint() == null ? -1 : bc.getPathLenConstraint().intValue();
    }

    private BasicConstraints getBasicConstraints()
    {
        if (extensions == null)
        {
            return null;
        }
        Extension e = extensions.getExtension(Extension.basicConstraints);
        if (e == null)
        {
            return null;
        }
        try
        {
            return BasicConstraints.getInstance(e.getParsedValue());
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    /** True when a keyUsage extension is present at all. */
    public boolean hasKeyUsage()
    {
        return extensions != null && extensions.getExtension(Extension.keyUsage) != null;
    }

    /** True when keyUsage is present and includes the given bit. */
    public boolean hasKeyUsageBit(int bit)
    {
        if (extensions == null)
        {
            return false;
        }
        Extension e = extensions.getExtension(Extension.keyUsage);
        if (e == null)
        {
            return false;
        }
        try
        {
            KeyUsage ku = KeyUsage.getInstance(e.getParsedValue());
            return ku.hasUsages(bit);
        }
        catch (Exception ex)
        {
            return false;
        }
    }

    public byte[] getSubjectKeyIdentifier()
    {
        if (extensions == null)
        {
            return null;
        }
        try
        {
            SubjectKeyIdentifier ski = SubjectKeyIdentifier.fromExtensions(extensions);
            return ski == null ? null : ski.getKeyIdentifier();
        }
        catch (Exception e)
        {
            return null;
        }
    }

    public byte[] getAuthorityKeyIdentifier()
    {
        if (extensions == null)
        {
            return null;
        }
        try
        {
            AuthorityKeyIdentifier aki = AuthorityKeyIdentifier.fromExtensions(extensions);
            return aki == null ? null : aki.getKeyIdentifier();
        }
        catch (Exception e)
        {
            return null;
        }
    }

    public GeneralName[] getSubjectAlternativeNames()
    {
        if (extensions == null)
        {
            return null;
        }
        Extension e = extensions.getExtension(Extension.subjectAlternativeName);
        if (e == null)
        {
            return null;
        }
        try
        {
            return GeneralNames.getInstance(e.getParsedValue()).getNames();
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    /**
     * Strict extension check for every non-anchor certificate in a path.
     *
     * Throws if:
     *   - a critical extension is not one this validator enforces (RFC 5280
     *     4.2). This also rejects name-constrained CAs (nameConstraints MUST be
     *     critical), which is the safe outcome until name constraints are
     *     implemented: accepting them would let a constrained sub-CA issue for
     *     any name;
     *   - an enforced extension is present but does not parse. Elsewhere a parse
     *     failure reads as "absent" (e.g. a malformed SAN would fall back to the
     *     CN), so that must never be reached for a certificate we rely on.
     */
    public void checkExtensionsStrict() throws X509Exception
    {
        if (extensions == null)
        {
            return;
        }
        // Constraint extensions this validator does not enforce are refused even
        // when (wrongly) non-critical: ignoring a name constraint would let a
        // constrained sub-CA issue for any name.
        for (int i = 0; i < UNENFORCED_CONSTRAINTS.length; i++)
        {
            if (extensions.getExtension(UNENFORCED_CONSTRAINTS[i]) != null)
            {
                throw new X509Exception(X509Exception.MALFORMED,
                    "unsupported constraint extension " + UNENFORCED_CONSTRAINTS[i].getId()
                    + " in " + getCommonName());
            }
        }
        ASN1ObjectIdentifier[] critical = extensions.getCriticalExtensionOIDs();
        for (int i = 0; i < critical.length; i++)
        {
            if (!ENFORCED.contains(critical[i].getId()))
            {
                throw new X509Exception(X509Exception.MALFORMED,
                    "unsupported critical extension " + critical[i].getId() + " in " + getCommonName());
            }
        }
        try
        {
            Extension e = extensions.getExtension(Extension.subjectAlternativeName);
            if (e != null)
            {
                GeneralNames.getInstance(e.getParsedValue()).getNames();
            }
            e = extensions.getExtension(Extension.basicConstraints);
            if (e != null)
            {
                BasicConstraints.getInstance(e.getParsedValue());
            }
            e = extensions.getExtension(Extension.keyUsage);
            if (e != null)
            {
                KeyUsage.getInstance(e.getParsedValue());
            }
            e = extensions.getExtension(Extension.extendedKeyUsage);
            if (e != null)
            {
                ExtendedKeyUsage.getInstance(e.getParsedValue());
            }
        }
        catch (Exception ex)
        {
            throw new X509Exception(X509Exception.MALFORMED,
                "unparsable extension in " + getCommonName());
        }
    }

    /**
     * Extended key usage permits TLS server authentication: absent (no EKU
     * restriction), or containing serverAuth or anyExtendedKeyUsage. Applied to
     * the leaf and to intermediates (EKU chaining, as browsers do).
     */
    public boolean allowsServerAuth()
    {
        if (extensions == null)
        {
            return true;
        }
        Extension e = extensions.getExtension(Extension.extendedKeyUsage);
        if (e == null)
        {
            return true;
        }
        try
        {
            ExtendedKeyUsage eku = ExtendedKeyUsage.getInstance(e.getParsedValue());
            return eku.hasKeyPurposeId(KeyPurposeId.id_kp_serverAuth)
                || eku.hasKeyPurposeId(KeyPurposeId.anyExtendedKeyUsage);
        }
        catch (Exception ex)
        {
            return false;
        }
    }

    private static final ASN1ObjectIdentifier[] UNENFORCED_CONSTRAINTS = {
        Extension.nameConstraints, Extension.policyConstraints,
        Extension.policyMappings, Extension.inhibitAnyPolicy
    };

    private static final java.util.Vector ENFORCED = new java.util.Vector();
    static
    {
        ENFORCED.addElement(Extension.basicConstraints.getId());
        ENFORCED.addElement(Extension.keyUsage.getId());
        ENFORCED.addElement(Extension.subjectAlternativeName.getId());
        ENFORCED.addElement(Extension.extendedKeyUsage.getId());
    }

    public boolean hasSubjectAlternativeName()
    {
        return getSubjectAlternativeNames() != null;
    }

    public CipherParameters getPublicKey() throws X509Exception
    {
        try
        {
            byte[] spki = getSubjectPublicKeyInfoEncoded(); // cache key: see retrotls.compat.KeyCache
            CipherParameters cached = (CipherParameters)retrotls.compat.KeyCache.get(spki);
            if (cached != null)
            {
                return cached;
            }
            CipherParameters parsed = PublicKeyFactory.createKey(cert.getSubjectPublicKeyInfo());
            retrotls.compat.KeyCache.put(spki, parsed);
            return parsed;
        }
        catch (Exception e)
        {
            String detail = e.getClass().getName();
            if (e.getMessage() != null)
            {
                detail = detail + ": " + e.getMessage();
            }
            throw new X509Exception(X509Exception.MALFORMED, "unparsable public key (" + detail + ")");
        }
    }

    public int getKeyBits()
    {
        try
        {
            CipherParameters p = getPublicKey();
            if (p instanceof RSAKeyParameters)
            {
                return ((RSAKeyParameters)p).getModulus().bitLength();
            }
            if (p instanceof ECPublicKeyParameters)
            {
                return ((ECPublicKeyParameters)p).getParameters().getCurve().getFieldSize();
            }
        }
        catch (X509Exception e)
        {
            // fall through
        }
        return -1;
    }

    public ASN1ObjectIdentifier getSignatureAlgorithm()
    {
        return cert.getSignatureAlgorithm().getAlgorithm();
    }

    public org.bouncycastle.asn1.x509.AlgorithmIdentifier getSignatureAlgorithmIdentifier()
    {
        return cert.getSignatureAlgorithm();
    }

    /** DER of the signed portion, used for signature verification. */
    public byte[] getTbsEncoded() throws X509Exception
    {
        try
        {
            return cert.getTBSCertificate().getEncoded("DER");
        }
        catch (Exception e)
        {
            throw new X509Exception(X509Exception.MALFORMED, "TBS re-encoding failed");
        }
    }

    public byte[] getSignature()
    {
        return cert.getSignature().getBytes();
    }

    /** Subject compared as DER bytes, for exact-match anchor lookup. */
    public byte[] getSubjectDnEncoded() throws X509Exception
    {
        try
        {
            return cert.getSubject().getEncoded("DER");
        }
        catch (Exception e)
        {
            throw new X509Exception(X509Exception.MALFORMED, "subject encoding failed");
        }
    }

    /** SubjectPublicKeyInfo as DER, for anchor matching. */
    public byte[] getSubjectPublicKeyInfoEncoded() throws X509Exception
    {
        try
        {
            return cert.getSubjectPublicKeyInfo().getEncoded("DER");
        }
        catch (Exception e)
        {
            throw new X509Exception(X509Exception.MALFORMED, "SPKI encoding failed");
        }
    }

    public X500Name getSubjectName()
    {
        return cert.getSubject();
    }

    public X500Name getIssuerName()
    {
        return cert.getIssuer();
    }
}
