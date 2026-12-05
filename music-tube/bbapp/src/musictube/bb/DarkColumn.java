package musictube.bb;

import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.container.VerticalFieldManager;

/**
 * Vertical manager that fills its own bounds dark, because BBOS managers do
 * not paint the empty area left over after laying out their children.
 */
public class DarkColumn extends VerticalFieldManager
{
    public DarkColumn()
    {
        super();
    }

    public DarkColumn(long style)
    {
        super(style);
    }

    protected void paintBackground(Graphics g)
    {
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    public int getPreferredWidth()
    {
        return Display.getWidth();
    }

    protected void paint(Graphics g)
    {
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, getWidth(), getHeight());
        super.paint(g);
    }
}
