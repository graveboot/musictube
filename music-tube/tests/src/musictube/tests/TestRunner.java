package musictube.tests;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

import musictube.core.media.PartHandle;
import musictube.core.media.PartOpener;
import musictube.core.media.PartQueue;
import musictube.core.media.PartStream;
import musictube.core.media.SeekMath;
import musictube.core.net.ExpiredUrlException;
import musictube.core.net.HttpResponse;
import musictube.core.net.HttpTransport;
import musictube.core.net.RangeFetcher;

/**
 * Dependency-free test runner for the parts of MusicTube that must be correct
 * on every build: part concatenation, seek arithmetic, and media redirects.
 * Run with the desktop JDK against the classes compiled from music-tube/core.
 */
public final class TestRunner
{
    private static int passed;
    private static int failures;

    public static void main(String[] args) throws Exception
    {
        seekMath();
        partStreamConcatenatesParts();
        partStreamSeek();
        partStreamStartOffsetAlignsToFrame();
        partStreamWaitsForNextPart();

        rangeFetcherFollowsHttpsRedirect();
        rangeFetcherRefusesPlainHttpRedirect();
        rangeFetcherReportsExpiredUrl();
        rangeFetcherRejectsIgnoredRange();

        System.out.println();
        System.out.println("tests passed: " + passed + ", failed: " + failures);
        if (failures > 0)
        {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------- SeekMath ---

    private static void seekMath()
    {
        long[] durations = { 20000, 40000, 40000 };
        long[] sizes = { 320000, 650000, 650000 };

        SeekMath.Target t = SeekMath.locate(durations, sizes, 0);
        eq(0, t.part, "seek 0 part");
        eq(0, t.withinMs, "seek 0 within");
        eq(0, t.byteOffset, "seek 0 byte");

        t = SeekMath.locate(durations, sizes, 19999);
        eq(0, t.part, "seek end of part 1 part");
        eq(19999, t.withinMs, "seek end of part 1 within");
        eq(319984, t.byteOffset, "seek end of part 1 byte");

        t = SeekMath.locate(durations, sizes, 20000);
        eq(1, t.part, "seek part 2 boundary part");
        eq(20000, t.partStartMs, "seek part 2 boundary start");
        eq(0, t.withinMs, "seek part 2 boundary within");
        eq(0, t.byteOffset, "seek part 2 boundary byte");

        t = SeekMath.locate(durations, sizes, 30000);
        eq(1, t.part, "seek middle of part 2 part");
        eq(10000, t.withinMs, "seek middle of part 2 within");
        eq(162500, t.byteOffset, "seek middle of part 2 byte");

        t = SeekMath.locate(durations, sizes, 79999);
        eq(2, t.part, "seek late part part");
        eq(19999, t.withinMs, "seek late part within");
        eq(324983, t.byteOffset, "seek late part byte");

        t = SeekMath.locate(durations, sizes, 80000);
        eq(2, t.part, "seek 80s part");
        eq(20000, t.withinMs, "seek 80s within");
        eq(325000, t.byteOffset, "seek 80s byte");

        t = SeekMath.locate(durations, sizes, 100000);
        eq(2, t.part, "seek exact end clamps part");
        eq(649999, t.byteOffset, "seek exact end clamps byte");

        t = SeekMath.locate(durations, sizes, 999999);
        eq(2, t.part, "seek past end clamps part");
        eq(649999, t.byteOffset, "seek past end clamps byte");

        long[] sparseDurations = { 0, 10000 };
        long[] sparseSizes = { 0, 100 };
        t = SeekMath.locate(sparseDurations, sparseSizes, 5000);
        eq(1, t.part, "seek skips empty part");
        eq(5000, t.withinMs, "seek skips empty part within");
        eq(50, t.byteOffset, "seek skips empty part byte");

        check(SeekMath.locate(new long[0], new long[0], 0) == null,
            "seek with no parts returns null");
    }

    // ----------------------------------------------------------- PartStream ---

    private static void partStreamConcatenatesParts() throws Exception
    {
        MemoryQueue queue = threeParts();
        PartStream stream = new PartStream(queue, new MemoryOpener(queue), 0, 0);
        byte[] data = readAll(stream, 250);
        eq(250, data.length, "concat length");
        check(dataEquals(data, 0, 250), "concat bytes are continuous");
    }

    private static void partStreamSeek() throws Exception
    {
        MemoryQueue queue = threeParts();
        PartStream stream = new PartStream(queue, new MemoryOpener(queue), 0, 0);

        eq(150, stream.seek(150), "seek 150 position");
        eq(150, readOne(stream), "seek 150 byte");

        eq(100, stream.seek(100), "seek 100 position");
        eq(100, readOne(stream), "seek 100 byte");

        eq(249, stream.seek(249), "seek 249 position");
        eq(249, readOne(stream), "seek 249 byte");
        eq(-1, stream.read(new byte[8], 0, 8), "read past last byte");

        eq(0, stream.seek(0), "seek 0 position");
        eq(0, readOne(stream), "seek 0 byte");
    }

    private static void partStreamStartOffsetAlignsToFrame() throws Exception
    {
        byte[] part = new byte[64];
        for (int i = 0; i < part.length; i++)
        {
            part[i] = (byte)(i + 1);
        }
        part[9] = 0x00;
        part[10] = (byte)0xFF;
        part[11] = (byte)0xF1;

        MemoryQueue queue = new MemoryQueue();
        queue.add(part, 10000);
        queue.setDone();

        PartStream aligned = new PartStream(queue, new MemoryOpener(queue), 0, 9);
        eq(0xFF, readOne(aligned), "start offset aligns to sync high");
        eq(0xF1, readOne(aligned), "start offset aligns to sync low");

        PartStream fresh = new PartStream(queue, new MemoryOpener(queue), 0, 0);
        eq(1, readOne(fresh), "fresh stream starts at part zero");
    }

    private static void partStreamWaitsForNextPart() throws Exception
    {
        MemoryQueue queue = new MemoryQueue();
        queue.add(range(0, 99), 10000);
        final PartStream stream = new PartStream(queue, new MemoryOpener(queue), 0, 0);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(new Runnable()
        {
            public void run()
            {
                try
                {
                    byte[] buffer = new byte[16];
                    int n;
                    while (out.size() < 150)
                    {
                        int want = Math.min(buffer.length, 150 - out.size());
                        n = stream.read(buffer, 0, want);
                        if (n <= 0)
                        {
                            break;
                        }
                        out.write(buffer, 0, n);
                    }
                }
                catch (IOException ignored)
                {
                }
            }
        });
        reader.start();
        Thread.sleep(150);
        check(out.size() <= 100, "reader blocks at part boundary");
        queue.add(range(100, 199), 10000);
        reader.join(5000);
        check(!reader.isAlive(), "reader wakes for new part");
        eq(150, out.size(), "reader receives new part bytes");
        check(dataEquals(out.toByteArray(), 0, 150), "blocked read is continuous");
    }

    // --------------------------------------------------------- RangeFetcher ---

    private static void rangeFetcherFollowsHttpsRedirect() throws Exception
    {
        FakeTransport transport = new FakeTransport();
        transport.reply(302, "https://cdn.example/audio", null);
        transport.reply(206, null, range(0, 9));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long got = RangeFetcher.fetchRange("https://media.example/videoplayback", 0, 9,
            out, transport, "UA");
        eq(10, got, "redirect fetch bytes");
        check(dataEquals(out.toByteArray(), 0, 10), "redirect fetch body");
        eq("https://cdn.example/audio", transport.lastUrl, "redirect target used");
        eq("bytes=0-9", String.valueOf(transport.lastHeaders.get("Range")),
            "redirect keeps Range header");
    }

    private static void rangeFetcherRefusesPlainHttpRedirect() throws Exception
    {
        FakeTransport transport = new FakeTransport();
        transport.reply(302, "http://cdn.example/audio", null);
        boolean failed = false;
        try
        {
            RangeFetcher.fetchRange("https://media.example/videoplayback", 0, 9,
                new ByteArrayOutputStream(), transport, "UA");
        }
        catch (IOException e)
        {
            failed = true;
        }
        check(failed, "plain HTTP redirect refused");
    }

    private static void rangeFetcherReportsExpiredUrl() throws Exception
    {
        FakeTransport transport = new FakeTransport();
        transport.reply(403, null, new byte[0]);
        boolean expired = false;
        try
        {
            RangeFetcher.fetchRange("https://media.example/videoplayback", 0, 9,
                new ByteArrayOutputStream(), transport, "UA");
        }
        catch (ExpiredUrlException e)
        {
            expired = true;
        }
        catch (IOException e)
        {
            check(false, "403 must raise ExpiredUrlException");
            return;
        }
        check(expired, "403 maps to ExpiredUrlException");
    }

    private static void rangeFetcherRejectsIgnoredRange() throws Exception
    {
        FakeTransport transport = new FakeTransport();
        transport.reply(200, null, range(0, 99));
        boolean failed = false;
        try
        {
            RangeFetcher.fetchRange("https://media.example/videoplayback", 50, 99,
                new ByteArrayOutputStream(), transport, "UA");
        }
        catch (IOException e)
        {
            failed = true;
        }
        check(failed, "200 for a non-zero Range is rejected");
    }

    // -------------------------------------------------------------- helpers ---

    private static MemoryQueue threeParts()
    {
        MemoryQueue queue = new MemoryQueue();
        queue.add(range(0, 99), 10000);
        queue.add(range(100, 199), 10000);
        queue.add(range(200, 249), 5000);
        queue.setDone();
        return queue;
    }

    private static byte[] readAll(PartStream stream, int limit) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[7];
        int n;
        while (out.size() < limit && (n = stream.read(buffer, 0, buffer.length)) > 0)
        {
            check(n > 0, "read never returns zero");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static int readOne(PartStream stream) throws IOException
    {
        byte[] one = new byte[1];
        int n = stream.read(one, 0, 1);
        return n < 0 ? -1 : (one[0] & 0xFF);
    }

    private static byte[] range(int from, int to)
    {
        byte[] data = new byte[to - from + 1];
        for (int i = 0; i < data.length; i++)
        {
            data[i] = (byte)((from + i) & 0xFF);
        }
        return data;
    }

    private static boolean dataEquals(byte[] data, int from, int to)
    {
        if (data.length < to)
        {
            return false;
        }
        for (int i = from; i < to; i++)
        {
            if ((data[i] & 0xFF) != (i & 0xFF))
            {
                return false;
            }
        }
        return true;
    }

    private static void check(boolean condition, String name)
    {
        if (condition)
        {
            passed++;
            System.out.println("PASS " + name);
        }
        else
        {
            failures++;
            System.out.println("FAIL " + name);
        }
    }

    private static void eq(long expected, long actual, String name)
    {
        if (expected == actual)
        {
            passed++;
            System.out.println("PASS " + name);
        }
        else
        {
            failures++;
            System.out.println("FAIL " + name + " (expected " + expected +
                ", got " + actual + ")");
        }
    }

    private static void eq(String expected, String actual, String name)
    {
        if (expected == null ? actual == null : expected.equals(actual))
        {
            passed++;
            System.out.println("PASS " + name);
        }
        else
        {
            failures++;
            System.out.println("FAIL " + name + " (expected " + expected +
                ", got " + actual + ")");
        }
    }

    // ------------------------------------------------------------ test doubles ---

    static final class MemoryQueue implements PartQueue
    {
        private final Vector parts = new Vector();
        private final Vector durations = new Vector();
        private boolean done;
        private boolean stopped;
        private String error;

        synchronized void add(byte[] data, long durationMs)
        {
            parts.addElement(data);
            durations.addElement(new Long(durationMs));
            notifyAll();
        }

        synchronized void setDone()
        {
            done = true;
            notifyAll();
        }

        synchronized byte[] partData(int index)
        {
            return index >= 0 && index < parts.size() ?
                (byte[])parts.elementAt(index) : null;
        }

        public synchronized int partCount()
        {
            return parts.size();
        }

        public synchronized String partAt(int index)
        {
            return index >= 0 && index < parts.size() ? "p" + index : null;
        }

        public synchronized long partSize(int index)
        {
            byte[] data = partData(index);
            return data == null ? -1 : data.length;
        }

        public synchronized long partDurationMs(int index)
        {
            return index >= 0 && index < durations.size() ?
                ((Long)durations.elementAt(index)).longValue() : 0;
        }

        public synchronized boolean isDone()
        {
            return done;
        }

        public synchronized boolean isStopped()
        {
            return stopped;
        }

        public synchronized String error()
        {
            return error;
        }

        public synchronized void awaitPart(int index) throws InterruptedException
        {
            while (index >= parts.size() && !done && error == null && !stopped)
            {
                wait();
            }
        }
    }

    static final class MemoryOpener implements PartOpener
    {
        private final MemoryQueue queue;

        MemoryOpener(MemoryQueue queue)
        {
            this.queue = queue;
        }

        public PartHandle open(String name)
        {
            int index = Integer.parseInt(name.substring(1));
            return new ByteHandle(queue.partData(index));
        }
    }

    static final class ByteHandle implements PartHandle
    {
        private final byte[] data;
        private int index;

        ByteHandle(byte[] data)
        {
            this.data = data;
        }

        public int read(byte[] buffer, int offset, int length)
        {
            if (index >= data.length)
            {
                return -1;
            }
            int n = Math.min(length, data.length - index);
            System.arraycopy(data, index, buffer, offset, n);
            index += n;
            return n;
        }

        public long skip(long count)
        {
            int n = (int)Math.min(count, data.length - index);
            index += n;
            return n;
        }

        public void close()
        {
        }
    }

    static final class FakeTransport implements HttpTransport
    {
        private final Vector replies = new Vector();
        private int calls;
        String lastUrl;
        Hashtable lastHeaders;

        void reply(int status, String location, byte[] body)
        {
            Reply reply = new Reply();
            reply.status = status;
            reply.location = location;
            reply.body = body == null ? new byte[0] : body;
            replies.addElement(reply);
        }

        public HttpResponse execute(String method, String url, Hashtable headers,
            byte[] body)
        {
            lastUrl = url;
            lastHeaders = headers;
            if (calls >= replies.size())
            {
                throw new IllegalStateException("unexpected request " + calls);
            }
            Reply reply = (Reply)replies.elementAt(calls++);
            Hashtable responseHeaders = new Hashtable();
            if (reply.location != null)
            {
                responseHeaders.put("location", reply.location);
            }
            return new HttpResponse(reply.status, responseHeaders,
                new ByteArrayInputStream(reply.body), reply.body.length);
        }

        static final class Reply
        {
            int status;
            String location;
            byte[] body;
        }
    }
}
