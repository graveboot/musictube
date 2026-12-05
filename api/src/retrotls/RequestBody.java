package retrotls;

import java.io.IOException;

/**
 * Streaming request body for POST.
 *
 * Kept as a pull interface with an explicit length so the HTTP layer can send
 * Content-Length rather than buffering to discover the size.
 */
public interface RequestBody
{
    String getContentType();

    /** Total number of bytes that will be written, or -1 if unknown. */
    int getContentLength();

    /** Read the next chunk; returns -1 when the body is complete. */
    int read(byte[] buffer, int offset, int length) throws IOException;

    void close() throws IOException;
}
