package retrotls.compat;

import java.util.Hashtable;

/**
 * java.lang.ThreadLocal is absent from CLDC 1.1. Values are keyed by the
 * current Thread. ponytail: entries for threads that exit without remove() are
 * kept; BC only uses this for rarely-set per-thread property overrides.
 */
public class ThreadLocal
{
    private final Hashtable values = new Hashtable();
    private static final Object NULL = new Object();

    protected Object initialValue()
    {
        return null;
    }

    public Object get()
    {
        Thread t = Thread.currentThread();
        synchronized (values)
        {
            Object v = values.get(t);
            if (v == null)
            {
                v = initialValue();
                values.put(t, v == null ? NULL : v);
                return v;
            }
            return v == NULL ? null : v;
        }
    }

    public void set(Object value)
    {
        synchronized (values)
        {
            values.put(Thread.currentThread(), value == null ? NULL : value);
        }
    }

    public void remove()
    {
        synchronized (values)
        {
            values.remove(Thread.currentThread());
        }
    }
}
