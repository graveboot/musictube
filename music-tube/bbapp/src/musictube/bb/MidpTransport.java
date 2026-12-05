package musictube.bb;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Timer;
import java.util.TimerTask;

import javax.microedition.io.Connector;
import javax.microedition.io.SocketConnection;

import retrotls.Transport;

/**
 * Transport over MIDP SocketConnection. The route suffix (e.g. ";interface=wifi")
 * is required on BBOS: unrouted connections fail with "APN is not specified".
 *
 * Timeouts (review M-2): MIDP sockets have none, so a stalled or hostile peer
 * would block a thread forever. Connect runs in a helper thread and is abandoned
 * at the deadline (a late connection is closed by the helper); each read arms a
 * watchdog that closes the socket at the deadline, which makes the blocked read
 * throw.
 */
public final class MidpTransport implements Transport
{
    private static final Timer WATCHDOG = new Timer();

    private final String routeSuffix;
    private SocketConnection conn;
    private InputStream in;
    private OutputStream out;
    private int readTimeoutMs = 30000;

    public MidpTransport(String routeSuffix)
    {
        this.routeSuffix = routeSuffix == null ? "" : routeSuffix;
    }

    public void connect(String host, int port, int connectTimeoutMs) throws IOException
    {
        final String url = "socket://" + host + ":" + port + routeSuffix;
        final Object[] result = new Object[1]; // SocketConnection or Throwable
        final boolean[] abandoned = new boolean[1];
        Thread t = new Thread()
        {
            public void run()
            {
                Object r;
                try
                {
                    r = Connector.open(url, Connector.READ_WRITE, true);
                }
                catch (Throwable e)
                {
                    r = e;
                }
                synchronized (result)
                {
                    if (abandoned[0])
                    {
                        if (r instanceof SocketConnection)
                        {
                            try
                            {
                                ((SocketConnection)r).close(); // caller gave up: do not leak it
                            }
                            catch (IOException ignored) { }
                        }
                        return;
                    }
                    result[0] = r;
                    result.notifyAll();
                }
            }
        };
        t.start();
        long deadline = System.currentTimeMillis() + (connectTimeoutMs > 0 ? connectTimeoutMs : 30000);
        synchronized (result)
        {
            while (result[0] == null)
            {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0)
                {
                    abandoned[0] = true;
                    throw new IOException("connect timed out after " + connectTimeoutMs + " ms");
                }
                try
                {
                    result.wait(left);
                }
                catch (InterruptedException e)
                {
                    abandoned[0] = true;
                    throw new IOException("connect interrupted");
                }
            }
        }
        if (result[0] instanceof IOException)
        {
            throw (IOException)result[0];
        }
        if (result[0] instanceof Throwable)
        {
            throw new IOException(((Throwable)result[0]).toString());
        }
        conn = (SocketConnection)result[0];
        in = conn.openInputStream();
        out = conn.openOutputStream();
    }

    public int read(byte[] buffer, int offset, int length) throws IOException
    {
        final SocketConnection c = conn;
        TimerTask kill = new TimerTask()
        {
            public void run()
            {
                try
                {
                    if (c != null) c.close(); // unblocks the stalled read with an IOException
                }
                catch (IOException ignored) { }
            }
        };
        WATCHDOG.schedule(kill, readTimeoutMs);
        try
        {
            return in.read(buffer, offset, length);
        }
        finally
        {
            kill.cancel();
        }
    }

    public void write(byte[] buffer, int offset, int length) throws IOException
    {
        out.write(buffer, offset, length);
    }

    public void flush() throws IOException
    {
        out.flush();
    }

    public void setReadTimeout(int timeoutMs)
    {
        if (timeoutMs > 0)
        {
            readTimeoutMs = timeoutMs;
        }
    }

    public void close()
    {
        try
        {
            if (in != null) in.close();
        }
        catch (IOException ignored) { }
        try
        {
            if (out != null) out.close();
        }
        catch (IOException ignored) { }
        try
        {
            if (conn != null) conn.close();
        }
        catch (IOException ignored) { }
        in = null;
        out = null;
        conn = null;
    }
}

