package musictube.bb;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Vector;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.PlayerListener;
import javax.microedition.media.control.VolumeControl;

import net.rim.device.api.system.Display;
import net.rim.device.api.ui.UiApplication;

import musictube.core.media.Fmp4ToAdts;
import musictube.core.media.PartQueue;
import musictube.core.media.SeekMath;
import musictube.core.model.StreamInfo;
import musictube.core.model.Track;
import musictube.core.net.HttpTransport;
import musictube.core.net.RangeFetcher;
import musictube.core.resolve.SearchResolver;
import musictube.core.resolve.VisionosResolver;

import retrotls.Clock;
import retrotls.Resolver;
import retrotls.RetroException;
import retrotls.TlsConfig;
import retrotls.core.CryptoFactory;
import retrotls.core.DohResolver;
import retrotls.core.RetroTlsClientImpl;
import retrotls.crypto.EntropySource;
import retrotls.crypto.JitterEntropySource;
import retrotls.crypto.RetroRandom;
import retrotls.x509.PathValidator;
import retrotls.x509.SignaturePolicy;
import retrotls.x509.TimeSource;
import retrotls.x509.TrustAnchorStore;
import retrotls.x509.X509Exception;

/**
 * First end-to-end music-tube app: resolve a video id through VISIONOS,
 * download the AAC fMP4 over TLS with Range requests, convert it to ADTS, and
 * play it with MMAPI.
 *
 * This is the download-then-play version; the streaming pipe comes next.
 */
public final class MusicTubeApp extends UiApplication implements PlayerListener
{
    private static final String ROUTE = ";deviceside=true;interface=wifi";

    public interface SearchCallback
    {
        void onResults(Vector tracks);

        void onError(String message);
    }

    private final StringBuffer report = new StringBuffer();
    private Thread worker;
    private volatile Player player;
    private JavaTls tls;
    private HttpTransport transport;
    private HttpTransport searchTransport;
    private HttpTransport artTransport;
    private VisionosResolver resolver;
    private SearchResolver searchResolver;
    private HomeScreen home;
    private ArtworkLoader artwork;
    private Track current;
    private Vector queue;
    private int queueIndex;
    private volatile boolean paused;
    private int playItag = 140;
    private ChunkProducer producer;
    private volatile long playbackGen;
    private long seekGen;
    private long seekBaseMs;
    private boolean playReported;
    private int volumeLevel = 100;
    private boolean volumeInitialized;

    public static void main(String[] args)
    {
        new MusicTubeApp().enterEventDispatcher();
    }

    private MusicTubeApp()
    {
        line("display: " + Display.getWidth() + "x" + Display.getHeight() +
            " orientation=" + Display.getOrientation());
        artwork = new ArtworkLoader(this);
        home = new HomeScreen(this);
        pushScreen(home);
        cleanLegacyRoots();
        new Thread()
        {
            public void run()
            {
                try
                {
                    warmUp();
                }
                catch (Throwable t)
                {
                    line("warmup failed: " + describe(t));
                }
            }
        }.start();
    }

    public void playTrack(final Track track, Vector list, int index)
    {
        if (track == null)
        {
            return;
        }
        stopAll();
        current = track;
        queue = list;
        queueIndex = index;
        PlayHistory.add(track);
        final long gen = ++playbackGen;
        playReported = false;
        seekBaseMs = 0;
        seekGen++;
        paused = false;
        worker = new Thread()
        {
            public void run()
            {
                try
                {
                    runAll(track.videoId, gen);
                }
                catch (Throwable t)
                {
                    line("FATAL " + describe(t));
                    setStatus("Playback failed");
                    uploadReport("fail");
                }
                worker = null;
            }
        };
        worker.start();
    }

    public int queuePosition()
    {
        return queueIndex + 1;
    }

    public int queueSize()
    {
        return queue == null ? 0 : queue.size();
    }

    public void search(final String query, final SearchCallback callback)
    {
        new Thread()
        {
            public void run()
            {
                try
                {
                    ensureTls();
                    if (searchTransport == null)
                    {
                        searchTransport = new RetroTlsHttpTransport(tls.newClient());
                    }
                    String visitor = VisitorCache.load();
                    if (visitor == null)
                    {
                        visitor = resolver.visitorData();
                        VisitorCache.save(visitor);
                    }
                    if (searchResolver == null)
                    {
                        searchResolver = new SearchResolver(searchTransport, visitor);
                    }
                    final Vector tracks = searchResolver.search(query);
                    line("search: " + tracks.size() + " tracks for " + query);
                    uploadReport("search");
                    invokeLater(new Runnable()
                    {
                        public void run()
                        {
                            callback.onResults(tracks);
                        }
                    });
                }
                catch (final Throwable t)
                {
                    line("search failed: " + describe(t));
                    uploadReport("fail");
                    invokeLater(new Runnable()
                    {
                        public void run()
                        {
                            callback.onError(describe(t));
                        }
                    });
                }
            }
        }.start();
    }

