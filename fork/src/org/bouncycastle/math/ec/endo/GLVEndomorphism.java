package org.bouncycastle.math.ec.endo;

import retrotls.compat.BigInteger;

public interface GLVEndomorphism extends ECEndomorphism
{
    BigInteger[] decomposeScalar(BigInteger k);
}
