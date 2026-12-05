package retrotls.core;

import java.io.ByteArrayOutputStream;
import java.util.Hashtable;

import retrotls.Resolver;
import retrotls.Response;
import retrotls.RetroException;

/**
 * DNS-over-HTTPS (RFC 8484, GET with ?dns=) through a RetroTLS client, with a
 * TTL cache. The DoH client must itself not use this resolver (give it an IP
 * literal URL such as https://1.1.1.1/dns-query, or a client on platform DNS).
 *
 * Works with any DoH service: Cloudflare, AdGuard, Quad9, NextDNS, or a
 * Pi-hole behind a DoH proxy.
 */
public final class DohResolver implements Resolver
{
    private static final long MIN_TTL_MS = 30000L;
    private static final long MAX_TTL_MS = 3600000L;
    private static final int CACHE_MAX = 256;

    private final RetroTlsClientImpl client;
    private final String url;
    private final Hashtable cache = new Hashtable(); // host -> Object[]{ String ip, Long expiry }
    private int nextId;

    /** @param dohUrl e.g. "https://1.1.1.1/dns-query" */
    public DohResolver(RetroTlsClientImpl client, String dohUrl) throws RetroException
    {
        // The DoH server must be an IP literal: with a hostname, a client that uses
        // this resolver would recurse into it to find the resolver (review M-4).
        UrlParts u = UrlParts.parse(dohUrl);
        if (retrotls.x509.HostnameMatcher.parseIpv4(u.host) == null)
        {
            throw new RetroException(RetroException.DNS_FAILURE, "DoH URL must use an IPv4 literal host");
        }
        this.client = client;
        this.url = dohUrl;
        this.nextId = (int)(System.currentTimeMillis() & 0xFFFF);
    }

    /**
     * Opens the DoH connection in the background (TLS handshake to the resolver)
     * so the first real lookup does not pay it. Call at app start. Returns the
     * thread so callers may join it; failures are ignored (the next lookup retries).
     */
    public Thread prewarm()
    {
        Thread t = new Thread()
        {
            public void run()
            {
                try
                {
                    resolve("example.com");
                }
                catch (Throwable ignored)
                {
                }
            }
        };
        t.start();
        return t;
    }

    public String resolve(String host) throws RetroException
    {
        String key = host.toLowerCase();
        long now = System.currentTimeMillis();
        synchronized (cache)
        {
            Object[] hit = (Object[])cache.get(key);
            if (hit != null && ((Long)hit[1]).longValue() > now)
            {
                return (String)hit[0];
            }
        }
        // Over TLS the ID adds nothing (the channel is authenticated); a counter is enough.
        int id;
        synchronized (cache)
        {
            id = (nextId = (nextId + 1) & 0xFFFF);
        }
        Response r = client.get(url + "?dns=" + base64url(DnsMessage.query(host, id)));
        if (r.getStatusCode() != 200)
        {
            r.close();
            throw new RetroException(RetroException.DNS_FAILURE, "DoH HTTP " + r.getStatusCode());
        }
        DnsMessage.Answer a = DnsMessage.parse(read(r), id, host);
        if (a.ttlSeconds > 0) // TTL 0 means "do not cache" (review L-3)
        {
            long ttl = a.ttlSeconds * 1000L;
            ttl = ttl < MIN_TTL_MS ? MIN_TTL_MS : (ttl > MAX_TTL_MS ? MAX_TTL_MS : ttl);
            synchronized (cache)
            {
                if (cache.size() >= CACHE_MAX)
                {
                    cache.clear();
                }
                cache.put(key, new Object[] { a.addresses[0], new Long(now + ttl) });
            }
        }
        return a.addresses[0];
    }

    private static byte[] read(Response r) throws RetroException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[512];
        int n;
        try
        {
            while ((n = r.readBody(b, 0, b.length)) > 0)
            {
                out.write(b, 0, n);
                if (out.size() > DnsMessage.MAX_RESPONSE)
                {
                    throw new RetroException(RetroException.DNS_FAILURE, "DoH response too large");
                }
            }
        }
        finally
        {
            r.close(); // also on error: never leak the connection (review M-3)
        }
        return out.toByteArray();
    }

    private static final String B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    static String base64url(byte[] d)
    {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < d.length; i += 3)
        {
            int b = (d[i] & 0xFF) << 16;
            if (i + 1 < d.length) b |= (d[i + 1] & 0xFF) << 8;
            if (i + 2 < d.length) b |= d[i + 2] & 0xFF;
            sb.append(B64.charAt((b >> 18) & 63)).append(B64.charAt((b >> 12) & 63));
            if (i + 1 < d.length) sb.append(B64.charAt((b >> 6) & 63));
            if (i + 2 < d.length) sb.append(B64.charAt(b & 63));
        }
        return sb.toString();
    }
}
