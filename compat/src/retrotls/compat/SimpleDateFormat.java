package retrotls.compat;

import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;

/**
 * SimpleDateFormat limited to the ASN.1 patterns the fork uses:
 *   yyMMddHHmmss'Z', yyyyMMddHHmmss'Z', yyyyMMddHHmmss, yyyyMMddHHmmssz
 *
 * This exists because CLDC has no java.text. It is a fixed-width formatter, not
 * a general pattern engine: it handles y/M/d/H/m/s with zero padding, quoted
 * literals, and ignores locale and timezone-name suffixes. Parsing always
 * treats the value as UTC, which is what X.509 requires and what the JDK path
 * did before.
 */
public class SimpleDateFormat
{
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private final String pattern;

    public SimpleDateFormat(String pattern)
    {
        this.pattern = pattern;
    }

    public SimpleDateFormat(String pattern, Object locale)
    {
        this.pattern = pattern;
    }

    public void setTimeZone(Object zone)
    {
        // All ASN.1 dates are UTC; the zone argument is accepted and ignored.
    }

    public void setCalendar(Object calendar)
    {
    }

    public String format(Date date)
    {
        Calendar c = Calendar.getInstance(UTC);
        c.setTime(date);
        StringBuffer out = new StringBuffer();
        int i = 0;
        while (i < pattern.length())
        {
            char ch = pattern.charAt(i);
            if (ch == '\'')
            {
                int end = pattern.indexOf('\'', i + 1);
                if (end < 0)
                {
                    end = pattern.length();
                }
                out.append(pattern.substring(i + 1, end));
                i = end + 1;
                continue;
            }
            int run = 1;
            while (i + run < pattern.length() && pattern.charAt(i + run) == ch)
            {
                run++;
            }
            switch (ch)
            {
                case 'y':
                    zeroPad(out, c.get(Calendar.YEAR), run <= 2 ? 2 : 4);
                    break;
                case 'M':
                    zeroPad(out, c.get(Calendar.MONTH) + 1, run);
                    break;
                case 'd':
                    zeroPad(out, c.get(Calendar.DAY_OF_MONTH), run);
                    break;
                case 'H':
                    zeroPad(out, c.get(Calendar.HOUR_OF_DAY), run);
                    break;
                case 'm':
                    zeroPad(out, c.get(Calendar.MINUTE), run);
                    break;
                case 's':
                    zeroPad(out, c.get(Calendar.SECOND), run);
                    break;
                case 'S':
                    zeroPad(out, c.get(Calendar.MILLISECOND), run);
                    break;
                default:
                    // Unsupported field (z, Z, locale markers): emit nothing.
                    break;
            }
            i += run;
        }
        return out.toString();
    }

    public Date parse(String text) throws ParseException
    {
        Calendar c = Calendar.getInstance(UTC);
        // CLDC Calendar has no clear(); zero every field parse() may leave unset.
        c.setTime(new Date(0));
        int pos = 0;
        int i = 0;
        boolean any = false;
        while (i < pattern.length())
        {
            char ch = pattern.charAt(i);
            if (ch == '\'')
            {
                int end = pattern.indexOf('\'', i + 1);
                if (end < 0)
                {
                    end = pattern.length();
                }
                // Quoted literals are expected input (e.g. 'Z'), not consumed
                // as digits; skip them if present.
                String literal = pattern.substring(i + 1, end);
                if (text.startsWith(literal, pos))
                {
                    pos += literal.length();
                }
                i = end + 1;
                continue;
            }
            int run = 1;
            while (i + run < pattern.length() && pattern.charAt(i + run) == ch)
            {
                run++;
            }
            int width = (ch == 'y' && run > 2) ? 4 : run;
            if (ch == 'z' || ch == 'Z')
            {
                i += run;
                continue;
            }
            int value = readNumber(text, pos, width);
            pos += width;
            any = true;
            switch (ch)
            {
                case 'y':
                    c.set(Calendar.YEAR, value);
                    break;
                case 'M':
                    c.set(Calendar.MONTH, value - 1);
                    break;
                case 'd':
                    c.set(Calendar.DAY_OF_MONTH, value);
                    break;
                case 'H':
                    c.set(Calendar.HOUR_OF_DAY, value);
                    break;
                case 'm':
                    c.set(Calendar.MINUTE, value);
                    break;
                case 's':
                    c.set(Calendar.SECOND, value);
                    break;
                case 'S':
                    c.set(Calendar.MILLISECOND, value);
                    break;
                default:
                    break;
            }
            i += run;
        }
        if (!any)
        {
            throw new ParseException("no date fields parsed");
        }
        return c.getTime();
    }

    private static int readNumber(String text, int pos, int width) throws ParseException
    {
        if (pos + width > text.length())
        {
            throw new ParseException("truncated date: " + text);
        }
        int value = 0;
        for (int k = 0; k < width; k++)
        {
            char c = text.charAt(pos + k);
            if (c < '0' || c > '9')
            {
                throw new ParseException("bad digit in date: " + text);
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    private static void zeroPad(StringBuffer out, int value, int width)
    {
        String s = Integer.toString(value);
        while (s.length() < width)
        {
            s = "0" + s;
        }
        if (s.length() > width)
        {
            s = s.substring(s.length() - width);
        }
        out.append(s);
    }
}
