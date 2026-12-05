package musictube.bb;

import net.rim.device.api.system.Bitmap;
import net.rim.device.api.system.Display;
import net.rim.device.api.ui.Field;
import net.rim.device.api.ui.Font;
import net.rim.device.api.ui.Graphics;
import net.rim.device.api.ui.Keypad;
import net.rim.device.api.ui.MenuItem;
import net.rim.device.api.ui.TouchEvent;
import net.rim.device.api.ui.UiApplication;
import net.rim.device.api.ui.container.MainScreen;
import net.rim.device.api.ui.decor.BackgroundFactory;

import musictube.core.model.Track;

/**
 * Now-playing screen laid out like the native BlackBerry music player: album
 * art on the left, metadata and transport on the right, but with a dark theme
 * instead of the native light control rail. One focusable full-screen field
 * paints every pixel, so no manager or button field can leave a white area.
 */
public final class PlayerScreen extends MainScreen
{
    private static final int BG = 0x141418;
    private static final int STRIP = 0x101014;
    private static final int PANEL = 0x1A1A24;
    private static final int BORDER = 0x33333F;
    private static final int ACCENT = 0xE50914;
    private static final int MUTED = 0xA8A8B4;
    private static final int DIM = 0x8A8A96;
    private static final int TRACK_BG = 0x2A2A36;

    private static final int TOP = 30;
    private static final int ART_X = 20;
    private static final int BUTTON = 40;
    private static final int GAP = 8;
    private static final int STEP = BUTTON + GAP; // 48
    private static final int ROW = BUTTON * 6 + GAP * 5; // 280
    private static final int BUTTONS = 6;
    private static final int VOL_BUTTON = 26;
    private static final int VOL_HEIGHT = 22;
    private static final int VOL_BAR = 60;

    private final MusicTubeApp app;
    private final NowPlayingView view;
    private final Font titleFont = Font.getDefault().derive(Font.BOLD, 22);
    private final Font artistFont = Font.getDefault().derive(Font.PLAIN, 16);
    private final Font smallFont = Font.getDefault().derive(Font.PLAIN, 13);
    private final Font stripFont = Font.getDefault().derive(Font.BOLD, 14);
    private final Font seekFont = Font.getDefault().derive(Font.BOLD, 13);
    private volatile boolean attached;
    private Thread ticker;
    private boolean reportedUi;

    public PlayerScreen(MusicTubeApp app)
    {
        super();
        this.app = app;
        setBackground(BackgroundFactory.createSolidBackground(BG));
        try
        {
            getMainManager().setBackground(BackgroundFactory.createSolidBackground(BG));
        }
        catch (Throwable ignored)
        {
        }
        view = new NowPlayingView();
        add(view);
        view.setFocus();
        addMenuItem(new MenuItem("Report", 100, 10)
        {
            public void run()
            {
                PlayerScreen.this.app.sendReport();
            }
        });
        addMenuItem(new MenuItem("Stop", 100, 20)
        {
            public void run()
            {
                PlayerScreen.this.app.stopPlayback();
                PlayerScreen.this.view.refresh();
            }
        });
    }

    protected void paintBackground(Graphics g)
    {
        g.setColor(BG);
        g.fillRect(0, 0, Display.getWidth(), Display.getHeight());
    }

    protected void paint(Graphics g)
    {
        g.setColor(BG);
        g.fillRect(0, 0, Display.getWidth(), Display.getHeight());
        super.paint(g);
    }

    protected boolean onSavePrompt()
    {
        return true;
    }

    protected boolean keyDown(int keycode, int time)
    {
        if (keycode == Keypad.KEY_VOLUME_UP)
        {
            app.adjustVolume(10);
            view.refresh();
            return true;
        }
        if (keycode == Keypad.KEY_VOLUME_DOWN)
        {
            app.adjustVolume(-10);
            view.refresh();
            return true;
        }
        return super.keyDown(keycode, time);
    }

    protected boolean keyChar(char key, int status, int time)
    {
        if (key == ' ' || key == '\n' || key == '\r')
        {
            app.togglePause();
            view.refresh();
            return true;
        }
        return super.keyChar(key, status, time);
    }

