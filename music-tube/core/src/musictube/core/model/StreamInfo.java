package musictube.core.model;

/** A resolved, directly downloadable audio track. */
public final class StreamInfo
{
    public String videoId;
    public String title;
    public String author;
    public int itag;
    public String mimeType;
    public String url;
    public long contentLength;
    public long durationMs;
    public long expiresAtMs;
}
