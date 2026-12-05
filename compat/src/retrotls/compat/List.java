package retrotls.compat;

/** Minimal java.util.List replacement for CLDC 1.1. */
public interface List extends Collection
{
    Object get(int index);

    Object set(int index, Object element);

    void add(int index, Object element);

    Object remove(int index);

    int indexOf(Object o);

    boolean add(Object o);
}
