package retrotls.x509;

import java.util.Hashtable;
import java.util.Vector;

/**
 * The set of certificates the device explicitly trusts.
 *
 * Anchors are matched by subject name and public key, not by byte equality of
 * the whole certificate: re-encoding a root (for example stripping or adding
 * extensions) must not silently break every connection. Matching on subject +
 * key means an attacker cannot substitute a different key for a trusted name.
 *
 * Subjects are compared as exact DER bytes, through a hash index. That is the
 * WebPKI rule (CA/B Baseline Requirements 7.1.4.1: an issuer DN is byte-for-byte
 * identical to the issuing CA's subject DN) and it replaces linear scans with
 * X500Name.equals, which cost ~50 ms per lookup on the 9720.
 *
 * There is no API to add anchors implicitly. A trust store that grows itself is
 * not a trust store.
 */
public final class TrustAnchorStore
{
    /** One anchor with its match keys computed once. */
    private static final class Entry
    {
        final X509Certificate cert;
        final byte[] spki;

        Entry(X509Certificate cert, byte[] spki)
        {
            this.cert = cert;
            this.spki = spki;
        }
    }

    private final Vector anchors = new Vector();
    /** subject DER (as a String key) -> Vector of Entry */
    private final Hashtable bySubject = new Hashtable();

    /** Adds a DER-encoded anchor. Returns false if it was already present. */
    public boolean add(byte[] der) throws X509Exception
    {
        X509Certificate cert = X509Certificate.parse(der);
        String key = key(cert.getSubjectDnEncoded());
        byte[] spki = cert.getSubjectPublicKeyInfoEncoded();
        Vector same = (Vector)bySubject.get(key);
        if (same == null)
        {
            same = new Vector(1);
            bySubject.put(key, same);
        }
        for (int i = 0; i < same.size(); i++)
        {
            if (bytesEqual(spki, ((Entry)same.elementAt(i)).spki))
            {
                return false;
            }
        }
        same.addElement(new Entry(cert, spki));
        anchors.addElement(cert);
        return true;
    }

    public int size()
    {
        return anchors.size();
    }

    /** True when the certificate's subject and public key match a trusted anchor. */
    public boolean contains(X509Certificate cert)
    {
        try
        {
            Vector same = (Vector)bySubject.get(key(cert.getSubjectDnEncoded()));
            if (same == null)
            {
                return false;
            }
            byte[] spki = cert.getSubjectPublicKeyInfoEncoded();
            for (int i = 0; i < same.size(); i++)
            {
                if (bytesEqual(spki, ((Entry)same.elementAt(i)).spki))
                {
                    return true;
                }
            }
        }
        catch (X509Exception e)
        {
            return false;
        }
        return false;
    }

    /** All anchors whose subject DER equals the name's DER (several when a CA rotated keys). */
    public X509Certificate[] findBySubject(org.bouncycastle.asn1.x500.X500Name name)
    {
        Vector same = null;
        try
        {
            same = (Vector)bySubject.get(key(name.getEncoded("DER")));
        }
        catch (java.io.IOException e)
        {
            // unencodable name matches nothing
        }
        if (same == null)
        {
            return new X509Certificate[0];
        }
        X509Certificate[] out = new X509Certificate[same.size()];
        for (int i = 0; i < out.length; i++)
        {
            out[i] = ((Entry)same.elementAt(i)).cert;
        }
        return out;
    }

    public X509Certificate[] toArray()
    {
        X509Certificate[] out = new X509Certificate[anchors.size()];
        anchors.copyInto(out);
        return out;
    }

    /** Byte-exact map key: one char per byte (ISO-8859-1 style), no hashing collisions to reason about. */
    private static String key(byte[] der)
    {
        char[] c = new char[der.length];
        for (int i = 0; i < der.length; i++)
        {
            c[i] = (char)(der[i] & 0xFF);
        }
        return new String(c);
    }

    static boolean bytesEqual(byte[] a, byte[] b)
    {
        if (a == null || b == null || a.length != b.length)
        {
            return false;
        }
        for (int i = 0; i < a.length; i++)
        {
            if (a[i] != b[i])
            {
                return false;
            }
        }
        return true;
    }
}
