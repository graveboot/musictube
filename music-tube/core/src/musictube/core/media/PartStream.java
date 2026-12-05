package musictube.core.media;

import java.io.IOException;

/**
 * Byte stream over a queue of ADTS part files. Concatenates parts so the decoder
 * sees one continuous track, and can start or seek at an arbitrary part and byte
 * offset.
 *
 * This class is pure Java: the handset binds it to FileConnection, tests bind it
 * to memory. That keeps the gap-free and seek behaviour testable on a desktop.
 */
public final class PartStream
{
    private final PartQueue queue;
    private final PartOpener opener;
    private final int startPart;
    private final long startByte;
    private PartHandle handle;
    private String currentName;
    private int partIndex;
    private long pendingSkip;
    private long pos;

    public PartStream(PartQueue queue, PartOpener opener, int startPart,
        long startByte)
    {
        this.queue = queue;
        this.opener = opener;
        this.startPart = startPart < 0 ? 0 : startPart;
        this.startByte = startByte < 0 ? 0 : startByte;
        reset();
    }

    /** Rewinds to the part and offset this session started from. */
    public void reset()
    {
        close();
        partIndex = startPart;
        pendingSkip = startByte;
        pos = 0;
    }

    public void close()
    {
        if (handle != null)
        {
            handle.close();
            handle = null;
        }
        currentName = null;
    }

    public long tell()
    {
        return pos;
    }

    public int read(byte[] buffer, int offset, int length) throws IOException
    {
        if (length <= 0)
        {
            return 0;
        }
        while (true)
        {
            if (handle == null && !openPart(partIndex))
            {
                return -1;
            }
            int n = handle.read(buffer, offset, length);
            if (n > 0)
            {
                pos += n;
                return n;
            }
            if (n == 0)
            {
                continue;
            }
            // End of this part: continue inside the same stream with the next
            // one. No player restart, so no audible gap.
            close();
            partIndex++;
        }
    }

    /**
     * Repositions the stream. where is a byte offset from the session start.
     * Seeking to 0 returns to the aligned session start; other offsets are
     * exact byte offsets.
     */
    public long seek(long where) throws IOException
    {
        if (where < 0)
        {
            where = 0;
        }
        if (where == 0)
        {
            reset();
            return 0;
        }
        int index = startPart;
        long base = startByte;
        long remaining = where;
        while (true)
        {
            long size = sizeAt(index);
            if (size < 0)
            {
                remaining = 0;
                break;
            }
            long available = size - base;
            if (available < 0)
            {
                available = 0;
            }
            if (remaining <= available)
            {
                break;
            }
            remaining -= available;
            index++;
            base = 0;
        }
        close();
        partIndex = index;
        pendingSkip = 0;
        if (!openPart(index))
        {
            pos = 0;
            return 0;
        }
        skipBytes(base + remaining);
        pos = where;
        return pos;
    }

    private long sizeAt(int index) throws IOException
    {
        long size = queue.partSize(index);
        while (size < 0 && !queue.isDone() && !queue.isStopped() &&
            queue.error() == null)
        {
            try
            {
                queue.awaitPart(index);
            }
            catch (InterruptedException e)
            {
                throw new IOException("seek interrupted");
            }
            size = queue.partSize(index);
        }
        return size;
    }

    private boolean openPart(int index) throws IOException
    {
        while (true)
        {
            if (queue.isStopped())
            {
                return false;
            }
            String name = queue.partAt(index);
            if (name != null)
            {
                currentName = name;
                handle = opener.open(name);
                long skip = index == startPart ? pendingSkip : 0;
                pendingSkip = 0;
                if (skip > 0)
                {
                    skipToFrame(skip);
                }
                return true;
            }
            String error = queue.error();
            if (error != null)
            {
                throw new IOException("part queue: " + error);
            }
            if (queue.isDone())
            {
                return false;
            }
            try
            {
                queue.awaitPart(index);
            }
            catch (InterruptedException e)
            {
                throw new IOException("interrupted waiting for part " + index);
            }
        }
    }

    private void skipBytes(long count) throws IOException
    {
        long skipped = 0;
        while (skipped < count)
        {
            long n = handle.skip(count - skipped);
            if (n <= 0)
            {
                byte[] one = new byte[1];
                if (handle.read(one, 0, 1) < 0)
                {
                    return;
                }
                skipped++;
            }
            else
            {
                skipped += n;
            }
        }
    }

    /**
     * Advances to the first ADTS syncword at or after approx, so a seek that
     * landed inside a frame does not decode garbage until the decoder resyncs.
     */
    private void skipToFrame(long approx) throws IOException
    {
        long skip = approx;
        byte[] buffer = new byte[8192];
        for (int attempt = 0; attempt < 64; attempt++)
        {
            skipBytes(skip);
            int n = handle.read(buffer, 0, buffer.length);
            if (n <= 0)
            {
                break;
            }
            int index = findSync(buffer, n);
            if (index >= 0)
            {
                skip += index;
                break;
            }
            skip += n - 1;
            handle.close();
            handle = opener.open(currentName);
        }
        handle.close();
        handle = opener.open(currentName);
        skipBytes(skip);
    }

    static int findSync(byte[] data, int length)
    {
        for (int i = 0; i + 1 < length; i++)
        {
            if ((data[i] & 0xFF) == 0xFF && (data[i + 1] & 0xF6) == 0xF0)
            {
                return i;
            }
        }
        return -1;
    }
}
