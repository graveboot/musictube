package musictube.core.resolve;

import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

import musictube.core.json.Json;
import musictube.core.model.StreamInfo;
import musictube.core.net.HttpResponse;
import musictube.core.net.HttpTransport;
import musictube.core.util.Io;

/**
 * Resolves an audio track through the VISIONOS client, which currently returns
 * direct, already-signed audio/mp4 URLs with no n parameter and no poToken.
 *
 * The identity is internal and can change; callers must treat any failure as
 * "re-resolve or fall back", never as "no music exists".
 */
public final class VisionosResolver
{
    public static final String UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/26.0 Safari/605.1.15";
    public static final String CLIENT_VERSION = "1.02";
    public static final String CLIENT_ID = "101";
    public static final String ORIGIN = "https://music.youtube.com";
    private static final String PLAYER_URL = ORIGIN + "/youtubei/v1/player?prettyPrint=false";
    private static final String VISITOR_URL = "https://www.youtube.com/sw.js_data";

    private final HttpTransport transport;
    private String visitorData;
    private long visitorMs;
    private long playerMs;
    private int preferredItag = 140;

    public VisionosResolver(HttpTransport transport)
    {
        this.transport = transport;
    }

    /** 140 = ~130 kbps, 139 = ~48 kbps (faster to fetch). */
    public void setPreferredItag(int itag)
    {
        preferredItag = itag;
    }

    /** Reuses a visitor captured earlier (cached across app starts). */
    public void setVisitorData(String visitor)
    {
        this.visitorData = visitor;
    }

    public String cachedVisitorData()
    {
        return visitorData;
    }

    public long getVisitorMs()
    {
        return visitorMs;
    }

    public long getPlayerMs()
    {
        return playerMs;
    }

    public String visitorData() throws IOException, Json.JsonException
    {
        if (visitorData == null)
        {
            long t0 = System.currentTimeMillis();
            visitorData = fetchVisitorData();
            visitorMs = System.currentTimeMillis() - t0;
        }
        return visitorData;
    }

    public StreamInfo resolve(String videoId) throws IOException, Json.JsonException
    {
        String visitor = visitorData();
        String body = playerBody(videoId, visitor);

        Hashtable headers = new Hashtable();
        headers.put("Content-Type", "application/json");
        headers.put("X-Goog-Api-Format-Version", "1");
        headers.put("X-YouTube-Client-Name", CLIENT_ID);
        headers.put("X-YouTube-Client-Version", CLIENT_VERSION);
        headers.put("Origin", ORIGIN);
        headers.put("Referer", ORIGIN + "/");
        headers.put("Accept-Language", "en-US,en;q=0.9");
        headers.put("User-Agent", UA);
        headers.put("X-Goog-Visitor-Id", visitor);

        long playerStart = System.currentTimeMillis();
        HttpResponse response = transport.execute("POST", PLAYER_URL, headers, body.getBytes());
        try
        {
            if (response.status() != 200)
            {
                throw new IOException("player HTTP " + response.status());
            }
            String text = Io.readUtf8(response.body(), 1024 * 1024);
            Hashtable root = Json.object(Json.parse(text));
            StreamInfo info = parse(root, videoId);
            playerMs = System.currentTimeMillis() - playerStart;
            return info;
        }
        finally
        {
            response.close();
        }
    }

    private StreamInfo parse(Hashtable root, String videoId) throws IOException, Json.JsonException
    {
        Object statusObject = Json.get(root, "playabilityStatus");
        String status = Json.stringAt(statusObject, "status", "");
        if (!"OK".equals(status))
        {
            throw new IOException("playability " + status + ": " +
                Json.stringAt(statusObject, "reason", ""));
        }

        Object streaming = Json.get(root, "streamingData");
        Vector formats = Json.array(Json.get(streaming, "adaptiveFormats"));
        Hashtable chosen = null;
        int chosenItag = 0;
        int bestScore = 0;
        for (int i = 0; i < formats.size(); i++)
        {
            Object item = formats.elementAt(i);
            if (!(item instanceof Hashtable))
            {
                continue;
            }
            Hashtable format = (Hashtable)item;
            int itag = (int)Json.numberAt(format, "itag", -1);
            String url = Json.stringAt(format, "url", null);
            if (url == null || url.length() == 0 || !isAllowedMediaUrl(url))
            {
                continue;
            }
            int score = itag == preferredItag ? 3 : itag == 140 ? 2 : itag == 139 ? 1 : 0;
            if (score > bestScore)
            {
                chosen = format;
                chosenItag = itag;
                bestScore = score;
            }
        }
        if (chosen == null)
        {
            throw new IOException("no direct AAC format (cipher-only or token required)");
        }

        StreamInfo info = new StreamInfo();
        info.videoId = videoId;
        Object details = Json.get(root, "videoDetails");
        info.title = Json.stringAt(details, "title", videoId);
        info.author = Json.stringAt(details, "author", "");
        info.itag = chosenItag;
        info.mimeType = Json.stringAt(chosen, "mimeType", "audio/mp4");
        info.url = Json.stringAt(chosen, "url", "");
        info.contentLength = Json.numberAt(chosen, "contentLength", 0);
        info.durationMs = Json.numberAt(chosen, "approxDurationMs", 0);
        if (info.durationMs == 0)
        {
            info.durationMs = Json.numberAt(details, "lengthSeconds", 0) * 1000;
        }
        info.expiresAtMs = parseExpiry(info.url);
        return info;
    }

