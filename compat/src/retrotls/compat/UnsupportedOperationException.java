package retrotls.compat;

/** java.lang.UnsupportedOperationException is absent from CLDC 1.1. Fork sources get an explicit import, which shadows java.lang. */
public class UnsupportedOperationException extends RuntimeException
{
    public UnsupportedOperationException()
    {
    }

    public UnsupportedOperationException(String message)
    {
        super(message);
    }
}
