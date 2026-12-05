package musictube.core.resolve;

import java.io.IOException;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;

import musictube.core.json.Json;
import musictube.core.model.Track;
import musictube.core.net.HttpResponse;
import musictube.core.net.HttpTransport;
import musictube.core.util.Io;

/**
 * WEB_REMIX search, reduced to the fields the handset needs.
 *
 * Metrolist walks musicResponsiveListItemRenderer / musicCardShelfRenderer and
 * pulls a SongItem from flexColumns, fixedColumns and the thumbnail. This does
 * the same thing with a schema-tolerant recursive walk, so a nesting change
 * does not break parsing.
 */
public final class SearchResolver
{
    private static final String URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false";
    private static final String SONGS_FILTER = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D";
    private static final int MAX_RESPONSE = 1024 * 1024;
    private static final String WEB_VERSION = "1.20260707.12.00";
    private static final String WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    private final HttpTransport transport;
    private String visitorData;

    public SearchResolver(HttpTransport transport, String visitorData)
    {
        this.transport = transport;
        this.visitorData = visitorData == null ? "" : visitorData;
    }

    public Vector search(String query) throws IOException, Json.JsonException
    {
        Vector tracks = request(query, SONGS_FILTER);
        if (tracks.size() == 0)
        {
            tracks = request(query, null);
        }
        return tracks;
    }

    private Vector request(String query, String params) throws IOException, Json.JsonException
    {
        StringBuffer body = new StringBuffer();
        body.append("{\"context\":{\"client\":{");
        body.append("\"clientName\":\"WEB_REMIX\",");
        body.append("\"clientVersion\":\"").append(WEB_VERSION).append("\",");
        body.append("\"gl\":\"US\",\"hl\":\"en\",");
        body.append("\"visitorData\":\"").append(escape(visitorData)).append("\"}},");
        body.append("\"query\":\"").append(escape(query)).append("\"");
        if (params != null && params.length() > 0)
        {
            body.append(",\"params\":\"").append(params).append("\"");
        }
        body.append("}");

        Hashtable headers = new Hashtable();
        headers.put("Content-Type", "application/json");
        headers.put("X-Goog-Api-Format-Version", "1");
        headers.put("X-YouTube-Client-Name", "67");
        headers.put("X-YouTube-Client-Version", WEB_VERSION);
        headers.put("Origin", VisionosResolver.ORIGIN);
        headers.put("Referer", VisionosResolver.ORIGIN + "/");
        headers.put("Accept-Language", "en-US,en;q=0.9");
        headers.put("User-Agent", WEB_UA);
        if (visitorData.length() > 0)
        {
            headers.put("X-Goog-Visitor-Id", visitorData);
        }

        HttpResponse response = transport.execute("POST", URL, headers, body.toString().getBytes());
        try
        {
            if (response.status() != 200)
            {
                throw new IOException("search HTTP " + response.status());
            }
            String text = Io.readUtf8(response.body(), MAX_RESPONSE);
            Object root = Json.parse(text);
            Vector renderers = new Vector();
            collect(root, renderers, 0);
            Vector tracks = new Vector();
            Vector seen = new Vector();
            for (int i = 0; i < renderers.size(); i++)
            {
                Track track = parse((Hashtable)renderers.elementAt(i));
                if (track != null && track.videoId != null && !seen.contains(track.videoId))
                {
                    seen.addElement(track.videoId);
                    tracks.addElement(track);
                }
            }
            return tracks;
        }
        finally
        {
            response.close();
        }
    }

    private static void collect(Object node, Vector out, int depth)
    {
        if (node == null || depth > 64)
        {
            return;
        }
        if (node instanceof Hashtable)
        {
            Hashtable table = (Hashtable)node;
            Object renderer = table.get("musicResponsiveListItemRenderer");
            if (renderer instanceof Hashtable)
            {
                out.addElement(renderer);
            }
            for (Enumeration keys = table.keys(); keys.hasMoreElements();)
            {
                collect(table.get(keys.nextElement()), out, depth + 1);
            }
        }
        else if (node instanceof Vector)
        {
            Vector list = (Vector)node;
            for (int i = 0; i < list.size(); i++)
            {
                collect(list.elementAt(i), out, depth + 1);
            }
        }
    }

