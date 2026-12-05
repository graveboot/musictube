package retrotls.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;

import org.bouncycastle.tls.AlertDescription;
import org.bouncycastle.tls.CertificateRequest;
import org.bouncycastle.tls.CipherSuite;
import org.bouncycastle.tls.DefaultTlsClient;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.ServerName;
import org.bouncycastle.tls.TlsAuthentication;
import org.bouncycastle.tls.TlsClientProtocol;
import org.bouncycastle.tls.TlsCredentials;
import org.bouncycastle.tls.TlsFatalAlert;
import org.bouncycastle.tls.TlsServerCertificate;
import org.bouncycastle.tls.crypto.TlsCrypto;
import org.bouncycastle.tls.crypto.TlsCertificate;

import retrotls.RetroException;
import retrotls.Transport;
import retrotls.TlsConfig;
import retrotls.x509.PathValidator;
import retrotls.x509.TimeSource;
import retrotls.x509.ValidationResult;

/**
 * Establishes a TLS 1.2 connection over a platform Transport, validating the
 * server certificate with RetroTLS's own X.509 module.
 *
 * TLS 1.3 is excluded deliberately: it needs a different key schedule and is
 * out of MVP scope per the handover. Refusing to negotiate it is safer than
 * accidentally depending on unfinished behaviour.
 */
public final class TlsEngine
{
    private final TlsConfig.TransportFactory transportFactory;
    /** TLS 1.2 sessions this engine (and only this engine) validated; see ValidatingTlsClient. */
    private final java.util.Hashtable sessions = new java.util.Hashtable();
    private final CryptoFactory cryptoFactory;
    private final PathValidator validator;
    private final TimeSource clock;

    public TlsEngine(TlsConfig.TransportFactory transportFactory, CryptoFactory cryptoFactory,
        PathValidator validator, TimeSource clock)
    {
        this.transportFactory = transportFactory;
        this.cryptoFactory = cryptoFactory;
        this.validator = validator;
        this.clock = clock;
    }

    /** A connected, authenticated TLS session. */
    public static final class Session
    {
        private final Transport transport;
        private final TlsClientProtocol protocol;
        private final String host;
        private final String version;
        private final int cipherSuite;
        private final ValidationResult validation;
        /** Diagnostics: ms for DNS+TCP connect, whole TLS handshake, and the chain validation inside it. */
        long tcpMs, handshakeMs, validationMs;
        boolean resumed;
        String profile = "";

        public String getTimings()
        {
            return "tcp+dns " + tcpMs + " ms, tls handshake " + handshakeMs + " ms [" + profile + "]"
                + (resumed ? " (RESUMED session: no ECDHE, no chain validation)" : " (of which chain validation "
                + validationMs + " ms)");
        }

        Session(Transport transport, TlsClientProtocol protocol, String host,
            String version, int cipherSuite, ValidationResult validation)
        {
            this.transport = transport;
            this.protocol = protocol;
            this.host = host;
            this.version = version;
            this.cipherSuite = cipherSuite;
            this.validation = validation;
        }

        public InputStream getInputStream()
        {
            return protocol.getInputStream();
        }

        public OutputStream getOutputStream()
        {
            return protocol.getOutputStream();
        }

        public String getHost()
        {
            return host;
        }

        public String getProtocolVersion()
        {
            return version;
        }

        public int getCipherSuite()
        {
            return cipherSuite;
        }

        public ValidationResult getValidation()
        {
            return validation;
        }

        /** Closes TLS then the transport; safe to call more than once. */
        public void close()
        {
            try
            {
                protocol.close();
            }
            catch (Exception e)
            {
                // best effort
            }
            transport.close();
        }
    }

    /** Forgets every resumable session (call after changing trust anchors; review L-9). */
    public void clearSessionCache()
    {
        synchronized (sessions)
        {
            sessions.clear();
        }
    }

