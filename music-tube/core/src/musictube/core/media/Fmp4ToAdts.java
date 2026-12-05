package musictube.core.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Converts the fragmented MP4 returned by VISIONOS (itag 139/140) into an ADTS
 * AAC stream. Reads the whole fragment in memory (a track is a few MB), walks
 * moov/stsd/esds for the AudioSpecificConfig, then each moof/traf/tfhd+trun.
 *
 * This is a direct port of probe/fmp4_to_adts.py, which was validated on the
 * 9720: fragmented MP4 is silently ignored by MMAPI, ADTS plays and seeks.
 */
public final class Fmp4ToAdts
{
    private static final int MAX_INPUT = 32 * 1024 * 1024;

    private Fmp4ToAdts()
    {
    }

    public static int convert(InputStream in, OutputStream out) throws IOException
    {
        byte[] data = readAll(in, MAX_INPUT);
        int[] moov = findTop(data, "moov");
        if (moov == null)
        {
            throw new IOException("no moov box");
        }
        int[] stsd = findPath(data, moov[1], moov[2],
            new String[] { "trak", "mdia", "minf", "stbl", "stsd" });
        if (stsd == null)
        {
            throw new IOException("no stsd box");
        }
        int entry = stsd[1] + 8; // version/flags + entry_count
        if (entry + 8 > stsd[2] || !"mp4a".equals(typeAt(data, entry + 4)))
        {
            throw new IOException("not an mp4a sample entry");
        }
        int entrySize = (int)u32(data, entry);
        int esds = indexOf(data, "esds", entry + 8, min(entry + entrySize, stsd[2]));
        if (esds < 0)
        {
            throw new IOException("no esds box");
        }
        byte[] asc = parseEsds(data, esds + 4, entry + entrySize);
        int[] config = parseAsc(asc);
        int aot = config[0];
        int freqIndex = config[1];
        int channels = config[2];

        int frames = 0;
        int pos = 0;
        while (pos + 8 <= data.length)
        {
            int size = boxSize(data, pos, data.length);
            if (size < 8)
            {
                break;
            }
            int payload = pos + headerSize(data, pos);
            int end = pos + size;
            if ("moof".equals(typeAt(data, pos + 4)))
            {
                frames += convertMoof(data, pos, payload, end, out, aot, freqIndex, channels);
            }
            pos = end;
        }
        if (frames == 0)
        {
            throw new IOException("no audio samples in fragments");
        }
        return frames;
    }

    /** AAC configuration read from the init segment. */
    public static final class Config
    {
        public int audioObjectType;
        public int frequencyIndex;
        public int channels;
    }

    /** Reads the AAC config from a prefix that contains the moov box. */
    public static Config readConfig(byte[] data, int length) throws IOException
    {
        int[] moov = findTop(data, "moov");
        if (moov == null)
        {
            throw new IOException("no moov box in prefix");
        }
        int[] stsd = findPath(data, moov[1], moov[2],
            new String[] { "trak", "mdia", "minf", "stbl", "stsd" });
        if (stsd == null)
        {
            throw new IOException("no stsd box");
        }
        int entry = stsd[1] + 8;
        if (entry + 8 > stsd[2] || !"mp4a".equals(typeAt(data, entry + 4)))
        {
            throw new IOException("not an mp4a sample entry");
        }
        int entrySize = (int)u32(data, entry);
        int esds = indexOf(data, "esds", entry + 8, min(entry + entrySize, stsd[2]));
        if (esds < 0)
        {
            throw new IOException("no esds box");
        }
        byte[] asc = parseEsds(data, esds + 4, entry + entrySize);
        int[] parsed = parseAsc(asc);
        Config config = new Config();
        config.audioObjectType = parsed[0];
        config.frequencyIndex = parsed[1];
        config.channels = parsed[2];
        return config;
    }

    /**
     * Converts every complete moof+mdat pair in data[startOffset, length) and
     * returns the offset after the last consumed pair. Returns startOffset when
     * no complete pair is present, so the caller can fetch a larger prefix.
     */
    public static int convertFragments(byte[] data, int length, int startOffset,
        Config config, OutputStream out) throws IOException
    {
        int pos = startOffset;
        int frames = 0;
        while (pos + 8 <= length)
        {
            int size = boxSize(data, pos, length);
            if (size < 8 || pos + size > length)
            {
                break;
            }
            if ("moof".equals(typeAt(data, pos + 4)))
            {
                int mdat = pos + size;
                if (mdat + 8 > length)
                {
                    break;
                }
                int mdatSize = boxSize(data, mdat, length);
                if (mdatSize < 8 || mdat + mdatSize > length ||
                    !"mdat".equals(typeAt(data, mdat + 4)))
                {
                    break;
                }
                frames += convertMoof(data, pos, pos + headerSize(data, pos), pos + size,
                    out, config.audioObjectType, config.frequencyIndex, config.channels);
                pos = mdat + mdatSize;
            }
            else
            {
                pos += size;
            }
        }
        return frames == 0 ? startOffset : pos;
    }

