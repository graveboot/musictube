package org.bouncycastle.math.field;

import retrotls.compat.BigInteger;

public interface FiniteField
{
    BigInteger getCharacteristic();

    int getDimension();
}
