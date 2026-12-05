package retrotls.compat;

/** Doubly linked list, present only because a few fork classes request it. */
public class LinkedList implements List
{
    private static final class Node
    {
        Object value;
        Node prev;
        Node next;
    }

    private Node head;
    private Node tail;
    private int size;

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
        int i = 0;
        for (Node n = head; n != null; n = n.next, i++)
        {
            if (o == null ? n.value == null : o.equals(n.value))
            {
                return i;
            }
        }
        return -1;
    }

    public Object get(int index)
    {
        return node(index).value;
    }

    private Node node(int index)
    {
        if (index < 0 || index >= size)
        {
            throw new IndexOutOfBoundsException();
        }
        Node n = head;
        for (int i = 0; i < index; i++)
        {
            n = n.next;
        }
        return n;
    }

    public Object set(int index, Object element)
    {
        Node n = node(index);
        Object old = n.value;
        n.value = element;
        return old;
    }

    public void add(int index, Object element)
    {
        if (index == size)
        {
            add(element);
            return;
        }
        Node at = node(index);
        Node n = new Node();
        n.value = element;
        n.next = at;
        n.prev = at.prev;
        if (at.prev == null)
        {
            head = n;
        }
        else
        {
            at.prev.next = n;
        }
        at.prev = n;
        size++;
    }

    public boolean add(Object o)
    {
        Node n = new Node();
        n.value = o;
        n.prev = tail;
        if (tail == null)
        {
            head = n;
        }
        else
        {
            tail.next = n;
        }
        tail = n;
        size++;
        return true;
    }

    public Object remove(int index)
    {
        Node n = node(index);
        unlink(n);
        return n.value;
    }

    public boolean remove(Object o)
    {
        for (Node n = head; n != null; n = n.next)
        {
            if (o == null ? n.value == null : o.equals(n.value))
            {
                unlink(n);
                return true;
            }
        }
        return false;
    }

    private void unlink(Node n)
    {
        if (n.prev == null)
        {
            head = n.next;
        }
        else
        {
            n.prev.next = n.next;
        }
        if (n.next == null)
        {
            tail = n.prev;
        }
        else
        {
            n.next.prev = n.prev;
        }
        size--;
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
        head = null;
        tail = null;
        size = 0;
    }

    public Iterator iterator()
    {
        return new Iterator()
        {
            private Node next = head;

            public boolean hasNext()
            {
                return next != null;
            }

            public Object next()
            {
                if (next == null)
                {
                    throw new java.util.NoSuchElementException();
                }
                Object v = next.value;
                next = next.next;
                return v;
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
        for (Node n = head; n != null; n = n.next)
        {
            out[i++] = n.value;
        }
        return out;
    }
}
