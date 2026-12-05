package retrotls.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Hashtable;
import java.util.Vector;

import retrotls.RequestBody;
import retrotls.Response;
import retrotls.RetroException;
import retrotls.TlsClient;
import retrotls.TlsConfig;
import retrotls.x509.PathValidator;

/**
 * The MVP HTTP/1.1 client over RetroTLS.
 *
 * Scope is deliberately narrow: GET and POST, redirects limited by policy,
 * keep-alive pool per exact host:port (strict-framing responses only), no cookies, no compression.
 *
 * A plain-HTTP redirect is always refused. The configuration constant exists so
 * that a future plaintext transport can opt in explicitly; until such a
 * transport exists, downgrading is not merely discouraged, it is impossible.
 */
public final class RetroTlsClientImpl implements TlsClient
{
    private static final String USER_AGENT = "RetroTLS/0.1";

    private final TlsConfig config;
    private final TlsEngine engine;
    private volatile boolean shutdown;

    public RetroTlsClientImpl(TlsConfig config, CryptoFactory cryptoFactory,
        PathValidator validator, retrotls.x509.TimeSource clock)
    {
        this.config = config;
        this.engine = new TlsEngine(config.getTransportFactory(), cryptoFactory, validator, clock);
    }

    public Response get(String url) throws RetroException
    {
        return request("GET", url, null, null);
    }

    public Response post(String url, RequestBody body) throws RetroException
    {
        return request("POST", url, null, body);
    }

