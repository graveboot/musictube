package retrotls.compat;

/** java.lang.IllegalStateException is absent from CLDC 1.1. Fork sources get an explicit import, which shadows java.lang. */
public class IllegalStateException extends RuntimeException
{
    public IllegalStateException()
    {
    }

    public IllegalStateException(String message)
    {
        super(message);
    }
}
