package musictube.bb;

import java.util.Vector;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.FieldChangeListener;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.MenuItem;
import net.rim.device.api.ui.Screen;
import net.rim.device.api.ui.UiApplication;
import net.rim.device.api.ui.component.ListField;
import net.rim.device.api.ui.component.ListFieldCallback;
import net.rim.device.api.ui.decor.BackgroundFactory;
import musictube.core.model.Track;

/** Search-first home screen, styled for a 480x360 BlackBerry. */
public final class HomeScreen extends DarkScreen
{
    private static final int ROW_HEIGHT = 54;

    private final MusicTubeApp app;
    private final SearchBar search = new SearchBar();
    private final TrackListField list = new TrackListField();
    private final StatusField status = new StatusField();
    private final SpinnerField spinner = new SpinnerField();
    private final TrackListCallback callback = new TrackListCallback();
    private final Font boldFont = Font.getDefault().derive(Font.BOLD, 18);
    private final Font smallFont = Font.getDefault().derive(Font.PLAIN, 14);
    private Vector tracks = new Vector();
    private DarkRow suggestions;
    private int searchToken;
    private boolean uiReported;

    public HomeScreen(final MusicTubeApp app)
    {
        super();
        this.app = app;
        add(new HeaderField());

        // Status row goes directly under the header so the spinner is always
        // visible; the old bottom status row fell off the 360 px screen.
        DarkRow statusRow = new DarkRow();
        statusRow.add(spinner);
        statusRow.add(status);
        add(statusRow);

        // 410 px input + 44 px button = 454, centered in 480.
        DarkRow searchRow = new DarkRow(Field.FIELD_HCENTER);
        searchRow.add(search);
        search.field().setOnSubmit(new Runnable()
        {
            public void run()
            {
                performSearch();
            }
        });
        IconButton go = new IconButton("search.png", new FieldChangeListener()
        {
            public void fieldChanged(Field field, int context)
            {
                performSearch();
            }
        }, 0);
        searchRow.add(go);
        add(searchRow);

        suggestions = new DarkRow();
        addChip(suggestions, "Top hits");
        addChip(suggestions, "Trending");
        addChip(suggestions, "Lo-fi");
        addChip(suggestions, "Chill");
        add(suggestions);

        list.setRowHeight(ROW_HEIGHT);
        list.setCallback(callback);
        list.setSize(0);
        list.setBackground(BackgroundFactory.createSolidBackground(0x0B0B10));
        list.setOnPlay(new Runnable()
        {
            public void run()
            {
                playSelected();
            }
        });
        add(list);
        list.setFocus();

        addMenuItem(new MenuItem("Search", 100, 10)
        {
            public void run()
            {
                performSearch();
            }
        });
        addMenuItem(new MenuItem("Play selected", 100, 20)
        {
            public void run()
            {
                playSelected();
            }
        });
        addMenuItem(new MenuItem("Now playing", 100, 25)
        {
            public void run()
            {
                if (!app.isPlaybackActive())
                {
                    status.setText("nothing is playing");
                    return;
                }
                UiApplication ui = UiApplication.getUiApplication();
                Screen active = ui.getActiveScreen();
                if (!(active instanceof PlayerScreen))
                {
                    ui.pushScreen(new PlayerScreen(app));
                }
            }
        });
        addMenuItem(new MenuItem("History", 100, 15)
        {
            public void run()
            {
                UiApplication.getUiApplication().pushScreen(new HistoryScreen(app));
            }
        });
        addMenuItem(new MenuItem("Report", 100, 30)
        {
            public void run()
            {
                app.sendReport();
            }
        });

        // Fill the front screen from the last search synchronously. No launch
        // search: the chips / Enter / search button are the only triggers, so
        // the list no longer reloads cached rows then results on startup.
        Vector cached = SuggestionCache.load();
        if (cached.size() > 0)
        {
            tracks = cached;
            list.setSize(tracks.size());
            list.setSelectedIndex(0);
        }

        spinner.stop();
        status.setText("suggestions - tap a chip or search");
    }

    private void addChip(DarkRow row, final String term)
    {
        ChipButton chip = new ChipButton(term, new FieldChangeListener()
        {
            public void fieldChanged(Field field, int context)
            {
                search.field().setText(term);
                performSearch();
            }
        });
        row.add(chip);
    }

    public void setStatus(final String text)
    {
        UiApplication.getUiApplication().invokeLater(new Runnable()
        {
            public void run()
            {
                status.setText(text);
            }
        });
    }

    protected boolean onSavePrompt()
    {
        return true;
    }

    public boolean onClose()
    {
        if (app.isPlaybackActive())
        {
            app.requestBackground();
            setStatus("playing in background");
            return false;
        }
        return super.onClose();
    }

    protected void onUiEngineAttached(boolean attached)
    {
        super.onUiEngineAttached(attached);
        if (!attached || uiReported)
        {
            return;
        }
        uiReported = true;
        UiApplication.getUiApplication().invokeLater(new Runnable()
        {
            public void run()
            {
                app.uiLine("ui: home " + getWidth() + "x" + getHeight());
                app.uiLine("ui: list " + list.getWidth() + "x" + list.getHeight() +
                    " rows=" + list.getSize());
                app.uiLine("ui: searchbar " + search.getWidth() + "x" + search.getHeight());
                app.uiLine("ui: chips " + suggestions.getWidth() + "x" +
                    suggestions.getHeight());
                app.uiLine("ui: status " + status.getWidth() + "x" + status.getHeight());
                app.uiLine("ui: tracks " + tracks.size());
                int fields = getFieldCount();
                for (int i = 0; i < fields; i++)
                {
                    Field f = getField(i);
                    app.uiLine("ui: field" + i + " " + f.getWidth() + "x" +
                        f.getHeight());
                }
                app.reportUi("ui");
            }
        });
    }

