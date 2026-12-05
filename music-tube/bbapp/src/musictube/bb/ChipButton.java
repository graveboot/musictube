package musictube.bb;

import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.FieldChangeListener;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;

/** Dark suggestion chip; avoids the white default ButtonField theme. */
public final class ChipButton extends Field
{
    private static final int CHIP_HEIGHT = 32;

    private final String text;
    private final FieldChangeListener listener;

    public ChipButton(String text, FieldChangeListener listener)
    {
        super(Field.FOCUSABLE);
        this.text = text;
        this.listener = listener;
    }

    public int getPreferredWidth()
    {
        return chipWidth();
    }

    public int getPreferredHeight()
    {
        return CHIP_HEIGHT;
    }

    protected void layout(int width, int height)
    {
        setExtent(chipWidth(), CHIP_HEIGHT);
    }

    private static int chipWidth()
    {
        int width = Display.getWidth() / 4 - 2;
        return width < 40 ? 40 : width;
    }

    protected void paintBackground(Graphics g)
    {
    }

    protected void drawFocus(Graphics g, boolean on)
    {
    }

    protected void paint(Graphics g)
    {
        int width = getWidth();
        int height = getHeight();

        // Fill the gap around the rounded chip so no white parent shows through.
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, width, height);

        g.setColor(isFocus() ? 0xE50914 : 0x1A1A24);
        g.fillRoundRect(2, 2, width - 4, height - 4, 8, 8);

        Font font = Font.getDefault().derive(Font.BOLD, 13);
        g.setFont(font);
        g.setColor(isFocus() ? 0xFFFFFF : 0xD0D0D8);
        int textWidth = font.getAdvance(text);
        int x = 2 + (width - 4 - textWidth) / 2;
        int y = (height - font.getHeight()) / 2;
        g.drawText(text, x, y);
    }

    protected boolean navigationClick(int status, int time)
    {
        if (listener != null)
        {
            listener.fieldChanged(this, 0);
        }
        return true;
    }

    protected boolean keyChar(char key, int status, int time)
    {
        if (key == '\n' || key == ' ')
        {
            if (listener != null)
            {
                listener.fieldChanged(this, 0);
            }
            return true;
        }
        return false;
    }
}
