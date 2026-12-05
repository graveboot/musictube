package retrotls;

/**
 * Error categories exposed to calling applications.
 *
 * CLDC has no exception chaining, so the underlying cause is carried as a
 * separate field and never as a message string: messages may reach logs, and
 * the SDK must not leak credentials, cookies, tokens or full query strings.
 *
 * Numeric constants instead of an enum, because CLDC 1.1 has no enums.
 */
public class RetroException extends Exception
{
    /** Name resolution failed. */
    public static final int DNS_FAILURE = 1;
    /** TCP connect failed, was refused, or the carrier blocked it. */
    public static final int CONNECT_FAILURE = 2;
    /** The peer does not speak a protocol version we implement. */
    public static final int UNSUPPORTED_PROTOCOL = 3;
    /** No offered cipher suite or key exchange was acceptable. */
    public static final int UNSUPPORTED_CIPHER = 4;
    /** Certificate path could not be built. */
    public static final int CERT_PATH_INVALID = 5;
    /** Certificate is expired, not yet valid, or the clock is unusable. */
    public static final int CERT_TIME_INVALID = 6;
    /** Certificate name does not match the requested host. */
    public static final int HOSTNAME_MISMATCH = 7;
    /** Certificate is valid in form but not anchored to a trusted root. */
    public static final int CERT_UNTRUSTED = 8;
    /** Randomness source failed its self-test; the client fails closed. */
    public static final int ENTROPY_FAILURE = 9;
    /** A protocol message was malformed or out of bounds. */
    public static final int PROTOCOL_ERROR = 10;
    /** Deadline exceeded. */
    public static final int TIMEOUT = 11;
    /** Response exceeded configured size limits. */
    public static final int LIMIT_EXCEEDED = 12;
    /** Application cancelled the operation. */
    public static final int CANCELLED = 13;
    /** HTTP-level failure carrying a status code. */
    public static final int HTTP_ERROR = 14;

    private final int category;
    private final int httpStatus;
    private final Throwable cause;

    public RetroException(int category, String safeMessage)
    {
        this(category, safeMessage, null, 0);
    }

    public RetroException(int category, String safeMessage, Throwable cause)
    {
        this(category, safeMessage, cause, 0);
    }

    public RetroException(int category, String safeMessage, Throwable cause, int httpStatus)
    {
        super(safeMessage == null ? "retrotls error " + category : safeMessage);
        this.category = category;
        this.cause = cause;
        this.httpStatus = httpStatus;
    }

    public int getCategory()
    {
        return category;
    }

    /** HTTP status when category is HTTP_ERROR, otherwise 0. */
    public int getHttpStatus()
    {
        return httpStatus;
    }

    /** Underlying transport or crypto failure, or null. */
    public Throwable getCause()
    {
        return cause;
    }
}
