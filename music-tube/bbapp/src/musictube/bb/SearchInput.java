package musictube.bb;

import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.TouchEvent;

/** Minimal dark text input: no "Empty" label, no blue caret, no white field. */
public final class SearchInput extends Field
{
    private static final int LEFT = 12;
    private static final int RIGHT = 4;

    private final StringBuffer text = new StringBuffer();
    private final Font font = Font.getDefault().derive(Font.PLAIN, 16);
    private Runnable onSubmit;

    public SearchInput()
    {
        super(Field.FOCUSABLE);
    }

    public String getText()
    {
        return text.toString();
    }

    public void setText(String value)
    {
        text.setLength(0);
        if (value != null)
        {
            text.append(value);
        }
        invalidate();
    }

    public void setOnSubmit(Runnable onSubmit)
    {
        this.onSubmit = onSubmit;
    }

    public int getPreferredWidth()
    {
        return Math.max(120, Display.getWidth() - 70);
    }

    public int getPreferredHeight()
    {
        return 44;
    }

    protected void layout(int width, int height)
    {
        setExtent(getPreferredWidth(), 44);
    }

    protected void paintBackground(Graphics g)
    {
    }

    protected void drawFocus(Graphics g, boolean on)
    {
    }

    /** Tail-scrolls value so its end fits between the insets. */
    private String visible(String value, int max)
    {
        if (max < 10)
        {
            max = 10;
        }
        String shown = value;
        while (shown.length() > 1 && font.getAdvance(shown) > max)
        {
            shown = shown.substring(1);
        }
        return shown;
    }

    protected void paint(Graphics g)
    {
        g.setFont(font);
        int y = (getHeight() - font.getHeight()) / 2;
        int max = getWidth() - LEFT - RIGHT;
        String value = text.toString();
        String shown = visible(value, max);
        if (text.length() == 0)
        {
            g.setColor(0x8A8A96);
            g.drawText("Search songs, artists", LEFT, y);
        }
        else
        {
            g.setColor(0xFFFFFF);
            g.drawText(shown, LEFT, y);
        }
        if (isFocus())
        {
            int caret = LEFT + font.getAdvance(shown);
            int limit = getWidth() - 2;
            if (caret > limit)
            {
                caret = limit;
            }
            if (caret < LEFT)
            {
                caret = LEFT;
            }
            g.setColor(0xE50914);
            g.fillRect(caret, y, 1, font.getHeight());
        }
    }

    protected boolean navigationClick(int status, int time)
    {
        // Consume the click: focus the field instead of letting the screen
        // open the BlackBerry options/menu.
        setFocus();
        return true;
    }

    protected boolean touchEvent(TouchEvent message)
    {
        if (message.getEvent() == TouchEvent.DOWN)
        {
            setFocus();
        }
        return true;
    }

    protected boolean keyChar(char key, int status, int time)
    {
        if (key == '\n')
        {
            if (onSubmit != null)
            {
                onSubmit.run();
            }
            return true;
        }
        if (key == 8)
        {
            if (text.length() > 0)
            {
                text.setLength(text.length() - 1);
                invalidate();
            }
            return true;
        }
        if (key >= 0x20)
        {
            text.append(key);
            invalidate();
            return true;
        }
        return false;
    }
}