    public Response request(String method, String url, java.util.Hashtable headers, RequestBody body)
        throws RetroException
    {
        if (!"GET".equals(method) && !"POST".equals(method))
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "unsupported method");
        }
        if (body != null && body.getContentType() != null)
        {
            // Checked before any connection: CR/LF (or any control char) in an
            // app-supplied value would inject request headers.
            checkHeaderValue(body.getContentType());
        }
        java.util.Hashtable copy = validateHeaders(headers);
        return executeRequest(method, url, body, copy);
    }

    private volatile String lastTimings = "";

    private static final String[] FORBIDDEN_HEADERS = {
        "host", "content-length", "transfer-encoding", "connection", "te", "trailer",
        "upgrade", "proxy-connection", "content-type", "expect"
    };

    private static java.util.Hashtable validateHeaders(java.util.Hashtable headers)
        throws RetroException
    {
        java.util.Hashtable out = new java.util.Hashtable();
        if (headers == null)
        {
            return out;
        }
        for (java.util.Enumeration en = headers.keys(); en.hasMoreElements();)
        {
            Object key = en.nextElement();
            Object value = headers.get(key);
            if (!(key instanceof String) || !(value instanceof String))
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "invalid header");
            }
            String name = (String)key;
            String lower = asciiLower(name);
            for (int i = 0; i < FORBIDDEN_HEADERS.length; i++)
            {
                if (FORBIDDEN_HEADERS[i].equals(lower))
                {
                    throw new RetroException(RetroException.PROTOCOL_ERROR,
                        "refusing to override " + lower);
                }
            }
            checkHeaderName(name);
            checkHeaderValue((String)value);
            out.put(lower, value);
        }
        return out;
    }

    private static String asciiLower(String value)
    {
        StringBuffer out = new StringBuffer(value.length());
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            out.append(c >= 'A' && c <= 'Z' ? (char)(c + 32) : c);
        }
        return out.toString();
    }

    private static void checkHeaderName(String name) throws RetroException
    {
        if (name.length() == 0 || name.length() > 64)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "invalid header name length");
        }
        for (int i = 0; i < name.length(); i++)
        {
            char c = name.charAt(i);
            boolean token = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                (c >= '0' && c <= '9') || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!token)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "invalid header name");
            }
        }
    }

    private static void checkHeaderValue(String value) throws RetroException
    {
        if (value.length() > 4096)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "header value too long");
        }
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            if (c < 0x20 || c >= 0x7F)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR,
                    "invalid character in header value");
            }
        }
    }

    /** Diagnostics: phase timings of the most recent request (last redirect hop). */
    public String getLastTimings()
    {
        return lastTimings;
    }

    // ---------------------------------------------------------- keep-alive pool
    // Keyed by exact host:port, so a connection validated for one hostname is
    // never reused for another (even at the same IP).
    private static final long IDLE_MS = 20000L;
    private static final int MAX_PER_HOST = 4;
    private final java.util.Hashtable pool = new java.util.Hashtable(); // key -> Vector of Object[]{session, Long}

    private static final int MAX_POOLED_TOTAL = 16;

    /** Closes idle-expired entries for every host (caller holds the pool lock). Review M-1. */
    private int sweep(long now)
    {
        int total = 0;
        for (java.util.Enumeration en = pool.keys(); en.hasMoreElements();)
        {
            Object k = en.nextElement();
            Vector v = (Vector)pool.get(k);
            for (int i = v.size() - 1; i >= 0; i--)
            {
                Object[] e = (Object[])v.elementAt(i);
                if (now - ((Long)e[1]).longValue() >= IDLE_MS)
                {
                    ((TlsEngine.Session)e[0]).close();
                    v.removeElementAt(i);
                }
            }
            if (v.size() == 0)
            {
                pool.remove(k);
            }
            total += v.size();
        }
        return total;
    }

    private TlsEngine.Session acquire(String key)
    {
        synchronized (pool)
        {
            sweep(System.currentTimeMillis());
            Vector v = (Vector)pool.get(key);
            long now = System.currentTimeMillis();
            while (v != null && v.size() > 0)
            {
                Object[] e = (Object[])v.elementAt(v.size() - 1);
                v.removeElementAt(v.size() - 1);
                if (now - ((Long)e[1]).longValue() < IDLE_MS)
                {
                    return (TlsEngine.Session)e[0];
                }
                ((TlsEngine.Session)e[0]).close(); // idle too long: servers drop these
            }
            return null;
        }
    }

    private void release(String key, TlsEngine.Session s)
    {
        synchronized (pool)
        {
            if (shutdown)
            {
                s.close();
                return;
            }
            if (sweep(System.currentTimeMillis()) >= MAX_POOLED_TOTAL)
            {
                s.close();
                return;
            }
            Vector v = (Vector)pool.get(key);
            if (v == null)
            {
                v = new Vector();
                pool.put(key, v);
            }
            if (v.size() >= MAX_PER_HOST)
            {
                s.close();
                return;
            }
            v.addElement(new Object[] { s, new Long(System.currentTimeMillis()) });
        }
    }

    /** Closes idle keep-alive connections (cached TLS sessions are kept, so reconnects resume). */
    public void closeIdleConnections()
    {
        synchronized (pool)
        {
            for (java.util.Enumeration en = pool.elements(); en.hasMoreElements();)
            {
                Vector v = (Vector)en.nextElement();
                for (int i = 0; i < v.size(); i++)
                {
                    ((TlsEngine.Session)((Object[])v.elementAt(i))[0]).close();
                }
            }
            pool.clear();
        }
    }

    public void shutdown()
    {
        synchronized (pool)
        {
            for (java.util.Enumeration en = pool.elements(); en.hasMoreElements();)
            {
                Vector v = (Vector)en.nextElement();
                for (int i = 0; i < v.size(); i++)
                {
                    ((TlsEngine.Session)((Object[])v.elementAt(i))[0]).close();
                }
            }
            pool.clear();
        }
        shutdown = true;
    }

    private Response executeRequest(String method, String url, RequestBody body,
        java.util.Hashtable headers) throws RetroException
    {
        if (shutdown)
        {
            throw new RetroException(RetroException.CANCELLED, "client is shut down");
        }

        String current = url;
        int redirects = 0;

        while (true)
        {
            UrlParts target = UrlParts.parse(current);
            final String key = target.host.toLowerCase() + ":" + target.port;
            TlsEngine.Session session = acquire(key);
            boolean reused = session != null;
            if (!reused)
            {
                session = engine.connect(target.host, target.port, config);
            }
            HttpResponse response;
            try
            {
                long th = System.currentTimeMillis();
                try
                {
                    response = execute(session, method, target, body, headers);
                }
                catch (Exception stale)
                {
                    // A pooled connection the server already closed. Retry once on a
                    // fresh connection, but only a bodiless GET: a POST might have
                    // been processed, and its body stream is consumed anyway.
                    if (!reused || body != null || !"GET".equals(method))
                    {
                        if (stale instanceof RetroException)
                        {
                            throw (RetroException)stale;
                        }
                        if (stale instanceof IOException)
                        {
                            throw (IOException)stale;
                        }
                        throw (RuntimeException)stale;
                    }
                    session.close();
                    reused = false;
                    session = engine.connect(target.host, target.port, config);
                    th = System.currentTimeMillis();
                    response = execute(session, method, target, body, headers);
                }
                lastTimings = (reused ? "REUSED connection (no DNS/TCP/TLS)" : session.getTimings())
                    + ", request+response headers " + (System.currentTimeMillis() - th) + " ms";
                String conn = response.getHeader("connection");
                response.setReuse(new HttpResponse.Releaser()
                {
                    public void release(TlsEngine.Session s)
                    {
                        RetroTlsClientImpl.this.release(key, s);
                    }
                }, conn == null || conn.toLowerCase().indexOf("close") < 0);
            }
            catch (RetroException e)
            {
                session.close();
                throw e;
            }
            catch (IOException e)
            {
                session.close();
                throw new RetroException(RetroException.PROTOCOL_ERROR, "http exchange failed", e);
            }
            catch (RuntimeException e)
            {
                session.close();
                throw new RetroException(RetroException.PROTOCOL_ERROR, "http exchange failed: " + e);
            }

            int code = response.getStatusCode();
            if (!isRedirect(code) || config.getRedirectPolicy() == TlsConfig.REDIRECT_NONE)
            {
                return decode(response);
            }

            String location = response.getHeader("location");
            response.close();
            if (body != null)
            {
                // A request body is never replayed: the stream is consumed, and
                // re-sending it to whatever the server names (possibly another
                // origin) would leak it. 301/302/303 become GET without a body,
                // as browsers do; 307/308 require the body, so they are refused.
                if (code == 307 || code == 308)
                {
                    throw new RetroException(RetroException.HTTP_ERROR,
                        "refusing to replay a request body across a " + code + " redirect", null, code);
                }
                method = "GET";
                body = null;
            }
            if (location == null || location.length() == 0)
            {
                throw new RetroException(RetroException.HTTP_ERROR, "redirect without Location", null, code);
            }
            if (redirects >= config.getMaxRedirects())
            {
                throw new RetroException(RetroException.LIMIT_EXCEEDED, "too many redirects");
            }
            redirects++;

            String next = resolve(current, location);
            if (next.toLowerCase().startsWith("http://"))
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR,
                    "refusing redirect to plain HTTP");
            }
            current = next;
        }
    }

    private HttpResponse execute(TlsEngine.Session session, String method, UrlParts target,
        RequestBody body, java.util.Hashtable headers) throws RetroException, IOException
    {
        OutputStream out = session.getOutputStream();
        InputStream in = session.getInputStream();

        java.util.Hashtable effective = new java.util.Hashtable();
        effective.put("user-agent", USER_AGENT);
        effective.put("accept", "*/*");
        if (config.getContentDecoder() != null)
        {
            effective.put("accept-encoding", "gzip");
        }
        effective.put("connection", "keep-alive");
        for (java.util.Enumeration en = headers.keys(); en.hasMoreElements();)
        {
            String name = (String)en.nextElement();
            effective.put(name, headers.get(name));
        }

        StringBuffer req = new StringBuffer();
        req.append(method).append(' ').append(target.path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(target.host);
        if (target.port != 443)
        {
            req.append(':').append(target.port);
        }
        req.append("\r\n");
        for (java.util.Enumeration en = effective.keys(); en.hasMoreElements();)
        {
            String name = (String)en.nextElement();
            req.append(name).append(": ").append((String)effective.get(name)).append("\r\n");
        }

        if (body != null)
        {
            String type = body.getContentType();
            req.append("Content-Type: ").append(type == null ? "application/octet-stream" : type)
                .append("\r\n");
            int len = body.getContentLength();
            if (len >= 0)
            {
                req.append("Content-Length: ").append(len).append("\r\n");
            }
            else
            {
                req.append("Transfer-Encoding: chunked\r\n");
            }
        }
        req.append("\r\n");

        out.write(req.toString().getBytes("ISO-8859-1"));
        out.flush();

        if (body != null)
        {
            writeBody(out, body);
        }

        // Interim 1xx responses (100 Continue, 103 Early Hints) precede the final
        // response on the same connection. Treating one as final would leave the
        // real response to be read as the NEXT request's answer (review H-1).
        for (int interim = 0; ; interim++)
        {
            HttpResponse r = parseResponse(session, in, readHead(in, config.getMaxHeaderBytes()));
            int c = r.getStatusCode();
            if (c < 100 || c >= 200)
            {
                return r;
            }
            if (c == 101 || interim >= 5)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR,
                    c == 101 ? "unexpected protocol upgrade" : "too many interim responses");
            }
        }
    }

    private void writeBody(OutputStream out, RequestBody body) throws IOException
    {
        byte[] buf = new byte[4096];
        int n;
        if (body.getContentLength() >= 0)
        {
            // Exactly Content-Length bytes: extra bytes would be parsed by the server
            // as a second (smuggled) request; too few would hang it (review M-5).
            int left = body.getContentLength();
            while (left > 0 && (n = body.read(buf, 0, Math.min(buf.length, left))) > 0)
            {
                out.write(buf, 0, n);
                left -= n;
            }
            if (left != 0 || body.read(buf, 0, 1) > 0)
            {
                throw new IOException("request body does not match its declared Content-Length");
            }
        }
        else
        {
            while ((n = body.read(buf, 0, buf.length)) > 0)
            {
                out.write((Integer.toHexString(n) + "\r\n").getBytes("ISO-8859-1"));
                out.write(buf, 0, n);
                out.write("\r\n".getBytes("ISO-8859-1"));
            }
            out.write("0\r\n\r\n".getBytes("ISO-8859-1"));
        }
        out.flush();
    }

    /** Reads the status line and headers, bounded by maxHeaderBytes. */
    private String readHead(InputStream in, int maxHeaderBytes) throws IOException, RetroException
    {
        StringBuffer head = new StringBuffer();
        int b;
        int state = 0;
        while ((b = in.read()) >= 0)
        {
            head.append((char)b);
            if (head.length() > maxHeaderBytes)
            {
                throw new RetroException(RetroException.LIMIT_EXCEEDED,
                    "response headers exceeded " + maxHeaderBytes + " bytes");
            }
            // Track CR LF CR LF without buffering the body.
            if ((state == 0 || state == 2) && b == '\r')
            {
                state++;
            }
            else if ((state == 1 || state == 3) && b == '\n')
            {
                state++;
                if (state == 4)
                {
                    return head.toString();
                }
            }
            else
            {
                state = 0;
            }
        }
        throw new RetroException(RetroException.PROTOCOL_ERROR, "connection closed during response head");
    }

    private HttpResponse parseResponse(TlsEngine.Session session, InputStream in, String head)
        throws RetroException
    {
        int end = head.indexOf("\r\n");
        if (end < 0)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "missing status line");
        }
        String statusLine = head.substring(0, end);
        int sp1 = statusLine.indexOf(' ');
        if (sp1 < 0 || !statusLine.startsWith("HTTP/"))
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "bad status line");
        }
        int sp2 = statusLine.indexOf(' ', sp1 + 1);
        String codeStr = sp2 < 0
            ? statusLine.substring(sp1 + 1)
            : statusLine.substring(sp1 + 1, sp2);
        int code;
        try
        {
            code = Integer.parseInt(codeStr.trim());
        }
        catch (NumberFormatException e)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "bad status code");
        }
        if (code < 100 || code > 599 || codeStr.trim().length() != 3)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "bad status code");
        }

        Hashtable headers = new Hashtable();
        Vector lines = split(head.substring(end + 2), "\r\n");
        for (int i = 0; i < lines.size(); i++)
        {
            String line = (String)lines.elementAt(i);
            if (line.length() == 0)
            {
                continue;
            }
            // obs-fold (leading whitespace) and colon-less lines are rejected, not
            // skipped: a line one parser ignores and another honours is how
            // header-confusion attacks start (RFC 9112 5.2).
            for (int k = 0; k < line.length(); k++)
            {
                char c = line.charAt(k);
                if ((c < 0x20 && c != '\t') || c == 0x7F)
                {
                    throw new RetroException(RetroException.PROTOCOL_ERROR, "control character in header");
                }
            }
            char first = line.charAt(0);
            int colon = line.indexOf(':');
            if (first == ' ' || first == '\t' || colon <= 0)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "malformed header line");
            }
            String name = line.substring(0, colon).trim().toLowerCase();
            String value = line.substring(colon + 1).trim();
            String previous = (String)headers.get(name);
            if (previous == null)
            {
                headers.put(name, value);
            }
            else if ((name.equals("content-length") || name.equals("transfer-encoding"))
                && !previous.equals(value))
            {
                // Conflicting framing headers are a response-smuggling signal.
                throw new RetroException(RetroException.PROTOCOL_ERROR, "conflicting " + name + " headers");
            }
        }

        int contentLength = -1;
        String cl = (String)headers.get("content-length");
        if (cl != null)
        {
            String clv = cl.trim();
            for (int k = 0; k < clv.length(); k++)
            {
                if (clv.charAt(k) < '0' || clv.charAt(k) > '9')
                {
                    throw new RetroException(RetroException.PROTOCOL_ERROR, "bad Content-Length");
                }
            }
            try
            {
                contentLength = Integer.parseInt(clv);
            }
            catch (NumberFormatException e)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "bad Content-Length");
            }
            if (contentLength < 0)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "negative Content-Length");
            }
        }

        int framing;
        String te = (String)headers.get("transfer-encoding");
        if (te != null && cl != null)
        {
            // RFC 9112 lets TE win, but both together is the classic smuggling
            // shape; refuse rather than pick an interpretation.
            throw new RetroException(RetroException.PROTOCOL_ERROR,
                "both Transfer-Encoding and Content-Length present");
        }
        if (code == 204 || code == 304 || (code >= 100 && code < 200))
        {
            // These never have a body, whatever the framing headers say.
            framing = HttpResponse.FRAMING_LENGTH;
            contentLength = 0;
        }
        else if (te != null)
        {
            // Only plain "chunked" is decodable; anything else (gzip, chunked
            // listed twice, chunked not last) must not be guessed at.
            if (!te.trim().toLowerCase().equals("chunked"))
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR,
                    "unsupported Transfer-Encoding: " + te);
            }
            framing = HttpResponse.FRAMING_CHUNKED;
        }
        else if (contentLength >= 0)
        {
            framing = HttpResponse.FRAMING_LENGTH;
        }
        else
        {
            framing = HttpResponse.FRAMING_EOF;
        }

        return new HttpResponse(session, in, code, headers, framing, contentLength,
            config.getMaxResponseBodyBytes());
    }

    /** Applies Content-Encoding. Only gzip, and only when we asked for it, is accepted. */
    private Response decode(HttpResponse response) throws RetroException
    {
        String ce = response.getHeader("content-encoding");
        if (ce == null || ce.trim().toLowerCase().equals("identity"))
        {
            return response;
        }
        int code = response.getStatusCode();
        boolean noBody = code == 204 || code == 304 || (code >= 100 && code < 200)
            || response.getContentLength() == 0;
        if (ce.trim().toLowerCase().equals("gzip") && config.getContentDecoder() != null)
        {
            return noBody ? (Response)response
                : new GzipResponse(response, config.getContentDecoder(), config.getMaxResponseBodyBytes());
        }
        response.close();
        throw new RetroException(RetroException.PROTOCOL_ERROR, "unrequested Content-Encoding: " + ce);
    }

    private static boolean isRedirect(int code)
    {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    /** Resolves a Location value against the current absolute URL. */
    static String resolve(String current, String location)
    {
        String loc = location.trim();
        if (loc.toLowerCase().startsWith("https://") || loc.toLowerCase().startsWith("http://"))
        {
            return loc;
        }
        UrlParts base = UrlParts.parseUnchecked(current);
        if (base == null)
        {
            return loc;
        }
        if (loc.startsWith("//"))
        {
            return "https:" + loc;
        }
        String origin = "https://" + base.host + (base.port == 443 ? "" : ":" + base.port);
        if (loc.startsWith("/"))
        {
            return origin + loc;
        }
        String path = base.path;
        int cut = path.lastIndexOf('/');
        String dir = cut >= 0 ? path.substring(0, cut + 1) : "/";
        return origin + dir + loc;
    }

    private static Vector split(String s, String sep)
    {
        Vector out = new Vector();
        int pos = 0;
        int idx;
        while ((idx = s.indexOf(sep, pos)) >= 0)
        {
            out.addElement(s.substring(pos, idx));
            pos = idx + sep.length();
        }
        if (pos <= s.length())
        {
            out.addElement(s.substring(pos));
        }
        return out;
    }
}

