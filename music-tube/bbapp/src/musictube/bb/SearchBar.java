package musictube.bb;

import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.container.HorizontalFieldManager;

/** A dark rounded search pill that holds just the text input. */
public final class SearchBar extends HorizontalFieldManager
{
    private final SearchInput field;

    public SearchBar()
    {
        super();
        field = new SearchInput();
        add(field);
    }

    public SearchInput field()
    {
        return field;
    }

    public int getPreferredHeight()
    {
        return 44;
    }

    protected void paintBackground(Graphics g)
    {
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    protected void paint(Graphics g)
    {
        int width = getWidth();
        int height = getHeight();

        // The manager's empty area is not painted by setBackground on BBOS.
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, width, height);

        // Pill fills the bar width with 4 px margins, 36 px tall.
        g.setColor(0x16161E);
        g.fillRoundRect(4, 4, width - 8, 36, 10, 10);
        g.setColor(0x33333F);
        g.drawRoundRect(4, 4, width - 8, 36, 10, 10);
        super.paint(g);
    }
}