    public Track currentTrack()
    {
        return current;
    }

    public ArtworkLoader artwork()
    {
        return artwork;
    }

    public synchronized HttpTransport backgroundTransport()
    {
        if (artTransport == null)
        {
            artTransport = new RetroTlsHttpTransport(tls.newClient());
        }
        return artTransport;
    }

    public boolean isPaused()
    {
        return paused;
    }

    public int volumeLevel()
    {
        return volumeLevel;
    }

    public void adjustVolume(int delta)
    {
        int next = volumeLevel + delta;
        if (next < 0)
        {
            next = 0;
        }
        if (next > 100)
        {
            next = 100;
        }
        volumeLevel = next;
        volumeInitialized = true;
        if (player != null)
        {
            try
            {
                VolumeControl volume = (VolumeControl)player.getControl("VolumeControl");
                if (volume != null)
                {
                    volume.setLevel(volumeLevel);
                }
            }
            catch (Throwable ignored)
            {
            }
        }
        line("volume: " + volumeLevel);
        setStatus("Volume " + volumeLevel + "%");
    }

    public boolean isPlaybackActive()
    {
        return player != null;
    }

    public void activate()
    {
        super.activate();
        if (isPlaybackActive())
        {
            net.rim.device.api.ui.Screen active = getActiveScreen();
            if (!(active instanceof PlayerScreen))
            {
                pushScreen(new PlayerScreen(this));
            }
        }
    }

    public void togglePause()
    {
        Player p = player;
        if (p == null)
        {
            return;
        }
        try
        {
            if (paused)
            {
                p.start();
                paused = false;
            }
            else
            {
                p.stop();
                paused = true;
            }
            setStatus(paused ? "Paused" : "Playing");
        }
        catch (Throwable t)
        {
            line("pause failed: " + describe(t));
        }
    }

    public long positionMs()
    {
        Player p = player;
        if (p == null)
        {
            return seekBaseMs;
        }
        try
        {
            long value = p.getMediaTime();
            return seekBaseMs + (value < 0 ? 0 : value / 1000);
        }
        catch (Throwable t)
        {
            return seekBaseMs;
        }
    }

    public long durationMs()
    {
        Track track = current;
        if (track != null && track.durationSeconds > 0)
        {
            return track.durationSeconds * 1000;
        }
        Player p = player;
        if (p != null)
        {
            try
            {
                long value = p.getDuration();
                if (value > 0)
                {
                    return value / 1000;
                }
            }
            catch (Throwable ignored)
            {
            }
        }
        return 0;
    }

    /**
     * Seeks by rebuilding the player at the part and byte offset that matches
     * the target time. BBOS ignores setMediaTime on a stream whose final length
     * is unknown, so a byte offset is the reliable path. The new session keeps
     * reading all later parts continuously, so there is still no part gap.
     */
    public void seekTo(long ms)
    {
        ChunkProducer p = producer;
        if (p == null)
        {
            return;
        }
        long duration = durationMs();
        if (ms < 0)
        {
            ms = 0;
        }
        if (duration > 1000 && ms >= duration)
        {
            ms = duration - 1000;
        }

        int count;
        synchronized (p)
        {
            count = p.parts.size();
        }
        long[] durations = new long[count];
        long[] sizes = new long[count];
        for (int i = 0; i < count; i++)
        {
            durations[i] = p.partDurationMs(i);
            sizes[i] = p.partSize(i);
        }
        SeekMath.Target located = SeekMath.locate(durations, sizes, ms);
        if (located == null)
        {
            return;
        }
        final int startPart = located.part;
        final long startByte = located.byteOffset;
        final long baseMs = located.partStartMs + located.withinMs;
        final long gen = ++seekGen;
        final ChunkProducer source = p;
        synchronized (this)
        {
            if (producer != p)
            {
                return;
            }
            stopPlayer();
            seekBaseMs = baseMs;
        }
        line("seek: " + ms + " ms -> part " + (startPart + 1) + " +" +
            located.withinMs + " ms, byte " + startByte);
        setStatus("Seeking...");
        new Thread()
        {
            public void run()
            {
                try
                {
                    Player np = createTrackPlayer(source, startPart, startByte);
                    synchronized (MusicTubeApp.this)
                    {
                        if (producer != source || gen != seekGen)
                        {
                            closeQuietly(np);
                            return;
                        }
                        player = np;
                        paused = false;
                    }
                    setStatus("Playing");
                    line("seek ready");
                }
                catch (Throwable t)
                {
                    line("seek failed: " + describe(t));
                    setStatus("Seek failed");
                }
            }
        }.start();
    }

