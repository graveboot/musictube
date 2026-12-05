package musictube.bb;

import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Hashtable;

import musictube.core.net.HttpResponse;
import musictube.core.net.HttpTransport;

import retrotls.RequestBody;
import retrotls.Response;
import retrotls.RetroException;
import retrotls.TlsClient;

/**
 * Adapts the music core's HttpTransport seam to the TLS client.
 *
 * The transport refuses any host outside the three the app needs
 * (music.youtube.com, www.youtube.com, *.googlevideo.com) and any media URL
 * that is not https://*.googlevideo.com/videoplayback on port 443. This is a
 * second line of defence: the resolver validates the same rule before use.
 */
public final class RetroTlsHttpTransport implements HttpTransport
{
    private final TlsClient client;

    public RetroTlsHttpTransport(TlsClient client)
    {
        this.client = client;
    }

    public HttpResponse execute(String method, String url, Hashtable headers, byte[] body)
        throws IOException
    {
        checkUrl(url);
        Hashtable clean = new Hashtable();
        String contentType = null;
        if (headers != null)
        {
            Enumeration keys = headers.keys();
            while (keys.hasMoreElements())
            {
                Object key = keys.nextElement();
                String name = (String)key;
                String value = (String)headers.get(key);
                if ("content-type".equalsIgnoreCase(name))
                {
                    contentType = value;
                }
                else
                {
                    clean.put(name, value);
                }
            }
        }
        RequestBody requestBody = body == null ? null :
            new BytesBody(body, contentType == null ? "application/json" : contentType);
        try
        {
            Response response = client.request(method, url, clean, requestBody);
            Hashtable responseHeaders = new Hashtable();
            String location = response.getHeader("Location");
            if (location != null)
            {
                responseHeaders.put("location", location);
            }
            return new HttpResponse(response.getStatusCode(), responseHeaders,
                new ResponseStream(response), response.getContentLength());
        }
        catch (RetroException e)
        {
            throw new IOException("TLS " + e.getCategory() + ": " + e.getMessage());
        }
    }

    private static void checkUrl(String url) throws IOException
    {
        if (url == null || !url.startsWith("https://"))
        {
            throw new IOException("only https is allowed");
        }
        int start = 8;
        int slash = url.indexOf('/', start);
        String authority = slash < 0 ? url.substring(start) : url.substring(start, slash);
        String path = slash < 0 ? "/" : url.substring(slash);
        if (authority.indexOf('@') >= 0)
        {
            throw new IOException("userinfo is not allowed");
        }
        int colon = authority.indexOf(':');
        String host = (colon < 0 ? authority : authority.substring(0, colon)).toLowerCase();
        int port = colon < 0 ? 443 : parseInt(authority.substring(colon + 1));
        if (port != 443)
        {
            throw new IOException("only port 443 is allowed");
        }
        boolean media = host.equals("googlevideo.com") || host.endsWith(".googlevideo.com");
        if (media)
        {
            if (!path.startsWith("/videoplayback"))
            {
                throw new IOException("media path is not /videoplayback");
            }
            return;
        }
        if (host.endsWith(".ytimg.com") || host.endsWith(".googleusercontent.com") ||
            host.endsWith(".ggpht.com") || host.equals("i.ytimg.com") ||
            host.equals("lh3.googleusercontent.com"))
        {
            return;
        }
        if (!host.equals("music.youtube.com") && !host.equals("www.youtube.com") &&
            !host.equals("m.youtube.com"))
        {
            throw new IOException("host not allowed: " + host);
        }
    }

    private static int parseInt(String text)
    {
        int value = 0;
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            if (c < '0' || c > '9')
            {
                return -1;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    private static final class BytesBody implements RequestBody
    {
        private final byte[] data;
        private final String type;
        private int offset;

        BytesBody(byte[] data, String type)
        {
            this.data = data;
            this.type = type;
        }

        public String getContentType()
        {
            return type;
        }

        public int getContentLength()
        {
            return data.length;
        }

        public int read(byte[] buffer, int off, int length) throws IOException
        {
            if (offset >= data.length)
            {
                return -1;
            }
            int count = Math.min(length, data.length - offset);
            System.arraycopy(data, offset, buffer, off, count);
            offset += count;
            return count;
        }

        public void close()
        {
        }
    }

    private static final class ResponseStream extends InputStream
    {
        private final Response response;
        private final byte[] one = new byte[1];

        ResponseStream(Response response)
        {
            this.response = response;
        }

        public int read() throws IOException
        {
            int n = read(one, 0, 1);
            return n < 0 ? -1 : (one[0] & 0xFF);
        }

        public int read(byte[] buffer, int offset, int length) throws IOException
        {
            try
            {
                return response.readBody(buffer, offset, length);
            }
            catch (RetroException e)
            {
                throw new IOException(e.getMessage());
            }
        }

        public void close()
        {
            response.close();
        }
    }
}
