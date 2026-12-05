package retrotls;

/**
 * A response whose body is streamed, never buffered whole.
 *
 * CLDC-era devices have a few megabytes of heap at best, so the contract
 * forces incremental consumption: callers read from the body and close when
 * done, and the client releases the connection on close.
 */
public interface Response
{
    int getStatusCode();

    /** Header lookup, case-insensitive. Returns null when absent. */
    String getHeader(String name);

    /**
     * Read up to length bytes of the body.
     *
     * @return number of bytes read, or -1 at end of body
     */
    int readBody(byte[] buffer, int offset, int length) throws RetroException;

    /**
     * Bytes remaining according to Content-Length, or -1 when the length is not
     * known (chunked or connection-close framing).
     */
    int getContentLength();

    /** Releases the underlying connection. Idempotent. */
    void close();
}
