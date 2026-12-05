package retrotls.compat;

/** Array-backed list for CLDC 1.1. */
public class ArrayList implements List
{
    private Object[] items;
    private int size;

    public ArrayList()
    {
        this(10);
    }

    public ArrayList(int capacity)
    {
        items = new Object[capacity < 1 ? 1 : capacity];
    }

    public ArrayList(Collection c)
    {
        this(c.size());
        addAll(c);
    }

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
        return indexOf(o) >= 0;
    }

    public int indexOf(Object o)
    {
        for (int i = 0; i < size; i++)
        {
            Object v = items[i];
            if (o == null ? v == null : o.equals(v))
            {
                return i;
            }
        }
        return -1;
    }

    public Object get(int index)
    {
        check(index);
        return items[index];
    }

    public Object set(int index, Object element)
    {
        check(index);
        Object old = items[index];
        items[index] = element;
        return old;
    }

    public void add(int index, Object element)
    {
        if (index < 0 || index > size)
        {
            throw new IndexOutOfBoundsException();
        }
        ensure(size + 1);
        System.arraycopy(items, index, items, index + 1, size - index);
        items[index] = element;
        size++;
    }

    public boolean add(Object o)
    {
        ensure(size + 1);
        items[size++] = o;
        return true;
    }

    public Object remove(int index)
    {
        check(index);
        Object old = items[index];
        int moved = size - index - 1;
        if (moved > 0)
        {
            System.arraycopy(items, index + 1, items, index, moved);
        }
        items[--size] = null;
        return old;
    }

    public boolean remove(Object o)
    {
        int i = indexOf(o);
        if (i < 0)
        {
            return false;
        }
        remove(i);
        return true;
    }

    public boolean addAll(Collection c)
    {
        boolean changed = false;
        Iterator it = c.iterator();
        while (it.hasNext())
        {
            add(it.next());
            changed = true;
        }
        return changed;
    }

    public void clear()
    {
        for (int i = 0; i < size; i++)
        {
            items[i] = null;
        }
        size = 0;
    }

    public Iterator iterator()
    {
        return new Iterator()
        {
            private int cursor;

            public boolean hasNext()
            {
                return cursor < size;
            }

            public Object next()
            {
                if (cursor >= size)
                {
                    throw new java.util.NoSuchElementException();
                }
                return items[cursor++];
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
        System.arraycopy(items, 0, out, 0, size);
        return out;
    }

    private void check(int index)
    {
        if (index < 0 || index >= size)
        {
            throw new IndexOutOfBoundsException();
        }
    }

    private void ensure(int needed)
    {
        if (needed <= items.length)
        {
            return;
        }
        int bigger = items.length * 2;
        if (bigger < needed)
        {
            bigger = needed;
        }
        Object[] next = new Object[bigger];
        System.arraycopy(items, 0, next, 0, size);
        items = next;
    }
}