    private void performSearch()
    {
        String text = search.field().getText() == null ? "" : search.field().getText().trim();
        if (text.length() == 0)
        {
            status.setText("enter a song or artist");
            return;
        }
        status.setText("searching " + text + "...");
        spinner.start();
        startSearch(text);
    }

    private void startSearch(final String text)
    {
        final int token = ++searchToken;
        app.search(text, new MusicTubeApp.SearchCallback()
        {
            public void onResults(Vector results)
            {
                if (token == searchToken)
                {
                    applyResults(results);
                }
            }

            public void onError(String message)
            {
                if (token == searchToken)
                {
                    applyError(message);
                }
            }
        });
    }

    private void playSelected()
    {
        int index = list.getSelectedIndex();
        if (index < 0 || index >= tracks.size())
        {
            status.setText("select a track first");
            return;
        }
        final Track track = (Track)tracks.elementAt(index);
        app.artwork().requestCover(track.coverUrl, null);
        app.playTrack(track, tracks, index);
        UiApplication.getUiApplication().pushScreen(new PlayerScreen(app));
    }

    private void applyResults(Vector results)
    {
        spinner.stop();
        tracks = results;
        SuggestionCache.save(tracks);
        list.setSize(tracks.size());
        if (tracks.size() > 0)
        {
            list.setSelectedIndex(0);
            status.setText(tracks.size() + " tracks");
        }
        else
        {
            status.setText("no results");
        }
        list.refresh();
    }

    private void applyError(String message)
    {
        spinner.stop();
        status.setText("search failed: " + message);
    }

    private static Font font(int style, int size)
    {
        return Font.getDefault().derive(style, size);
    }

    private static final class StatusField extends Field
    {
        private String text = "";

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
            return Display.getWidth() - 30;
        }

        public int getPreferredHeight()
        {
            return 20;
        }

        protected void layout(int width, int height)
        {
            setExtent(Display.getWidth() - 30, 20);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            g.setColor(0x9A9AA5);
            g.setFont(Font.getDefault().derive(Font.PLAIN, 14));
            g.drawText(text, 4, 3);
        }
    }

    private static final class TrackListField extends ListField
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

        public int getPreferredHeight()
        {
            // Header 44 + status 22 + search 44 + chips 32 above the list.
            int max = Display.getHeight() - 44 - 22 - 44 - 32;
            int wanted = getSize() * getRowHeight();
            if (wanted > max)
            {
                wanted = max;
            }
            if (wanted < getRowHeight())
            {
                wanted = getRowHeight();
            }
            return wanted;
        }

        protected void layout(int width, int height)
        {
            super.layout(width, height);
            // Cap the field extent: ListField would otherwise expose
            // rows * rowHeight (e.g. 20 * 54 = 1080), making MainScreen
            // scrollable and drawing the white OS scrollbar. The list
            // scrolls its rows internally instead.
            int max = Display.getHeight() - 44 - 22 - 44 - 32;
            if (max < getRowHeight())
            {
                max = getRowHeight();
            }
            setExtent(width, max);
        }

        protected void drawFocus(Graphics g, boolean on)
        {
        }

        protected void paint(Graphics g)
        {
            g.setColor(0x0B0B10);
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
            if (onPlay != null && (key == '\n' || key == ' '))
            {
                onPlay.run();
                return true;
            }
            return super.keyChar(key, status, time);
        }
    }

    private final class TrackListCallback implements ListFieldCallback
    {
        public void drawListRow(ListField field, Graphics g, int index, int y, int width)
        {
            try
            {
            if (index < 0 || index >= tracks.size())
            {
                return;
            }
            final Track track = (Track)tracks.elementAt(index);
            boolean selected = index == field.getSelectedIndex();
            g.setColor(selected ? 0x1E1E28 : 0x0E0E14);
            g.fillRect(0, y, width, ROW_HEIGHT);
            if (selected)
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
                        list.refresh();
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
                g.setFont(font(Font.BOLD, 18));
                g.drawText("\u266b", 24, y + 14);
            }

            Font bold = boldFont;
            Font small = smallFont;
            g.setColor(0xFFFFFF);
            g.setFont(bold);
            g.drawText(clip(track.title, 24), 66, y + 4);
            g.setColor(0xA8A8B4);
            g.setFont(small);
            g.drawText(clip(track.artist, 28), 66, y + 26);
            g.setColor(0x8A8A96);
            g.drawText(track.durationText(), width - 38, y + 4);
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

    private static String clip(String value, int max)
    {
        if (value == null)
        {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "\u2026";
    }

    private static final class HeaderField extends Field
    {
        public int getPreferredHeight()
        {
            return 44;
        }

        public int getPreferredWidth()
        {
            return Display.getWidth();
        }

        protected void layout(int width, int height)
        {
            setExtent(width, 44);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            int width = getWidth();
            g.setColor(0x0B0B10);
            g.fillRect(0, 0, width, 44);
            g.setColor(0xE50914);
            g.fillRect(0, 41, width, 3);
            g.setColor(0xFFFFFF);
            g.setFont(font(Font.BOLD, 24));
            Bitmap icon = Bitmap.getBitmapResource("icon-32.png");
            if (icon != null)
            {
                g.drawBitmap(8, 6, 32, 32, icon, 0, 0);
            }
            g.drawText("MusicTube", 48, 8);
        }
    }
}






