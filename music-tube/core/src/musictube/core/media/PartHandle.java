package musictube.core.media;

import java.io.IOException;

/** Random-access byte source for one part. Implemented over FileConnection. */
public interface PartHandle
{
    int read(byte[] buffer, int offset, int length) throws IOException;

    long skip(long count) throws IOException;

    void close();
}
