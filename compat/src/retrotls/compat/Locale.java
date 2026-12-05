package retrotls.compat;

/**
 * java.util.Locale replacement. CLDC has no locale support; ASN.1 only needs a
 * value to pass around, and all date formatting is fixed-width and
 * locale-independent.
 */
public class Locale
{
    private static final Locale DEFAULT = new Locale();

    public static Locale getDefault()
    {
        return DEFAULT;
    }

    public static Locale[] getAvailableLocales()
    {
        return new Locale[] { DEFAULT };
    }

    public String getLanguage()
    {
        return "en";
    }

    public String getCountry()
    {
        return "";
    }

    public String toString()
    {
        return "en";
    }
}
