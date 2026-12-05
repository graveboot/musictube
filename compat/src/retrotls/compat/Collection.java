package retrotls.compat;

/** Minimal java.util.Collection replacement for CLDC 1.1. */
public interface Collection
{
    int size();

    boolean isEmpty();

    boolean contains(Object o);

    Iterator iterator();

    Object[] toArray();

    boolean add(Object o);

    boolean remove(Object o);

    boolean addAll(Collection c);

    void clear();
}
