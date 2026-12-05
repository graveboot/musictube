package retrotls.compat;

/** java.security.AccessController replacement: CLDC has no SecurityManager. */
public final class AccessController
{
    private AccessController()
    {
    }

    public static Object doPrivileged(PrivilegedAction action)
    {
        return action.run();
    }
}
