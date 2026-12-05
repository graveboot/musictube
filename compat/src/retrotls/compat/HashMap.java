package retrotls.compat;

/**
 * Bucket-chained hash map for CLDC 1.1.
 *
 * Deliberately simple: no tree bins, no load-factor tuning beyond a 0.75
 * threshold, no fail-fast modification counter. Bouncy Castle uses these maps
 * for OID lookups and name tables, where correctness matters and pathological
 * distribution does not.
 */
public class HashMap implements Map
{
    private static final int INITIAL_BUCKETS = 16;

    private static final class Node implements Entry
    {
        final Object key;
        Object value;
        Node next;
        final int hash;

        Node(int hash, Object key, Object value, Node next)
        {
            this.hash = hash;
            this.key = key;
            this.value = value;
            this.next = next;
        }

        public Object getKey()
        {
            return key;
        }

        public Object getValue()
        {
            return value;
        }

        public Object setValue(Object v)
        {
            Object old = value;
            value = v;
            return old;
        }
    }

    private Node[] buckets = new Node[INITIAL_BUCKETS];
    private int size;

    public HashMap()
    {
    }

    public HashMap(Map other)
    {
        putAll(other);
    }

    private static int hash(Object key)
    {
        int h = key == null ? 0 : key.hashCode();
        // Spread, as java.util.HashMap does, so low bits do not dominate.
        h ^= (h >>> 20) ^ (h >>> 12);
        return h ^ (h >>> 7) ^ (h >>> 4);
    }

    private static boolean eq(Object a, Object b)
    {
        return a == null ? b == null : a.equals(b);
    }

    public int size()
    {
        return size;
    }

    public boolean isEmpty()
    {
        return size == 0;
    }

    public boolean containsKey(Object key)
    {
        int h = hash(key);
        Node n = buckets[h & (buckets.length - 1)];
        while (n != null)
        {
            if (n.hash == h && eq(n.key, key))
            {
                return true;
            }
            n = n.next;
        }
        return false;
    }

    public boolean containsValue(Object value)
    {
        for (int i = 0; i < buckets.length; i++)
        {
            for (Node n = buckets[i]; n != null; n = n.next)
            {
                if (eq(n.value, value))
                {
                    return true;
                }
            }
        }
        return false;
    }

    public Object get(Object key)
    {
        int h = hash(key);
        Node n = buckets[h & (buckets.length - 1)];
        while (n != null)
        {
            if (n.hash == h && eq(n.key, key))
            {
                return n.value;
            }
            n = n.next;
        }
        return null;
    }

    public Object put(Object key, Object value)
    {
        int h = hash(key);
        int idx = h & (buckets.length - 1);
        for (Node n = buckets[idx]; n != null; n = n.next)
        {
            if (n.hash == h && eq(n.key, key))
            {
                return n.setValue(value);
            }
        }
        buckets[idx] = new Node(h, key, value, buckets[idx]);
        size++;
        if (size > buckets.length * 3 / 4)
        {
            resize();
        }
        return null;
    }

    private void resize()
    {
        Node[] old = buckets;
        Node[] bigger = new Node[old.length * 2];
        for (int i = 0; i < old.length; i++)
        {
            Node n = old[i];
            while (n != null)
            {
                Node next = n.next;
                int idx = n.hash & (bigger.length - 1);
                n.next = bigger[idx];
                bigger[idx] = n;
                n = next;
            }
        }
        buckets = bigger;
    }

    public Object remove(Object key)
    {
        int h = hash(key);
        int idx = h & (buckets.length - 1);
        Node prev = null;
        Node n = buckets[idx];
        while (n != null)
        {
            if (n.hash == h && eq(n.key, key))
            {
                if (prev == null)
                {
                    buckets[idx] = n.next;
                }
                else
                {
                    prev.next = n.next;
                }
                size--;
                return n.value;
            }
            prev = n;
            n = n.next;
        }
        return null;
    }

    public void putAll(Map other)
    {
        if (other == null)
        {
            return;
        }
        Iterator it = other.keySet().iterator();
        while (it.hasNext())
        {
            Object k = it.next();
            put(k, other.get(k));
        }
    }

    public void clear()
    {
        buckets = new Node[INITIAL_BUCKETS];
        size = 0;
    }

    public Set keySet()
    {
        return new KeySet();
    }

    public Collection values()
    {
        return new ValueCollection();
    }

    public Set entrySet()
    {
        return new EntrySet();
    }