    public void stopPlayback()
    {
        stopAll();
        paused = false;
    }

    public void nextTrack()
    {
        if (queue != null && queueIndex + 1 < queue.size())
        {
            int index = queueIndex + 1;
            playTrack((Track)queue.elementAt(index), queue, index);
        }
    }

    public void previousTrack()
    {
        if (queue != null && queueIndex > 0)
        {
            int index = queueIndex - 1;
            playTrack((Track)queue.elementAt(index), queue, index);
        }
    }

    public void sendReport()
    {
        uploadReport("manual");
    }

    /** Adds a UI diagnostic line to the next uploaded report. */
    public void uiLine(String message)
    {
        line(message);
    }

    /** Uploads the accumulated log with the given tag. */
    public void reportUi(String tag)
    {
        uploadReport(tag);
    }

    /** Removes old leaked media files from both possible roots at startup. */
    private void cleanLegacyRoots()
    {
        new Thread()
        {
            public void run()
            {
                cleanDir("file:///store/home/user/musictube/");
                cleanDir("file:///SDCard/musictube/");
            }
        }.start();
    }

    private void runAll(String videoId, long gen)
    {
        line("platform: " + System.getProperty("microedition.platform"));
        line("video: " + videoId);

        try
        {
            ensureTls();
            resolver.setPreferredItag(playItag);
            setStatus("Loading...");
            long t0 = System.currentTimeMillis();
            String cached = VisitorCache.load();
            if (cached != null)
            {
                resolver.setVisitorData(cached);
                line("visitor: cached");
            }
            StreamInfo info;
            try
            {
                info = resolver.resolve(videoId);
            }
            catch (IOException first)
            {
                String message = first.getMessage();
                if (message != null && message.indexOf("playability") >= 0)
                {
                    line("cached visitor rejected; refreshing");
                    VisitorCache.clear();
                    resolver.setVisitorData(null);
                    info = resolver.resolve(videoId);
                }
                else
                {
                    throw first;
                }
            }
            VisitorCache.save(resolver.cachedVisitorData());
            line("resolve: visitor " + resolver.getVisitorMs() + " ms, player " +
                resolver.getPlayerMs() + " ms");
            line("title: " + info.title);
            line("author: " + info.author);
            line("itag: " + info.itag + " " + info.mimeType);
            line("bytes: " + info.contentLength + " duration: " + info.durationMs + " ms");
            line("media host: " + hostOf(info.url));
            line("resolved in " + (System.currentTimeMillis() - t0) + " ms");

            String dir = ensureDir();
            if (gen != playbackGen)
            {
                line("stale resolve dropped");
                return;
            }
            ChunkProducer mine = new ChunkProducer(info, transport, dir, videoId);
            producer = mine;
            new Thread(mine).start();
            synchronized (mine)
            {
                while (mine.parts.size() == 0 && !mine.done &&
                    mine.error == null && producer == mine)
                {
                    try
                    {
                        mine.wait();
                    }
                    catch (InterruptedException ignored)
                    {
                    }
                }
            }
            if (producer != mine || gen != playbackGen)
            {
                line("stale producer dropped");
                return;
            }
            if (mine.error != null)
            {
                throw new IOException(mine.error);
            }
            if (mine.parts.size() == 0)
            {
                throw new IOException("no playable chunks");
            }
            long tPlay = System.currentTimeMillis();
            Player built = createTrackPlayer(mine, 0, 0);
            line("player ready in " + (System.currentTimeMillis() - tPlay) + " ms");
            synchronized (this)
            {
                if (producer != mine || gen != playbackGen)
                {
                    closeQuietly(built);
                    line("stale player dropped");
                    return;
                }
                player = built;
            }
            paused = false;
            setStatus("Playing");
            line("playing continuous stream");
            schedulePlayReport();
        }
        catch (Throwable t)
        {
            line("FAIL " + describe(t));
            setStatus("Playback failed");

            uploadReport("fail");
            return;
        }
    }

