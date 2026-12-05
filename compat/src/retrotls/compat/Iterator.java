package retrotls.compat;

/**
 * Minimal java.util.Iterator replacement for CLDC 1.1.
 *
 * CLDC has Enumeration but no Iterator; Bouncy Castle uses Iterator throughout
 * its collection code, so this mirrors the Java 1.4 interface exactly.
 */
public interface Iterator
{
    boolean hasNext();

    Object next();

    void remove();
}
