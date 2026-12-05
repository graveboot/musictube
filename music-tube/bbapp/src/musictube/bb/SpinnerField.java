package musictube.bb;

import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.UiApplication;

/** Small indeterminate spinner for search/loading. */
public final class SpinnerField extends Field
{
    private volatile boolean active;
    private int angle;
    private Thread thread;

    public SpinnerField()
    {
        super(Field.NON_FOCUSABLE);
    }

    public void start()
    {
        if (active)
        {
            return;
        }
        active = true;
        thread = new Thread()
        {
            public void run()
            {
                while (active)
                {
                    angle = (angle + 30) % 360;
                    UiApplication.getUiApplication().invokeLater(new Runnable()
                    {
                        public void run()
                        {
                            SpinnerField.this.invalidate();
                        }
                    });
                    try
                    {
                        Thread.sleep(100);
                    }
                    catch (InterruptedException ignored)
                    {
                    }
                }
            }
        };
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    public void stop()
    {
        active = false;
        invalidate();
    }

    public int getPreferredWidth()
    {
        return 22;
    }

    public int getPreferredHeight()
    {
        return 22;
    }

    protected void layout(int width, int height)
    {
        setExtent(22, 22);
    }

    protected void paintBackground(Graphics g)
    {
    }

    protected void paint(Graphics g)
    {
        // Fill the whole field dark; the pill behind it is drawn by SearchBar.
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, getWidth(), getHeight());

        if (!active)
        {
            return;
        }
        g.setColor(0xE50914);
        g.drawArc(3, 3, 16, 16, angle, 270);
    }
}