    public Session connect(String host, int port, TlsConfig config) throws RetroException
    {
        Transport transport = newTransport(config);
        long t0 = System.currentTimeMillis();
        // Custom resolver: dial the returned IP, but SNI and validation below keep
        // using `host`, so a bad DNS answer can only fail, never impersonate.
        String dial = host;
        if (config.getResolver() != null && retrotls.x509.HostnameMatcher.parseIpv4(host) == null)
        {
            try
            {
                dial = config.getResolver().resolve(host);
            }
            catch (RetroException e)
            {
                transport.close();
                throw e;
            }
            catch (RuntimeException e)
            {
                transport.close();
                throw new RetroException(RetroException.DNS_FAILURE, "resolver failed: " + e.getMessage());
            }
            if (retrotls.x509.HostnameMatcher.parseIpv4(dial) == null)
            {
                transport.close();
                throw new RetroException(RetroException.DNS_FAILURE, "resolver did not return an IPv4 address");
            }
        }
        try
        {
            transport.connect(dial, port, config.getConnectTimeoutMs());
            transport.setReadTimeout(config.getReadTimeoutMs());
        }
        catch (IOException e)
        {
            transport.close();
            throw new RetroException(RetroException.CONNECT_FAILURE,
                "tcp connect failed", e);
        }

        long t1 = System.currentTimeMillis();
        ValidatingTlsClient client;
        try
        {
            client = new ValidatingTlsClient(cryptoFactory.create(), host, validator, clock);
        }
        catch (RuntimeException e)
        {
            transport.close(); // e.g. entropy failure: do not leak the socket (review L-2)
            throw new RetroException(RetroException.ENTROPY_FAILURE, "crypto setup failed: " + e.getMessage());
        }
        client.sessionKey = host.toLowerCase() + ":" + port;
        client.SESSIONS = sessions;
        TransportInputStream tin = new TransportInputStream(transport);
        TlsClientProtocol protocol = new TlsClientProtocol(tin, new TransportOutputStream(transport));

        try
        {
            protocol.connect(client);
        }
        catch (TlsFatalAlert e)
        {
            transport.close();
            throw translate(e, client);
        }
        catch (IOException e)
        {
            transport.close();
            throw new RetroException(RetroException.PROTOCOL_ERROR,
                "tls handshake failed", e);
        }
        catch (RuntimeException e)
        {
            // Includes entropy failures surfaced through compat.SecureRandom and
            // any unexpected parser error: close the transport, fail closed.
            transport.close();
            throw new RetroException(RetroException.PROTOCOL_ERROR,
                "tls handshake aborted: " + e.getClass().getName() + ": " + e.getMessage());
        }

        String version = client.getNegotiatedVersion();
        int suite = client.getNegotiatedSuite();
        Session session = new Session(transport, protocol, host, version, suite, client.getValidation());
        session.tcpMs = t1 - t0;
        session.handshakeMs = System.currentTimeMillis() - t1;
        session.validationMs = client.validationMs;
        session.resumed = client.resumed;
        // Handshake profile: where the time went, network wait separated from CPU.
        session.profile = client.group + ", " + "suite 0x" + Integer.toHexString(client.negotiatedSuite)
            + "; hello +" + (client.tHello - t1) + " ms, cert +" + (client.tCert == 0 ? "n/a" : String.valueOf(client.tCert - t1))
            + " ms, done +" + session.handshakeMs + " ms; net-wait " + tin.waitMs + " ms, cpu ~"
            + (session.handshakeMs - tin.waitMs) + " ms";
        return session;
    }

    private Transport newTransport(TlsConfig config) throws RetroException
    {
        Transport t;
        try
        {
            t = config.getTransportFactory().create();
        }
        catch (RetroException e)
        {
            throw e;
        }
        if (t == null)
        {
            throw new RetroException(RetroException.CONNECT_FAILURE, "transport factory returned null");
        }
        return t;
    }

    private RetroException translate(TlsFatalAlert e, ValidatingTlsClient client)
    {
        short desc = e.getAlertDescription();
        ValidationResult v = client.getValidation();
        if (desc == AlertDescription.bad_certificate && v != null && !v.isValid())
        {
            return new RetroException(mapX509(v.getReason()), "certificate rejected", e);
        }
        if (desc == AlertDescription.handshake_failure)
        {
            return new RetroException(RetroException.UNSUPPORTED_CIPHER,
                "no acceptable cipher suite", e);
        }
        if (desc == AlertDescription.protocol_version)
        {
            return new RetroException(RetroException.UNSUPPORTED_PROTOCOL,
                "server does not accept TLS 1.2", e);
        }
        return new RetroException(RetroException.PROTOCOL_ERROR, "tls alert " + desc, e);
    }

    static int mapX509(int reason)
    {
        switch (reason)
        {
            case retrotls.x509.X509Exception.HOSTNAME_MISMATCH:
                return RetroException.HOSTNAME_MISMATCH;
            case retrotls.x509.X509Exception.EXPIRED:
            case retrotls.x509.X509Exception.NOT_YET_VALID:
                return RetroException.CERT_TIME_INVALID;
            case retrotls.x509.X509Exception.UNTRUSTED:
                return RetroException.CERT_UNTRUSTED;
            default:
                return RetroException.CERT_PATH_INVALID;
        }
    }

