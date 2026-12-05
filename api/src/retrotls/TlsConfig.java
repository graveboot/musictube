package retrotls;

/**
 * Immutable connection configuration.
 *
 * Every security-relevant decision is explicit here so that calling
 * applications cannot accidentally inherit a relaxed default:
 *   - trust anchors are supplied, never expanded implicitly
 *   - redirects to plain HTTP are refused unless the application opts in
 *   - response size and time are bounded
 *   - the clock is injectable
 *
 * Built with a small builder-lite pattern because CLDC 1.1 has no varargs.
 */
public final class TlsConfig
{
    /** Default redirect policy: follow same-scheme redirects only. */
    public static final int REDIRECT_SAME_SCHEME = 0;
    /** Follow no redirects at all. */
    public static final int REDIRECT_NONE = 1;
    /**
     * Reserved; NOT supported. The client is https-only, so build() rejects
     * this value rather than pretend to honour it.
     */
    public static final int REDIRECT_ALLOW_DOWNGRADE = 2;

    private final byte[][] trustAnchors;
    private final Clock clock;
    private final TransportFactory transportFactory;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final int maxResponseBodyBytes;
    private final int maxHeaderBytes;
    private final int redirectPolicy;
    private final int maxRedirects;
    private final Resolver resolver;
    private final ContentDecoder contentDecoder;

    private static byte[][] copy(byte[][] in)
    {
        if (in == null)
        {
            return null;
        }
        byte[][] out = new byte[in.length][];
        for (int i = 0; i < in.length; i++)
        {
            if (in[i] != null)
            {
                out[i] = new byte[in[i].length];
                System.arraycopy(in[i], 0, out[i], 0, in[i].length);
            }
        }
        return out;
    }

    private TlsConfig(Builder b)
    {
        this.trustAnchors = copy(b.trustAnchors); // immutable: later caller edits must not change trust
        this.clock = b.clock;
        this.transportFactory = b.transportFactory;
        this.connectTimeoutMs = b.connectTimeoutMs;
        this.readTimeoutMs = b.readTimeoutMs;
        this.maxResponseBodyBytes = b.maxResponseBodyBytes;
        this.maxHeaderBytes = b.maxHeaderBytes;
        this.redirectPolicy = b.redirectPolicy;
        this.maxRedirects = b.maxRedirects;
        this.resolver = b.resolver;
        this.contentDecoder = b.contentDecoder;
    }

    public byte[][] getTrustAnchors()
    {
        return copy(trustAnchors);
    }

    public Clock getClock()
    {
        return clock;
    }

    public TransportFactory getTransportFactory()
    {
        return transportFactory;
    }

    public int getConnectTimeoutMs()
    {
        return connectTimeoutMs;
    }

    public int getReadTimeoutMs()
    {
        return readTimeoutMs;
    }

    public int getMaxResponseBodyBytes()
    {
        return maxResponseBodyBytes;
    }

    public int getMaxHeaderBytes()
    {
        return maxHeaderBytes;
    }

    public int getRedirectPolicy()
    {
        return redirectPolicy;
    }

    /** Optional custom resolver (null = platform DNS). */
    public Resolver getResolver()
    {
        return resolver;
    }

    /** Optional gzip decoder (null = identity only, no Accept-Encoding sent). */
    public ContentDecoder getContentDecoder()
    {
        return contentDecoder;
    }

    public int getMaxRedirects()
    {
        return maxRedirects;
    }

    /** Creates a transport for one connection attempt. */
    public interface TransportFactory
    {
        Transport create() throws RetroException;
    }

    /**
     * Defaults are deliberately conservative: 10 s connect, 30 s read, 4 MiB
     * body cap, 16 KiB header cap, same-scheme redirects only.
     */
    public static final class Builder
    {
        private byte[][] trustAnchors;
        private Clock clock;
        private TransportFactory transportFactory;
        private int connectTimeoutMs = 10000;
        private int readTimeoutMs = 30000;
        private int maxResponseBodyBytes = 4 * 1024 * 1024;
        private int maxHeaderBytes = 16 * 1024;
        private int redirectPolicy = REDIRECT_SAME_SCHEME;
        private int maxRedirects = 5;
        private Resolver resolver;
        private ContentDecoder contentDecoder;

        /** REQUIRED. DER-encoded trust anchors; no anchors means no connections. */
        public Builder trustAnchors(byte[][] derEncodedAnchors)
        {
            this.trustAnchors = derEncodedAnchors;
            return this;
        }

        /** REQUIRED. Platform clock implementation. */
        public Builder clock(Clock clock)
        {
            this.clock = clock;
            return this;
        }

        /** REQUIRED. Platform transport implementation. */
        public Builder transportFactory(TransportFactory factory)
        {
            this.transportFactory = factory;
            return this;
        }

        public Builder connectTimeoutMs(int ms)
        {
            this.connectTimeoutMs = ms;
            return this;
        }

        public Builder readTimeoutMs(int ms)
        {
            this.readTimeoutMs = ms;
            return this;
        }

        public Builder maxResponseBodyBytes(int bytes)
        {
            this.maxResponseBodyBytes = bytes;
            return this;
        }

        public Builder maxHeaderBytes(int bytes)
        {
            this.maxHeaderBytes = bytes;
            return this;
        }

        public Builder redirectPolicy(int policy)
        {
            this.redirectPolicy = policy;
            return this;
        }

        /** Optional: custom DNS (plain DNS server or DoH); validation still uses the hostname. */
        public Builder resolver(Resolver r)
        {
            this.resolver = r;
            return this;
        }

        /** Optional: platform gzip decoder; enables Accept-Encoding: gzip. */
        public Builder contentDecoder(ContentDecoder d)
        {
            this.contentDecoder = d;
            return this;
        }

        public Builder maxRedirects(int n)
        {
            this.maxRedirects = n;
            return this;
        }

        /**
         * Validates that all mandatory collaborators are present. Fails closed:
         * a configuration without trust anchors cannot produce a client.
         */
        public TlsConfig build() throws RetroException
        {
            if (trustAnchors == null || trustAnchors.length == 0)
            {
                throw new RetroException(RetroException.CERT_UNTRUSTED,
                    "no trust anchors configured");
            }
            if (clock == null)
            {
                throw new RetroException(RetroException.CERT_TIME_INVALID,
                    "no clock configured");
            }
            if (transportFactory == null)
            {
                throw new RetroException(RetroException.CONNECT_FAILURE,
                    "no transport configured");
            }
            // The client is https-only, so a downgrade policy cannot be honoured;
            // refuse it rather than accept a setting that is silently ignored.
            if (redirectPolicy != REDIRECT_SAME_SCHEME && redirectPolicy != REDIRECT_NONE)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR,
                    "unsupported redirect policy " + redirectPolicy + " (only https is supported)");
            }
            return new TlsConfig(this);
        }
    }
}
