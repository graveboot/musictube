package musictube.bb;

import java.util.Hashtable;
import java.util.Vector;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.system.EncodedImage;
import net.rim.device.api.ui.UiApplication;

import musictube.core.net.HttpResponse;
import musictube.core.util.Io;

/**
 * Sequential thumbnail loader. One worker thread, one TLS client, bounded
 * memory cache. Missing art simply leaves the placeholder in place.
 */
public final class ArtworkLoader
{
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_BYTES = 64 * 1024;

    private final MusicTubeApp app;
    private final Hashtable cache = new Hashtable();
    private final Hashtable covers = new Hashtable();
    private final Vector queue = new Vector();
    private final Vector pending = new Vector();
    private Thread worker;

    ArtworkLoader(MusicTubeApp app)
    {
        this.app = app;
    }

    public Bitmap get(String url)
    {
        if (url == null)
        {
            return null;
        }
        Object value = cache.get(url);
        return value instanceof Bitmap ? (Bitmap)value : null;
    }

    public Bitmap getCover(String url)
    {
        if (url == null)
        {
            return null;
        }
        Object value = covers.get(url);
        return value instanceof Bitmap ? (Bitmap)value : null;
    }

    public void request(final String url, final Runnable done)
    {
        request(url, done, false);
    }

    public void requestCover(final String url, final Runnable done)
    {
        request(url, done, true);
    }

    private void request(final String url, final Runnable done, boolean cover)
    {
        synchronized (this)
        {
            if (url == null || pending.contains(url) ||
                (cover ? covers.containsKey(url) : cache.containsKey(url)))
            {
                return;
            }
            if (pending.size() > 40)
            {
                return;
            }
            pending.addElement(url);
            Object[] item = new Object[] { url, done, cover ? Boolean.TRUE : Boolean.FALSE };
            if (cover)
            {
                queue.insertElementAt(item, 0);
            }
            else
            {
                queue.addElement(item);
            }
            if (worker == null)
            {
                worker = new Thread()
                {
                    public void run()
                    {
                        loop();
                    }
                };
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
            notifyAll();
        }
    }

    private void loop()
    {
        while (true)
        {
            String url;
            Runnable done;
            boolean cover;
            synchronized (this)
            {
                while (queue.size() == 0)
                {
                    try
                    {
                        wait();
                    }
                    catch (InterruptedException ignored)
                    {
                    }
                }
                Object[] item = (Object[])queue.elementAt(0);
                queue.removeElementAt(0);
                url = (String)item[0];
                done = (Runnable)item[1];
                cover = ((Boolean)item[2]).booleanValue();
            }
            try
            {
                Hashtable target = cover ? covers : cache;
                if (!target.containsKey(url))
                {
                    if (cover && covers.size() >= 2)
                    {
                        covers.clear();
                    }
                    if (!cover && cache.size() >= MAX_ENTRIES)
                    {
                        cache.clear();
                    }
                    HttpResponse response = app.backgroundTransport().execute(
                        "GET", url, null, null);
                    try
                    {
                        byte[] data = Io.readAll(response.body(), MAX_BYTES);
                        EncodedImage image = EncodedImage.createEncodedImage(data, 0, data.length);
                        target.put(url, image.getBitmap());
                    }
                    finally
                    {
                        response.close();
                    }
                }
            }
            catch (Throwable ignored)
            {
            }
            synchronized (this)
            {
                pending.removeElement(url);
            }
            if (done != null)
            {
                final Runnable callback = done;
                UiApplication.getUiApplication().invokeLater(new Runnable()
                {
                    public void run()
                    {
                        try
                        {
                            callback.run();
                        }
                        catch (Throwable ignored)
                        {
                        }
                    }
                });
            }
        }
    }
}

