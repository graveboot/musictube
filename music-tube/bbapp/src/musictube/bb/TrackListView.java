package musictube.bb;

import java.util.Vector;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.TouchEvent;

import musictube.core.model.Track;

/**
 * Deterministic scrolling track list. ListField's native viewport could keep
 * believing off-screen rows were visible after the field was clipped, so focus
 * moved below the screen without scrolling. This field owns selected/topRow and
 * explicitly keeps the selected row visible.
 */
final class TrackListView extends Field
{
    static final int ROW_HEIGHT = 54;

    private final MusicTubeApp app;
    private final Font boldFont = Font.getDefault().derive(Font.BOLD, 18);
    private final Font smallFont = Font.getDefault().derive(Font.PLAIN, 14);
    private Vector tracks = new Vector();
    private int selected;
    private int topRow;
    private Runnable onPlay;

    TrackListView(MusicTubeApp app)
    {
        super(Field.FOCUSABLE);
        this.app = app;
    }

    void setTracks(Vector next)
    {
        tracks = next == null ? new Vector() : next;
        selected = 0;
        topRow = 0;
        invalidate();
    }

    int getSelectedIndex()
    {
        return selected;
    }

    int getSize()
    {
        return tracks.size();
    }

    void setSelectedIndex(int index)
    {
        if (tracks.size() == 0)
        {
            selected = 0;
            topRow = 0;
            invalidate();
            return;
        }
        if (index < 0)
        {
            index = 0;
        }
        if (index >= tracks.size())
        {
            index = tracks.size() - 1;
        }
        selected = index;
        ensureVisible();
        invalidate();
    }

    Track selectedTrack()
    {
        if (selected < 0 || selected >= tracks.size())
        {
            return null;
        }
        return (Track)tracks.elementAt(selected);
    }

    void setOnPlay(Runnable onPlay)
    {
        this.onPlay = onPlay;
    }

    void refresh()
    {
        invalidate();
    }

    public int getPreferredWidth()
    {
        return Display.getWidth();
    }

    public int getPreferredHeight()
    {
        return availableHeight();
    }

    protected void layout(int width, int height)
    {
        setExtent(width, availableHeight());
    }

    private int availableHeight()
    {
        // Header 44 + status 22 + search 44 + chips 32.
        int max = Display.getHeight() - 44 - 22 - 44 - 32;
        if (max < ROW_HEIGHT)
        {
            max = ROW_HEIGHT;
        }
        return max;
    }

    private int visibleRows()
    {
        int visible = getHeight() / ROW_HEIGHT;
        return visible < 1 ? 1 : visible;
    }

    private void clampTop()
    {
        int visible = visibleRows();
        int max = tracks.size() - visible;
        if (max < 0)
        {
            max = 0;
        }
        if (topRow > max)
        {
            topRow = max;
        }
        if (topRow < 0)
        {
            topRow = 0;
        }
    }

    private void ensureVisible()
    {
        int visible = visibleRows();
        if (selected < topRow)
        {
            topRow = selected;
        }
        else if (selected >= topRow + visible)
        {
            topRow = selected - visible + 1;
        }
        clampTop();
    }

    private void move(int delta)
    {
        if (tracks.size() == 0)
        {
            return;
        }
        int next = selected + delta;
        if (next < 0)
        {
            next = 0;
        }
        if (next >= tracks.size())
        {
            next = tracks.size() - 1;
        }
        if (next != selected)
        {
            selected = next;
            ensureVisible();
            invalidate();
        }
    }

    protected void paintBackground(Graphics g)
    {
    }

    protected void drawFocus(Graphics g, boolean on)
    {
    }

