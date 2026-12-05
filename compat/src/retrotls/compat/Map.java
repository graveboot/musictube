package retrotls.compat;

/**
 * Minimal java.util.Map replacement for CLDC 1.1.
 *
 * Only the surface Bouncy Castle actually uses is declared; adding behaviour the
 * fork never calls would be untested code inside a security component.
 */
public interface Map
{
    interface Entry
    {
        Object getKey();

        Object getValue();

        Object setValue(Object value);
    }

    int size();

    boolean isEmpty();

    boolean containsKey(Object key);

    boolean containsValue(Object value);

    Object get(Object key);

    Object put(Object key, Object value);

    Object remove(Object key);

    void putAll(Map other);

    void clear();

    Set keySet();

    Collection values();

    Set entrySet();
}
