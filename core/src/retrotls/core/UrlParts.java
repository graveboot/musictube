package retrotls.core;

import retrotls.RetroException;

/**
 * Minimal https URL parser.
 *
 * CLDC has no java.net.URL, and the full generality of RFC 3986 is neither
 * needed nor safe to trust here. Only absolute "https://host[:port]/path" is
 * accepted; anything else is rejected rather than guessed at.
 */
final class UrlParts
{
    final String host;
    final int port;
    final String path;

    private UrlParts(String host, int port, String path)
    {
        this.host = host;
        this.port = port;
        this.path = path;
    }

    /** Like parse() but returns null instead of throwing; used for redirect resolution. */
    static UrlParts parseUnchecked(String url)
    {
        try
        {
            return parse(url);
        }
        catch (RetroException e)
        {
            return null;
        }
    }

    static UrlParts parse(String url) throws RetroException
    {
        if (url == null)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "null url");
        }
        String u = url.trim();
        String lower = u.toLowerCase();
        if (!lower.startsWith("https://"))
        {
            // Plain http is refused outright, not silently upgraded or attempted.
            throw new RetroException(RetroException.PROTOCOL_ERROR,
                "only https:// URLs are accepted");
        }
        String rest = u.substring(8);

        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        String path = slash < 0 ? "/" : rest.substring(slash);

        if (authority.length() == 0)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "missing host");
        }
        if (authority.indexOf('@') >= 0)
        {
            // Userinfo in a URL is a credential leak waiting to happen.
            throw new RetroException(RetroException.PROTOCOL_ERROR,
                "userinfo in URL is not supported");
        }

        String host = authority;
        int port = 443;
        int colon = authority.lastIndexOf(':');
        if (colon >= 0)
        {
            host = authority.substring(0, colon);
            String p = authority.substring(colon + 1);
            try
            {
                port = Integer.parseInt(p);
            }
            catch (NumberFormatException e)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "bad port");
            }
            if (port <= 0 || port > 65535)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "bad port");
            }
        }
        if (host.length() == 0)
        {
            throw new RetroException(RetroException.PROTOCOL_ERROR, "missing host");
        }
        // Host: LDH labels and dots only (IPv4 literals included). This also
        // keeps the SNI encoding and the Host header strictly ASCII.
        for (int i = 0; i < host.length(); i++)
        {
            char c = host.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '-' || c == '.';
            if (!ok)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "invalid character in host");
            }
        }
        // The fragment is never sent; anything outside printable ASCII in the
        // path (CR, LF, space, NUL, DEL, non-ASCII) could inject request lines
        // or headers, e.g. through a server-supplied Location.
        int hash = path.indexOf('#');
        if (hash >= 0)
        {
            path = path.substring(0, hash);
            if (path.length() == 0)
            {
                path = "/";
            }
        }
        for (int i = 0; i < path.length(); i++)
        {
            char c = path.charAt(i);
            if (c <= 0x20 || c >= 0x7F)
            {
                throw new RetroException(RetroException.PROTOCOL_ERROR, "invalid character in path");
            }
        }

        return new UrlParts(host, port, path);
    }
}
