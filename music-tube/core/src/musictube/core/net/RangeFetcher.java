package musictube.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Hashtable;

/** Downloads a googlevideo URL with Range requests, bounded memory, no seek tables. */
public final class RangeFetcher
{
    private static final int CHUNK = 512 * 1024;
    private static final int MAX_REDIRECTS = 5;

    public interface Progress
    {
        void progress(long written, long total);
    }

    private RangeFetcher()
    {
    }

    public static long fetch(String url, long total, OutputStream out,
        HttpTransport transport, String userAgent) throws IOException
    {
        return fetch(url, total, out, transport, userAgent, null);
    }

    /**
     * Writes exactly {@code total} bytes when the server honours Range, or the
     * whole body when it answers 200. Returns the number of bytes written.
     */
    public static long fetch(String url, long total, OutputStream out,
        HttpTransport transport, String userAgent, Progress progress) throws IOException
    {
        long offset = 0;
        int redirects = 0;
        byte[] buffer = new byte[8192];
        while (total <= 0 || offset < total)
        {
            long end = total > 0 ? min(offset + CHUNK - 1, total - 1) : -1;
            Hashtable headers = new Hashtable();
            headers.put("Accept-Encoding", "identity");
            headers.put("User-Agent", userAgent);
            if (end >= 0)
            {
                headers.put("Range", "bytes=" + offset + "-" + end);
            }

            HttpResponse response = transport.execute("GET", url, headers, null);
            try
            {
                int status = response.status();
                if (isRedirect(status))
                {
                    url = redirect(url, response.header("Location"));
                    redirects++;
                    if (redirects > MAX_REDIRECTS)
                    {
                        throw new IOException("too many media redirects");
                    }
                    continue;
                }
                if (status == 403 || status == 410)
                {
                    throw new ExpiredUrlException();
                }
                if (status != 200 && status != 206)
                {
                    throw new IOException("media HTTP " + status);
                }
                InputStream in = response.body();
                long got = 0;
                int read;
                while ((read = in.read(buffer)) > 0)
                {
                    out.write(buffer, 0, read);
                    got += read;
                    offset += read;
                    if (status == 200 && total > 0 && offset >= total)
                    {
                        break;
                    }
                    if (status == 206 && end >= 0 && offset > end)
                    {
                        break;
                    }
                }
                if (got == 0)
                {
                    throw new IOException("empty media response at " + offset);
                }
                if (progress != null)
                {
                    progress.progress(offset, total);
                }
                if (status == 200)
                {
                    // Server ignored Range: the whole body has been read.
                    return offset;
                }
            }
            finally
            {
                response.close();
            }
        }
        return offset;
    }

    /** One Range request; returns the bytes written. start must be 0 if the server ignores Range. */
    public static long fetchRange(String url, long start, long end, OutputStream out,
        HttpTransport transport, String userAgent) throws IOException
    {
        Hashtable headers = new Hashtable();
        headers.put("Accept-Encoding", "identity");
        headers.put("User-Agent", userAgent);
        if (end >= start)
        {
            headers.put("Range", "bytes=" + start + "-" + end);
        }
        int redirects = 0;
        while (true)
        {
            HttpResponse response = transport.execute("GET", url, headers, null);
            try
            {
                int status = response.status();
                if (isRedirect(status))
                {
                    url = redirect(url, response.header("Location"));
                    redirects++;
                    if (redirects > MAX_REDIRECTS)
                    {
                        throw new IOException("too many media redirects");
                    }
                    continue;
                }
                if (status == 403 || status == 410)
                {
                    throw new ExpiredUrlException();
                }
                if (status != 200 && status != 206)
                {
                    throw new IOException("media HTTP " + status);
                }
                if (status == 200 && start > 0)
                {
                    throw new IOException("server ignored Range at " + start);
                }
                long expected = end >= start ? end - start + 1 : -1;
                InputStream in = response.body();
                byte[] buffer = new byte[8192];
                long got = 0;
                int read;
                while ((read = in.read(buffer)) > 0)
                {
                    out.write(buffer, 0, read);
                    got += read;
                    if (expected >= 0 && got >= expected)
                    {
                        break;
                    }
                }
                return got;
            }
            finally
            {
                response.close();
            }
        }
    }

    private static long min(long a, long b)
    {
        return a < b ? a : b;
    }

    private static boolean isRedirect(int status)
    {
        return status == 301 || status == 302 || status == 303 ||
            status == 307 || status == 308;
    }

    private static String redirect(String base, String location) throws IOException
    {
        if (location == null || location.length() == 0)
        {
            throw new IOException("media redirect without Location");
        }
        if (location.startsWith("https://"))
        {
            return location;
        }
        if (location.startsWith("http://"))
        {
            throw new IOException("media redirect to plain HTTP refused");
        }
        if (location.startsWith("//"))
        {
            return "https:" + location;
        }
        int scheme = base.indexOf("://");
        int slash = base.indexOf('/', scheme + 3);
        String origin = slash < 0 ? base : base.substring(0, slash);
        if (location.charAt(0) == '/')
        {
            return origin + location;
        }
        int last = base.lastIndexOf('/');
        return base.substring(0, last + 1) + location;
    }
}