    protected void onUiEngineAttached(boolean attached)
    {
        this.attached = attached;
        if (!attached)
        {
            return;
        }
        if (!reportedUi)
        {
            reportedUi = true;
            UiApplication.getUiApplication().invokeLater(new Runnable()
            {
                public void run()
                {
                    Track track = app.currentTrack();
                    app.uiLine("player: view " + view.getWidth() + "x" + view.getHeight());
                    app.uiLine("player: title " + (track == null ? "none" : track.title));
                    app.uiLine("player: duration " + app.durationMs() +
                        " pos " + app.positionMs());
                    app.uiLine("player: volume " + app.volumeLevel());
                    app.reportUi("player");
                }
            });
        }
        if (ticker != null)
        {
            return;
        }
        ticker = new Thread()
        {
            public void run()
            {
                Thread self = Thread.currentThread();
                try
                {
                    while (PlayerScreen.this.attached)
                    {
                        try
                        {
                            Thread.sleep(500);
                        }
                        catch (InterruptedException ignored)
                        {
                        }
                        if (!PlayerScreen.this.attached)
                        {
                            break;
                        }
                        UiApplication.getUiApplication().invokeLater(new Runnable()
                        {
                            public void run()
                            {
                                PlayerScreen.this.view.refresh();
                            }
                        });
                    }
                }
                finally
                {
                    if (PlayerScreen.this.ticker == self)
                    {
                        PlayerScreen.this.ticker = null;
                    }
                }
            }
        };
        ticker.start();
    }

    private final class NowPlayingView extends Field
    {
        private final Bitmap prevIcon = loadIcon("prev.png");
        private final Bitmap playIcon = loadIcon("play.png");
        private final Bitmap pauseIcon = loadIcon("pause.png");
        private final Bitmap nextIcon = loadIcon("next.png");
        private final Bitmap stopIcon = loadIcon("stop.png");
        private int pressed = -1;
        private boolean gestureActive;
        private int volumePress;
        private boolean volumeMode;
        private int selected = 2; // play/pause
        private boolean seekMode;
        private String requestedCover;
        private String scaledCoverUrl;
        private Bitmap scaledCoverBitmap;
        private boolean seeking;
        private float seekFraction;

        NowPlayingView()
        {
            super(Field.FOCUSABLE);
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
            return Display.getHeight();
        }

        protected void layout(int width, int height)
        {
            // MainScreen has handed this field an unbounded height on device
            // (1073741823), which pushed every draw below the visible area.
            // The field paints the whole screen, so its extent may never be
            // larger than the display. Use the requested size only while it
            // is sane; otherwise fall back to the display dimensions.
            int dw = Display.getWidth();
            int dh = Display.getHeight();
            int w = width;
            int h = height;
            if (w <= 0 || w > dw)
            {
                w = dw;
            }
            if (h <= 0 || h > dh)
            {
                h = dh;
            }
            setExtent(w, h);
        }

        protected void paintBackground(Graphics g)
        {
        }