    private static Track parse(Hashtable renderer)
    {
        String videoId = videoId(renderer);
        if (videoId == null)
        {
            return null;
        }
        String title = flexText(renderer, 0);
        if (title == null || title.length() == 0)
        {
            return null;
        }
        Track track = new Track();
        track.videoId = videoId;
        track.title = clean(title);
        Vector texts = flexTexts(renderer);
        track.durationSeconds = duration(renderer);
        if (track.durationSeconds == 0)
        {
            for (int i = 1; i < texts.size(); i++)
            {
                long seconds = parseDuration(clean((String)texts.elementAt(i)));
                if (seconds > 0)
                {
                    track.durationSeconds = seconds;
                    break;
                }
            }
        }
        track.artist = "";
        for (int i = 1; i < texts.size(); i++)
        {
            String value = artistValue(clean((String)texts.elementAt(i)));
            if (value.length() > 0 && parseDuration(value) == 0 &&
                !value.equals(track.title) && !isTypeLabel(value))
            {
                track.artist = value;
                break;
            }
        }
        track.thumbnailUrl = thumbnail(renderer, 60);
        track.artUrl = thumbnail(renderer, 120);
        if (track.artUrl == null)
        {
            track.artUrl = track.thumbnailUrl;
        }
        track.coverUrl = "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg";
        return track;
    }

    private static String videoId(Hashtable renderer)
    {
        Object playlist = renderer.get("playlistItemData");
        if (playlist instanceof Hashtable)
        {
            String id = Json.stringAt(playlist, "videoId", null);
            if (id != null && id.length() == 11)
            {
                return id;
            }
        }
        Object watch = findFirst(renderer, "watchEndpoint", 0);
        if (watch instanceof Hashtable)
        {
            String id = Json.stringAt(watch, "videoId", null);
            if (id != null && id.length() == 11)
            {
                return id;
            }
        }
        return null;
    }

    private static Vector flexTexts(Hashtable renderer)
    {
        Vector out = new Vector();
        Object columns = renderer.get("flexColumns");
        if (!(columns instanceof Vector))
        {
            return out;
        }
        Vector list = (Vector)columns;
        for (int i = 0; i < list.size(); i++)
        {
            Object column = list.elementAt(i);
            if (!(column instanceof Hashtable))
            {
                continue;
            }
            Object columnRenderer = ((Hashtable)column).get("musicResponsiveListItemFlexColumnRenderer");
            if (columnRenderer instanceof Hashtable)
            {
                String value = text(((Hashtable)columnRenderer).get("text"));
                if (value != null)
                {
                    out.addElement(value);
                }
            }
        }
        return out;
    }

    private static String artistValue(String value)
    {
        if (value == null)
        {
            return "";
        }
        value = value.trim();
        if (value.startsWith("Song") || value.startsWith("Video"))
        {
            int dot = value.indexOf('\u2022');
            if (dot >= 0)
            {
                value = value.substring(dot + 1).trim();
            }
        }
        int bullet = value.indexOf('\u2022');
        if (bullet > 0)
        {
            value = value.substring(0, bullet).trim();
        }
        return value;
    }

    private static String flexText(Hashtable renderer, int index)
    {
        Object columns = renderer.get("flexColumns");
        if (!(columns instanceof Vector))
        {
            return null;
        }
        Vector list = (Vector)columns;
        if (index >= list.size())
        {
            return null;
        }
        Object column = list.elementAt(index);
        if (!(column instanceof Hashtable))
        {
            return null;
        }
        Object columnRenderer = ((Hashtable)column).get("musicResponsiveListItemFlexColumnRenderer");
        if (!(columnRenderer instanceof Hashtable))
        {
            return null;
        }
        return text(((Hashtable)columnRenderer).get("text"));
    }

    private static long duration(Hashtable renderer)
    {
        Object columns = renderer.get("fixedColumns");
        if (columns instanceof Vector)
        {
            Vector list = (Vector)columns;
            for (int i = 0; i < list.size(); i++)
            {
                Object column = list.elementAt(i);
                if (!(column instanceof Hashtable))
                {
                    continue;
                }
                Object fixed = ((Hashtable)column).get("musicResponsiveListItemFixedColumnRenderer");
                if (fixed instanceof Hashtable)
                {
                    long seconds = parseDuration(text(((Hashtable)fixed).get("text")));
                    if (seconds > 0)
                    {
                        return seconds;
                    }
                }
            }
        }
        return parseDuration(text(findFirst(renderer, "durationText", 0)));
    }

