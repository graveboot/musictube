package musictube.core.net;

import java.io.IOException;
import java.util.Hashtable;

/** Minimal HTTP seam: the host uses HttpURLConnection, the handset uses RetroTLS. */
public interface HttpTransport
{
    HttpResponse execute(String method, String url, Hashtable headers, byte[] body)
        throws IOException;
}
