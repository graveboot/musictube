package retrotls.core;

import java.util.Vector;

import retrotls.RetroException;

/**
 * Minimal DNS wire format (RFC 1035): one A query, strict answer parsing.
 * The answer is hostile network input, so every read is bounds-checked,
 * compression pointers are loop-limited, and the response must match our ID
 * and question exactly.
 */
public final class DnsMessage
{
    public static final int MAX_RESPONSE = 4096;

    private DnsMessage()
    {
    }

    /** Builds an RD=1 query for the A record of name. */
    public static byte[] query(String name, int id) throws RetroException
    {
        byte[] q = qname(name);
        byte[] m = new byte[12 + q.length + 4];
        m[0] = (byte)(id >> 8);
        m[1] = (byte)id;
        m[2] = 0x01; // RD
        m[5] = 1;    // QDCOUNT
        System.arraycopy(q, 0, m, 12, q.length);
        int o = 12 + q.length;
        m[o + 1] = 1; // QTYPE A
        m[o + 3] = 1; // QCLASS IN
        return m;
    }

    /** Result: IPv4 literals and the smallest TTL among them. */
    public static final class Answer
    {
        public final String[] addresses;
        public final long ttlSeconds;

        Answer(String[] a, long ttl)
        {
            addresses = a;
            ttlSeconds = ttl;
        }
    }

    public static Answer parse(byte[] m, int id, String name) throws RetroException
    {
        if (m == null || m.length < 12 || m.length > MAX_RESPONSE)
        {
            throw fail("bad response size");
        }
        if (u16(m, 0) != (id & 0xFFFF))
        {
            throw fail("response id mismatch");
        }
        int flags = u16(m, 2);
        if ((flags & 0x8000) == 0)
        {
            throw fail("not a response");
        }
        if (((flags >> 11) & 0x0F) != 0)
        {
            throw fail("not a standard query response"); // OPCODE must be QUERY (review L-6)
        }
        if ((flags & 0x0200) != 0)
        {
            throw fail("truncated response");
        }
        int rcode = flags & 0x000F;
        if (rcode != 0)
        {
            throw fail("rcode " + rcode);
        }
        if (u16(m, 4) != 1)
        {
            throw fail("expected exactly one question");
        }
        int ancount = u16(m, 6);
        int[] pos = { 12 };
        String qn = readName(m, pos);
        if (!qn.equalsIgnoreCase(stripDot(name)))
        {
            throw fail("question does not match");
        }
        need(m, pos[0], 4);
        if (u16(m, pos[0]) != 1 || u16(m, pos[0] + 2) != 1)
        {
            throw fail("question type/class mismatch");
        }
        pos[0] += 4;
        Vector out = new Vector();
        long ttl = Long.MAX_VALUE;
        for (int i = 0; i < ancount; i++)
        {
            readName(m, pos);
            need(m, pos[0], 10);
            int type = u16(m, pos[0]);
            int cls = u16(m, pos[0] + 2);
            long t = ((long)u16(m, pos[0] + 4) << 16) | u16(m, pos[0] + 6);
            int rdlen = u16(m, pos[0] + 8);
            pos[0] += 10;
            need(m, pos[0], rdlen);
            if (type == 1 && cls == 1)
            {
                if (rdlen != 4)
                {
                    throw fail("bad A record length");
                }
                out.addElement((m[pos[0]] & 0xFF) + "." + (m[pos[0] + 1] & 0xFF) + "."
                    + (m[pos[0] + 2] & 0xFF) + "." + (m[pos[0] + 3] & 0xFF));
                ttl = Math.min(ttl, t);
            }
            pos[0] += rdlen; // CNAMEs etc. are skipped; the A records follow them
        }
        if (out.size() == 0)
        {
            throw fail("no A record");
        }
        String[] a = new String[out.size()];
        out.copyInto(a);
        return new Answer(a, ttl);
    }

    private static byte[] qname(String name) throws RetroException
    {
        String n = stripDot(name);
        if (n.length() == 0 || n.length() > 253)
        {
            throw fail("bad name");
        }
        byte[] out = new byte[n.length() + 2];
        int o = 0;
        int start = 0;
        while (start <= n.length())
        {
            int dot = n.indexOf('.', start);
            if (dot < 0)
            {
                dot = n.length();
            }
            int len = dot - start;
            if (len < 1 || len > 63)
            {
                throw fail("bad label");
            }
            out[o++] = (byte)len;
            for (int i = start; i < dot; i++)
            {
                char c = n.charAt(i);
                if (c > 0x7E || c <= 0x20)
                {
                    throw fail("bad character in name");
                }
                out[o++] = (byte)c;
            }
            start = dot + 1;
        }
        out[o] = 0;
        return out;
    }

    /** Reads a (possibly compressed) name; advances pos past it. */
    private static String readName(byte[] m, int[] pos) throws RetroException
    {
        StringBuffer sb = new StringBuffer();
        int p = pos[0];
        int end = -1;
        int jumps = 0;
        while (true)
        {
            need(m, p, 1);
            int len = m[p] & 0xFF;
            if ((len & 0xC0) == 0xC0)
            {
                need(m, p, 2);
                if (++jumps > 16)
                {
                    throw fail("compression loop");
                }
                if (end < 0)
                {
                    end = p + 2;
                }
                int target = ((len & 0x3F) << 8) | (m[p + 1] & 0xFF);
                if (target >= p)
                {
                    throw fail("forward compression pointer"); // pointers must go backwards
                }
                p = target;
                continue;
            }
            if ((len & 0xC0) != 0)
            {
                throw fail("bad label type");
            }
            if (len == 0)
            {
                p++;
                break;
            }
            need(m, p + 1, len);
            if (sb.length() > 0)
            {
                sb.append('.');
            }
            for (int i = 0; i < len; i++)
            {
                sb.append((char)(m[p + 1 + i] & 0xFF));
            }
            if (sb.length() > 253)
            {
                throw fail("name too long");
            }
            p += 1 + len;
        }
        pos[0] = end >= 0 ? end : p;
        return sb.toString();
    }

    private static String stripDot(String n)
    {
        return n.endsWith(".") ? n.substring(0, n.length() - 1) : n;
    }

    private static int u16(byte[] m, int o)
    {
        return ((m[o] & 0xFF) << 8) | (m[o + 1] & 0xFF);
    }

    private static void need(byte[] m, int o, int n) throws RetroException
    {
        if (o < 0 || n < 0 || o + n > m.length)
        {
            throw fail("response truncated");
        }
    }

    private static RetroException fail(String why)
    {
        return new RetroException(RetroException.DNS_FAILURE, "dns: " + why);
    }
}
