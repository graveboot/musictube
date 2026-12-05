package musictube.bb;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.FieldChangeListener;
import net.rim.device.api.ui.Graphics;

/** 42x42 focusable icon button, used for the transport controls. */
public final class IconButton extends Field
{
    private Bitmap icon;
    private final FieldChangeListener listener;
    private final int context;

    public IconButton(String resource, FieldChangeListener listener, int context)
    {
        super(Field.FOCUSABLE);
        this.icon = Bitmap.getBitmapResource(resource);
        this.listener = listener;
        this.context = context;
    }

    public void setIcon(String resource)
    {
        Bitmap next = Bitmap.getBitmapResource(resource);
        if (next != icon)
        {
            icon = next;
            invalidate();
        }
    }

    public int getPreferredWidth()
    {
        return 44;
    }

    public int getPreferredHeight()
    {
        return 42;
    }

    protected void layout(int width, int height)
    {
        setExtent(44, 42);
    }

    protected void paintBackground(Graphics g)
    {
    }

    protected void drawFocus(Graphics g, boolean on)
    {
    }

    protected void paint(Graphics g)
    {
        g.setColor(isFocus() ? 0xE50914 : 0x1A1A24);
        g.fillRoundRect(2, 1, 40, 40, 8, 8);
        if (icon != null)
        {
            int iw = icon.getWidth();
            int ih = icon.getHeight();
            g.drawBitmap((getWidth() - iw) / 2, (getHeight() - ih) / 2,
                iw, ih, icon, 0, 0);
        }
    }

    protected boolean navigationClick(int status, int time)
    {
        if (listener != null)
        {
            listener.fieldChanged(this, context);
        }
        return true;
    }

    protected boolean keyChar(char key, int status, int time)
    {
        if (key == '\n' || key == ' ')
        {
            if (listener != null)
            {
                listener.fieldChanged(this, context);
            }
            return true;
        }
        return false;
    }
}

