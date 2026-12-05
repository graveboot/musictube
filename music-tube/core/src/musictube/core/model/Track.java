package musictube.core.model;

/** One playable search result, shaped after Metrolist's SongItem. */
public final class Track
{
    public String videoId;
    public String title;
    public String artist;
    public String thumbnailUrl;
    public String artUrl;
    public String coverUrl;
    public long durationSeconds;

    public String durationText()
    {
        long total = durationSeconds;
        if (total <= 0)
        {
            return "";
        }
        long minutes = total / 60;
        long seconds = total % 60;
        if (minutes >= 60)
        {
            long hours = minutes / 60;
            minutes = minutes % 60;
            return hours + ":" + two(minutes) + ":" + two(seconds);
        }
        return minutes + ":" + two(seconds);
    }

    private static String two(long value)
    {
        return value < 10 ? "0" + value : Long.toString(value);
    }
}
