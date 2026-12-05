package musictube.bb;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.PlayerListener;
import javax.microedition.media.control.VolumeControl;

import net.rim.device.api.system.Display;
import net.rim.device.api.ui.RotationListener;
import net.rim.device.api.ui.Ui;
import net.rim.device.api.ui.UiApplication;

import musictube.core.media.Fmp4ToAdts;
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
    private int playIndex;
    private boolean advancing;
    private boolean advancePending;
    private boolean prefetching;
    private String prefetchFailedUrl;
    private boolean prefetchLimitLogged;
    private volatile long playbackGen;
    private boolean playReported;
    private long partOffsetMs;
    private long partDurationMs;
    private long pendingSeekMs = -1;
    // BBOS allows only one extra prefetched Player next to the playing one;
    // a third concurrent media session returns "Null Streaming Session".
    private final Player[] prefetched = new Player[1];
    private final String[] prefetchedUrls = new String[1];
    private final Hashtable partDurations = new Hashtable();
    private int volumeLevel = 100;

    public static void main(String[] args)
    {
        new MusicTubeApp().enterEventDispatcher();
    }

    private MusicTubeApp()
    {
        line("display: " + Display.getWidth() + "x" + Display.getHeight() +
            " orientation=" + Display.getOrientation());
        try
        {
            Ui.getUiEngineInstance().addRotationListener(new RotationListener()
            {
                public void displayRotated(int direction)
                {
                    line("rotated: " + direction + " " + Display.getWidth() + "x" +
                        Display.getHeight());
                }
            });
        }
        catch (Throwable ignored)
        {
        }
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
        playIndex = 0;
        partOffsetMs = 0;
        partDurationMs = 0;
        pendingSeekMs = -1;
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

    /** Follows the OS volume, e.g. when a volume-key change never reaches our listener. */
    public void syncVolume()
    {
        Player p = player;
        if (p == null)
        {
            return;
        }
        try
        {
            VolumeControl vc = (VolumeControl)p.getControl("VolumeControl");
            if (vc != null)
            {
                int level = vc.getLevel();
                if (level >= 0 && level <= 100)
                {
                    volumeLevel = level;
                }
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    public long positionMs()
    {
        syncVolume();
        Player p = player;
        if (p == null)
        {
            return 0;
        }
        try
        {
            long value = p.getMediaTime();
            return partOffsetMs + (value < 0 ? 0 : value / 1000);
        }
        catch (Throwable t)
        {
            return 0;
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
                return partOffsetMs + (value < 0 ? 0 : value / 1000);
            }
            catch (Throwable ignored)
            {
            }
        }
        return 0;
    }

    /**
     * Jumps to ms. Parts are separate media files: a seek inside the current
     * part is a plain setMediaTime, anything else re-opens the part that holds
     * the target and applies the offset once it is the playing player.
     */
    public void seekTo(long ms)
    {
        ChunkProducer p = producer;
        Player cur = player;
        if (p == null || cur == null)
        {
            return;
        }
        long duration = durationMs();
        if (ms < 0)
        {
            ms = 0;
        }
        if (duration > 0 && ms > duration)
        {
            ms = duration;
        }
        int target = -1;
        long partStart = 0;
        long within = 0;
        synchronized (p)
        {
            long acc = 0;
            long lastStart = 0;
            int count = p.parts.size();
            for (int i = 0; i < count; i++)
            {
                String path = (String)p.parts.elementAt(i);
                Long saved = (Long)partDurations.get(path);
                long partMs = saved == null ? 0 : saved.longValue();
                if (ms < acc + partMs)
                {
                    target = i;
                    partStart = acc;
                    within = ms - acc;
                    break;
                }
                lastStart = acc;
                acc += partMs;
            }
            if (target < 0 && count > 0)
            {
                // Past every produced part: clamp to the end of the last one.
                target = count - 1;
                partStart = lastStart;
                within = acc - lastStart;
            }
        }
        if (target < 0)
        {
            return;
        }
        if (target == playIndex - 1)
        {
            try
            {
                cur.setMediaTime(within * 1000);
            }
            catch (Throwable t)
            {
                line("seek failed: " + describe(t));
            }
            partOffsetMs = partStart;
            return;
        }
        synchronized (this)
        {
            if (producer != p)
            {
                return;
            }
            stopPlayer();
            closePrefetched();
            playIndex = target;
            partOffsetMs = partStart;
            partDurationMs = 0;
            pendingSeekMs = within;
        }
        line("seek to part " + (target + 1) + " +" + within + " ms");
        new Thread()
        {
            public void run()
            {
                playNext();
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

    /** Number of prefetched part players currently ready (0..1). */
    public String prefetchSummary()
    {
        int count = 0;
        synchronized (this)
        {
            for (int i = 0; i < prefetched.length; i++)
            {
                if (prefetched[i] != null)
                {
                    count++;
                }
            }
        }
        return count + "/" + prefetched.length;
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
            playIndex = 0;
            playNext();
            setStatus("Playing");
            uploadReport("start");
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

    private Player createPartPlayer(String path) throws Exception
    {
        try
        {
            return Manager.createPlayer(new PartDataSource(path));
        }
        catch (Throwable first)
        {
            line("datasource failed, stream fallback: " + describe(first));
            byte[] data = readFile(path);
            return Manager.createPlayer(new java.io.ByteArrayInputStream(data), "audio/aac");
        }
    }

    private static byte[] readFile(String path) throws IOException
    {
        FileConnection f = (FileConnection)Connector.open(path, Connector.READ);
        try
        {
            InputStream in = f.openInputStream();
            try
            {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0)
                {
                    out.write(buffer, 0, n);
                }
                return out.toByteArray();
            }
            finally
            {
                try { in.close(); } catch (Throwable ignored) { }
            }
        }
        finally
        {
            try { f.close(); } catch (Throwable ignored) { }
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

    /** Plays the next produced chunk, waiting for the producer if necessary. */
    private void playNext()
    {
        synchronized (this)
        {
            if (advancing)
            {
                advancePending = true;
                line("advance re-entry ignored");
                return;
            }
            advancing = true;
        }
        try
        {
            playNextInternal();
        }
        catch (IllegalMonitorStateException e)
        {
            line("advance monitor: " + describe(e));
            synchronized (this)
            {
                advancePending = true;
            }
        }
        catch (Throwable t)
        {
            line("advance failed: " + describe(t));
            synchronized (this)
            {
                advancePending = true;
            }
        }
        finally
        {
            boolean again;
            synchronized (this)
            {
                advancing = false;
                again = advancePending;
                advancePending = false;
            }
            if (again)
            {
                retryAdvance();
            }
        }
    }

    /** Re-runs playNext only if nothing is playing; avoids skipping a part. */
    private void retryAdvance()
    {
        new Thread()
        {
            public void run()
            {
                try
                {
                    Thread.sleep(150);
                }
                catch (InterruptedException ignored)
                {
                }
                boolean needed;
                synchronized (MusicTubeApp.this)
                {
                    needed = producer != null && player == null;
                }
                if (needed)
                {
                    playNext();
                }
            }
        }.start();
    }

    private void playNextInternal()
    {
        ChunkProducer p = producer;
        if (p == null)
        {
            return;
        }
        partOffsetMs += partDurationMs;
        partDurationMs = 0;
        String url;
        synchronized (p)
        {
            while (playIndex >= p.parts.size() && !p.done && p.error == null &&
                producer == p)
            {
                try
                {
                    p.wait();
                }
                catch (InterruptedException ignored)
                {
                }
            }
            if (producer != p)
            {
                line("stale advance dropped");
                return;
            }
            if (p.error != null)
            {
                line("playback failed: " + p.error);
                setStatus("Playback failed");
                producer = null;
                stopPlayer();
                closePrefetched();
                deleteParts(p);
                partDurations.clear();
                uploadReport("fail");
                return;
            }
            if (playIndex >= p.parts.size())
            {
                if (queue != null && queueIndex + 1 < queue.size())
                {
                    int index = queueIndex + 1;
                    playTrack((Track)queue.elementAt(index), queue, index);
                    return;
                }
                setStatus("Finished");
                stopPlayer();
                closePrefetched();
                deleteParts(p);
                producer = null;
                uploadReport("done");
                return;
            }
            url = (String)p.parts.elementAt(playIndex++);
        }
        Player next = null;
        boolean reused = false;
        try
        {
            synchronized (this)
            {
                for (int i = 0; i < prefetched.length; i++)
                {
                    if (prefetchedUrls[i] != null && prefetched[i] != null &&
                        prefetchedUrls[i].equals(url))
                    {
                        next = prefetched[i];
                        prefetched[i] = null;
                        prefetchedUrls[i] = null;
                        reused = true;
                        break;
                    }
                }
            }
            stopPlayer();
            if (producer != p)
            {
                closeQuietly(next);
                line("stale advance discarded");
                return;
            }
            // The part just finished is two behind the new playIndex and is no
            // longer referenced by the prefetch slots, so it is safe to delete.
            if (playIndex >= 2)
            {
                int finished = playIndex - 2;
                if (finished < p.parts.size())
                {
                    deleteFileQuietly((String)p.parts.elementAt(finished));
                    line("deleted part " + (finished + 1));
                }
            }
            if (next == null)
            {
                next = createPartPlayer(url);
                next.realize();
                next.prefetch();
            }
            synchronized (this)
            {
                if (producer != p)
                {
                    closeQuietly(next);
                    line("stale part dropped");
                    return;
                }
                next.addPlayerListener(this);
                long partDuration = next.getDuration();
                if (partDuration > 0)
                {
                    partDurationMs = partDuration / 1000;
                }
                else
                {
                    Long saved = (Long)partDurations.get(url);
                    partDurationMs = saved == null ? 0 : saved.longValue();
                }
                VolumeControl volume = (VolumeControl)next.getControl("VolumeControl");
                if (volume != null)
                {
                    try
                    {
                        // Never force a level here: setLevel(100) at every part
                        // start resets the user's OS volume. Follow the device.
                        int level = volume.getLevel();
                        if (level >= 0 && level <= 100)
                        {
                            volumeLevel = level;
                        }
                    }
                    catch (Throwable ignored)
                    {
                    }
                }
                next.start();
                player = next;
                if (pendingSeekMs >= 0)
                {
                    try
                    {
                        // MMAPI media time is microseconds.
                        next.setMediaTime(pendingSeekMs * 1000);
                    }
                    catch (Throwable t)
                    {
                        line("seek failed: " + describe(t));
                    }
                    pendingSeekMs = -1;
                }
            }
            line("playing part " + playIndex + (reused ? " (prefetched)" : ""));
            setStatus("Playing");
            prefetchNext();
            schedulePlayReport();
        }
        catch (Throwable t)
        {
            if (next != null && next != player)
            {
                closeQuietly(next);
            }
            line("part " + playIndex + " failed: " + describe(t));
            partDurationMs = 0;
            deleteFileQuietly(url);
            dropPrefetched(url);
            synchronized (this)
            {
                advancePending = true;
            }
        }
    }

    /** Uploads one playback report after the prefetch slot has had time to fill. */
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

    /**
     * Prefetches at most one Player, for the next part only. BBOS keeps one
     * extra media session alive beside the playing one; asking for a third
     * returns "Null Streaming Session Returned" and burns CPU in retries.
     * The producer keeps downloading/converting two parts ahead regardless.
     */
    private void prefetchNext()
    {
        ChunkProducer p = producer;
        if (p == null)
        {
            return;
        }
        String url;
        int index;
        synchronized (p)
        {
            index = playIndex;
            url = index < p.parts.size() ? (String)p.parts.elementAt(index) : null;
        }
        int slot;
        synchronized (this)
        {
            if (producer != p)
            {
                line("prefetch skipped: stale producer");
                return;
            }
            if (prefetching || url == null)
            {
                return;
            }
            for (int i = 0; i < prefetched.length; i++)
            {
                if (prefetched[i] != null)
                {
                    // Already one extra session; never open another.
                    return;
                }
            }
            if (isPrefetched(url))
            {
                return;
            }
            if (url.equals(prefetchFailedUrl))
            {
                // Hold off until playIndex moves or a new track starts; the
                // 500 ms tick must not retry the same failing URL.
                return;
            }
            if (!prefetchLimitLogged)
            {
                prefetchLimitLogged = true;
                line("prefetch: one session only (BBOS limit)");
            }
            slot = freeSlot();
            if (slot < 0)
            {
                return;
            }
            prefetching = true;
            // Reserve the URL while the Player is created outside the lock.
            prefetchedUrls[slot] = url;
        }
        Player created = null;
        try
        {
            created = createPartPlayer(url);
            created.realize();
            created.prefetch();
            boolean keep;
            synchronized (this)
            {
                keep = producer == p && playIndex == index &&
                    url.equals(prefetchedUrls[slot]);
                if (keep)
                {
                    prefetched[slot] = created;
                }
                else
                {
                    prefetchedUrls[slot] = null;
                }
            }
            if (!keep)
            {
                closeQuietly(created);
                return;
            }
            line("prefetch part " + (index + 1));
        }
        catch (Throwable t)
        {
            synchronized (this)
            {
                if (url.equals(prefetchedUrls[slot]))
                {
                    prefetchedUrls[slot] = null;
                }
                if (producer == p)
                {
                    prefetchFailedUrl = url;
                }
            }
            closeQuietly(created);
            line("prefetch deferred: " + describe(t));
        }
        finally
        {
            synchronized (this)
            {
                prefetching = false;
            }
        }
    }

    private boolean isPrefetched(String url)
    {
        for (int i = 0; i < prefetchedUrls.length; i++)
        {
            if (url.equals(prefetchedUrls[i]))
            {
                return true;
            }
        }
        return false;
    }

    /** Closes and forgets a prefetched player for a part that cannot be used. */
    private void dropPrefetched(String url)
    {
        if (url == null)
        {
            return;
        }
        synchronized (this)
        {
            for (int i = 0; i < prefetched.length; i++)
            {
                if (url.equals(prefetchedUrls[i]))
                {
                    Player old = prefetched[i];
                    prefetched[i] = null;
                    prefetchedUrls[i] = null;
                    closeQuietly(old);
                }
            }
        }
    }

    private int freeSlot()
    {
        for (int i = 0; i < prefetched.length; i++)
        {
            if (prefetched[i] == null)
            {
                return i;
            }
        }
        return -1;
    }

    public void ensurePrefetch()
    {
        prefetchNext();
    }

    private synchronized void closePrefetched()
    {
        for (int i = 0; i < prefetched.length; i++)
        {
            Player p = prefetched[i];
            prefetched[i] = null;
            prefetchedUrls[i] = null;
            closeQuietly(p);
        }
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
        boolean ended = PlayerListener.END_OF_MEDIA.equals(event);
        boolean error = PlayerListener.ERROR.equals(event);
        if (!ended && !error)
        {
            return;
        }
        if (error)
        {
            line("player error: " + data);
        }
        synchronized (this)
        {
            if (p != player)
            {
                line("stale end event ignored");
                return;
            }
        }
        new Thread()
        {
            public void run()
            {
                try
                {
                    playNext();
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
            playIndex = 0;
            pendingSeekMs = -1;
            prefetchFailedUrl = null;
            stopPlayer();
            closePrefetched();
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
        partDurations.clear();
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
        partDurations.remove(url);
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
    private final class ChunkProducer implements Runnable
    {
        private final StreamInfo info;
        private final HttpTransport transport;
        private final String dir;
        private final String id;
        final Vector parts = new Vector();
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
                            partDurations.put(part, new Long(partMs));
                            parts.addElement(part);
                            notifyAll();
                        }
                        line("part " + (index + 1) + ": " + adts.size() +
                            " bytes, next offset " + (offset + consumed));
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




