package retrotls.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.Hashtable;

import retrotls.Response;
import retrotls.RetroException;

/**
 * A streamed HTTP response with bounded memory use.
 *
 * Three framings are supported, because real servers use all of them:
 * Content-Length, chunked, and close-delimited. The body is never buffered
 * whole; every byte passes through the caller's buffer.
 */
final class HttpResponse implements Response
{
    static final int FRAMING_LENGTH = 0;
    static final int FRAMING_CHUNKED = 1;
    static final int FRAMING_EOF = 2;

    private final TlsEngine.Session session;
    private final InputStream body;
    private final int statusCode;
    private final Hashtable headers;
    private final int contentLength;
    private final int maxBodyBytes;

    private final int framing;
    private int remaining = -1;
    private int chunkRemaining;
    private boolean lastChunk;
    private boolean bodyDone;
    private boolean closed;
    private int delivered;

    /** Keep-alive: gets the session back if this response ends cleanly (see close()). */
    interface Releaser
    {
        void release(TlsEngine.Session session);
    }

    private Releaser releaser;
    private boolean reusable;
    private boolean failed;

    void setReuse(Releaser releaser, boolean reusable)
    {
        this.releaser = releaser;
        this.reusable = reusable && framing != FRAMING_EOF; // EOF framing consumes the connection
    }

    HttpResponse(TlsEngine.Session session, InputStream body, int statusCode,
        Hashtable headers, int framing, int contentLength, int maxBodyBytes)
    {
        this.session = session;
        this.body = body;
        this.statusCode = statusCode;
        this.headers = headers;
        this.framing = framing;
        this.contentLength = contentLength;
        this.maxBodyBytes = maxBodyBytes;
        if (framing == FRAMING_LENGTH && contentLength >= 0)
        {
            this.remaining = contentLength;
        }
    }

    public int getStatusCode()
    {
        return statusCode;
    }

    public String getHeader(String name)
    {
        if (name == null)
        {
            return null;
        }
        return (String)headers.get(name.toLowerCase());
    }

    public int getContentLength()
    {
        return contentLength;
    }

    public int readBody(byte[] buffer, int offset, int length) throws RetroException
    {
        if (closed || bodyDone)
        {
            return -1;
        }
        try
        {
            if (framing == FRAMING_LENGTH)
            {
                if (remaining == 0)
                {
                    bodyDone = true;
                    return -1;
                }
                int want = remaining > 0 && length > remaining ? remaining : length;
                int n = body.read(buffer, offset, want);
                if (n < 0)
                {
                    throw new RetroException(RetroException.PROTOCOL_ERROR,
                        "connection closed before Content-Length was satisfied");
                }
                if (remaining > 0)
                {
                    remaining -= n;
                }
                return account(n);
            }
            if (framing == FRAMING_CHUNKED)
            {
                return readChunked(buffer, offset, length);
            }
            int n = body.read(buffer, offset, length);
            if (n < 0)
            {
                bodyDone = true;
                return -1;
            }
            return account(n);
        }
        catch (IOException e)
        {
            failed = true;
            throw new RetroException(RetroException.PROTOCOL_ERROR, "response read failed", e);
        }
        catch (RetroException e)
        {
            failed = true;
            throw e;
        }
    }

    private int readChunked(byte[] buffer, int offset, int length) throws IOException, RetroException
    {
        if (chunkRemaining == 0)
        {
            if (lastChunk)
            {
                bodyDone = true;
                return -1;
            }
            String line = readLine();
            int semi = line.indexOf(';');
            if (semi >= 0)
            {
                line = line.substring(0, semi);
            }
            int size;
            try
            {
                size = Integer.parseInt(line.trim(), 16);
            }
            catch (NumberFormatException e)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "bad chunk size");
            }
            if (size < 0)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "bad chunk size");
            }
            chunkRemaining = size;
            if (size == 0)
            {
                // Consume optional trailers up to the terminating blank line.
                int trailers = 0;
                while (readLine().length() > 0)
                {
                    if (++trailers > 32)
                    {
                        throw new RetroException(RetroException.PROTOCOL_ERROR, "too many trailer lines");
                    }
                }
                lastChunk = true;
                bodyDone = true;
                return -1;
            }
        }

        int want = length > chunkRemaining ? chunkRemaining : length;
        int n = body.read(buffer, offset, want);
        if (n < 0)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "truncated chunk");
        }
        chunkRemaining -= n;
        if (chunkRemaining == 0)
        {
            if (readLine().length() != 0) // chunk data must be followed by exactly CRLF
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "chunk not terminated by CRLF");
            }
        }
        return account(n);
    }

    private int account(int n) throws RetroException
    {
        delivered += n;
        if (delivered > maxBodyBytes)
        {
            throw new RetroException(RetroException.LIMIT_EXCEEDED,
                "response body exceeded " + maxBodyBytes + " bytes");
        }
        return n;
    }

    /** Reads a CRLF-terminated line, bounding the size so a hostile peer cannot grow memory. */
    private String readLine() throws IOException, RetroException
    {
        StringBuffer sb = new StringBuffer();
        int b;
        while ((b = body.read()) >= 0)
        {
            if (b == '\n')
            {
                int len = sb.length();
                if (len == 0 || sb.charAt(len - 1) != '\r')
                {
                    // Bare LF: framing lines must end in CRLF, so no two parsers disagree.
                    throw new RetroException(RetroException.PROTOCOL_ERROR, "line not terminated by CRLF");
                }
                sb.setLength(len - 1);
                return sb.toString();
            }
            sb.append((char)b);
            if (sb.length() > 512)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "overlong protocol line");
            }
        }
        throw new RetroException(RetroException.PROTOCOL_ERROR, "unexpected end of stream");
    }

    public void close()
    {
        if (closed)
        {
            return;
        }
        closed = true;
        // Reuse only a connection whose response ended exactly at its framing
        // boundary with no error; anything else (unread body, error, EOF framing,
        // Connection: close) closes it, so no leftover bytes can leak into the
        // next response.
        boolean complete = bodyDone || (framing == FRAMING_LENGTH && remaining == 0);
        if (releaser != null && reusable && complete && !failed)
        {
            releaser.release(session);
        }
        else
        {
            session.close();
        }
    }
}
