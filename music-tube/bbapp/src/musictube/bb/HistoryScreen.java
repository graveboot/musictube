package musictube.bb;

import java.util.Vector;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.MenuItem;
import net.rim.device.api.ui.UiApplication;
import net.rim.device.api.ui.component.ListField;
import net.rim.device.api.ui.component.ListFieldCallback;
import net.rim.device.api.ui.decor.BackgroundFactory;

import musictube.core.model.Track;

/** The last songs played on this device, newest first. */
public final class HistoryScreen extends DarkScreen
{
    private static final int ROW_HEIGHT = 60;
    private static final int HEADER_HEIGHT = 36;
    private static final int MESSAGE_HEIGHT = 100;
    private static final int STATUS_HEIGHT = 22;
    private static final int BG = 0x0B0B10;
    private static final int ROW_BG = 0x0E0E14;
    private static final int ROW_SELECTED = 0x1E1E28;
    private static final int ACCENT = 0xE50914;
    private static final int MUTED = 0xA8A8B4;
    private static final int DIM = 0x8A8A96;

    private final MusicTubeApp app;
    private final Vector tracks;
    private final HistoryListField list = new HistoryListField();
    private final HistoryListCallback callback = new HistoryListCallback();
    private final MessageField message = new MessageField();
    private final StatusField status = new StatusField();
    private final HeaderField header;
    private boolean messageShown;

    private final Font titleFont = Font.getDefault().derive(Font.BOLD, 18);
    private final Font smallFont = Font.getDefault().derive(Font.PLAIN, 14);
    private final Font noteFont = Font.getDefault().derive(Font.BOLD, 20);

    public HistoryScreen(final MusicTubeApp app)
    {
        super();
        this.app = app;
        this.tracks = PlayHistory.load();

        header = new HeaderField();
        header.setCount(tracks.size());
        add(header);

        messageShown = tracks.size() == 0;
        if (messageShown)
        {
            add(message);
        }

        list.setRowHeight(ROW_HEIGHT);
        list.setCallback(callback);
        list.setSize(tracks.size());
        list.setBackground(BackgroundFactory.createSolidBackground(BG));
        list.setOnPlay(new Runnable()
        {
            public void run()
            {
                playSelected();
            }
        });
        add(list);
        if (tracks.size() > 0)
        {
            list.setSelectedIndex(0);
        }
        list.setFocus();

        DarkRow statusRow = new DarkRow();
        statusRow.add(status);
        add(statusRow);
        status.setText(countText());

        addMenuItem(new MenuItem("Play", 100, 10)
        {
            public void run()
            {
                playSelected();
            }
        });
        addMenuItem(new MenuItem("Clear history", 100, 20)
        {
            public void run()
            {
                PlayHistory.clear();
                tracks.removeAllElements();
                list.setSize(0);
                if (!messageShown)
                {
                    messageShown = true;
                    getMainManager().insert(message, 1);
                }
                header.setCount(0);
                status.setText("history cleared");
                invalidate();
            }
        });
        addMenuItem(new MenuItem("Report", 100, 30)
        {
            public void run()
            {
                app.sendReport();
            }
        });
    }

    protected boolean onSavePrompt()
    {
        return true;
    }

    private void playSelected()
    {
        int index = list.getSelectedIndex();
        if (index < 0 || index >= tracks.size())
        {
            status.setText("select a song first");
            return;
        }
        Track track = (Track)tracks.elementAt(index);
        Vector queue = new Vector();
        for (int i = 0; i < tracks.size(); i++)
        {
            queue.addElement(tracks.elementAt(i));
        }
        app.playTrack(track, queue, index);
        UiApplication.getUiApplication().pushScreen(new PlayerScreen(app));
    }

    private String countText()
    {
        int count = tracks.size();
        return count + (count == 1 ? " song" : " songs");
    }

