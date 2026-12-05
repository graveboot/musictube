package musictube.bb;

import java.io.IOException;
import java.io.InputStream;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;

import musictube.core.media.PartHandle;
import musictube.core.media.PartOpener;

/** Binds the pure PartStream to BBOS file connections. */
final class FilePartOpener implements PartOpener
{
    public PartHandle open(String name) throws IOException
    {
        FileConnection file = (FileConnection)Connector.open(name, Connector.READ);
        InputStream in;
        try
        {
            in = file.openInputStream();
        }
        catch (IOException e)
        {
            try { file.close(); } catch (Throwable ignored) { }
            throw e;
        }
        return new FilePartHandle(file, in);
    }

    private static final class FilePartHandle implements PartHandle
    {
        private final FileConnection file;
        private final InputStream in;

        FilePartHandle(FileConnection file, InputStream in)
        {
            this.file = file;
            this.in = in;
        }

        public int read(byte[] buffer, int offset, int length) throws IOException
        {
            return in.read(buffer, offset, length);
        }

        public long skip(long count) throws IOException
        {
            return in.skip(count);
        }

        public void close()
        {
            try { in.close(); } catch (Throwable ignored) { }
            try { file.close(); } catch (Throwable ignored) { }
        }
    }
}
