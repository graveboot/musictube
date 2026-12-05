package retrotls.compat;

/** Hash set backed by the compat HashMap. */
public class HashSet implements Set
{
    private final HashMap map = new HashMap();

    public HashSet()
    {
    }

    public HashSet(Collection c)
    {
        addAll(c);
    }

    public int size()
    {
        return map.size();
    }

    public boolean isEmpty()
    {
        return map.isEmpty();
    }

    public boolean contains(Object o)
    {
        return map.containsKey(o);
    }

    public Iterator iterator()
    {
        return map.keySet().iterator();
    }

    public Object[] toArray()
    {
        return map.keySet().toArray();
    }

    public boolean add(Object o)
    {
        return map.put(o, o) == null;
    }

    public boolean remove(Object o)
    {
        return map.remove(o) != null;
    }

    public boolean addAll(Collection c)
    {
        boolean changed = false;
        Iterator it = c.iterator();
        while (it.hasNext())
        {
            changed |= add(it.next());
        }
        return changed;
    }

    public void clear()
    {
        map.clear();
    }
}
