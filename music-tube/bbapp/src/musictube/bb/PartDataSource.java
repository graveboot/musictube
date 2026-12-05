package musictube.bb;

import java.io.IOException;
import java.io.InputStream;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.media.Control;
import javax.microedition.media.protocol.ContentDescriptor;
import javax.microedition.media.protocol.DataSource;
import javax.microedition.media.protocol.SourceStream;

/**
 * DataSource over a downloaded ADTS part. The parts use a non-media
 * extension (.mta) so the native music library never indexes them.
 */
public final class PartDataSource extends DataSource
{
    private final String path;
    private final ContentDescriptor cd = new ContentDescriptor("audio/aac");
    private FileConnection file;
    private InputStream in;
    private long size;
    private long pos;
    private PartStream stream;

    public PartDataSource(String path)
    {
        super(path);
        this.path = path;
    }

    public String getContentType()
    {
        return "audio/aac";
    }

    public void connect() throws IOException
    {
        disconnect();
        file = (FileConnection)Connector.open(path, Connector.READ);
        size = file.fileSize();
        in = file.openInputStream();
        pos = 0;
    }

    public void disconnect()
    {
        if (in != null)
        {
            try { in.close(); } catch (Throwable ignored) { }
            in = null;
        }
        if (file != null)
        {
            try { file.close(); } catch (Throwable ignored) { }
            file = null;
        }
    }

    public void start() throws IOException
    {
    }

    public void stop() throws IOException
    {
    }

    public SourceStream[] getStreams()
    {
        if (stream == null)
        {
            stream = new PartStream();
        }
        return new SourceStream[] { stream };
    }

    public Control getControl(String type)
    {
        return null;
    }

    public Control[] getControls()
    {
        return new Control[0];
    }

    private final class PartStream implements SourceStream
    {
        public ContentDescriptor getContentDescriptor()
        {
            return cd;
        }

        public long getContentLength()
        {
            return size;
        }

        public int getTransferSize()
        {
            return 8192;
        }

        public int read(byte[] buffer, int offset, int length) throws IOException
        {
            if (in == null)
            {
                return -1;
            }
            int n = in.read(buffer, offset, length);
            if (n > 0)
            {
                pos += n;
            }
            return n;
        }

        public int getSeekType()
        {
            return SourceStream.RANDOM_ACCESSIBLE;
        }

        public long seek(long where) throws IOException
        {
            if (file == null)
            {
                throw new IOException("not connected");
            }
            if (where < 0)
            {
                where = 0;
            }
            if (where > size)
            {
                where = size;
            }
            if (in != null)
            {
                try { in.close(); } catch (Throwable ignored) { }
                in = null;
            }
            in = file.openInputStream();
            long skipped = 0;
            while (skipped < where)
            {
                long n = in.skip(where - skipped);
                if (n <= 0)
                {
                    int b = in.read();
                    if (b < 0)
                    {
                        break;
                    }
                    skipped++;
                }
                else
                {
                    skipped += n;
                }
            }
            pos = skipped;
            return pos;
        }

        public long tell()
        {
            return pos;
        }

        public Control getControl(String type)
        {
            return null;
        }

        public Control[] getControls()
        {
            return new Control[0];
        }
    }
}
