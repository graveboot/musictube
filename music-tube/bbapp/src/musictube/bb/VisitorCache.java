package musictube.bb;

import javax.microedition.rms.RecordStore;

/**
 * Caches the InnerTube visitorData across app starts. It is a small opaque
 * session token, not a credential; a rejected value is cleared by the caller
 * and fetched again.
 */
final class VisitorCache
{
    private static final String STORE = "musictube.visitor";

    private VisitorCache()
    {
    }

    static String load()
    {
        RecordStore rs = null;
        try
        {
            rs = RecordStore.openRecordStore(STORE, false);
            if (rs.getNumRecords() > 0)
            {
                byte[] data = rs.getRecord(1);
                if (data != null && data.length > 0)
                {
                    return new String(data);
                }
            }
        }
        catch (Exception ignored)
        {
        }
        finally
        {
            close(rs);
        }
        return null;
    }

    static void save(String value)
    {
        if (value == null || value.length() == 0)
        {
            return;
        }
        RecordStore rs = null;
        try
        {
            byte[] data = value.getBytes();
            rs = RecordStore.openRecordStore(STORE, true);
            if (rs.getNumRecords() == 0)
            {
                rs.addRecord(data, 0, data.length);
            }
            else
            {
                rs.setRecord(1, data, 0, data.length);
            }
        }
        catch (Exception ignored)
        {
        }
        finally
        {
            close(rs);
        }
    }

    static void clear()
    {
        try
        {
            RecordStore.deleteRecordStore(STORE);
        }
        catch (Exception ignored)
        {
        }
    }

    private static void close(RecordStore rs)
    {
        try
        {
            if (rs != null)
            {
                rs.closeRecordStore();
            }
        }
        catch (Exception ignored)
        {
        }
    }
}
