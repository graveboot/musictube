package retrotls.compat;

/**
 * ByteBuffer replacement for CLDC 1.1.
 *
 * Only the operations the TLS record layer performs are implemented: allocate,
 * bulk put/get, position/limit manipulation, flip, compact, clear and the
 * backing-array accessors. There is no charset machinery, no direct buffers and
 * no byte order beyond big-endian, which is all TLS needs.
 */
public class ByteBuffer
{
    private final byte[] buffer;
    private int position;
    private int limit;

    private ByteBuffer(byte[] buffer)
    {
        this.buffer = buffer;
        this.limit = buffer.length;
    }

    public static ByteBuffer allocate(int capacity)
    {
        if (capacity < 0)
        {
            throw new IllegalArgumentException("negative capacity");
        }
        return new ByteBuffer(new byte[capacity]);
    }

    public static ByteBuffer wrap(byte[] array)
    {
        return new ByteBuffer(array);
    }

    public int capacity()
    {
        return buffer.length;
    }

    public int position()
    {
        return position;
    }

    public ByteBuffer position(int newPosition)
    {
        if (newPosition < 0 || newPosition > limit)
        {
            throw new IllegalArgumentException("position out of range");
        }
        position = newPosition;
        return this;
    }

    public int limit()
    {
        return limit;
    }

    public ByteBuffer limit(int newLimit)
    {
        if (newLimit < 0 || newLimit > buffer.length)
        {
            throw new IllegalArgumentException("limit out of range");
        }
        limit = newLimit;
        if (position > limit)
        {
            position = limit;
        }
        return this;
    }

    public int remaining()
    {
        return limit - position;
    }

    public boolean hasRemaining()
    {
        return position < limit;
    }

    public ByteBuffer clear()
    {
        position = 0;
        limit = buffer.length;
        return this;
    }

    public ByteBuffer flip()
    {
        limit = position;
        position = 0;
        return this;
    }

    public ByteBuffer rewind()
    {
        position = 0;
        return this;
    }

    public ByteBuffer compact()
    {
        int remaining = limit - position;
        System.arraycopy(buffer, position, buffer, 0, remaining);
        position = remaining;
        limit = buffer.length;
        return this;
    }

    public byte get()
    {
        if (position >= limit)
        {
            throw new java.util.NoSuchElementException("buffer underflow");
        }
        return buffer[position++];
    }

    public ByteBuffer put(byte b)
    {
        if (position >= limit)
        {
            throw new java.util.NoSuchElementException("buffer overflow");
        }
        buffer[position++] = b;
        return this;
    }

    public ByteBuffer get(byte[] dst, int offset, int length)
    {
        if (length > remaining())
        {
            throw new java.util.NoSuchElementException("buffer underflow");
        }
        System.arraycopy(buffer, position, dst, offset, length);
        position += length;
        return this;
    }

    public ByteBuffer get(byte[] dst)
    {
        return get(dst, 0, dst.length);
    }

    public ByteBuffer put(byte[] src, int offset, int length)
    {
        if (length > remaining())
        {
            throw new java.util.NoSuchElementException("buffer overflow");
        }
        System.arraycopy(src, offset, buffer, position, length);
        position += length;
        return this;
    }

    public ByteBuffer put(byte[] src)
    {
        return put(src, 0, src.length);
    }

    public ByteBuffer put(ByteBuffer src)
    {
        int n = src.remaining();
        if (n > remaining())
        {
            throw new java.util.NoSuchElementException("buffer overflow");
        }
        src.get(buffer, position, n);
        position += n;
        return this;
    }

    public byte[] array()
    {
        return buffer;
    }

    public int arrayOffset()
    {
        return 0;
    }

    public ByteBuffer duplicate()
    {
        ByteBuffer d = new ByteBuffer(buffer);
        d.position = position;
        d.limit = limit;
        return d;
    }
}
