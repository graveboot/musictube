package retrotls.crypto;

/**
 * Raised when the randomness subsystem cannot establish a trustworthy state.
 *
 * This is deliberately a distinct type from generic I/O failures: callers must
 * be able to distinguish "the network was flaky" from "the device cannot
 * produce secure keys", and only the latter is a reason to refuse to connect.
 */
public class EntropyException extends Exception
{
    /** Not enough entropy was collected within the deadline. */
    public static final int INSUFFICIENT_ENTROPY = 1;
    /** A health test rejected the source as stuck or biased. */
    public static final int HEALTH_TEST_FAILED = 2;
    /** The DRBG requires a reseed before further output. */
    public static final int RESEED_REQUIRED = 3;
    /** The generator was used before instantiation. */
    public static final int NOT_SEEDED = 4;

    private final int reason;

    public EntropyException(int reason, String message)
    {
        super(message);
        this.reason = reason;
    }

    public int getReason()
    {
        return reason;
    }
}
