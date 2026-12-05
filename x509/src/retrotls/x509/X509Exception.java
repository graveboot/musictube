package retrotls.x509;

/**
 * Validation failure categories for the X.509 layer.
 *
 * Kept as a separate checked exception rather than a generic runtime failure so
 * that a caller cannot accidentally ignore a certificate problem, and so that
 * the TLS layer can map it onto a stable public error category.
 */
public class X509Exception extends Exception
{
    public static final int MALFORMED = 1;
    public static final int HOSTNAME_MISMATCH = 2;
    public static final int EXPIRED = 3;
    public static final int NOT_YET_VALID = 4;
    public static final int UNTRUSTED = 5;
    public static final int BAD_SIGNATURE = 6;
    public static final int NOT_A_CA = 7;
    public static final int PATH_TOO_LONG = 8;
    public static final int UNSUPPORTED_ALGORITHM = 9;
    public static final int BASIC_CONSTRAINTS_MISSING = 10;

    private final int reason;

    public X509Exception(int reason, String message)
    {
        super(message);
        this.reason = reason;
    }

    public int getReason()
    {
        return reason;
    }
}