    private synchronized void ensureTls() throws Exception
    {
        if (tls != null)
        {
            return;
        }
        long t0 = System.currentTimeMillis();
        tls = JavaTls.create();
        transport = new RetroTlsHttpTransport(tls.client);
        resolver = new VisionosResolver(transport);
        line("anchors: " + tls.anchorCount + " loaded " + tls.storeCount +
            ", doh " + tls.dohMs + " ms, tls setup " +
            (System.currentTimeMillis() - t0) + " ms");
    }

    private synchronized void warmUp() throws Exception
    {
        ensureTls();
        VisitorCache.save(resolver.visitorData());
        line("visitor prewarmed");
    }

    private static String hostOf(String url)
    {
        int scheme = url.indexOf("://");
        int start = scheme < 0 ? 0 : scheme + 3;
        int slash = url.indexOf('/', start);
        return slash < 0 ? url.substring(start) : url.substring(start, slash);
    }

    private static void writeFile(String url, byte[] data) throws IOException
    {
        FileConnection file = (FileConnection)Connector.open(url, Connector.READ_WRITE);
        try
        {
            if (file.exists())
            {
                file.delete();
            }
            file.create();
            try
            {
                file.setHidden(true);
            }
            catch (Throwable ignored)
            {
            }
            OutputStream out = file.openOutputStream();
            try
            {
                out.write(data);
            }
            finally
            {
                try { out.close(); } catch (Throwable ignored) { }
            }
        }
        finally
        {
            file.close();
        }
    }

    /**
     * Builds one Player over the whole track. All parts are behind a single
     * DataSource, so part boundaries are invisible to the media session.
     */
    private Player createTrackPlayer(PartQueue queue, int startPart,
        long startByte) throws Exception
    {
        TrackDataSource source = new TrackDataSource(queue, startPart, startByte);
        Player p = Manager.createPlayer(source);
        p.addPlayerListener(this);
        p.realize();
        p.prefetch();
        applyVolume(p);
        p.start();
        return p;
    }

    private void applyVolume(Player p)
    {
        try
        {
            VolumeControl volume = (VolumeControl)p.getControl("VolumeControl");
            if (volume == null)
            {
                line("volume: no VolumeControl");
                return;
            }
            if (!volumeInitialized)
            {
                int level = volume.getLevel();
                if (level >= 0 && level <= 100)
                {
                    volumeLevel = level;
                }
                volumeInitialized = true;
            }
            volume.setLevel(volumeLevel);
            line("volume applied: " + volumeLevel);
        }
        catch (Throwable t)
        {
            line("volume failed: " + describe(t));
        }
    }

    private static final int[] SAMPLE_RATES = { 96000, 88200, 64000, 48000,
        44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350 };

    /** Counts ADTS frames and returns their duration in milliseconds. */
    private static long adtsDurationMs(byte[] data, int freqIndex)
    {
        if (freqIndex < 0 || freqIndex >= SAMPLE_RATES.length)
        {
            return 0;
        }
        int frames = 0;
        int i = 0;
        while (i + 7 <= data.length)
        {
            if ((data[i] & 0xFF) != 0xFF || (data[i + 1] & 0xF0) != 0xF0)
            {
                break; // sync
            }
            int len = ((data[i + 3] & 0x03) << 11) |
                ((data[i + 4] & 0xFF) << 3) | ((data[i + 5] & 0xE0) >> 5);
            if (len < 7 || i + len > data.length)
            {
                break;
            }
            frames++;
            i += len;
        }
        if (frames == 0)
        {
            return 0;
        }
        return (long)frames * 1024L * 1000L / SAMPLE_RATES[freqIndex];
    }

    /**
     * Called when the single track player reaches end of media. The track is one
     * continuous stream, so this only happens after the whole song is played.
     */
    private void advanceTrack()
    {
        ChunkProducer p = producer;
        if (p == null)
        {
            return;
        }
        if (queue != null && queueIndex + 1 < queue.size())
        {
            int index = queueIndex + 1;
            line("track ended, next track");
            playTrack((Track)queue.elementAt(index), queue, index);
            return;
        }
        line("track ended");
        producer = null;
        synchronized (this)
        {
            stopPlayer();
        }
        deleteParts(p);
        setStatus("Finished");
        uploadReport("done");
        playbackGen++;
    }

    /** Uploads one playback report after playback has started. */
    private void schedulePlayReport()
    {
        if (playReported)
        {
            return;
        }
        playReported = true;
        new Thread()
        {
            public void run()
            {
                try
                {
                    Thread.sleep(8000);
                }
                catch (InterruptedException ignored)
                {
                }
                uploadReport("play");
            }
        }.start();
    }

