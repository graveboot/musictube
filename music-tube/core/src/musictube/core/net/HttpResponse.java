package musictube.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.util.Hashtable;

public final class HttpResponse
{
    private final int status;
    private final Hashtable headers;
    private final InputStream body;
    private final long contentLength;

    public HttpResponse(int status, Hashtable headers, InputStream body, long contentLength)
    {
        this.status = status;
        this.headers = headers == null ? new Hashtable() : headers;
        this.body = body;
        this.contentLength = contentLength;
    }

    public int status()
    {
        return status;
    }

    public InputStream body()
    {
        return body;
    }

    public long contentLength()
    {
        return contentLength;
    }

    public String header(String name)
    {
        Object value = headers.get(name.toLowerCase());
        return value instanceof String ? (String)value : null;
    }

    public void close()
    {
        if (body != null)
        {
            try
            {
                body.close();
            }
            catch (IOException ignored)
            {
            }
        }
    }
}