        protected void paint(Graphics g)
        {
            try
            {
                int w = getWidth();
                int h = getHeight();
                g.setColor(BG);
                g.fillRect(0, 0, w, h);
                if (w <= 0 || h <= 0)
                {
                    return;
                }

                paintTopStrip(g, w);

                int artSize = artSize(h);
                int artY = (h - artSize) / 2;
                int metaX = metaX(w, h);
                int metaWidth = w - metaX - 20;
                if (metaWidth < 24)
                {
                    metaWidth = 24;
                }

                Track track = app.currentTrack();
                if (track == null)
                {
                    paintDisc(g, ART_X, artY, artSize);
                    g.setColor(BORDER);
                    g.drawRect(ART_X - 1, artY - 1, artSize + 1, artSize + 1);
                    String empty = "Nothing playing";
                    g.setFont(titleFont);
                    g.setColor(0xFFFFFF);
                    g.drawText(empty, metaX, h / 4);
                    return;
                }

                paintArtwork(g, track, ART_X, artY, artSize);

                // Metadata block.
                int titleY = Math.max(TOP + 10, h / 4);
                String[] lines = wrap2(track.title, titleFont, metaWidth);
                g.setFont(titleFont);
                g.setColor(0xFFFFFF);
                int lineH = titleFont.getHeight() + 2;
                for (int i = 0; i < lines.length; i++)
                {
                    g.drawText(lines[i], metaX, titleY + i * lineH);
                }
                int artistY = titleY + lines.length * lineH + 4;
                g.setFont(artistFont);
                g.setColor(MUTED);
                g.drawText(clip(track.artist, 46), metaX, artistY);

                int queued = app.queueSize();
                String album;
                if (queued > 0)
                {
                    album = "Track " + app.queuePosition() + " of " + queued;
                }
                else
                {
                    album = track.durationText();
                    album = album.length() == 0 ? "MusicTube" : "Length " + album;
                }
                g.setFont(smallFont);
                g.setColor(DIM);
                g.drawText(clip(album, 40), metaX,
                    artistY + artistFont.getHeight() + 2);

                // Progress bar and times.
                long duration = app.durationMs();
                long position = app.positionMs();
                int barTop = barY(h);
                int right = w - 20;
                int span = right - metaX;
                if (span < 10)
                {
                    span = 10;
                }
                g.setColor(TRACK_BG);
                g.fillRect(metaX, barTop, span, 5);
                int filled = 0;
                if (duration > 0)
                {
                    filled = (int)(span * position / duration);
                    if (filled < 0)
                    {
                        filled = 0;
                    }
                    if (filled > span)
                    {
                        filled = span;
                    }
                    g.setColor(ACCENT);
                    g.fillRect(metaX, barTop, filled, 5);
                }
                if (seekMode)
                {
                    g.setColor(0xFFFFFF);
                    g.drawRect(metaX, barTop - 2, span, 9);
                    if (duration > 0)
                    {
                        int thumb = metaX + filled;
                        g.setColor(ACCENT);
                        g.fillRoundRect(thumb - 3, barTop - 5, 6, 15, 4, 4);
                    }
                }
                g.setFont(smallFont);
                g.setColor(MUTED);
                if (duration > 0 && position > duration)
                {
                    position = duration;
                }
                g.drawText(time(position), metaX, barTop + 7);
                String totalText = duration > 0 ? time(duration) : "--:--";
                g.drawText(totalText,
                    right - g.getFont().getAdvance(totalText), barTop + 7);

                // Transport row: -10s, prev, play/pause, next, +10s, stop.
                int startX = rowStart(w, h);
                int btnY = buttonY(h);
                for (int i = 0; i < BUTTONS; i++)
                {
                    int x = startX + i * STEP;
                    boolean hot = !seekMode && (pressed == i ||
                        (pressed < 0 && isFocus() && selected == i));
                    g.setColor(hot ? ACCENT : PANEL);
                    g.fillRoundRect(x, btnY, BUTTON, BUTTON, 10, 10);
                    Bitmap icon = iconFor(i);
                    if (icon != null)
                    {
                        int iw = icon.getWidth();
                        int ih = icon.getHeight();
                        g.drawBitmap(x + (BUTTON - iw) / 2,
                            btnY + (BUTTON - ih) / 2, iw, ih, icon, 0, 0);
                    }
                    else
                    {
                        String label = i == 1 ? "-10" : "+10";
                        g.setFont(seekFont);
                        g.setColor(hot ? 0xFFFFFF : 0xD0D0D8);
                        g.drawText(label,
                            x + (BUTTON - seekFont.getAdvance(label)) / 2,
                            btnY + (BUTTON - seekFont.getHeight()) / 2);
                    }
                }
                g.setFont(smallFont);
                String hint;
                if (volumeMode)
                {
                    hint = "\u25c0 \u25b6 volume " + app.volumeLevel() + "%";
                }
                else if (seekMode)
                {
                    hint = "\u25c0 \u25b6 seek 10s";
                }
                else
                {
                    hint = "tap bar / \u2191 to seek";
                }
                g.setColor((volumeMode || seekMode) ? ACCENT : DIM);
                g.drawText(hint, metaX, barTop + 22);
            }
            catch (Throwable t)
            {
                app.uiLine("player paint: " + t);
            }
        }

