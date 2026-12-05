package retrotls.compat;

/** javax.security.auth.DestroyFailedException is absent from CLDC 1.1. */
public class DestroyFailedException extends Exception
{
    public DestroyFailedException()
    {
    }

    public DestroyFailedException(String message)
    {
        super(message);
    }
}