    private void closeQuietly(Player p)
    {
        if (p == null)
        {
            return;
        }
        try { p.deallocate(); }
        catch (IllegalMonitorStateException e) { line("deallocate monitor: " + describe(e)); }
        catch (Throwable ignored) { }
        try { p.close(); }
        catch (IllegalMonitorStateException e) { line("close monitor: " + describe(e)); }
        catch (Throwable ignored) { }
    }

    public void playerUpdate(Player p, String event, Object data)
    {
        if (PlayerListener.ERROR.equals(event))
        {
            line("player error: " + data);
            synchronized (this)
            {
                if (p == player)
                {
                    setStatus("Playback error");
                    uploadReport("fail");
                }
            }
            return;
        }
        if (!PlayerListener.END_OF_MEDIA.equals(event))
        {
            return;
        }
        synchronized (this)
        {
            if (p != player)
            {
                line("stale end event ignored");
                return;
            }
        }
        line("end of media");
        new Thread()
        {
            public void run()
            {
                try
                {
                    advanceTrack();
                }
                catch (IllegalMonitorStateException e)
                {
                    line("end monitor: " + describe(e));
                }
                catch (Throwable t)
                {
                    line("end event failed: " + describe(t));
                }
            }
        }.start();
    }

    private void stopAll()
    {
        playbackGen++;
        ChunkProducer p = producer;
        producer = null;
        if (p != null)
        {
            synchronized (p)
            {
                p.stop = true;
                p.notifyAll();
            }
        }
        synchronized (this)
        {
            seekBaseMs = 0;
            seekGen++;
            stopPlayer();
        }
        final ChunkProducer dead = p;
        if (dead != null)
        {
            new Thread()
            {
                public void run()
                {
                    deleteParts(dead);
                }
            }.start();
        }
        setStatus("Stopped");
    }

    private void stopPlayer()
    {
        Player p = player;
        player = null;
        if (p != null)
        {
            try { p.stop(); }
            catch (IllegalMonitorStateException e) { line("stop monitor: " + describe(e)); }
            catch (Throwable ignored) { }
            closeQuietly(p);
        }
    }

    /** Deletes a downloaded part, swallowing every failure. */
    private void deleteFileQuietly(String url)
    {
        if (url == null)
        {
            return;
        }
        FileConnection file = null;
        try
        {
            file = (FileConnection)Connector.open(url, Connector.READ_WRITE);
            if (file.exists() && !file.isDirectory())
            {
                file.delete();
            }
        }
        catch (Throwable ignored)
        {
        }
        finally
        {
            if (file != null)
            {
                try { file.close(); } catch (Throwable ignored) { }
            }
        }
    }

    /** Deletes every downloaded part for a producer and clears the list. */
    private void deleteParts(ChunkProducer p)
    {
        if (p == null)
        {
            return;
        }
        int count = 0;
        synchronized (p)
        {
            int total = p.parts.size();
            for (int i = 0; i < total; i++)
            {
                deleteFileQuietly((String)p.parts.elementAt(i));
                count++;
            }
            p.parts.removeAllElements();
            p.sizes.removeAllElements();
            p.durations.removeAllElements();
        }
        if (count > 0)
        {
            line("cleanup: " + count + " files");
        }
    }

    /** Uploads the live report to the PC collector; never blocks playback. */
    private void uploadReport(final String tag)
    {
        if (!AppConfig.REPORT)
        {
            return;
        }
        final String body;
        synchronized (report)
        {
            body = report.toString();
        }
        final String name = "musictube-app-" + tag + "-" +
            System.currentTimeMillis() + ".txt";
        new Thread()
        {
            public void run()
            {
                String result = post("http://" + AppConfig.PC + ":8000/upload" + ROUTE,
                    name, body);
                line("upload(" + tag + "): " + result);
            }
        }.start();
    }

    private static String post(String url, String filename, String body)
    {
        javax.microedition.io.HttpConnection hc = null;
        OutputStream os = null;
        try
        {
            byte[] data = body.getBytes();
            hc = (javax.microedition.io.HttpConnection)Connector.open(url,
                Connector.READ_WRITE, true);
            hc.setRequestMethod(javax.microedition.io.HttpConnection.POST);
            hc.setRequestProperty("Content-Type", "text/plain");
            hc.setRequestProperty("X-Filename", filename);
            hc.setRequestProperty("Content-Length", Integer.toString(data.length));
            os = hc.openOutputStream();
            os.write(data);
            os.close();
            os = null;
            return "HTTP " + hc.getResponseCode();
        }
        catch (Throwable t)
        {
            return "failed: " + describe(t);
        }
        finally
        {
            if (os != null) { try { os.close(); } catch (Throwable ignored) { } }
            if (hc != null) { try { hc.close(); } catch (Throwable ignored) { } }
        }
    }

