package retrotls.compat;

/** java.text.ParseException replacement. */
public class ParseException extends Exception
{
    public ParseException(String message)
    {
        super(message);
    }
}
