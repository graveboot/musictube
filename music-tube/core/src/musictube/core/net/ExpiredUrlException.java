package musictube.core.net;

import java.io.IOException;

/** The signed googlevideo URL expired or was refused; resolve the track again. */
public final class ExpiredUrlException extends IOException
{
    public ExpiredUrlException()
    {
        super("media URL expired or was refused");
    }
}