    private static int convertMoof(byte[] data, int moof, int payload, int end,
        OutputStream out, int aot, int freqIndex, int channels) throws IOException    {
        int frames = 0;
        int[] mdat = findTopAfter(data, end, "mdat");
        if (mdat == null)
        {
            return 0;
        }
        int pos = payload;
        while (pos + 8 <= end)
        {
            int size = boxSize(data, pos, end);
            if (size < 8)
            {
                break;
            }
            if ("traf".equals(typeAt(data, pos + 4)))
            {
                int[] tfhd = findChild(data, pos + 8, pos + size, "tfhd");
                int[] trun = findChild(data, pos + 8, pos + size, "trun");
                if (tfhd != null && trun != null)
                {
                    frames += convertTraf(data, moof, tfhd, trun, mdat, out, aot, freqIndex, channels);
                }
            }
            pos += size;
        }
        return frames;
    }

    private static int convertTraf(byte[] data, int moof, int[] tfhd, int[] trun, int[] mdat,
        OutputStream out, int aot, int freqIndex, int channels) throws IOException
    {
        int flags = (int)u32(data, tfhd[1]) & 0xFFFFFF;
        int p = tfhd[1] + 4 + 4; // version/flags + track_ID
        long base = 0;
        boolean hasBase = (flags & 0x01) != 0;
        if (hasBase)
        {
            base = u64(data, p);
            p += 8;
        }
        if ((flags & 0x02) != 0) p += 4;
        int defaultDuration = 0;
        int defaultSize = 0;
        if ((flags & 0x08) != 0) { defaultDuration = (int)u32(data, p); p += 4; }
        if ((flags & 0x10) != 0) { defaultSize = (int)u32(data, p); p += 4; }
        if ((flags & 0x20) != 0) p += 4;

        int trunFlags = (int)u32(data, trun[1]) & 0xFFFFFF;
        int count = (int)u32(data, trun[1] + 4);
        int q = trun[1] + 8;
        int dataOffset = 0;
        if ((trunFlags & 0x01) != 0)
        {
            dataOffset = (int)u32(data, q);
            q += 4;
        }
        if ((trunFlags & 0x04) != 0)
        {
            q += 4;
        }

        long cursor = (hasBase ? base : moof) + dataOffset;
        long mdatStart = mdat[1];
        long mdatEnd = mdat[2];
        int frames = 0;
        for (int i = 0; i < count; i++)
        {
            int duration = defaultDuration;
            if ((trunFlags & 0x100) != 0)
            {
                duration = (int)u32(data, q);
                q += 4;
            }
            int sampleSize = defaultSize;
            if ((trunFlags & 0x200) != 0)
            {
                sampleSize = (int)u32(data, q);
                q += 4;
            }
            if ((trunFlags & 0x400) != 0) q += 4;
            if ((trunFlags & 0x800) != 0) q += 4;

            if (sampleSize <= 0)
            {
                throw new IOException("sample " + i + " has no size");
            }
            if (cursor < mdatStart || cursor + sampleSize > mdatEnd)
            {
                throw new IOException("sample outside mdat: " + cursor + "+" + sampleSize);
            }
            AdtsWriter.writeHeader(out, aot, freqIndex, channels, sampleSize);
            out.write(data, (int)cursor, sampleSize);
            cursor += sampleSize;
            frames++;
        }
        return frames;
    }

    // ------------------------------------------------------------- boxes ---

    private static int[] findTop(byte[] data, String type)
    {
        int pos = 0;
        while (pos + 8 <= data.length)
        {
            int size = boxSize(data, pos, data.length);
            if (size < 8)
            {
                return null;
            }
            if (type.equals(typeAt(data, pos + 4)))
            {
                return new int[] { pos, pos + headerSize(data, pos), pos + size };
            }
            pos += size;
        }
        return null;
    }

    private static int[] findTopAfter(byte[] data, int start, String type)
    {
        int pos = start;
        while (pos + 8 <= data.length)
        {
            int size = boxSize(data, pos, data.length);
            if (size < 8)
            {
                return null;
            }
            if (type.equals(typeAt(data, pos + 4)))
            {
                return new int[] { pos, pos + headerSize(data, pos), pos + size };
            }
            pos += size;
        }
        return null;
    }

    private static int[] findChild(byte[] data, int start, int end, String type)
    {
        int pos = start;
        while (pos + 8 <= end)
        {
            int size = boxSize(data, pos, end);
            if (size < 8)
            {
                return null;
            }
            if (type.equals(typeAt(data, pos + 4)))
            {
                return new int[] { pos, pos + headerSize(data, pos), pos + size };
            }
            pos += size;
        }
        return null;
    }

