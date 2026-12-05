package retrotls.core;

import org.bouncycastle.tls.crypto.TlsCrypto;

/**
 * Supplies the TLS crypto back-end.
 *
 * This indirection exists for one concrete reason: Bouncy Castle's portable
 * back-end is constructed with a java.security.SecureRandom, and CLDC has no
 * java.security package at all. Keeping the construction outside the core lets
 * the host build pass a SecureRandom adapter while the device build passes the
 * patched back-end that consumes RetroRandom directly.
 *
 * No class in retrotls.core may import java.security.
 */
public interface CryptoFactory
{
    TlsCrypto create();
}
