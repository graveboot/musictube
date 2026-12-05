package musictube.bb;

import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.container.MainScreen;
import net.rim.device.api.ui.decor.BackgroundFactory;

/**
 * MainScreen that explicitly paints its whole surface dark. On BBOS a
 * manager's setBackground does not cover the empty/remaining area, so every
 * paint pass fills the full bounds before drawing children.
 */
public class DarkScreen extends MainScreen
{
    public static final int DARK = 0x0B0B10;

    public DarkScreen()
    {
        super();
        setBackground(BackgroundFactory.createSolidBackground(DARK));
        try
        {
            getMainManager().setBackground(BackgroundFactory.createSolidBackground(DARK));
        }
        catch (Throwable ignored)
        {
        }
    }

    public DarkScreen(long style)
    {
        super(style);
        setBackground(BackgroundFactory.createSolidBackground(DARK));
        try
        {
            getMainManager().setBackground(BackgroundFactory.createSolidBackground(DARK));
        }
        catch (Throwable ignored)
        {
        }
    }

    protected void paintBackground(Graphics g)
    {
        g.setColor(DARK);
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    protected void paint(Graphics g)
    {
        g.setColor(DARK);
        g.fillRect(0, 0, getWidth(), getHeight());
        super.paint(g);
    }
}
