package retrotls.compat;

/** java.security.AccessControlException replacement. Never thrown on CLDC. */
public class AccessControlException extends RuntimeException
{
    public AccessControlException(String message)
    {
        super(message);
    }
}
