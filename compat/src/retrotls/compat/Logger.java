package retrotls.compat;

/**
 * java.util.logging is absent from CLDC 1.1. BC only logs diagnostics, so this
 * discards everything; isLoggable() is false so callers skip building messages.
 */
public final class Logger
{
    private static final Logger INSTANCE = new Logger();

    private Logger()
    {
    }

    public static Logger getLogger(String name)
    {
        return INSTANCE;
    }

    public boolean isLoggable(Level level)
    {
        return false;
    }

    public void log(Level level, String msg, Throwable t)
    {
    }

    public void fine(String msg)
    {
    }

    public void info(String msg)
    {
    }

    public void warning(String msg)
    {
    }

    public void severe(String msg)
    {
    }
}
