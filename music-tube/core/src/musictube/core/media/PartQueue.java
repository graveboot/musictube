package musictube.core.media;

/**
 * Queue of completed ADTS part files, filled by the downloader. Kept free of
 * file APIs so the stream logic can be tested off-device.
 */
public interface PartQueue
{
    int partCount();

    /** Part name, or null when it has not been produced yet. */
    String partAt(int index);

    /** Size in bytes of a produced part, or -1 when it is not ready yet. */
    long partSize(int index);

    /** Decoded duration of a produced part, or 0 when it is not ready yet. */
    long partDurationMs(int index);

    boolean isDone();

    boolean isStopped();

    String error();

    /** Blocks until the part at index exists or the producer finishes/stops. */
    void awaitPart(int index) throws InterruptedException;
}
