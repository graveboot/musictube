package retrotls;

import java.util.Hashtable;

/**
 * Minimal HTTPS client surface for the MVP.
 *
 * Deliberately narrow: GET and POST, no cookies, no compression, no HTTP/2, no
 * proxy support. Each addition widens the attack surface and the memory budget,
 * and must come with its own security review.
 *
 * Implementations must be usable from a single thread and must not retain
 * request bodies or credentials after a call returns.
 */
public interface TlsClient
{
    /**
     * Performs a GET and returns a response with a streaming body.
     *
     * Redirects are resolved according to TlsConfig policy; a redirect to plain
     * HTTP is rejected unless the caller opted into REDIRECT_ALLOW_DOWNGRADE.
     *
     * @param url absolute https URL, ASCII
     */
    Response get(String url) throws RetroException;

    /**
     * Performs a POST with a caller-supplied body stream.
     *
     * The body is streamed from the source rather than materialised, so large
     * uploads stay within the memory budget.
     */
    Response post(String url, RequestBody body) throws RetroException;

    /**
     * Performs a request with caller-supplied headers. Header names and values
     * are validated before any connection is opened. Framing headers
     * (Host, Content-Length, Transfer-Encoding, Connection, TE, Trailer,
     * Upgrade) cannot be overridden. Content-Type belongs to the body.
     *
     * @param headers case-insensitive names, or null
     */
    Response request(String method, String url, Hashtable headers, RequestBody body)
        throws RetroException;

    /** Releases pooled state. Safe to call more than once. */
    void shutdown();
}