    protected void paint(Graphics g)
    {
        int w = getWidth();
        int h = getHeight();
        g.setColor(DarkScreen.DARK);
        g.fillRect(0, 0, w, h);

        if (tracks.size() == 0)
        {
            g.setColor(0x8A8A96);
            g.setFont(smallFont);
            g.drawText("No tracks", 12, 8);
            return;
        }

        clampTop();
        int visible = visibleRows();
        for (int i = 0; i < visible; i++)
        {
            int row = topRow + i;
            if (row >= tracks.size())
            {
                break;
            }
            drawRow(g, row, i * ROW_HEIGHT, w);
        }

        if (tracks.size() > visible)
        {
            int trackX = w - 3;
            g.setColor(0x33333F);
            g.fillRect(trackX, 0, 3, h);
            int barH = h * visible / tracks.size();
            if (barH < 12)
            {
                barH = 12;
            }
            int barY = h * topRow / tracks.size();
            g.setColor(0xE50914);
            g.fillRect(trackX, barY, 3, barH);
        }
    }

    private void drawRow(Graphics g, int index, int y, int width)
    {
        Track track = (Track)tracks.elementAt(index);
        boolean isSelected = index == selected;

        g.setColor(isSelected ? 0x1E1E28 : 0x0E0E14);
        g.fillRect(0, y, width, ROW_HEIGHT);
        if (isSelected)
        {
            g.setColor(0xE50914);
            g.fillRect(0, y, 3, ROW_HEIGHT);
        }

        Bitmap art = app.artwork().get(track.thumbnailUrl);
        if (art == null)
        {
            app.artwork().request(track.thumbnailUrl, new Runnable()
            {
                public void run()
                {
                    invalidate();
                }
            });
        }
        if (art != null)
        {
            g.drawBitmap(10, y + 6, 42, 42, art, 0, 0);
        }
        else
        {
            g.setColor(0x22222C);
            g.fillRoundRect(10, y + 6, 42, 42, 6, 6);
            g.setColor(0x555560);
            g.setFont(boldFont);
            g.drawText("\u266b", 24, y + 14);
        }

        g.setFont(boldFont);
        g.setColor(0xFFFFFF);
        g.drawText(clip(track.title, 24), 66, y + 4);
        g.setFont(smallFont);
        g.setColor(0xA8A8B4);
        g.drawText(clip(track.artist, 28), 66, y + 26);
        g.setColor(0x8A8A96);
        g.drawText(track.durationText(), width - 38, y + 4);
    }

    protected boolean navigationMovement(int dx, int dy, int status, int time)
    {
        if (dy < 0)
        {
            if (selected > 0)
            {
                move(-1);
                return true;
            }
            return super.navigationMovement(dx, dy, status, time);
        }
        if (dy > 0)
        {
            if (selected + 1 < tracks.size())
            {
                move(1);
                return true;
            }
            return super.navigationMovement(dx, dy, status, time);
        }
        return super.navigationMovement(dx, dy, status, time);
    }

    protected boolean navigationClick(int status, int time)
    {
        if (onPlay != null)
        {
            onPlay.run();
            return true;
        }
        return super.navigationClick(status, time);
    }

    protected boolean keyChar(char key, int status, int time)
    {
        if (onPlay != null && (key == '\n' || key == ' '))
        {
            onPlay.run();
            return true;
        }
        return super.keyChar(key, status, time);
    }

    protected boolean touchEvent(TouchEvent message)
    {
        int ev = message.getEvent();
        int x = message.getX(0);
        int y = message.getY(0);
        if (x < 0 || x >= getWidth() || y < 0 || y >= getHeight())
        {
            return super.touchEvent(message);
        }
        int row = topRow + y / ROW_HEIGHT;
        if (row < 0 || row >= tracks.size())
        {
            return false;
        }
        if (ev == TouchEvent.DOWN)
        {
            selected = row;
            ensureVisible();
            invalidate();
            return true;
        }
        if ((ev == TouchEvent.UP || ev == TouchEvent.CLICK) && onPlay != null)
        {
            selected = row;
            ensureVisible();
            invalidate();
            onPlay.run();
            return true;
        }
        return false;
    }

    private static String clip(String value, int max)
    {
        if (value == null)
        {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "\u2026";
    }
}