    /** Downloads and converts the fMP4 in fragment-sized pieces. */
    private final class ChunkProducer implements Runnable, PartQueue
    {
        private final StreamInfo info;
        private final HttpTransport transport;
        private final String dir;
        private final String id;
        final Vector parts = new Vector();
        final Vector sizes = new Vector();
        final Vector durations = new Vector();
        boolean done;
        String error;
        volatile boolean stop;

        ChunkProducer(StreamInfo info, HttpTransport transport, String dir, String id)
        {
            this.info = info;
            this.transport = transport;
            this.dir = dir;
            this.id = id;
        }

        public int partCount()
        {
            synchronized (this)
            {
                return parts.size();
            }
        }

        public String partAt(int index)
        {
            synchronized (this)
            {
                return index >= 0 && index < parts.size() ?
                    (String)parts.elementAt(index) : null;
            }
        }

        public long partSize(int index)
        {
            synchronized (this)
            {
                return index >= 0 && index < sizes.size() ?
                    ((Long)sizes.elementAt(index)).longValue() : -1L;
            }
        }

        public long partDurationMs(int index)
        {
            synchronized (this)
            {
                return index >= 0 && index < durations.size() ?
                    ((Long)durations.elementAt(index)).longValue() : 0L;
            }
        }

        public boolean isStopped()
        {
            return stop;
        }

        public boolean isDone()
        {
            synchronized (this)
            {
                return done;
            }
        }

        public String error()
        {
            synchronized (this)
            {
                return error;
            }
        }

        public void awaitPart(int index) throws InterruptedException
        {
            synchronized (this)
            {
                while (index >= parts.size() && !done && error == null && !stop)
                {
                    wait();
                }
            }
        }

        public void run()
        {
            try
            {
                long offset = 0;
                int index = 0;
                Fmp4ToAdts.Config config = null;
                while (!stop && (info.contentLength <= 0 || offset < info.contentLength))
                {
                    int want = index == 0 ? 320 * 1024 : 700 * 1024;
                    boolean produced = false;
                    while (!stop && !produced)
                    {
                        long end = info.contentLength > 0 ?
                            minLong(offset + want - 1, info.contentLength - 1) : -1;
                        ByteArrayOutputStream input = new ByteArrayOutputStream();
                        long got = RangeFetcher.fetchRange(info.url, offset, end, input,
                            transport, VisionosResolver.UA);
                        if (got <= 0)
                        {
                            throw new IOException("empty range at " + offset);
                        }
                        byte[] data = input.toByteArray();
                        if (config == null)
                        {
                            try
                            {
                                config = Fmp4ToAdts.readConfig(data, data.length);
                            }
                            catch (IOException e)
                            {
                                want = grow(want);
                                if (want < 0)
                                {
                                    throw e;
                                }
                                continue;
                            }
                        }
                        ByteArrayOutputStream adts = new ByteArrayOutputStream();
                        int consumed = Fmp4ToAdts.convertFragments(data, data.length, 0,
                            config, adts);
                        if (consumed == 0 || adts.size() == 0)
                        {
                            want = grow(want);
                            if (want < 0)
                            {
                                throw new IOException("no complete fragment at " + offset);
                            }
                            continue;
                        }
                        String part = dir + id + ".p" + index + ".mta";
                        byte[] partData = adts.toByteArray();
                        long partMs = adtsDurationMs(partData, config.frequencyIndex);
                        synchronized (this)
                        {
                            if (stop)
                            {
                                break;
                            }
                            writeFile(part, partData);
                            sizes.addElement(new Long(partData.length));
                            durations.addElement(new Long(partMs));
                            parts.addElement(part);
                            notifyAll();
                        }
                        line("part " + (index + 1) + ": " + partData.length +
                            " bytes, " + partMs + " ms, next offset " +
                            (offset + consumed));
                        offset += consumed;
                        index++;
                        produced = true;
                    }
                }
                synchronized (this)
                {
                    done = true;
                    notifyAll();
                }
            }
            catch (Throwable t)
            {
                synchronized (this)
                {
                    error = describe(t);
                    done = true;
                    notifyAll();
                }
            }
        }

