package retrotls.compat;

/** javax.security.auth.Destroyable is absent from CLDC 1.1. */
public interface Destroyable
{
    void destroy() throws DestroyFailedException;

    boolean isDestroyed();
}
