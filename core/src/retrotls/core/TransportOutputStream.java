package retrotls.core;

import java.io.IOException;
import java.io.OutputStream;

import retrotls.Transport;

/** Adapts the platform Transport to the OutputStream the TLS engine needs. */
final class TransportOutputStream extends OutputStream
{
    private final Transport transport;

    TransportOutputStream(Transport transport)
    {
        this.transport = transport;
    }

    public void write(int b) throws IOException
    {
        byte[] one = new byte[] { (byte)b };
        transport.write(one, 0, 1);
    }

    public void write(byte[] b, int off, int len) throws IOException
    {
        transport.write(b, off, len);
    }

    public void flush() throws IOException
    {
        transport.flush();
    }

    public void close()
    {
    }
}