        private int grow(int want)
        {
            int next = want * 2;
            return next > 1536 * 1024 ? -1 : next;
        }
    }

    private static long minLong(long a, long b)
    {
        return a < b ? a : b;
    }

    private static boolean validId(String id)
    {
        if (id == null || id.length() != 11)
        {
            return false;
        }
        for (int i = 0; i < id.length(); i++)
        {
            char c = id.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ||
                (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok)
            {
                return false;
            }
        }
        return true;
    }

    private String ensureDir() throws IOException
    {
        String[] roots = { "file:///store/home/user/musictube/", "file:///SDCard/musictube/" };
        Throwable last = null;
        for (int i = 0; i < roots.length; i++)
        {
            String root = roots[i];
            String cache = root + "cache/";
            FileConnection dir = null;
            try
            {
                FileConnection base = (FileConnection)Connector.open(root,
                    Connector.READ_WRITE);
                try
                {
                    if (!base.exists())
                    {
                        base.mkdir();
                    }
                }
                finally
                {
                    try { base.close(); } catch (Throwable ignored) { }
                }

                dir = (FileConnection)Connector.open(cache, Connector.READ_WRITE);
                if (!dir.exists())
                {
                    dir.mkdir();
                }
                try
                {
                    dir.setHidden(true);
                }
                catch (Throwable ignored)
                {
                }
                dir.close();
                dir = null;

                int cacheFiles = cleanDir(cache);
                int legacyFiles = cleanDir(root);
                line("cache dir: " + cache);
                line("cleanup: " + (cacheFiles + legacyFiles) + " files");
                return cache;
            }
            catch (Throwable t)
            {
                last = t;
                if (dir != null)
                {
                    try { dir.close(); } catch (Throwable ignored) { }
                }
            }
        }
        throw new IOException("no writable directory: " + describe(last));
    }

    /**
     * Deletes every regular file in dirUrl (no recursion) so abandoned audio
     * parts stop showing up in the native music library. Returns the count.
     */
    private int cleanDir(String dirUrl)
    {
        FileConnection dir = null;
        int deleted = 0;
        try
        {
            dir = (FileConnection)Connector.open(dirUrl, Connector.READ_WRITE);
            if (!dir.exists() || !dir.isDirectory())
            {
                return 0;
            }
            Enumeration names = dir.list();
            while (names.hasMoreElements())
            {
                String name = (String)names.nextElement();
                if (name == null || name.length() == 0 || name.endsWith("/"))
                {
                    continue;
                }
                FileConnection file = null;
                try
                {
                    file = (FileConnection)Connector.open(dirUrl + name,
                        Connector.READ_WRITE);
                    if (file.exists() && !file.isDirectory())
                    {
                        file.delete();
                        deleted++;
                    }
                }
                catch (Throwable ignored)
                {
                }
                finally
                {
                    if (file != null)
                    {
                        try { file.close(); } catch (Throwable ignored) { }
                    }
                }
            }
        }
        catch (Throwable t)
        {
            line("cleanup failed: " + describe(t));
        }
        finally
        {
            if (dir != null)
            {
                try { dir.close(); } catch (Throwable ignored) { }
            }
        }
        return deleted;
    }

    private static byte[][] readAnchors(String name) throws IOException
    {
        InputStream raw = MusicTubeApp.class.getResourceAsStream(name);
        if (raw == null)
        {
            throw new IOException("missing resource " + name);
        }
        DataInputStream in = new DataInputStream(raw);
        try
        {
            int count = in.readInt();
            byte[][] out = new byte[count][];
            for (int i = 0; i < count; i++)
            {
                int length = in.readInt();
                out[i] = new byte[length];
                in.readFully(out[i]);
            }
            return out;
        }
        finally
        {
            in.close();
        }
    }

    private static String describe(Throwable t)
    {
        return t == null ? "unknown" : t.getClass().getName() + ": " + t.getMessage();
    }

    // ------------------------------------------------------------- TLS setup ---

    private static final class JavaTls
    {
        RetroTlsClientImpl client;
        int anchorCount;
        int storeCount;
        long dohMs;
        TlsConfig config;
        CryptoFactory crypto;
        TrustAnchorStore store;
        DeviceClock clock;

        RetroTlsClientImpl newClient()
        {
            return new RetroTlsClientImpl(config, crypto,
                new PathValidator(store, new SignaturePolicy(false), clock), clock);
        }