        private void paintTopStrip(Graphics g, int w)
        {
            g.setColor(STRIP);
            g.fillRect(0, 0, w, TOP);
            g.setColor(0x2A2A36);
            g.fillRect(0, TOP - 1, w, 1);

            String brand = "MusicTube";
            g.setFont(stripFont);
            g.setColor(0xFFFFFF);
            g.drawText(brand, 14, 5);
            g.setColor(ACCENT);
            g.fillRect(14, 24, g.getFont().getAdvance(brand), 2);

            // Volume. The 9720 delivers its hardware volume keys to the OS
            // player only, never to an unsigned app, so this on-screen control
            // is the working path. It drives the player's VolumeControl.
            int plusX = w - 14 - VOL_BUTTON;
            int barX = plusX - 6 - VOL_BAR;
            int minusX = barX - 6 - VOL_BUTTON;
            int y = 4;
            if (volumeMode)
            {
                g.setColor(0xFFFFFF);
                g.drawRoundRect(minusX - 6, y - 3,
                    plusX + VOL_BUTTON - minusX + 12, VOL_HEIGHT + 6, 10, 10);
            }
            g.setColor(PANEL);
            g.fillRoundRect(minusX, y, VOL_BUTTON, VOL_HEIGHT, 8, 8);
            g.fillRoundRect(plusX, y, VOL_BUTTON, VOL_HEIGHT, 8, 8);
            g.setFont(seekFont);
            g.setColor(0xE6E6EE);
            drawCentered(g, "-", minusX, y, VOL_BUTTON, VOL_HEIGHT);
            drawCentered(g, "+", plusX, y, VOL_BUTTON, VOL_HEIGHT);

            int level = app.volumeLevel();
            if (level < 0)
            {
                level = 0;
            }
            if (level > 100)
            {
                level = 100;
            }
            int barY = y + VOL_HEIGHT / 2 - 2;
            g.setColor(TRACK_BG);
            g.fillRect(barX, barY, VOL_BAR, 4);
            g.setColor(ACCENT);
            g.fillRect(barX, barY, VOL_BAR * level / 100, 4);

            g.setFont(smallFont);
            g.setColor(volumeMode ? 0xFFFFFF : DIM);
            String vol = "VOL " + level;
            g.drawText(vol, minusX - 10 - g.getFont().getAdvance(vol), y + 4);
        }

        private void drawCentered(Graphics g, String text, int x, int y, int w, int h)
        {
            g.drawText(text, x + (w - g.getFont().getAdvance(text)) / 2,
                y + (h - g.getFont().getHeight()) / 2);
        }

        /** Returns +1 for the volume-up button, -1 for down, 0 elsewhere. */
        private int volumeStepAt(int x, int w)
        {
            int plusX = w - 14 - VOL_BUTTON;
            int barX = plusX - 6 - VOL_BAR;
            int minusX = barX - 6 - VOL_BUTTON;
            if (x >= plusX && x < plusX + VOL_BUTTON)
            {
                return 1;
            }
            if (x >= minusX && x < minusX + VOL_BUTTON)
            {
                return -1;
            }
            return 0;
        }

        private void paintArtwork(Graphics g, Track track, int x, int y, int size)
        {
            if (size <= 0)
            {
                return;
            }
            String coverUrl = track.coverUrl != null ? track.coverUrl :
                (track.artUrl != null ? track.artUrl : track.thumbnailUrl);
            Bitmap art = app.artwork().getCover(coverUrl);
            if (art != null)
            {
                Bitmap square = scaledCover(coverUrl, art, size);
                if (square != null)
                {
                    g.drawBitmap(x, y, size, size, square, 0, 0);
                }
                else
                {
                    paintDisc(g, x, y, size);
                }
            }
            else
            {
                paintDisc(g, x, y, size);
                if (coverUrl != null && !coverUrl.equals(requestedCover))
                {
                    requestedCover = coverUrl;
                    app.artwork().requestCover(coverUrl, new Runnable()
                    {
                        public void run()
                        {
                            NowPlayingView.this.invalidate();
                        }
                    });
                }
            }
            g.setColor(BORDER);
            g.drawRect(x - 1, y - 1, size + 1, size + 1);
        }

