package retrotls.x509;

/**
 * Outcome of a validation attempt.
 *
 * Carries the built path on success so callers can log issuer names without
 * re-parsing, and a stable reason code on failure so the TLS layer can map it
 * onto a public error category without string matching.
 */
public final class ValidationResult
{
    private final boolean valid;
    private final X509Certificate[] path;
    private final int reason;
    private final String message;
    private final boolean terminatedAtAnchor;

    private ValidationResult(boolean valid, X509Certificate[] path, int reason,
        String message, boolean terminatedAtAnchor)
    {
        this.valid = valid;
        this.path = path;
        this.reason = reason;
        this.message = message;
        this.terminatedAtAnchor = terminatedAtAnchor;
    }

    static ValidationResult ok(X509Certificate[] path, boolean atAnchor)
    {
        return new ValidationResult(true, path, 0, "ok", atAnchor);
    }

    static ValidationResult fail(int reason, String message)
    {
        return new ValidationResult(false, null, reason, message, false);
    }

    /** Public factory for callers outside the x509 package (e.g. the TLS layer). */
    public static ValidationResult invalid(int reason, String message)
    {
        return fail(reason, message);
    }

    public boolean isValid()
    {
        return valid;
    }

    /** Path from leaf to anchor, or null when invalid. */
    public X509Certificate[] getPath()
    {
        return path;
    }

    public int getReason()
    {
        return reason;
    }

    public String getMessage()
    {
        return message;
    }

    /** True when the path ended at a configured trust anchor. */
    public boolean terminatedAtAnchor()
    {
        return terminatedAtAnchor;
    }

    /** Leaf-to-anchor summary, safe for logs (no keys, no raw bytes). */
    public String describePath()
    {
        if (path == null)
        {
            return "no path";
        }
        String s = "";
        for (int i = 0; i < path.length; i++)
        {
            if (i > 0)
            {
                s = s + " <- ";
            }
            s = s + path[i].getCommonName();
        }
        return s;
    }
}
