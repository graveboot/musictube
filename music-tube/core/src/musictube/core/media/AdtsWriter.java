package musictube.core.media;

import java.io.IOException;
import java.io.OutputStream;

/** Writes the 7-byte ADTS header that BBOS MMAPI accepts as audio/aac. */
public final class AdtsWriter
{
    private AdtsWriter()
    {
    }

    public static void writeHeader(OutputStream out, int audioObjectType, int frequencyIndex,
        int channelConfig, int payloadLength) throws IOException
    {
        int frameLength = payloadLength + 7;
        if (frameLength > 0x1FFF)
        {
            throw new IOException("AAC frame too large for ADTS: " + frameLength);
        }
        // ADTS profile is 2 bits: Main=0, LC=1, SSR=2, LTP=3. HE-AAC (AOT 5)
        // carries an LC core and must still be signalled as LC here; writing
        // AOT-1 gives 4, which is reserved and the BBOS player rejects it.
        int profile = 1;
        out.write(0xFF);
        out.write(0xF1); // MPEG-4, layer 0, no CRC
        out.write((profile << 6) | ((frequencyIndex & 0x0F) << 2) | ((channelConfig >> 2) & 0x01));
        out.write(((channelConfig & 0x03) << 6) | ((frameLength >> 11) & 0x03));
        out.write((frameLength >> 3) & 0xFF);
        out.write(((frameLength & 0x07) << 5) | 0x1F);
        out.write(0xFC);
    }
}