        private Bitmap scaledCover(String coverUrl, Bitmap art, int size)
        {
            if (size <= 0)
            {
                return null;
            }
            boolean sameUrl = coverUrl == null
                ? scaledCoverUrl == null
                : coverUrl.equals(scaledCoverUrl);
            if (sameUrl && scaledCoverBitmap != null &&
                scaledCoverBitmap.getWidth() == size &&
                scaledCoverBitmap.getHeight() == size)
            {
                return scaledCoverBitmap;
            }
            try
            {
                Bitmap square = new Bitmap(size, size);
                art.scaleInto(square, Bitmap.FILTER_BILINEAR,
                    Bitmap.SCALE_TO_FILL);
                scaledCoverUrl = coverUrl;
                scaledCoverBitmap = square;
                return square;
            }
            catch (Throwable t)
            {
                scaledCoverUrl = null;
                scaledCoverBitmap = null;
                return null;
            }
        }

        private int barY(int h)
        {
            int y = h - 116;
            if (y < TOP + 4)
            {
                y = TOP + 4;
            }
            return y;
        }

        private boolean inProgressBar(int x, int y, int w, int h)
        {
            int barTop = barY(h);
            if (y < barTop - 8 || y > barTop + 14)
            {
                return false;
            }
            int left = metaX(w, h);
            int right = w - 20;
            if (right <= left)
            {
                return false;
            }
            return x >= left && x <= right;
        }

        private float fractionAt(int x, int w, int h)
        {
            int left = metaX(w, h);
            int right = w - 20;
            int span = right - left;
            if (span <= 0)
            {
                return 0f;
            }
            float fraction = (float)(x - left) / (float)span;
            if (fraction < 0f)
            {
                fraction = 0f;
            }
            if (fraction > 1f)
            {
                fraction = 1f;
            }
            return fraction;
        }

        private void paintDisc(Graphics g, int x, int y, int size)
        {
            if (size <= 0)
            {
                return;
            }
            g.setColor(PANEL);
            g.fillRect(x, y, size, size);
            int cx = x + size / 2;
            int cy = y + size / 2;
            int maxRadius = size / 2 - 8;
            g.setColor(0x5A5A68);
            for (int r = maxRadius; r > 14; r -= 16)
            {
                g.drawArc(cx - r, cy - r, r * 2, r * 2, 0, 360);
            }
            int hub = Math.max(5, size / 12);
            g.setColor(0x8A8A96);
            g.fillArc(cx - hub, cy - hub, hub * 2, hub * 2, 0, 360);
            int hole = Math.max(2, hub / 2);
            g.setColor(BG);
            g.fillArc(cx - hole, cy - hole, hole * 2, hole * 2, 0, 360);
        }

        private int artSize(int h)
        {
            int size = h - 100;
            if (size > 210)
            {
                size = 210;
            }
            if (size < 0)
            {
                size = 0;
            }
            return size;
        }

        private int metaX(int w, int h)
        {
            int x = ART_X + artSize(h) + 20;
            if (x > w - 60)
            {
                x = ART_X + artSize(h) + 12;
            }
            if (x > w - 40)
            {
                x = w - 40;
            }
            if (x < 0)
            {
                x = 0;
            }
            return x;
        }

        private int rowStart(int w, int h)
        {
            int start = (w - ROW) / 2;
            if (start < 0)
            {
                start = 0;
            }
            return start;
        }

        private int buttonY(int h)
        {
            int y = h - BUTTON - 32;
            if (y < TOP + 24)
            {
                y = TOP + 24;
            }
            if (y + BUTTON > h)
            {
                y = h - BUTTON;
            }
            if (y < 0)
            {
                y = 0;
            }
            return y;
        }

        private Bitmap iconFor(int index)
        {
            switch (index)
            {
                case 0:
                    return prevIcon;
                case 1:
                    return null; // -10s text
                case 2:
                    return app.isPaused() ? playIcon : pauseIcon;
                case 3:
                    return null; // +10s text
                case 4:
                    return nextIcon;
                default:
                    return stopIcon;
            }
        }