    private static int[] findPath(byte[] data, int start, int end, String[] path)
    {
        int[] box = findChild(data, start, end, path[0]);
        if (box == null)
        {
            return null;
        }
        if (path.length == 1)
        {
            return box;
        }
        String[] rest = new String[path.length - 1];
        System.arraycopy(path, 1, rest, 0, rest.length);
        return findPath(data, box[1], box[2], rest);
    }

    private static int boxSize(byte[] data, int pos, int limit)
    {
        long size = u32(data, pos);
        if (size == 1)
        {
            size = u64(data, pos + 8);
        }
        else if (size == 0)
        {
            size = limit - pos;
        }
        if (size < 8 || pos + size > limit)
        {
            return -1;
        }
        return (int)size;
    }

    private static int headerSize(byte[] data, int pos)
    {
        return u32(data, pos) == 1 ? 16 : 8;
    }

    private static String typeAt(byte[] data, int pos)
    {
        if (pos + 4 > data.length)
        {
            return "";
        }
        return new String(data, pos, 4);
    }

    // ------------------------------------------------------------- esds ---

    private static byte[] parseEsds(byte[] data, int start, int end) throws IOException
    {
        int p = start + 4; // version + flags
        int[] d = descriptor(data, p);
        if (d[0] != 0x03)
        {
            throw new IOException("expected ES descriptor");
        }
        p = d[1] + 2; // ES_ID
        int flags = data[p++] & 0xFF;
        if ((flags & 0x80) != 0) p += 2;
        if ((flags & 0x40) != 0) p += 1 + (data[p] & 0xFF);
        if ((flags & 0x20) != 0) p += 2;

        d = descriptor(data, p);
        if (d[0] != 0x04)
        {
            throw new IOException("expected DecoderConfig");
        }
        p = d[1] + 13;
        d = descriptor(data, p);
        if (d[0] != 0x05)
        {
            throw new IOException("expected DecSpecificInfo");
        }
        byte[] asc = new byte[d[2] - d[1]];
        System.arraycopy(data, d[1], asc, 0, asc.length);
        return asc;
    }

    private static int[] descriptor(byte[] data, int pos) throws IOException
    {
        int tag = data[pos++] & 0xFF;
        int length = 0;
        for (int i = 0; i < 4; i++)
        {
            int b = data[pos++] & 0xFF;
            length = (length << 7) | (b & 0x7F);
            if ((b & 0x80) == 0)
            {
                break;
            }
        }
        return new int[] { tag, pos, pos + length };
    }

    private static int[] parseAsc(byte[] asc) throws IOException
    {
        int total = asc.length * 8;
        int[] bit = new int[] { 0 };
        int aot = take(asc, bit, 5);
        if (aot == 31)
        {
            aot = 32 + take(asc, bit, 6);
        }
        int freq = take(asc, bit, 4);
        if (freq == 15)
        {
            take(asc, bit, 24); // explicit sample rate: use index 4 as a safe default
            freq = 4;
        }
        int channels = take(asc, bit, 4);
        return new int[] { aot, freq, channels };
    }

    private static int take(byte[] data, int[] state, int bits)
    {
        int value = 0;
        for (int i = 0; i < bits; i++)
        {
            int index = state[0]++;
            int byteIndex = index >> 3;
            int bitIndex = 7 - (index & 7);
            int b = byteIndex < data.length ? (data[byteIndex] >> bitIndex) & 1 : 0;
            value = (value << 1) | b;
        }
        return value;
    }

    // ------------------------------------------------------------- util ---

    private static int indexOf(byte[] data, String needle, int start, int end)
    {
        int n = needle.length();
        for (int i = start; i + n <= end; i++)
        {
            boolean match = true;
            for (int j = 0; j < n; j++)
            {
                if (data[i + j] != (byte)needle.charAt(j))
                {
                    match = false;
                    break;
                }
            }
            if (match)
            {
                return i;
            }
        }
        return -1;
    }

    private static byte[] readAll(InputStream in, int max) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) > 0)
        {
            total += read;
            if (total > max)
            {
                throw new IOException("input exceeded " + max + " bytes");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static long u32(byte[] data, int pos)
    {
        return ((long)(data[pos] & 0xFF) << 24) |
            ((long)(data[pos + 1] & 0xFF) << 16) |
            ((long)(data[pos + 2] & 0xFF) << 8) |
            (long)(data[pos + 3] & 0xFF);
    }

    private static long u64(byte[] data, int pos)
    {
        return (u32(data, pos) << 32) | u32(data, pos + 4);
    }

    private static int min(int a, int b)
    {
        return a < b ? a : b;
    }
}



