package musictube.core.json;

import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;

/**
 * Small JSON parser for CLDC 1.1. Objects are Hashtable, arrays are Vector,
 * numbers are Long when integral and String otherwise, plus String/Boolean/null.
 * No generics, no java.text, no Double.parseDouble.
 */
public final class Json
{
    private Json()
    {
    }

    public static Object parse(String text) throws JsonException
    {
        Parser p = new Parser(text, false);
        return p.parseDocument();
    }

    /** Skips a non-JSON prefix such as YouTube's )]}' and parses the first value. */
    public static Object parseLoose(String text) throws JsonException
    {
        Parser p = new Parser(text, true);
        return p.parseDocument();
    }

    public static Hashtable object(Object value) throws JsonException
    {
        if (value instanceof Hashtable)
        {
            return (Hashtable)value;
        }
        throw new JsonException("expected object");
    }

    public static Vector array(Object value) throws JsonException
    {
        if (value instanceof Vector)
        {
            return (Vector)value;
        }
        throw new JsonException("expected array");
    }

    public static Object get(Object object, String key)
    {
        if (object instanceof Hashtable)
        {
            return ((Hashtable)object).get(key);
        }
        return null;
    }

    public static Object at(Object element, int index)
    {
        if (element instanceof Vector)
        {
            Vector v = (Vector)element;
            return index >= 0 && index < v.size() ? v.elementAt(index) : null;
        }
        return null;
    }

    public static String string(Object value, String fallback)
    {
        return value instanceof String ? (String)value : fallback;
    }

    public static String stringAt(Object object, String key, String fallback)
    {
        return string(get(object, key), fallback);
    }

    public static long number(Object value, long fallback)
    {
        if (value instanceof Long)
        {
            return ((Long)value).longValue();
        }
        if (value instanceof String)
        {
            return leadingLong((String)value, fallback);
        }
        return fallback;
    }

    public static long numberAt(Object object, String key, long fallback)
    {
        return number(get(object, key), fallback);
    }

    public static boolean bool(Object value, boolean fallback)
    {
        return value instanceof Boolean ? ((Boolean)value).booleanValue() : fallback;
    }

    public static boolean boolAt(Object object, String key, boolean fallback)
    {
        return bool(get(object, key), fallback);
    }

    public static String joinKeys(Hashtable table)
    {
        StringBuffer out = new StringBuffer();
        Enumeration e = table.keys();
        while (e.hasMoreElements())
        {
            if (out.length() > 0)
            {
                out.append(',');
            }
            out.append(e.nextElement());
        }
        return out.toString();
    }

    static long leadingLong(String text, long fallback)
    {
        int i = 0;
        boolean negative = false;
        if (text.length() > 0 && text.charAt(0) == '-')
        {
            negative = true;
            i = 1;
        }
        long value = 0;
        boolean any = false;
        while (i < text.length())
        {
            char c = text.charAt(i);
            if (c < '0' || c > '9')
            {
                break;
            }
            value = value * 10 + (c - '0');
            any = true;
            i++;
        }
        if (!any)
        {
            return fallback;
        }
        return negative ? -value : value;
    }

    public static final class JsonException extends Exception
    {
        public JsonException(String message)
        {
            super(message);
        }
    }

    private static final class Parser
    {
        private final String text;
        private int pos;
        private int depth;

        Parser(String text, boolean loose)
        {
            this.text = text == null ? "" : text;
            if (loose)
            {
                while (pos < text.length())
                {
                    char c = text.charAt(pos);
                    if (c == '{' || c == '[')
                    {
                        break;
                    }
                    pos++;
                }
            }
        }

        Object parseDocument() throws JsonException
        {
            Object value = value();
            skipWhitespace();
            if (pos < text.length())
            {
                throw new JsonException("trailing data at " + pos);
            }
            return value;
        }