        private int hitTest(int x, int y, int w, int h)
        {
            int startX = rowStart(w, h);
            int btnY = buttonY(h);
            if (y < btnY || y >= btnY + BUTTON)
            {
                return -1;
            }
            if (x < startX || x >= startX + ROW)
            {
                return -1;
            }
            int offset = x - startX;
            int index = offset / STEP;
            if (index < 0 || index >= BUTTONS)
            {
                return -1;
            }
            if (offset - index * STEP >= BUTTON)
            {
                return -1; // dead gap between buttons
            }
            return index;
        }

        private void action(int index)
        {
            switch (index)
            {
                case 0:
                    app.previousTrack();
                    break;
                case 1:
                    app.seekTo(app.positionMs() - 10000);
                    break;
                case 2:
                    app.togglePause();
                    break;
                case 3:
                    app.seekTo(app.positionMs() + 10000);
                    break;
                case 4:
                    app.nextTrack();
                    break;
                case 5:
                    app.stopPlayback();
                    break;
                default:
                    return;
            }
        }

        protected boolean touchEvent(TouchEvent message)
        {
            int ev = message.getEvent();
            int x = message.getX(0);
            int y = message.getY(0);
            int w = getWidth();
            int h = getHeight();

            // Volume strip: press records the target, release applies it once.
            if (y >= 0 && y < TOP)
            {
                if (ev == TouchEvent.DOWN)
                {
                    volumePress = volumeStepAt(x, w);
                    pressed = -1;
                    gestureActive = false;
                    invalidate();
                    return true;
                }
                if (ev == TouchEvent.UP || ev == TouchEvent.CLICK)
                {
                    if (volumePress != 0)
                    {
                        app.adjustVolume(volumePress * 10);
                        volumePress = 0;
                        invalidate();
                    }
                    return true;
                }
                return true;
            }

            // A press that started on the progress bar is finished here and
            // never reaches the transport row underneath it.
            if (seeking && (ev == TouchEvent.UP || ev == TouchEvent.CLICK))
            {
                long duration = app.durationMs();
                if (duration > 0)
                {
                    long target = (long)((double)duration * seekFraction);
                    app.seekTo(target);
                }
                seeking = false;
                seekMode = false;
                pressed = -1;
                gestureActive = false;
                invalidate();
                return true;
            }

            if (ev == TouchEvent.DOWN)
            {
                volumeMode = false;
                seeking = false;
                if (inProgressBar(x, y, w, h))
                {
                    seeking = true;
                    seekMode = true;
                    seekFraction = fractionAt(x, w, h);
                    pressed = -1;
                    gestureActive = false;
                    invalidate();
                    return true;
                }
                seekMode = false;
                pressed = hitTest(x, y, w, h);
                if (pressed >= 0)
                {
                    selected = pressed;
                }
                gestureActive = true;
                invalidate();
                return true;
            }
            if (ev == TouchEvent.CLICK && !gestureActive)
            {
                if (inProgressBar(x, y, w, h))
                {
                    long duration = app.durationMs();
                    if (duration > 0)
                    {
                        long target = (long)((double)duration *
                            fractionAt(x, w, h));
                        app.seekTo(target);
                    }
                    invalidate();
                    return true;
                }
                int index = hitTest(x, y, w, h);
                pressed = -1;
                if (index >= 0)
                {
                    selected = index;
                    action(index);
                }
                invalidate();
                return true;
            }
            if (ev == TouchEvent.UP || ev == TouchEvent.CLICK)
            {
                if (!gestureActive)
                {
                    return true;
                }
                gestureActive = false;
                int index = hitTest(x, y, w, h);
                if (index != pressed)
                {
                    index = -1; // slide-off cancels the press
                }
                pressed = -1;
                if (index >= 0)
                {
                    selected = index;
                    action(index);
                }
                invalidate();
                return true;
            }
            return super.touchEvent(message);
        }

