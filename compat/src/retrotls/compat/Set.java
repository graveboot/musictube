package retrotls.compat;

/** Minimal java.util.Set replacement for CLDC 1.1. */
public interface Set extends Collection
{
    boolean add(Object o);

    boolean remove(Object o);

    boolean contains(Object o);

    Iterator iterator();
}
