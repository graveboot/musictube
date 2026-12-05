package musictube.core.media;

import java.io.IOException;

/** Opens a produced part by name. */
public interface PartOpener
{
    PartHandle open(String name) throws IOException;
}
