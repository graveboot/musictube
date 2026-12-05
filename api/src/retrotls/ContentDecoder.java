package retrotls;

import java.io.IOException;
import java.io.InputStream;

/**
 * Optional gzip decoding, supplied by the platform (BlackBerry's native
 * net.rim.device.api.compress.GZIPInputStream needs no signing keys; on a JDK,
 * java.util.zip.GZIPInputStream). When set, the client sends
 * "Accept-Encoding: gzip": HTML/CSS/JS shrink 3-5x, so far fewer bytes have to
 * be decrypted, which is the bottleneck on the device.
 *
 * The decoded size is limited by TlsConfig.getMaxResponseBodyBytes, so a
 * compression bomb cannot exceed it.
 */
public interface ContentDecoder
{
    InputStream gunzip(InputStream compressed) throws IOException;
}