    private static String clip(String value, int max)
    {
        if (value == null)
        {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "\u2026";
    }

    private final class HistoryListField extends ListField
    {
        private Runnable onPlay;

        void setOnPlay(Runnable onPlay)
        {
            this.onPlay = onPlay;
        }

        void refresh()
        {
            invalidate();
        }

        /**
         * Height left for the list: below the header (and the empty-state
         * message when it is showing) and above the status row. This keeps the
         * list full-height even with 0 or 1 rows, so its dark fill covers the
         * whole area instead of leaving main-manager white behind it.
         */
        private int availableHeight(int remaining)
        {
            int used = HEADER_HEIGHT + STATUS_HEIGHT;
            if (messageShown)
            {
                used += MESSAGE_HEIGHT;
            }
            int available;
            if (getManager() != null && getManager().getHeight() > 0)
            {
                available = getManager().getHeight() - used;
            }
            else if (remaining > 0)
            {
                available = remaining - STATUS_HEIGHT;
            }
            else
            {
                available = Display.getHeight() - used;
            }
            // Never collapse below a single row: the dark paint must still
            // cover the empty viewport.
            if (available < ROW_HEIGHT)
            {
                available = ROW_HEIGHT;
            }
            return available;
        }

        public int getPreferredHeight()
        {
            return availableHeight(0);
        }

        protected void layout(int width, int height)
        {
            // Run ListField's own layout first so it computes its visible-row
            // state, then stretch the field to the remaining content height.
            super.layout(width, height);
            setExtent(width, availableHeight(height));
        }

        protected void paintBackground(Graphics g)
        {
            g.setColor(BG);
            g.fillRect(0, 0, getWidth(), getHeight());
        }

        protected void paint(Graphics g)
        {
            g.setColor(BG);
            g.fillRect(0, 0, getWidth(), getHeight());
            super.paint(g);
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
            if (onPlay != null && (key == '\n' || key == '\r' || key == ' '))
            {
                onPlay.run();
                return true;
            }
            return super.keyChar(key, status, time);
        }
    }

    private final class HistoryListCallback implements ListFieldCallback
    {
        public void drawListRow(ListField field, Graphics g, int index, int y, int width)
        {
            try
            {
                if (index < 0 || index >= tracks.size())
                {
                    return;
                }
                Track track = (Track)tracks.elementAt(index);
                boolean selected = index == field.getSelectedIndex();
                g.setColor(selected ? ROW_SELECTED : ROW_BG);
                g.fillRect(0, y, width, ROW_HEIGHT);
                if (selected)
                {
                    g.setColor(ACCENT);
                    g.fillRect(0, y, 3, ROW_HEIGHT);
                }

                Bitmap art = app.artwork().get(track.thumbnailUrl);
                if (art == null)
                {
                    if (track.thumbnailUrl != null)
                    {
                        app.artwork().request(track.thumbnailUrl, new Runnable()
                        {
                            public void run()
                            {
                                list.refresh();
                            }
                        });
                    }
                    g.setColor(0x22222C);
                    g.fillRoundRect(10, y + 7, 46, 46, 6, 6);
                    g.setColor(0x555560);
                    g.setFont(noteFont);
                    g.drawText("\u266b", 26, y + 16);
                }
                else
                {
                    g.drawBitmap(10, y + 7, 46, 46, art, 0, 0);
                }

                String duration = track.durationText();
                g.setFont(smallFont);
                int durationWidth = duration == null ? 0 : smallFont.getAdvance(duration);
                int right = width - 8;
                g.setColor(DIM);
                g.drawText(duration == null ? "" : duration, right - durationWidth, y + 8);

                g.setColor(0xFFFFFF);
                g.setFont(titleFont);
                g.drawText(clip(track.title, 26), 66, y + 6);
                g.setColor(MUTED);
                g.setFont(smallFont);
                g.drawText(clip(track.artist, 30), 66, y + 28);
            }
            catch (Throwable ignored)
            {
            }
        }

        public Object get(ListField field, int index)
        {
            return index >= 0 && index < tracks.size() ? tracks.elementAt(index) : null;
        }

        public int getPreferredWidth(ListField field)
        {
            return Display.getWidth();
        }

        public int indexOfList(ListField field, String prefix, int start)
        {
            return -1;
        }
    }

    private final class HeaderField extends Field
    {
        private int count;
        private final Font titleFont = Font.getDefault().derive(Font.BOLD, 20);
        private final Font subFont = Font.getDefault().derive(Font.PLAIN, 12);

        HeaderField()
        {
            super(Field.NON_FOCUSABLE);
        }

        void setCount(int value)
        {
            count = value;
            invalidate();
        }

        public int getPreferredWidth()
        {
            return Display.getWidth();
        }

        public int getPreferredHeight()
        {
            return HEADER_HEIGHT;
        }

        protected void layout(int width, int height)
        {
            setExtent(width, HEADER_HEIGHT);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            int width = getWidth();
            g.setColor(BG);
            g.fillRect(0, 0, width, HEADER_HEIGHT);
            g.setColor(0xFFFFFF);
            g.setFont(titleFont);
            g.drawText("History", 10, 3);
            String sub = count == 0 ? "last 30 played" : count + " of last 30";
            g.setColor(DIM);
            g.setFont(subFont);
            g.drawText(sub, width - subFont.getAdvance(sub) - 10, 12);
            g.setColor(ACCENT);
            g.fillRect(0, HEADER_HEIGHT - 2, width, 2);
        }
    }

    private static final class MessageField extends Field
    {
        private static final Font HEAD = Font.getDefault().derive(Font.BOLD, 18);
        private static final Font BODY = Font.getDefault().derive(Font.PLAIN, 14);

        MessageField()
        {
            super(Field.NON_FOCUSABLE);
        }

        public int getPreferredWidth()
        {
            return Display.getWidth();
        }

        public int getPreferredHeight()
        {
            return MESSAGE_HEIGHT;
        }

        protected void layout(int width, int height)
        {
            setExtent(width, MESSAGE_HEIGHT);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            int width = getWidth();
            g.setColor(BG);
            g.fillRect(0, 0, width, MESSAGE_HEIGHT);
            String head = "No songs played yet";
            String body = "Play a song and it will appear here";
            g.setColor(0xE8E8F0);
            g.setFont(HEAD);
            g.drawText(head, (width - HEAD.getAdvance(head)) / 2, 27);
            g.setColor(DIM);
            g.setFont(BODY);
            g.drawText(body, (width - BODY.getAdvance(body)) / 2, 55);
        }
    }

    private static final class StatusField extends Field
    {
        private String text = "";
        private final Font font = Font.getDefault().derive(Font.PLAIN, 14);

        StatusField()
        {
            super(Field.NON_FOCUSABLE);
        }

        void setText(String value)
        {
            text = value == null ? "" : value;
            invalidate();
        }

        public int getPreferredWidth()
        {
            return Display.getWidth();
        }

        public int getPreferredHeight()
        {
            return 20;
        }

        protected void layout(int width, int height)
        {
            setExtent(width, 20);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            g.setColor(DIM);
            g.setFont(font);
            g.drawText(text, 10, 3);
        }
    }
}
