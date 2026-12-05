package retrotls.core;

import java.io.IOException;
import java.io.InputStream;

import retrotls.Transport;

/** Adapts the platform Transport to the InputStream the TLS engine needs. */
final class TransportInputStream extends InputStream
{
    private final Transport transport;
    /** Diagnostics: total ms blocked waiting for the network (vs CPU time). */
    long waitMs;

    TransportInputStream(Transport transport)
    {
        this.transport = transport;
    }

    public int read() throws IOException
    {
        byte[] one = new byte[1];
        long t = System.currentTimeMillis();
        int n = transport.read(one, 0, 1);
        waitMs += System.currentTimeMillis() - t;
        return n <= 0 ? -1 : (one[0] & 0xFF);
    }

    public int read(byte[] b, int off, int len) throws IOException
    {
        if (len == 0)
        {
            return 0;
        }
        long t = System.currentTimeMillis();
        int n = transport.read(b, off, len);
        waitMs += System.currentTimeMillis() - t;
        return n < 0 ? -1 : n;
    }

    public void close()
    {
        // The owning connection closes the transport; the TLS layer closing a
        // stream must not tear down a socket another layer still tracks.
    }
}
