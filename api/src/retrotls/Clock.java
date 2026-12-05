package retrotls;

/**
 * Pluggable clock.
 *
 * Certificates are now routinely issued with lifetimes measured in weeks, and
 * legacy handset clocks drift or reset when the battery is removed. Validation
 * therefore needs an explicit, injectable time source and a way to report that
 * the clock is untrustworthy - never a silent fallback that accepts anything.
 */
public interface Clock
{
    /** Current wall-clock time in milliseconds since the epoch. */
    long currentTimeMillis();

    /**
     * Whether the device can establish that its clock is approximately correct
     * (for example it synchronised with the network).
     *
     * Implementations that cannot tell must return false. Validation treats
     * "false" as a diagnostic, not as permission to skip date checks.
     */
    boolean isClockTrusted();
}
