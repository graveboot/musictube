package retrotls.compat;

/** java.security.Security replacement: falls back to system properties. */
public final class Security
{
    private Security()
    {
    }

    public static String getProperty(String name)
    {
        try
        {
            return System.getProperty(name);
        }
        catch (Exception e)
        {
            return null;
        }
    }
}
