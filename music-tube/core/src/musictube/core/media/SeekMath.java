package musictube.core.media;

/**
 * Maps a track time to a produced part and a byte offset inside it. Kept pure
 * so both the player and the tests use the same arithmetic.
 */
public final class SeekMath
{
    public static final class Target
    {
        public int part;
        public long partStartMs;
        public long withinMs;
        public long partMs;
        public long partBytes;
        public long byteOffset;
    }

    private SeekMath()
    {
    }

    /**
     * Chooses the part containing targetMs. Entries with a non-positive
     * duration or size are skipped. A target past the produced data clamps to
     * the end of the last usable part. Returns null when no part is usable.
     */
    public static Target locate(long[] durations, long[] sizes, long targetMs)
    {
        if (durations == null || sizes == null)
        {
            return null;
        }
        int count = durations.length;
        if (sizes.length < count)
        {
            count = sizes.length;
        }
        if (targetMs < 0)
        {
            targetMs = 0;
        }
        long acc = 0;
        int last = -1;
        long lastStart = 0;
        long lastMs = 0;
        long lastBytes = 0;
        for (int i = 0; i < count; i++)
        {
            long duration = durations[i];
            long size = sizes[i];
            if (duration <= 0 || size <= 0)
            {
                continue;
            }
            if (targetMs < acc + duration)
            {
                Target target = new Target();
                target.part = i;
                target.partStartMs = acc;
                target.withinMs = targetMs - acc;
                target.partMs = duration;
                target.partBytes = size;
                target.byteOffset = (size * target.withinMs) / duration;
                clampByte(target);
                return target;
            }
            last = i;
            lastStart = acc;
            lastMs = duration;
            lastBytes = size;
            acc += duration;
        }
        if (last < 0)
        {
            return null;
        }
        Target target = new Target();
        target.part = last;
        target.partStartMs = lastStart;
        target.withinMs = lastMs;
        target.partMs = lastMs;
        target.partBytes = lastBytes;
        target.byteOffset = lastBytes - 1;
        return target;
    }

    private static void clampByte(Target target)
    {
        if (target.byteOffset < 0)
        {
            target.byteOffset = 0;
        }
        if (target.byteOffset >= target.partBytes)
        {
            target.byteOffset = target.partBytes - 1;
        }
    }
}
