package musictube.bb;

import javax.microedition.rms.RecordStore;

import retrotls.crypto.SeedStore;

/**
 * SeedStore over a MIDP record store. Record stores are private to the MIDlet
 * suite unless created with AUTHMODE_ANY, which this never does.
 */
public final class RmsSeedStore implements SeedStore
{
    private final String name;

    public RmsSeedStore(String name)
    {
        this.name = name;
    }

    public byte[] load()
    {
        RecordStore rs = null;
        try
        {
            rs = RecordStore.openRecordStore(name, false);
            return rs.getNumRecords() > 0 ? rs.getRecord(1) : null;
        }
        catch (Exception e)
        {
            return null;
        }
        finally
        {
            close(rs);
        }
    }

    public boolean save(byte[] seed)
    {
        RecordStore rs = null;
        try
        {
            rs = RecordStore.openRecordStore(name, true);
            if (rs.getNumRecords() == 0)
            {
                rs.addRecord(seed, 0, seed.length);
            }
            else
            {
                rs.setRecord(1, seed, 0, seed.length);
            }
            return true;
        }
        catch (Exception e)
        {
            return false;
        }
        finally
        {
            close(rs);
        }
    }

    private static void close(RecordStore rs)
    {
        try
        {
            if (rs != null) rs.closeRecordStore();
        }
        catch (Exception ignored) { }
    }
}