    /** Reads the small sw.js_data document; falls back to the music homepage. */
    private String fetchVisitorData() throws IOException, Json.JsonException
    {
        Hashtable headers = new Hashtable();
        headers.put("User-Agent", UA);
        headers.put("Accept-Language", "en-US,en;q=0.9");

        HttpResponse response = transport.execute("GET", VISITOR_URL, headers, null);
        try
        {
            if (response.status() == 200)
            {
                String text = Io.readUtf8(response.body(), 64 * 1024);
                String visitor = visitorFromSwData(text);
                if (visitor != null)
                {
                    return visitor;
                }
            }
        }
        catch (Json.JsonException ignored)
        {
        }
        finally
        {
            response.close();
        }

        response = transport.execute("GET", ORIGIN + "/", headers, null);
        try
        {
            if (response.status() != 200)
            {
                throw new IOException("visitor HTTP " + response.status());
            }
            String text = Io.readUtf8(response.body(), 1024 * 1024);
            String marker = "\"visitorData\":\"";
            int at = text.indexOf(marker);
            if (at < 0)
            {
                marker = "\"VISITOR_DATA\":\"";
                at = text.indexOf(marker);
            }
            if (at >= 0)
            {
                int start = at + marker.length();
                int end = text.indexOf('"', start);
                if (end > start)
                {
                    return text.substring(start, end);
                }
            }
            throw new IOException("visitorData not found");
        }
        finally
        {
            response.close();
        }
    }

    private static String visitorFromSwData(String text) throws Json.JsonException
    {
        Object root = Json.parseLoose(text);
        Object value = Json.at(Json.at(Json.at(Json.at(Json.at(root, 0), 2), 0), 0), 13);
        if (value instanceof String)
        {
            return (String)value;
        }
        value = Json.at(Json.at(Json.at(root, 0), 2), 6);
        return value instanceof String ? (String)value : null;
    }

    private static String playerBody(String videoId, String visitor)
    {
        StringBuffer b = new StringBuffer();
        b.append("{\"context\":{\"client\":{");
        b.append("\"clientName\":\"VISIONOS\",");
        b.append("\"clientVersion\":\"").append(CLIENT_VERSION).append("\",");
        b.append("\"osName\":\"visionOS\",");
        b.append("\"osVersion\":\"26.5.23O471\",");
        b.append("\"deviceMake\":\"Apple\",");
        b.append("\"deviceModel\":\"RealityDevice17,1\",");
        b.append("\"gl\":\"US\",\"hl\":\"en\",");
        b.append("\"visitorData\":\"").append(jsonEscape(visitor)).append("\"}},");
        b.append("\"videoId\":\"").append(jsonEscape(videoId)).append("\",");
        b.append("\"contentCheckOk\":true,\"racyCheckOk\":true,\"videoCheckOk\":true}");
        return b.toString();
    }

    private static String jsonEscape(String value)
    {
        if (value == null)
        {
            return "";
        }
        StringBuffer out = new StringBuffer(value.length() + 8);
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            if (c == '"' || c == '\\')
            {
                out.append('\\').append(c);
            }
            else if (c < 0x20)
            {
                out.append(' ');
            }
            else
            {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Only https://*.googlevideo.com/videoplayback:443, no userinfo. */
    private static boolean isAllowedMediaUrl(String url)
    {
        if (!url.startsWith("https://"))
        {
            return false;
        }
        int start = 8;
        int slash = url.indexOf('/', start);
        if (slash < 0)
        {
            return false;
        }
        String authority = url.substring(start, slash);
        String path = url.substring(slash);
        if (authority.indexOf('@') >= 0)
        {
            return false;
        }
        int colon = authority.indexOf(':');
        String host = (colon < 0 ? authority : authority.substring(0, colon)).toLowerCase();
        if (colon >= 0 && !"443".equals(authority.substring(colon + 1)))
        {
            return false;
        }
        if (!host.equals("googlevideo.com") && !host.endsWith(".googlevideo.com"))
        {
            return false;
        }
        return path.startsWith("/videoplayback");
    }

    private static long parseExpiry(String url)
    {        String key = "expire=";
        int at = url.indexOf(key);
        if (at < 0)
        {
            return 0L;
        }
        int start = at + key.length();
        long value = 0;
        for (int i = start; i < url.length(); i++)
        {
            char c = url.charAt(i);
            if (c < '0' || c > '9')
            {
                break;
            }
            value = value * 10 + (c - '0');
        }
        return value * 1000L;
    }
}
