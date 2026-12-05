package retrotls.core;

import java.io.IOException;
import java.io.InputStream;

import retrotls.ContentDecoder;
import retrotls.Response;
import retrotls.RetroException;

/**
 * A gzip-encoded response decoded on the fly. The underlying HttpResponse still
 * does framing, the raw-size limit and keep-alive release; this adds a limit on
 * the DECODED size (compression bombs) and hides Content-Length, which no
 * longer describes the delivered bytes.
 */
final class GzipResponse implements Response
{
    private final HttpResponse raw;
    private final InputStream decoded;
    private final int maxDecoded;
    private int delivered;

    GzipResponse(final HttpResponse raw, ContentDecoder decoder, int maxDecoded) throws RetroException
    {
        this.raw = raw;
        this.maxDecoded = maxDecoded;
        InputStream rawStream = new InputStream()
        {
            private final byte[] one = new byte[1];

            public int read() throws IOException
            {
                int n = read(one, 0, 1);
                return n <= 0 ? -1 : (one[0] & 0xFF);
            }

            public int read(byte[] b, int off, int len) throws IOException
            {
                try
                {
                    return raw.readBody(b, off, len);
                }
                catch (RetroException e)
                {
                    throw new IOException("compressed body: " + e.getMessage());
                }
            }
        };
        try
        {
            this.decoded = decoder.gunzip(rawStream);
        }
        catch (IOException e)
        {
            raw.close();
            throw new RetroException(RetroException.PROTOCOL_ERROR, "bad gzip body: " + e.getMessage());
        }
    }

    public int getStatusCode()
    {
        return raw.getStatusCode();
    }

    public String getHeader(String name)
    {
        // These describe the compressed bytes, not what readBody delivers (review L-5).
        if (name != null && (name.equalsIgnoreCase("content-length") || name.equalsIgnoreCase("content-encoding")))
        {
            return null;
        }
        return raw.getHeader(name);
    }

    public int getContentLength()
    {
        return -1; // decoded length is unknown in advance
    }

    public int readBody(byte[] buffer, int offset, int length) throws RetroException
    {
        int n;
        try
        {
            n = decoded.read(buffer, offset, length);
        }
        catch (IOException e)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "gzip decode failed: " + e.getMessage());
        }
        if (n > 0)
        {
            delivered += n;
            if (delivered > maxDecoded)
            {
                close();
                throw new RetroException(RetroException.LIMIT_EXCEEDED,
                    "decoded body exceeded " + maxDecoded + " bytes");
            }
        }
        return n;
    }

    public void close()
    {
        raw.close(); // reused only if the compressed body was read to its exact end
    }
}