        protected boolean navigationClick(int status, int time)
        {
            if (volumeMode)
            {
                volumeMode = false;
                seekMode = true;
                invalidate();
                return true;
            }
            if (seekMode)
            {
                seekMode = false;
                invalidate();
                return true;
            }
            action(selected);
            invalidate();
            return true;
        }

        protected boolean navigationMovement(int dx, int dy, int status, int time)
        {
            if (dy < 0)
            {
                // Bottom to top: transport row, then seek bar, then volume.
                if (seekMode)
                {
                    seekMode = false;
                    volumeMode = true;
                }
                else if (!volumeMode)
                {
                    seekMode = true;
                }
                invalidate();
                return true;
            }
            if (dy > 0)
            {
                if (volumeMode)
                {
                    volumeMode = false;
                    seekMode = true;
                }
                else if (seekMode)
                {
                    seekMode = false;
                }
                invalidate();
                return true;
            }
            if (dx < 0)
            {
                if (volumeMode)
                {
                    app.adjustVolume(-10);
                    invalidate();
                    return true;
                }
                if (seekMode)
                {
                    app.seekTo(app.positionMs() - 10000);
                    invalidate();
                    return true;
                }
                selected--;
                if (selected < 0)
                {
                    selected = BUTTONS - 1;
                }
                invalidate();
                return true;
            }
            if (dx > 0)
            {
                if (volumeMode)
                {
                    app.adjustVolume(10);
                    invalidate();
                    return true;
                }
                if (seekMode)
                {
                    app.seekTo(app.positionMs() + 10000);
                    invalidate();
                    return true;
                }
                selected++;
                if (selected >= BUTTONS)
                {
                    selected = 0;
                }
                invalidate();
                return true;
            }
            return super.navigationMovement(dx, dy, status, time);
        }

        protected boolean keyChar(char key, int status, int time)
        {
            if (key == ' ')
            {
                app.togglePause();
                invalidate();
                return true;
            }
            if (key == '\n' || key == '\r')
            {
                action(selected);
                invalidate();
                return true;
            }
            if (key == 's' || key == 'S')
            {
                volumeMode = false;
                seekMode = !seekMode;
                invalidate();
                return true;
            }
            if (key == 'r' || key == 'R')
            {
                app.seekTo(app.positionMs() - 10000);
                invalidate();
                return true;
            }
            if (key == 'f' || key == 'F')
            {
                app.seekTo(app.positionMs() + 10000);
                invalidate();
                return true;
            }
            return super.keyChar(key, status, time);
        }
    }

    /** Splits a title into at most two lines that fit maxWidth. */
    private static String[] wrap2(String value, Font font, int maxWidth)
    {
        if (value == null || value.length() == 0)
        {
            return new String[] { "" };
        }
        if (font.getAdvance(value) <= maxWidth)
        {
            return new String[] { value };
        }
        int cut = 1;
        int space = -1;
        while (cut < value.length() &&
            font.getAdvance(value.substring(0, cut + 1)) <= maxWidth)
        {
            if (value.charAt(cut) == ' ')
            {
                space = cut;
            }
            cut++;
        }
        if (space > 0)
        {
            cut = space;
        }
        String first = value.substring(0, cut).trim();
        String rest = value.substring(cut).trim();
        if (rest.length() == 0)
        {
            return new String[] { first };
        }
        return new String[] { first, clipToWidth(rest, font, maxWidth) };
    }

    private static String clipToWidth(String value, Font font, int maxWidth)
    {
        if (font.getAdvance(value) <= maxWidth)
        {
            return value;
        }
        int length = value.length();
        while (length > 1 &&
            font.getAdvance(value.substring(0, length) + "\u2026") > maxWidth)
        {
            length--;
        }
        return value.substring(0, length) + "\u2026";
    }

    private static Bitmap loadIcon(String name)
    {
        try
        {
            return Bitmap.getBitmapResource(name);
        }
        catch (Throwable t)
        {
            return null;
        }
    }

    private static String time(long ms)
    {
        if (ms < 0)
        {
            ms = 0;
        }
        long total = ms / 1000;
        long minutes = total / 60;
        long seconds = total % 60;
        return minutes + ":" + (seconds < 10 ? "0" + seconds : Long.toString(seconds));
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