    /**
     * A TLS client whose only interesting behaviour is refusing to continue
     * when RetroTLS's validator rejects the chain.
     */
    static final class ValidatingTlsClient extends DefaultTlsClient
    {
        private final String host;
        private final PathValidator validator;
        private final TimeSource clock;
        private ValidationResult validation;
        long validationMs;
        private int negotiatedSuite;
        private String negotiatedVersion;

        ValidatingTlsClient(TlsCrypto crypto, String host, PathValidator validator, TimeSource clock)
        {
            super(crypto);
            this.host = host;
            this.validator = validator;
            this.clock = clock;
        }

        ValidationResult getValidation()
        {
            return validation;
        }

        int getNegotiatedSuite()
        {
            return negotiatedSuite;
        }

        String getNegotiatedVersion()
        {
            return negotiatedVersion;
        }

        /** BC records the negotiated group only for TLS 1.3; capture it from the TLS 1.2 ECDHE exchange. */
        public org.bouncycastle.tls.TlsKeyExchangeFactory getKeyExchangeFactory()
        {
            return new org.bouncycastle.tls.DefaultTlsKeyExchangeFactory()
            {
                public org.bouncycastle.tls.TlsKeyExchange createECDHEKeyExchangeClient(int keyExchange)
                {
                    return new org.bouncycastle.tls.TlsECDHEKeyExchange(keyExchange)
                    {
                        public void processServerKeyExchange(java.io.InputStream input) throws IOException
                        {
                            super.processServerKeyExchange(input);
                            group = org.bouncycastle.tls.NamedGroup.getName(ecConfig.getNamedGroup());
                        }
                    };
                }
            };
        }

        public ProtocolVersion[] getSupportedVersions()
        {
            return new ProtocolVersion[] { ProtocolVersion.TLSv12 };
        }

        public int[] getSupportedCipherSuites()
        {
            return new int[] {
                CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
                CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256,
                CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
                CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
                CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
                CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384
            };
        }

        /**
         * ECDHE-only suites need only EC groups. Order is by measured 9720 cost:
         * X25519 79 ms, P-256 259 ms, P-384 880 ms. BC's default also offers X448
         * and FFDHE 2048-4096, which would cost seconds here if a server chose one.
         * P-384 stays: it also governs which ECDSA certificate keys are accepted.
         */
        /**
         * signature_algorithms for ServerKeyExchange: SHA-2 only, matching the
         * certificate SignaturePolicy. BC's default also allows SHA-1/SHA-224
         * (RFC 9155 deprecates SHA-1 in TLS 1.2 signatures).
         */
        protected Vector getSupportedSignatureAlgorithms()
        {
            short[] hashes = { org.bouncycastle.tls.HashAlgorithm.sha256,
                org.bouncycastle.tls.HashAlgorithm.sha384, org.bouncycastle.tls.HashAlgorithm.sha512 };
            Vector v = new Vector();
            for (int i = 0; i < hashes.length; i++)
            {
                v.addElement(new org.bouncycastle.tls.SignatureAndHashAlgorithm(hashes[i],
                    org.bouncycastle.tls.SignatureAlgorithm.ecdsa));
            }
            v.addElement(org.bouncycastle.tls.SignatureAndHashAlgorithm.rsa_pss_rsae_sha256);
            v.addElement(org.bouncycastle.tls.SignatureAndHashAlgorithm.rsa_pss_rsae_sha384);
            v.addElement(org.bouncycastle.tls.SignatureAndHashAlgorithm.rsa_pss_rsae_sha512);
            for (int i = 0; i < hashes.length; i++)
            {
                v.addElement(new org.bouncycastle.tls.SignatureAndHashAlgorithm(hashes[i],
                    org.bouncycastle.tls.SignatureAlgorithm.rsa));
            }
            return v;
        }

        protected Vector getSupportedGroups(Vector namedGroupRoles)
        {
            Vector v = new Vector(3);
            v.addElement(org.bouncycastle.util.Integers.valueOf(org.bouncycastle.tls.NamedGroup.x25519));
            v.addElement(org.bouncycastle.util.Integers.valueOf(org.bouncycastle.tls.NamedGroup.secp256r1));
            v.addElement(org.bouncycastle.util.Integers.valueOf(org.bouncycastle.tls.NamedGroup.secp384r1));
            return v;
        }

        protected Vector getSNIServerNames()
        {
            // RFC 6066 s3: literal IP addresses are not permitted in server_name.
            if (retrotls.x509.HostnameMatcher.parseIpv4(host) != null)
            {
                return null;
            }
            // Manual ASCII encoding: CLDC need not support the "ASCII" charset
            // name, and a swallowed UnsupportedEncodingException would silently
            // drop SNI. UrlParts guarantees the host is LDH ASCII.
            byte[] name = new byte[host.length()];
            for (int i = 0; i < name.length; i++)
            {
                name[i] = (byte)host.charAt(i);
            }
            Vector v = new Vector();
            v.addElement(new ServerName((short)0, name));
            return v;
        }