        static JavaTls create() throws Exception
        {
            // The fork's SecureRandom refuses to produce output until a source is
            // installed. Seed the audited DRBG once, persist it in RMS, and route
            // every TLS random through it.
            JitterEntropySource entropy = new JitterEntropySource(1);
            final RetroRandom rng = new RetroRandom(new EntropySource[] { entropy },
                256 * JitterEntropySource.SAMPLES_PER_CREDITED_BIT, 120000L, 10000);
            rng.setSeedStore(new RmsSeedStore("musictube.seed"));
            try
            {
                rng.nextBytes(new byte[32]);
            }
            catch (retrotls.crypto.EntropyException e)
            {
                throw new IllegalStateException("entropy unavailable: " + e.getMessage());
            }
            retrotls.compat.SecureRandom.setSource(new retrotls.compat.SecureRandom.Source()
            {
                public void nextBytes(byte[] bytes)
                {
                    try
                    {
                        rng.nextBytes(bytes);
                    }
                    catch (retrotls.crypto.EntropyException e)
                    {
                        throw new IllegalStateException("entropy unavailable: " + e.getMessage());
                    }
                }
            });

            byte[][] anchors = readAnchors("/anchors.bin");
            TrustAnchorStore store = new TrustAnchorStore();
            for (int i = 0; i < anchors.length; i++)
            {
                try
                {
                    store.add(anchors[i]);
                }
                catch (X509Exception ignored)
                {
                }
            }
            final DeviceClock clock = new DeviceClock();
            final TlsConfig.TransportFactory transports = new TlsConfig.TransportFactory()
            {
                public retrotls.Transport create()
                {
                    return new MidpTransport(ROUTE);
                }
            };
            final CryptoFactory crypto = new CryptoFactory()
            {
                public org.bouncycastle.tls.crypto.TlsCrypto create()
                {
                    return new org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto(
                        new retrotls.compat.SecureRandom());
                }
            };
            PathValidator validator = new PathValidator(store, new SignaturePolicy(false), clock);

            // DoH bootstrap: 1.1.1.1 is an IP literal, so this client needs no DNS.
            // The platform resolver measured ~12.8 s per new host on the 9720.
            TlsConfig dohConfig = new TlsConfig.Builder()
                .trustAnchors(anchors)
                .clock(clock)
                .transportFactory(transports)
                .connectTimeoutMs(20000)
                .readTimeoutMs(30000)
                .maxResponseBodyBytes(64 * 1024)
                .redirectPolicy(TlsConfig.REDIRECT_NONE)
                .build();
            RetroTlsClientImpl dohClient = new RetroTlsClientImpl(dohConfig, crypto, validator, clock);
            final DohResolver doh = new DohResolver(dohClient, "https://1.1.1.1/dns-query");
            long dohStart = System.currentTimeMillis();
            Thread warm = doh.prewarm();
            try
            {
                warm.join();
            }
            catch (InterruptedException ignored)
            {
            }

            // Several clients (playback, search, artwork) share one DoH resolver;
            // its internal HTTP client is single-threaded, so serialize lookups.
            Resolver safeDoh = new Resolver()
            {
                public String resolve(String host) throws RetroException
                {
                    synchronized (doh)
                    {
                        return doh.resolve(host);
                    }
                }
            };

            TlsConfig config = new TlsConfig.Builder()
                .trustAnchors(anchors)
                .clock(clock)
                .transportFactory(transports)
                .connectTimeoutMs(20000)
                .readTimeoutMs(60000)
                .maxResponseBodyBytes(2 * 1024 * 1024)
                .redirectPolicy(TlsConfig.REDIRECT_NONE)
                .resolver(safeDoh)
                .build();

            JavaTls result = new JavaTls();
            result.anchorCount = anchors.length;
            result.storeCount = store.size();
            result.dohMs = System.currentTimeMillis() - dohStart;
            result.config = config;
            result.crypto = crypto;
            result.store = store;
            result.clock = clock;
            result.client = new RetroTlsClientImpl(config, crypto,
                new PathValidator(store, new SignaturePolicy(false), clock), clock);
            return result;
        }
    }

    static final class DeviceClock implements Clock, TimeSource
    {
        public long currentTimeMillis()
        {
            return System.currentTimeMillis();
        }

        public boolean isClockTrusted()
        {
            return true;
        }
    }

    // ------------------------------------------------------------- display ---

    private void line(String s)
    {
        synchronized (report)
        {
            report.append(s).append('\n');
        }
    }

    private void setStatus(final String s)
    {
        HomeScreen target = home;
        if (target != null)
        {
            target.setStatus(s);
        }
    }
}




