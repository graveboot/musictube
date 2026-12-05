package retrotls;

import java.io.IOException;

/**
 * Byte-stream transport abstraction.
 *
 * This is the ONLY interface that a platform adapter must implement. It is
 * deliberately identical in shape to javax.microedition.io.StreamConnection so
 * that the CLDC/MIDP adapter is a thin wrapper, while the BlackBerry adapter can
 * add device-specific connection routing (for example ";deviceside=false" or
 * ";interface=wifi") without the core ever seeing those strings.
 *
 * CLDC 1.1 constraints: no generics, no enums, no varargs, no
 * try-with-resources. Implementations must be safe to call from one thread.
 */
public interface Transport
{
    /**
     * Connect to host:port using the platform's socket facility.
     *
     * @param host remote host name, already lower-cased ASCII
     * @param port remote port, normally 443
     * @param connectTimeoutMs hard limit for establishing TCP
     * @throws IOException if the platform refuses the connection or the
     *         application lacks socket permission
     */
    void connect(String host, int port, int connectTimeoutMs) throws IOException;

    /** Read at least one byte; returns -1 at end of stream. */
    int read(byte[] buffer, int offset, int length) throws IOException;

    /** Write the whole buffer. */
    void write(byte[] buffer, int offset, int length) throws IOException;

    void flush() throws IOException;

    /** Absolute read timeout applied to subsequent reads. */
    void setReadTimeout(int timeoutMs) throws IOException;

    /** Close the underlying connection; must be idempotent. */
    void close();
}
