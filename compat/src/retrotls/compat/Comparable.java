package retrotls.compat;

/** java.lang.Comparable is absent from CLDC 1.1. Fork sources get an explicit import. */
public interface Comparable
{
    int compareTo(Object o);
}