        /*
         * TLS 1.2 session resumption (abbreviated handshake: no ECDHE, no
         * certificate, no chain validation). A session is cached only after a full
         * handshake whose chain passed OUR validation for this exact host:port, and
         * a resumed connection inherits that result. BC refuses to resume sessions
         * without the Extended Master Secret (allowLegacyResumption() stays false),
         * which closes the triple-handshake attack. Entries expire after an hour.
         */
        String sessionKey;
        boolean resumed;
        String group = "?";
        /**
         * Owned by ONE TlsEngine (= one client, one trust configuration). It must
         * never be shared: a session approved by one validator would otherwise be
         * resumed by a client with a different, stricter trust store and skip its
         * check entirely (caught by the empty-trust-store and untrusted-server
         * negative tests when this was briefly a static cache).
         */
        java.util.Hashtable SESSIONS;
        private static final long SESSION_LIFETIME_MS = 3600000L;
        private static final int SESSIONS_MAX = 64;

        public org.bouncycastle.tls.TlsSession getSessionToResume()
        {
            synchronized (SESSIONS)
            {
                Object[] e = (Object[])SESSIONS.get(sessionKey);
                if (e == null)
                {
                    return null;
                }
                if (System.currentTimeMillis() > ((Long)e[1]).longValue())
                {
                    SESSIONS.remove(sessionKey);
                    return null;
                }
                return (org.bouncycastle.tls.TlsSession)e[0];
            }
        }

        public void notifyHandshakeComplete() throws IOException
        {
            super.notifyHandshakeComplete();
            org.bouncycastle.tls.TlsContext ctx = context;
            resumed = ctx.getSecurityParametersConnection().isResumedSession();
            int g = ctx.getSecurityParametersConnection().getNegotiatedGroup();
            if (g >= 0)
            {
                group = org.bouncycastle.tls.NamedGroup.getName(g);
            }
            else if (resumed)
            {
                group = "resumed";
            }
            synchronized (SESSIONS)
            {
                if (resumed)
                {
                    Object[] e = (Object[])SESSIONS.get(sessionKey);
                    if (e == null)
                    {
                        throw new TlsFatalAlert(AlertDescription.internal_error); // resumed without our record
                    }
                    validation = (ValidationResult)e[2]; // validated on the original full handshake
                    return;
                }
                org.bouncycastle.tls.TlsSession sess = ctx.getResumableSession();
                if (sess != null && validation != null && validation.isValid()
                    && ctx.getSecurityParametersConnection().isExtendedMasterSecret())
                {
                    if (SESSIONS.size() >= SESSIONS_MAX)
                    {
                        SESSIONS.clear();
                    }
                    SESSIONS.put(sessionKey, new Object[] { sess,
                        new Long(System.currentTimeMillis() + SESSION_LIFETIME_MS), validation });
                }
            }
        }

        public void notifySelectedCipherSuite(int cipherSuite)
        {
            this.negotiatedSuite = cipherSuite;
            super.notifySelectedCipherSuite(cipherSuite);
        }

        long tHello, tCert;

        public void notifyServerVersion(ProtocolVersion version) throws IOException
        {
            tHello = System.currentTimeMillis();
            this.negotiatedVersion = String.valueOf(version);
            super.notifyServerVersion(version);
        }

        public TlsAuthentication getAuthentication()
        {
            return new TlsAuthentication()
            {
                public void notifyServerCertificate(TlsServerCertificate serverCertificate)
                    throws IOException
                {
                    tCert = System.currentTimeMillis();
                    TlsCertificate[] certs =
                        serverCertificate.getCertificate().getCertificateList();
                    byte[][] chain = new byte[certs.length][];
                    for (int i = 0; i < certs.length; i++)
                    {
                        chain[i] = certs[i].getEncoded();
                    }
                    long vt = System.currentTimeMillis();
                    try
                    {
                        validation = validator.validate(chain, host);
                    }
                    catch (Exception e)
                    {
                        validation = ValidationResult.invalid(
                            retrotls.x509.X509Exception.MALFORMED, "validator exception");
                    }
                    validationMs = System.currentTimeMillis() - vt;
                    if (validation == null || !validation.isValid())
                    {
                        throw new TlsFatalAlert(AlertDescription.bad_certificate);
                    }
                }

                public TlsCredentials getClientCredentials(CertificateRequest request)
                {
                    return null; // no client certificates in the MVP
                }
            };
        }
    }
}
