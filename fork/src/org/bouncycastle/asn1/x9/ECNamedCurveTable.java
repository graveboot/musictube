package org.bouncycastle.asn1.x9;

import java.util.Enumeration;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.crypto.ec.CustomNamedCurves;

/**
 * RetroTLS core override (whole-file patch, see tools/fork/prune.py).
 *
 * The upstream class chains through the X9.62, SEC, NIST, TeleTrusT, ANSSI,
 * GOST and GM curve tables, which drags every one of those curves into the
 * build. RetroTLS needs only the curves CustomNamedCurves keeps (P-256, P-384,
 * P-521, all with fast custom arithmetic), so every lookup delegates there.
 * Unknown names/OIDs return null exactly as upstream does for a miss.
 */
public class ECNamedCurveTable
{
    public static X9ECParameters getByName(String name)
    {
        return CustomNamedCurves.getByName(name);
    }

    public static X9ECParametersHolder getByNameLazy(String name)
    {
        return CustomNamedCurves.getByNameLazy(name);
    }

    public static ASN1ObjectIdentifier getOID(String name)
    {
        return CustomNamedCurves.getOID(name);
    }

    public static String getName(ASN1ObjectIdentifier oid)
    {
        return CustomNamedCurves.getName(oid);
    }

    public static X9ECParameters getByOID(ASN1ObjectIdentifier oid)
    {
        return CustomNamedCurves.getByOID(oid);
    }

    public static X9ECParametersHolder getByOIDLazy(ASN1ObjectIdentifier oid)
    {
        return CustomNamedCurves.getByOIDLazy(oid);
    }

    public static Enumeration getNames()
    {
        return CustomNamedCurves.getNames();
    }
}