    private final class KeySet implements Set
    {
        public int size()
        {
            return size;
        }

        public boolean isEmpty()
        {
            return size == 0;
        }

        public boolean contains(Object o)
        {
            return containsKey(o);
        }

        public Iterator iterator()
        {
            return new Iterator()
            {
                private int bucket;
                private Node next = advance();

                private Node advance()
                {
                    while (bucket < buckets.length)
                    {
                        if (buckets[bucket] != null)
                        {
                            return buckets[bucket];
                        }
                        bucket++;
                    }
                    return null;
                }

                public boolean hasNext()
                {
                    return next != null;
                }

                public Object next()
                {
                    Node n = next;
                    if (n == null)
                    {
                        throw new java.util.NoSuchElementException();
                    }
                    next = n.next;
                    if (next == null)
                    {
                        bucket++;
                        next = advance();
                    }
                    return n.key;
                }

                public void remove()
                {
                    throw new UnsupportedOperationException();
                }
            };
        }

        public Object[] toArray()
        {
            Object[] out = new Object[size];
            int i = 0;
            Iterator it = iterator();
            while (it.hasNext())
            {
                out[i++] = it.next();
            }
            return out;
        }

        public boolean add(Object o)
        {
            throw new UnsupportedOperationException();
        }

        public boolean remove(Object o)
        {
            boolean had = containsKey(o);
            if (had)
            {
                HashMap.this.remove(o);
            }
            return had;
        }

        public boolean addAll(Collection c)
        {
            throw new UnsupportedOperationException();
        }

        public void clear()
        {
            HashMap.this.clear();
        }
    }

    private final class ValueCollection implements Collection
    {
        public int size()
        {
            return size;
        }

        public boolean isEmpty()
        {
            return size == 0;
        }

        public boolean contains(Object o)
        {
            return containsValue(o);
        }

        public Iterator iterator()
        {
            final Iterator keys = keySet().iterator();
            return new Iterator()
            {
                public boolean hasNext()
                {
                    return keys.hasNext();
                }

                public Object next()
                {
                    return get(keys.next());
                }

                public void remove()
                {
                    throw new UnsupportedOperationException();
                }
            };
        }

        public Object[] toArray()
        {
            Object[] out = new Object[size];
            int i = 0;
            Iterator it = iterator();
            while (it.hasNext())
            {
                out[i++] = it.next();
            }
            return out;
        }

        public boolean add(Object o)
        {
            throw new UnsupportedOperationException();
        }

        public boolean remove(Object o)
        {
            throw new UnsupportedOperationException();
        }

        public boolean addAll(Collection c)
        {
            throw new UnsupportedOperationException();
        }

        public void clear()
        {
            HashMap.this.clear();
        }
    }

    private final class EntrySet implements Set
    {
        public int size()
        {
            return size;
        }

        public boolean isEmpty()
        {
            return size == 0;
        }

        public boolean contains(Object o)
        {
            if (!(o instanceof Map.Entry))
            {
                return false;
            }
            Map.Entry e = (Map.Entry)o;
            return containsKey(e.getKey());
        }

        public Iterator iterator()
        {
            final int[] bucket = new int[1];
            final Node[] next = new Node[1];
            next[0] = advance(bucket);
            return new Iterator()
            {
                public boolean hasNext()
                {
                    return next[0] != null;
                }

                public Object next()
                {
                    Node n = next[0];
                    if (n == null)
                    {
                        throw new java.util.NoSuchElementException();
                    }
                    next[0] = n.next;
                    if (next[0] == null)
                    {
                        bucket[0]++;
                        next[0] = advance(bucket);
                    }
                    return n;
                }

                public void remove()
                {
                    throw new UnsupportedOperationException();
                }
            };
        }

        private Node advance(int[] bucket)
        {
            while (bucket[0] < buckets.length)
            {
                if (buckets[bucket[0]] != null)
                {
                    return buckets[bucket[0]];
                }
                bucket[0]++;
            }
            return null;
        }

        public Object[] toArray()
        {
            Object[] out = new Object[size];
            int i = 0;
            Iterator it = iterator();
            while (it.hasNext())
            {
                out[i++] = it.next();
            }
            return out;
        }

        public boolean add(Object o)
        {
            throw new UnsupportedOperationException();
        }

        public boolean remove(Object o)
        {
            throw new UnsupportedOperationException();
        }

        public boolean addAll(Collection c)
        {
            throw new UnsupportedOperationException();
        }

        public void clear()
        {
            HashMap.this.clear();
        }
    }
}
