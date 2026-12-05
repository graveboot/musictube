package musictube.bb;

import java.util.Vector;

import javax.microedition.rms.RecordStore;

import musictube.core.model.Track;

/** Last successful search results, so the home screen is populated instantly. */
final class SuggestionCache
{
    private static final String STORE = "musictube.suggestions";
    private static final int MAX = 20;
    private static final char SEP = '\u0001';

    private SuggestionCache()
    {
    }

    static Vector load()
    {
        Vector tracks = new Vector();
        RecordStore rs = null;
        try
        {
            rs = RecordStore.openRecordStore(STORE, false);
            if (rs.getNumRecords() > 0)
            {
                String text = new String(rs.getRecord(1));
                int pos = 0;
                while (pos < text.length() && tracks.size() < MAX)
                {
                    int nl = text.indexOf('\n', pos);
                    if (nl < 0)
                    {
                        nl = text.length();
                    }
                    Track track = parse(text.substring(pos, nl));
                    if (track != null)
                    {
                        tracks.addElement(track);
                    }
                    pos = nl + 1;
                }
            }
        }
        catch (Exception ignored)
        {
        }
        finally
        {
            close(rs);
        }
        if (tracks.size() == 0)
        {
            addDefault(tracks, "fJ9rUzIMcZQ", "Bohemian Rhapsody", "Queen", 359);
            addDefault(tracks, "dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley", 213);
            addDefault(tracks, "kJQP7kiw5Fk", "Despacito", "Luis Fonsi", 282);
            addDefault(tracks, "09R8_2nJtjg", "Sugar", "Maroon 5", 301);
        }
        return tracks;
    }

    private static void addDefault(Vector tracks, String id, String title, String artist,
        long duration)
    {
        Track track = new Track();
        track.videoId = id;
        track.title = title;
        track.artist = artist;
        track.durationSeconds = duration;
        track.thumbnailUrl = "https://i.ytimg.com/vi/" + id + "/default.jpg";
        track.artUrl = "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
        track.coverUrl = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg";
        tracks.addElement(track);
    }

    static void save(Vector tracks)
    {
        if (tracks == null || tracks.size() == 0)
        {
            return;
        }
        StringBuffer out = new StringBuffer();
        for (int i = 0; i < tracks.size() && i < MAX; i++)
        {
            Track track = (Track)tracks.elementAt(i);
            out.append(clean(track.videoId)).append(SEP);
            out.append(clean(track.title)).append(SEP);
            out.append(clean(track.artist)).append(SEP);
            out.append(track.durationSeconds).append(SEP);
            out.append(clean(track.thumbnailUrl)).append(SEP);
            out.append(clean(track.artUrl)).append(SEP);
            out.append(clean(track.coverUrl)).append('\n');
        }
        RecordStore rs = null;
        try
        {
            byte[] data = out.toString().getBytes();
            rs = RecordStore.openRecordStore(STORE, true);
            if (rs.getNumRecords() == 0)
            {
                rs.addRecord(data, 0, data.length);
            }
            else
            {
                rs.setRecord(1, data, 0, data.length);
            }
        }
        catch (Exception ignored)
        {
        }
        finally
        {
            close(rs);
        }
    }

    private static Track parse(String line)
    {
        String[] parts = split(line);
        if (parts.length < 7 || parts[0].length() == 0)
        {
            return null;
        }
        Track track = new Track();
        track.videoId = parts[0];
        track.title = parts[1];
        track.artist = parts[2];
        track.durationSeconds = number(parts[3]);
        track.thumbnailUrl = empty(parts[4]);
        track.artUrl = empty(parts[5]);
        track.coverUrl = empty(parts[6]);
        return track;
    }

    private static String[] split(String line)
    {
        Vector fields = new Vector();
        int start = 0;
        while (start <= line.length())
        {
            int at = line.indexOf(SEP, start);
            if (at < 0)
            {
                fields.addElement(line.substring(start));
                break;
            }
            fields.addElement(line.substring(start, at));
            start = at + 1;
        }
        String[] out = new String[fields.size()];
        for (int i = 0; i < out.length; i++)
        {
            out[i] = (String)fields.elementAt(i);
        }
        return out;
    }

    private static long number(String value)
    {
        long result = 0;
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            if (c < '0' || c > '9')
            {
                break;
            }
            result = result * 10 + (c - '0');
        }
        return result;
    }

    private static String clean(String value)
    {
        if (value == null)
        {
            return "";
        }
        return value.replace(SEP, ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String empty(String value)
    {
        return value == null || value.length() == 0 ? null : value;
    }

    private static void close(RecordStore rs)
    {
        try
        {
            if (rs != null)
            {
                rs.closeRecordStore();
            }
        }
        catch (Exception ignored)
        {
        }
    }
}
