package musictube.bb;

import javax.microedition.media.Control;
import javax.microedition.media.protocol.ContentDescriptor;
import javax.microedition.media.protocol.DataSource;
import javax.microedition.media.protocol.SourceStream;

import musictube.core.media.PartQueue;
import musictube.core.media.PartStream;

/**
 * MMAPI DataSource over a PartStream. The Player sees one continuous ADTS
 * track for the whole song, so part boundaries never stop or restart a media
 * session and cannot leave an audible gap.
 *
 * Reads block while the producer is still downloading, which keeps the stream
 * seamless at the download frontier instead of reporting end-of-media.
 */
final class TrackDataSource extends DataSource
{
    private final PartStream reader;
    private final ContentDescriptor cd = new ContentDescriptor("audio/aac");
    private TrackStream stream;

    TrackDataSource(PartQueue queue, int startPart, long startByte)
    {
        super("retrotls:track");
        reader = new PartStream(queue, new FilePartOpener(), startPart, startByte);
    }

    public String getContentType()
    {
        return "audio/aac";
    }

    public void connect()
    {
        reader.reset();
    }

    public void disconnect()
    {
        reader.close();
    }

    public void start()
    {
    }

    public void stop()
    {
    }

    public SourceStream[] getStreams()
    {
        if (stream == null)
        {
            stream = new TrackStream();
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

    private final class TrackStream implements SourceStream
    {
        public ContentDescriptor getContentDescriptor()
        {
            return cd;
        }

        public long getContentLength()
        {
            // The track is still being written, so the final length is unknown.
            return -1;
        }

        public int getTransferSize()
        {
            return 8192;
        }

        public int read(byte[] buffer, int offset, int length)
            throws java.io.IOException
        {
            return reader.read(buffer, offset, length);
        }

        public int getSeekType()
        {
            return SourceStream.RANDOM_ACCESSIBLE;
        }

        public long seek(long where) throws java.io.IOException
        {
            return reader.seek(where);
        }

        public long tell()
        {
            return reader.tell();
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
