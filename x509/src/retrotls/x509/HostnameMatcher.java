package retrotls.x509;

import org.bouncycastle.asn1.x509.GeneralName;

/**
 * Hostname matching per RFC 6125 / RFC 2818 practice, on CLDC-safe primitives.
 *
 * Rules enforced:
 *   - A dNSName SAN, when present, is authoritative; the CN is then ignored.
 *   - The CN is consulted only for legacy certificates with no SAN at all.
 *   - A wildcard is valid only as the entire leftmost label and matches exactly
 *     one label: *.example.com matches a.example.com, never example.com and
 *     never a.b.example.com.
 *   - Matching is case-insensitive and a trailing dot is ignored.
 *   - IPv4 literals match iPAddress SANs, never dNSName SANs.
 *
 * Known limitation: public-suffix checks (rejecting "*.com") are not performed;
 * no such certificate is issued by a public CA, and doing so needs a PSL copy
 * that a legacy device cannot reasonably carry.
 */
public final class HostnameMatcher
{
    private HostnameMatcher()
    {
    }

    public static boolean matches(X509Certificate cert, String host)
    {
        if (host == null)
        {
            return false;
        }
        String h = normalise(host);
        byte[] ip = parseIpv4(h);

        GeneralName[] sans = cert.getSubjectAlternativeNames();
        if (sans != null)
        {
            boolean sawDns = false;
            for (int i = 0; i < sans.length; i++)
            {
                GeneralName gn = sans[i];
                // An IP literal matches only iPAddress SANs (RFC 6125 6.2.1): a
                // dNSName pattern such as *.2.3.4 must never match 1.2.3.4.
                if (gn.getTagNo() == GeneralName.dNSName && ip == null)
                {
                    sawDns = true;
                    String name = normalise(gn.getName().toString());
                    if (dnsMatches(name, h))
                    {
                        return true;
                    }
                }
                else if (gn.getTagNo() == GeneralName.iPAddress && ip != null)
                {
                    byte[] sanIp = ipBytes(gn);
                    if (sanIp != null && TrustAnchorStore.bytesEqual(sanIp, ip))
                    {
                        return true;
                    }
                }
            }
            if (sawDns || ip != null)
            {
                // SANs were present and authoritative; do not fall back to CN.
                return false;
            }
            return false;
        }

        // Legacy path: no SAN extension at all. Never for IP literals.
        if (ip != null)
        {
            return false;
        }
        String cn = cert.getCommonName();
        return cn != null && dnsMatches(normalise(cn), h);
    }

    /** Exposed for tests. Inputs are normalised here so the rule is same in all paths. */
    public static boolean dnsMatches(String pattern, String host)
    {
        pattern = normalise(pattern);
        host = normalise(host);
        if (pattern.startsWith("*."))
        {
            String suffix = pattern.substring(1); // ".example.com"
            if (host.length() <= suffix.length() || !host.endsWith(suffix))
            {
                return false;
            }
            String label = host.substring(0, host.length() - suffix.length());
            return label.length() > 0 && label.indexOf('.') < 0;
        }
        return pattern.equals(host);
    }

    private static String normalise(String s)
    {
        String r = s.trim().toLowerCase();
        if (r.endsWith("."))
        {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }

    private static byte[] ipBytes(GeneralName gn)
    {
        try
        {
            byte[] raw = org.bouncycastle.asn1.ASN1OctetString.getInstance(gn.getName()).getOctets();
            return raw;
        }
        catch (Exception e)
        {
            return null;
        }
    }

    /** Minimal dotted-quad parser; returns null when the host is not an IPv4 literal. */
    public static byte[] parseIpv4(String host)
    {
        int[] parts = new int[4];
        int part = 0;
        int value = 0;
        int digits = 0;
        for (int i = 0; i < host.length(); i++)
        {
            char c = host.charAt(i);
            if (c == '.')
            {
                if (digits == 0 || part >= 3)
                {
                    return null;
                }
                parts[part++] = value;
                value = 0;
                digits = 0;
            }
            else if (c >= '0' && c <= '9')
            {
                value = value * 10 + (c - '0');
                digits++;
                if (value > 255 || digits > 3)
                {
                    return null;
                }
            }
            else
            {
                return null;
            }
        }
        if (digits == 0 || part != 3)
        {
            return null;
        }
        parts[3] = value;
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++)
        {
            out[i] = (byte)parts[i];
        }
        return out;
    }
}