        private Object value() throws JsonException
        {
            skipWhitespace();
            if (pos >= text.length())
            {
                throw new JsonException("unexpected end");
            }
            char c = text.charAt(pos);
            if (c == '{')
            {
                return object();
            }
            if (c == '[')
            {
                return array();
            }
            if (c == '"')
            {
                return string();
            }
            if (c == 't' && text.startsWith("true", pos))
            {
                pos += 4;
                return Boolean.TRUE;
            }
            if (c == 'f' && text.startsWith("false", pos))
            {
                pos += 5;
                return Boolean.FALSE;
            }
            if (c == 'n' && text.startsWith("null", pos))
            {
                pos += 4;
                return null;
            }
            if (c == '-' || (c >= '0' && c <= '9'))
            {
                return number();
            }
            throw new JsonException("unexpected '" + c + "' at " + pos);
        }

        private Hashtable object() throws JsonException
        {
            depth++;
            if (depth > 64)
            {
                throw new JsonException("nesting too deep");
            }
            Hashtable table = new Hashtable();
            pos++; // {
            skipWhitespace();
            if (peek() == '}')
            {
                pos++;
                depth--;
                return table;
            }
            while (true)
            {
                skipWhitespace();
                if (peek() != '"')
                {
                    throw new JsonException("expected key at " + pos);
                }
                String key = string();
                skipWhitespace();
                expect(':');
                Object value = value();
                table.put(key, value);
                skipWhitespace();
                char c = peek();
                pos++;
                if (c == '}')
                {
                    depth--;
                    return table;
                }
                if (c != ',')
                {
                    throw new JsonException("expected , or } at " + (pos - 1));
                }
            }
        }

        private Vector array() throws JsonException
        {
            depth++;
            if (depth > 64)
            {
                throw new JsonException("nesting too deep");
            }
            Vector list = new Vector();
            pos++; // [
            skipWhitespace();
            if (peek() == ']')
            {
                pos++;
                depth--;
                return list;
            }
            while (true)
            {
                list.addElement(value());
                skipWhitespace();
                char c = peek();
                pos++;
                if (c == ']')
                {
                    depth--;
                    return list;
                }
                if (c != ',')
                {
                    throw new JsonException("expected , or ] at " + (pos - 1));
                }
            }
        }

        private String string() throws JsonException
        {
            pos++; // opening quote
            StringBuffer out = new StringBuffer();
            while (pos < text.length())
            {
                char c = text.charAt(pos++);
                if (c == '"')
                {
                    return out.toString();
                }
                if (c != '\\')
                {
                    out.append(c);
                    continue;
                }
                if (pos >= text.length())
                {
                    throw new JsonException("bad escape");
                }
                char e = text.charAt(pos++);
                switch (e)
                {
                    case '"': out.append('"'); break;
                    case '\\': out.append('\\'); break;
                    case '/': out.append('/'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'u':
                        if (pos + 4 > text.length())
                        {
                            throw new JsonException("bad unicode escape");
                        }
                        out.append((char)hex4(pos));
                        pos += 4;
                        break;
                    default:
                        throw new JsonException("bad escape \\" + e);
                }
            }
            throw new JsonException("unterminated string");
        }

        private int hex4(int at)
        {
            int value = 0;
            for (int i = 0; i < 4; i++)
            {
                char c = text.charAt(at + i);
                int digit;
                if (c >= '0' && c <= '9') digit = c - '0';
                else if (c >= 'a' && c <= 'f') digit = c - 'a' + 10;
                else if (c >= 'A' && c <= 'F') digit = c - 'A' + 10;
                else return -1;
                value = (value << 4) | digit;
            }
            return value;
        }

        private Object number()
        {
            int start = pos;
            boolean decimal = false;
            while (pos < text.length())
            {
                char c = text.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+')
                {
                    pos++;
                }
                else if (c == '.' || c == 'e' || c == 'E')
                {
                    decimal = true;
                    pos++;
                }
                else
                {
                    break;
                }
            }
            String token = text.substring(start, pos);
            if (decimal)
            {
                return token;
            }
            return new Long(leadingLong(token, 0));
        }

        private void skipWhitespace()
        {
            while (pos < text.length())
            {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n')
                {
                    pos++;
                }
                else
                {
                    return;
                }
            }
        }

        private char peek() throws JsonException
        {
            if (pos >= text.length())
            {
                throw new JsonException("unexpected end");
            }
            return text.charAt(pos);
        }

        private void expect(char c) throws JsonException
        {
            if (pos >= text.length() || text.charAt(pos) != c)
            {
                throw new JsonException("expected " + c + " at " + pos);
            }
            pos++;
        }
    }
}
