package retrotls.compat;

/** java.util.logging.Level stand-in; see Logger. */
public final class Level
{
    public static final Level SEVERE = new Level();
    public static final Level WARNING = new Level();
    public static final Level INFO = new Level();
    public static final Level FINE = new Level();

    private Level()
    {
    }
}
