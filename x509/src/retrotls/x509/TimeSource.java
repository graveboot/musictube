package retrotls.x509;

/** Minimal time source so validity checks are testable and injectable. */
public interface TimeSource
{
    long currentTimeMillis();
}
