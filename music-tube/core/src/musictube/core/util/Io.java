package musictube.core.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class Io
{
    private Io()
    {
    }

    public static byte[] readAll(InputStream in, int maxBytes) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) > 0)
        {
            total += read;
            if (total > maxBytes)
            {
                throw new IOException("response exceeded " + maxBytes + " bytes");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    public static String readUtf8(InputStream in, int maxBytes) throws IOException
    {
        return utf8(readAll(in, maxBytes));
    }

    /** CLDC 1.1 has no String(byte[], "UTF-8") on every VM; decode by hand. */
    public static String utf8(byte[] data)
    {
        StringBuffer out = new StringBuffer(data.length);
        int i = 0;
        while (i < data.length)
        {
            int b = data[i++] & 0xFF;
            if (b < 0x80)
            {
                out.append((char)b);
            }
            else if ((b & 0xE0) == 0xC0 && i < data.length)
            {
                int b2 = data[i++] & 0x3F;
                out.append((char)(((b & 0x1F) << 6) | b2));
            }
            else if ((b & 0xF0) == 0xE0 && i + 1 < data.length)
            {
                int b2 = data[i++] & 0x3F;
                int b3 = data[i++] & 0x3F;
                out.append((char)(((b & 0x0F) << 12) | (b2 << 6) | b3));
            }
            else if ((b & 0xF8) == 0xF0 && i + 2 < data.length)
            {
                int b2 = data[i++] & 0x3F;
                int b3 = data[i++] & 0x3F;
                int b4 = data[i++] & 0x3F;
                int code = ((b & 0x07) << 18) | (b2 << 12) | (b3 << 6) | b4;
                code -= 0x10000;
                out.append((char)(0xD800 + (code >> 10)));
                out.append((char)(0xDC00 + (code & 0x3FF)));
            }
            else
            {
                out.append('?');
            }
        }
        return out.toString();
    }
}
