package retrotls.compat;

import java.util.Calendar;
import java.util.Date;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.TimeZone;
import java.util.Vector;

/** Static stand-ins for JDK methods/constructors CLDC 1.1 lacks. Called from rewritten fork code. */
public final class Cldc
{
    private Cldc()
    {
    }

    /** new Vector(Collection) */
    public static Vector copy(Vector v)
    {
        Vector r = new Vector(v.size());
        for (int i = 0; i < v.size(); i++)
        {
            r.addElement(v.elementAt(i));
        }
        return r;
    }

    /** new Hashtable(Map) */
    public static Hashtable copy(Hashtable h)
    {
        Hashtable r = new Hashtable(h.size() * 2 + 1);
        for (Enumeration e = h.keys(); e.hasMoreElements();)
        {
            Object k = e.nextElement();
            r.put(k, h.get(k));
        }
        return r;
    }

    /** Object[].clone(): CLDC Object has no clone(), so the caller supplies the typed target. */
    public static Object[] copyInto(Object[] src, Object[] dst)
    {
        System.arraycopy(src, 0, dst, 0, src.length);
        return dst;
    }

    /** TimeZone.inDaylightTime(Date): the zone's offset at that instant differs from its raw offset. */
    public static boolean inDaylightTime(TimeZone tz, Date d)
    {
        Calendar c = Calendar.getInstance(tz);
        c.setTime(d);
        int millisOfDay = ((c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) * 60
            + c.get(Calendar.SECOND)) * 1000 + c.get(Calendar.MILLISECOND);
        int offset = tz.getOffset(1, c.get(Calendar.YEAR), c.get(Calendar.MONTH),
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.DAY_OF_WEEK), millisOfDay);
        return offset != tz.getRawOffset();
    }

    /** Long.toBinaryString(long), unsigned. */
    public static String toBinaryString(long v)
    {
        if (v == 0)
        {
            return "0";
        }
        char[] buf = new char[64];
        int pos = 64;
        while (v != 0)
        {
            buf[--pos] = (char)('0' + (int)(v & 1));
            v >>>= 1;
        }
        return new String(buf, pos, 64 - pos);
    }
}