    private static String thumbnail(Hashtable renderer, int target)
    {
        Object thumbs = findFirst(renderer, "thumbnails", 0);
        if (!(thumbs instanceof Vector))
        {
            return null;
        }
        Vector list = (Vector)thumbs;
        String best = null;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < list.size(); i++)
        {
            Object item = list.elementAt(i);
            if (!(item instanceof Hashtable))
            {
                continue;
            }
            Hashtable thumb = (Hashtable)item;
            String url = Json.stringAt(thumb, "url", null);
            long width = Json.numberAt(thumb, "width", 0);
            if (url == null)
            {
                continue;
            }
            long score = width >= target ? width - target : (target - width) * 2;
            if (score < bestScore)
            {
                best = url;
                bestScore = score;
            }
        }
        if (best != null && best.startsWith("//"))
        {
            best = "https:" + best;
        }
        return best;
    }

    private static Object findFirst(Object node, String key, int depth)
    {
        if (node == null || depth > 64)
        {
            return null;
        }
        if (node instanceof Hashtable)
        {
            Hashtable table = (Hashtable)node;
            Object direct = table.get(key);
            if (direct != null)
            {
                return direct;
            }
            for (Enumeration keys = table.keys(); keys.hasMoreElements();)
            {
                Object found = findFirst(table.get(keys.nextElement()), key, depth + 1);
                if (found != null)
                {
                    return found;
                }
            }
        }
        else if (node instanceof Vector)
        {
            Vector list = (Vector)node;
            for (int i = 0; i < list.size(); i++)
            {
                Object found = findFirst(list.elementAt(i), key, depth + 1);
                if (found != null)
                {
                    return found;
                }
            }
        }
        return null;
    }

    private static String text(Object node)
    {
        if (node instanceof String)
        {
            return (String)node;
        }
        if (!(node instanceof Hashtable))
        {
            return null;
        }
        Hashtable table = (Hashtable)node;
        String simple = Json.stringAt(table, "simpleText", null);
        if (simple != null)
        {
            return simple;
        }
        Object runs = table.get("runs");
        if (!(runs instanceof Vector))
        {
            return null;
        }
        StringBuffer out = new StringBuffer();
        Vector list = (Vector)runs;
        for (int i = 0; i < list.size(); i++)
        {
            Object run = list.elementAt(i);
            if (run instanceof Hashtable)
            {
                String part = Json.stringAt(run, "text", "");
                out.append(part);
            }
        }
        return out.toString();
    }

    private static long parseDuration(String value)
    {
        if (value == null)
        {
            return 0;
        }
        String text = value.trim();
        int bullet = text.lastIndexOf('\u2022');
        if (bullet >= 0)
        {
            text = text.substring(bullet + 1).trim();
        }
        if (text.length() == 0)
        {
            return 0;
        }
        long total = 0;
        int start = 0;
        while (start < text.length())
        {
            int colon = text.indexOf(':', start);
            String part = colon < 0 ? text.substring(start) : text.substring(start, colon);
            long number = number(part);
            if (number < 0)
            {
                return 0;
            }
            total = total * 60 + number;
            if (colon < 0)
            {
                break;
            }
            start = colon + 1;
        }
        return total;
    }

    private static long number(String text)
    {
        long value = 0;
        boolean any = false;
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            if (c < '0' || c > '9')
            {
                break;
            }
            value = value * 10 + (c - '0');
            any = true;
        }
        return any ? value : -1;
    }

    private static boolean isTypeLabel(String value)
    {
        return "Song".equals(value) || "Video".equals(value) || "Album".equals(value) ||
            "Single".equals(value) || "EP".equals(value) || "Playlist".equals(value) ||
            "Podcast".equals(value) || "Artist".equals(value);
    }

    private static String clean(String value)
    {
        if (value == null)
        {
            return "";
        }
        StringBuffer out = new StringBuffer(value.length());
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            if (c == '&' && value.startsWith("&amp;", i))
            {
                out.append('&');
                i += 4;
            }
            else if (c == '&' && value.startsWith("&quot;", i))
            {
                out.append('"');
                i += 5;
            }
            else if (c == '&' && value.startsWith("&#39;", i))
            {
                out.append('\'');
                i += 4;
            }
            else if (c == '\u00a0')
            {
                out.append(' ');
            }
            else
            {
                out.append(c);
            }
        }
        return out.toString().trim();
    }

    private static String escape(String value)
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
            else if (c >= 0x20)
            {
                out.append(c);
            }
        }
        return out.toString();
    }
}
