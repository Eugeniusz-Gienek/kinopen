/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.eugeniusz_gienek.kinopen;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.RectF;
import android.media.AudioDeviceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.util.Rational;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Speaks;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The video, as big as the screen lets it be, in the panel's full size where the video has the detail for it.
 *
 * One tap: the controls. Double tap on a half: 10 seconds back or ahead, each further tap 10 more. Holding: double
 * speed. Two fingers: fill the screen first, then as big as they want it and wherever they move it, and back again.
 * Dragging down: a small window (picture in picture).
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Speaks implements Touches.Does {
    static final long JUMP_MS = 10_000;
    private static final long HIDE_MS = 3500, TICK_MS = 250, STEP_MS = 220;
    private static final float FAST = 2;
    private static final int CONNECT_TRIES = 10;
    private static final String QUEUE = "queue";
    private static final int SAVE = 1, SAVE_PICTURE = 2;
    /**
     * The small window and the screen's size at once is too much for Android: it may lose the window, or never tell that it's
     * back. So the screen's size stays as it is until the window has got to its place, on the way there and on the way back
     */
    private static final long CALM_SMALL_MS = 2000, CALM_BACK_MS = 1200;
    /**
     * Since Android 14 it waits with the screen's size by itself until the window is in its place. On older ones it's the
     * screen that has to go first if it's with the button, but nobody waits for it longer than this
     */
    private static final boolean WAITS = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
    private static final long SHRINK_MS = 1500;
    private static final int PREVIEW_FROM_MS = 15_000, PREVIEW_AGAIN_MS = 6000, PREVIEW_TRIES = 8;
    /** While a button is held, one picture after the other isn't quicker than that */
    private static final long HOLD_MS = 70, SLOW_STEP_MS = 500, SAVED_MS = 7000;
    private static final float FAINT = .35f;
    private static final int TOP = Gravity.TOP | Gravity.CENTER_HORIZONTAL;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Panel panel;
    private Touches touches;
    private FrameLayout root, picture, holder;
    private SurfaceView stage;
    private Captions captions;
    private Subtitles subtitles;
    private SubtitleSheets subtitleSheets;

    // From player_over.xml, new ones each time it's made again
    private View controls, busy, banner, problem, sheet, sheetBack;
    private TextView title, where, time, pill4k, pillDecoder, bubble, bannerText, problemText, sheetTitle;
    private ImageButton play, fill, turn, previous, next;
    private View problemNext, queueButton, frameBar, saved, buttons;
    private ImageButton captionsButton;
    private TextView frameTime, savedText;
    @Nullable private Uri savedPicture;
    private String savedName = "";
    /** The button that's held: one picture after the other, back or on, until the finger goes */
    private int holds;
    private boolean shooting;
    /** The button in the middle is in front of the subtitles */
    private boolean inTheWay;
    private Entries entries;
    private WaveBar bar;
    private LinearLayout sheetRows;
    private int density;

    /** Counts the times a player screen came up. The last one has the player, any other has to leave it alone */
    private static int starts;
    private int mine;

    private ListenableFuture<MediaController> future, lastAsked;
    private MediaController controller;
    /** The intent's video was handed to the player: from then on it goes on where it was instead of starting */
    private boolean opened;
    private Uri uri;
    /** What the file is called. What a playlist calls it is only for showing */
    private String name = "";
    @Nullable private String called;
    /** Instead of a picture, for music */
    private Cover cover;
    private final Runnable queueChanged = this::queueChanged;

    private int videoWidth, videoHeight;
    private final Zoom zoom = new Zoom(), inSmall = new Zoom();
    private BlackBars bars;
    /** Turned with the button, for as long as this video is open (null: it lies or stands as the video does) */
    @Nullable private Boolean lying;
    private boolean inFront, own, highAllowed = true, controlsShown = true, dragging;
    /** In the small window, as far as this screen is set up for it, and about to go there */
    private boolean small, goingSmall;
    /** It has been in the small window since it was in front the last time: closing that one is a goodbye */
    private boolean wasSmall;
    private long calmUntil;
    private String screenSize = "";
    /** While holding: the speed to go back to (0: not holding) */
    private float speedBefore;
    private long hideAt;
    private String bannerSays;

    private TextView heatText;
    private View heatAlert;
    private Heat.Meter meter;
    /** For the whole app: turning the phone isn't a reason to say it again */
    private static final Heat.Watch WATCH = new Heat.Watch();
    @Nullable private Heat.Reading reading;
    private int level = Heat.FINE;

    private View pills;
    /** As in the style */
    private static final int PILL_DP = 13;
    private Pill charge, heat, battery, clock;
    private long minute = -1;
    private Ears.Watch ears;
    @Nullable private Ears.Reading heard;
    private static final int ASK_CHARGE = 41;
    private long askedCharge;

    /** For the preview of a video from the network */
    @Nullable private String origin;
    private boolean previewWanted;
    private int previewTries;
    private long previewAt;
    private Runnable sheetNow, sheetUp = this::mainSheet;
    private String toSave;
    private Object backCallback;

    /** What's waiting there. If the player has it already, this only leads back to it */
    static Intent queue(Context from) {
        Intent i = new Intent(from, PlayerActivity.class);
        return Queue.of(from).playing() ? i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) : i.putExtra(QUEUE, true);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // There's no video behind it, it was only about which app gets it
        if (OpensVideos.isQuestion(getIntent())) {
            finish();
            return;
        }
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        panel = new Panel(this);
        // Before Android 14 nobody gets the values back from such a surface as they are, so no frame could be saved
        Soft.bright = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !Panel.hdr(getWindowManager().getDefaultDisplay()).isEmpty();
        meter = new Heat.Meter(this, this::showHeat);
        ears = new Ears.Watch(this, this::showCharge);
        setContentView(R.layout.activity_player);
        root = findViewById(R.id.root);
        picture = findViewById(R.id.picture);
        holder = findViewById(R.id.holder);
        stage = findViewById(R.id.stage);
        captions = findViewById(R.id.subtitles);
        subtitles = new Subtitles(this, subtitleHost, captions);
        subtitleSheets = new SubtitleSheets(this, subtitles, captions);
        cover = new Cover(this);
        bars = new BlackBars(this, stage, this::cut);
        bars.on(Choices.on(this, Choices.CUT_BARS));
        touches = new Touches(this);
        setTouches();
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) root.post(this::place);
        });
        makeOver();
        opened = state != null && state.getBoolean("opened");
        if (state != null) name = state.getString("name", "");
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setTouches() {
        findViewById(R.id.touch).setOnTouchListener(touches);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("opened", opened);
        out.putString("name", name);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // The notification only brings the player back
        if (intent.getData() == null && !intent.hasExtra(QUEUE) || OpensVideos.isQuestion(intent)) return;
        setIntent(intent);
        opened = false;
        if (controller != null) open();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mine = ++starts;
        Queue.listen(queueChanged, true);
        PlayerService.onSteps(stepped, true);
        connect(CONNECT_TRIES);
    }

    /** To the player, which lives in the service */
    private void connect(int tries) {
        future = new MediaController.Builder(this, new SessionToken(this, new ComponentName(this, PlayerService.class))).buildAsync();
        ListenableFuture<MediaController> asked = lastAsked = future;
        future.addListener(() -> {
            if (asked != future || isFinishing() || isDestroyed()) return;
            try {
                controller = future.get();
            } catch (Exception e) {
                Now.INSTANCE.note("the player didn't answer: " + Now.causes(e));
                future = null;
                // Still busy closing the video before, most likely
                if (tries > 1) main.postDelayed(() -> {
                    if (asked == lastAsked && future == null && !isFinishing() && !isDestroyed()) connect(tries - 1);
                }, 200);
                else finish();
                return;
            }
            controller.addListener(listener);
            controller.setVideoSurfaceView(stage);
            PlayerService.onScreen(true);
            subtitles.run(true);
            // Without a video of its own it's the way back to what's playing
            if (getIntent().getData() == null && !getIntent().hasExtra(QUEUE) && controller.getMediaItemCount() > 0) opened = true;
            if (!opened || controller.getMediaItemCount() == 0) open();
            else showAll();
        }, main::post);
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = PlayerService.watched = true;
        fullScreen();
        smallOrNot();
        wasSmall = false;
        // What's chosen for leaving may have changed
        updatePip();
        decidePanel();
        bars.on(Choices.on(this, Choices.CUT_BARS));
        main.removeCallbacks(tick);
        main.post(tick);
        minute = -1;
        meter.start();
        ears.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        inFront = goingSmall = false;
        meter.stop();
        ears.stop();
        if (mine == starts) PlayerService.watched = false;
        smallOrNot();
        decidePanel();
        // Closed: right now, because onStop may come as late as when the next video is already playing
        if (isFinishing()) letGo();
    }

    @Override
    protected void onStop() {
        super.onStop();
        Queue.listen(queueChanged, false);
        holds = 0;
        letGo();
        PlayerService.onSteps(stepped, false);
        panel.ask(false);
    }

    @Override
    protected void onDestroy() {
        // Closed while something else was in front of it, or before it had a player to talk to
        if (isFinishing() && mine == starts) PlayerService.close();
        super.onDestroy();
    }

    private void letGo() {
        main.removeCallbacks(tick);
        subtitles.run(false);
        touches.forget();
        if (controller != null) {
            controller.removeListener(listener);
            if (mine == starts) {
                // Closed: that's it. The small window was closed: paused. Left some other way, or locked: as set
                if (isFinishing()) PlayerService.close();
                else if (!soundGoesOn()) controller.pause();
                controller.clearVideoSurfaceView(stage);
                PlayerService.onScreen(false);
            }
        }
        if (future != null) MediaController.releaseFuture(future);
        controller = null;
        future = lastAsked = null;
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) fullScreen();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration changed) {
        super.onConfigurationChanged(changed);
        // In 4K everything is made of more pixels: the controls have to be, too
        if (changed.densityDpi != density) makeOver();
        else placePills();
        place();
    }

    private boolean soundGoesOn() {
        return (screenLocked() || !wasSmall) && !Choices.leaving(this).equals(Choices.LEAVING_SMALL);
    }

    private boolean screenLocked() {
        PowerManager power = getSystemService(PowerManager.class);
        return power != null && !power.isInteractive();
    }

    // ---- The video

    private void open() {
        Queue q = Queue.of(this);
        Entry first = getIntent().getBooleanExtra(QUEUE, false) ? q.current() : null;
        Uri asked = first != null ? first.uri : getIntent().getData();
        if (asked == null) {
            finish();
            return;
        }
        boolean starts = !opened;
        opened = true;
        fresh(asked);
        highAllowed = true;
        lying = null;
        // Its size stays that of the one before until there's news: there won't be any if it's the same
        cover.hide();
        if (first != null) {
            name = first.name;
            called = first.title;
            subtitles.video(asked, name);
            // The way through the controller takes a moment longer, but it will say the same
            if (!PlayerService.playQueue(starts)) finish();
            showTitle();
            showControls(true);
            return;
        }
        called = null;
        PlayerService.leaveQueue();
        new Thread(() -> {
            String found = nameOf(asked);
            Uri real = Place.real(this, asked);
            long at = Recent.position(this, Place.home(real));
            main.post(() -> {
                if (controller == null || !asked.equals(uri)) return;
                name = found;
                if (!real.equals(asked)) fresh(real);
                subtitles.video(real, name);
                if (!PlayerService.playOne(real, name, at, starts)) {
                    finish();
                    return;
                }
                showTitle();
                showControls(true);
            });
        }, "open").start();
    }

    /** Another video: nothing of what was chosen or found out for the one before is right for it */
    private void fresh(Uri now) {
        uri = now;
        preparePreview();
        bannerSays = null;
        zoom.go(Zoom.Step.WHOLE);
        bars.forget();
        zoom.cut(Bars.NONE);
        own = false;
    }

    /**
     * The next one of the queue, or one somebody has chosen there. The screen stays as it is until it's known how big this
     * one is: in between it would only flicker
     */
    private void isNow(MediaItem item) {
        Uri now = item.requestMetadata.mediaUri;
        if (now == null) return;
        name = PlayerService.fileName(item);
        Entry e = Queue.of(this).playing() ? Queue.of(this).current() : null;
        called = e == null || !e.uri.equals(now) ? null : e.title;
        if (!now.equals(uri)) {
            fresh(now);
            showBanner();
            place();
            if (cover.on()) showCover();
        }
        subtitles.video(now, name);
        showTitle();
        String skipped = PlayerService.skipped();
        if (skipped != null) say(getString(R.string.queue_skipped, skipped), TOP, 3000);
        update();
    }

    private void showTitle() {
        Queue q = Queue.of(this);
        String shown = called != null ? called : name;
        title.setText(q.playing() && q.size() > 1 ? (q.at() + 1) + "/" + q.size() + "   " + shown : shown);
        Uri of = uri;
        if (of == null) return;
        // The same film can be on the phone and on a server
        Place.tell(this, of, says -> {
            if (!of.equals(uri)) return;
            where.setText(says);
            where.setVisibility(says.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private final Subtitles.Host subtitleHost = new Subtitles.Host() {
        @Nullable
        @Override
        public MediaController player() {
            return controller;
        }

        @Override
        public long position() {
            long stepped = steppedTo();
            return stepped >= 0 ? stepped : controller == null ? 0 : controller.getCurrentPosition();
        }

        @Override
        public void subtitlesChanged() {
            showCaptionsButton();
            if (sheetNow != null && entries == null) sheetNow.run();
        }

        @Override
        public void tell(String what) {
            PlayerActivity.this.tell(what);
        }
    };

    /** Only if there's something to choose from. In the settings it's always there */
    private void showCaptionsButton() {
        boolean there = subtitles.any() && !cover.on();
        if ((captionsButton.getVisibility() == View.VISIBLE) != there) {
            captionsButton.setVisibility(there ? View.VISIBLE : View.GONE);
            placePills();
        }
        captionsButton.setColorFilter(getColor(subtitles.on() ? R.color.accent : R.color.text));
    }

    void tell(String what) {
        say(what, TOP, 5000);
    }

    Subtitles subtitles() {
        return subtitles;
    }

    @Nullable
    MediaController player() {
        return controller;
    }

    @Nullable
    Uri video() {
        return uri;
    }

    ViewGroup sheetRows() {
        return sheetRows;
    }

    private void queueChanged() {
        showTitle();
        update();
        if (sheetNow != null && entries != null) sheetNow.run();
    }

    private void showCover() {
        if (controller == null || uri == null) return;
        cover.show(uri, name, called, controller.getMediaMetadata());
        cover.place(root.getWidth(), root.getHeight());
    }

    private String nameOf(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Its address has to do
        }
        return u.getLastPathSegment() == null ? "" : u.getLastPathSegment();
    }

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
            if (item != null) isNow(item);
        }

        @Override
        public void onMediaMetadataChanged(@NonNull MediaMetadata about) {
            if (cover.on()) showCover();
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize size) {
            sized(size);
        }

        /** After music there's no size left here, and the player only tells it if it isn't the one from before the music */
        @Override
        public void onRenderedFirstFrame() {
            if (controller != null && videoWidth <= 0 && !cover.on()) sized(controller.getVideoSize());
        }

        @Override
        public void onCues(@NonNull CueGroup cues) {
            subtitles.handed(cues.cues);
        }

        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            sounds(tracks);
            checkTracks(tracks);
            subtitles.tracks(tracks);
            if (sheetNow != null) sheetNow.run();
        }

        @Override
        public void onIsPlayingChanged(boolean playing) {
            if (playing) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            hideAt = SystemClock.uptimeMillis() + HIDE_MS;
            updatePip();
            update();
            subtitles.again();
        }

        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo old, @NonNull Player.PositionInfo now, int reason) {
            subtitles.again();
        }

        @Override
        public void onPlaybackParametersChanged(@NonNull PlaybackParameters how) {
            subtitles.again();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED) showControls(true);
            whichVideo();
            update();
        }

        @Override
        public void onPlayerErrorChanged(@Nullable PlaybackException error) {
            showProblem();
            update();
        }
    };

    /** Whether there's nothing to see in it. As long as nobody knows, it stays as it is */
    private void sounds(Tracks tracks) {
        if (tracks.isEmpty()) return;
        boolean only = !tracks.containsType(C.TRACK_TYPE_VIDEO) && tracks.containsType(C.TRACK_TYPE_AUDIO);
        if (only) {
            videoWidth = videoHeight = 0;
            showCover();
        } else if (cover.on()) {
            cover.hide();
            if (controller != null) sized(controller.getVideoSize());
        } else return;
        turn.setVisibility(only || Choices.on(this, Choices.TURNS) ? View.GONE : View.VISIBLE);
        updatePip();
        update();
    }

    private void sized(VideoSize size) {
        if (size.width <= 0 || size.height <= 0) return;
        videoWidth = Math.round(size.width * size.pixelWidthHeightRatio);
        videoHeight = size.height;
        turn();
        decidePanel();
        whichVideo();
        place();
        updatePip();
    }

    // ---- Black bars that are a part of the video

    private void whichVideo() {
        if (controller != null && videoWidth > 0 && controller.getPlaybackState() != Player.STATE_IDLE)
            bars.is(name, Math.max(0, controller.getDuration()), videoWidth, videoHeight);
    }

    private void cut(Bars now, boolean known) {
        zoom.cut(now);
        place(!known);
        if (!known && now.any() && zoom.hasBars() && zoom.step() != Zoom.Step.BARS && !inPip()) say(getString(R.string.bubble_cut), TOP, 1500);
        update();
    }

    /** With the bars or without them: what the fingers chose is right for this video the next time, too */
    private void rememberBars() {
        if (zoom.hasBars()) bars.want(zoom.step() == Zoom.Step.BARS);
    }

    /** Lying for a wide video and standing for a tall one, or however the phone is held */
    private void turn() {
        if (videoWidth <= 0 || inPip()) return;
        boolean byItself = Choices.on(this, Choices.TURNS);
        if (byItself) lying = null;
        setRequestedOrientation(byItself ? ActivityInfo.SCREEN_ORIENTATION_SENSOR
                                : (lying == null ? videoWidth >= videoHeight : lying) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        turn.setVisibility(byItself ? View.GONE : View.VISIBLE);
    }

    /** The other way round from how it is now */
    private void turnOver() {
        lying = root.getHeight() > root.getWidth();
        turn();
        showControls(true);
    }

    private void showAll() {
        if (controller == null) return;
        MediaItem item = controller.getCurrentMediaItem();
        if (item != null) {
            if (item.requestMetadata.mediaUri != null) uri = item.requestMetadata.mediaUri;
            isNow(item);
        }
        showTitle();
        sounds(controller.getCurrentTracks());
        sized(controller.getVideoSize());
        checkTracks(controller.getCurrentTracks());
        subtitles.tracks(controller.getCurrentTracks());
        showProblem();
        // Was open when the screen was left: it may have been made again meanwhile, without a player to ask
        if (sheetNow != null) openSheet(sheetNow);
        updatePip();
        update();
    }

    /** Something in it that this phone has no decoder for: said right there, not left to be wondered about */
    private void checkTracks(Tracks tracks) {
        bannerSays = null;
        for (int type : new int[]{C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO}) {
            if (!tracks.containsType(type) || tracks.isTypeSupported(type, true)) continue;
            for (Tracks.Group g : tracks.getGroups()) {
                if (g.getType() != type) continue;
                String codec = Tech.codec(g.getTrackFormat(0).sampleMimeType);
                bannerSays = getString(type == C.TRACK_TYPE_VIDEO ? R.string.no_picture : R.string.no_sound,
                                       codec == null ? getString(R.string.unknown_kind) : codec);
                Now.INSTANCE.note("NO DECODER for " + Format.toLogString(g.getTrackFormat(0)));
                break;
            }
            break;
        }
        showBanner();
    }

    private void showBanner() {
        boolean on = bannerSays != null && !inPip();
        if (on) bannerText.setText(bannerSays);
        banner.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void showProblem() {
        PlaybackException e = controller == null ? null : controller.getPlayerError();
        problem.setVisibility(e != null && !inPip() ? View.VISIBLE : View.GONE);
        if (e == null) return;
        showControls(true);
        problemText.setText(why(e));
        // There's something one can do about that
        if (inFront) Addon.stops(this, uri);
    }

    private String why(PlaybackException e) {
        // The add-on knows best, and says it in words
        String network = Contract.isFile(uri) ? Reading.why : null;
        if (network != null && !network.isEmpty() && e.errorCode / 1000 == PlaybackException.ERROR_CODE_IO_UNSPECIFIED / 1000) return network;
        switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND:
            case PlaybackException.ERROR_CODE_IO_NO_PERMISSION:
            case PlaybackException.ERROR_CODE_IO_UNSPECIFIED:
                return getString(R.string.problem_gone);
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
                return getString(R.string.problem_network);
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE:
                return getString(R.string.problem_damaged);
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
                return getString(R.string.problem_decoder);
            default:
                return getString(R.string.problem_other, e.getErrorCodeName());
        }
    }

    // ---- The picture

    private void decidePanel() {
        // With music it stays as it was: switching to and fro takes a moment each time, and one sees it
        boolean full = inFront && !(goingSmall && WAITS) && highAllowed && (cover.on() ? panel.isHigh() : videoWidth > 0 && panel.worthIt(videoWidth, videoHeight));
        // Not yet: the tick comes back to it
        if ((full || small) && SystemClock.uptimeMillis() < calmUntil) return;
        panel.ask(full);
    }

    /** As big as the screen lets it be, and from there as the fingers want it (see Zoom) */
    private void place() {
        place(false);
    }

    private void place(boolean smoothly) {
        int w = root.getWidth(), h = root.getHeight();
        if (cover.on() && w > 0 && h > 0) cover.place(w, h);
        if (w <= 0 || h <= 0 || videoWidth <= 0) return;
        if (!inPip()) {
            zoom.sizes(videoWidth, videoHeight, w, h);
            if (bars.wanted() && zoom.step() == Zoom.Step.WHOLE && zoom.hasBars()) zoom.go(Zoom.Step.BARS);
        } else {
            inSmall.sizes(videoWidth, videoHeight, w, h);
            inSmall.cut(shownBars());
        }
        Fit f = Fit.inside(videoWidth, videoHeight, w, h);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) stage.getLayoutParams();
        if (p.width != f.width || p.height != f.height) {
            p.width = f.width;
            p.height = f.height;
            stage.setLayoutParams(p);
        }
        show(smoothly);
        updatePip();
    }

    /** Within what one sees of the picture, and above the buttons */
    private void placeCaptions() {
        int w = root.getWidth(), h = root.getHeight();
        if (cover.on() || videoWidth <= 0 || w <= 0 || h <= 0) captions.picture(new RectF(), new RectF());
        else {
            Zoom z = inPip() ? inSmall : zoom;
            Fit f = Fit.inside(videoWidth, videoHeight, w, h);
            float wide = f.width * z.all() / 2, high = f.height * z.all() / 2, x = w / 2f + z.offsetX(), y = h / 2f + z.offsetY();
            int[] v = z.visible();
            captions.picture(new RectF(x - wide, y - high, x + wide, y + high), new RectF(v[0], v[1], v[2], v[3]));
        }
        int clear = Integer.MAX_VALUE;
        if (controlsShown && !inPip()) for (View v : new View[]{frameBar, buttons}) if (v.getVisibility() == View.VISIBLE && v.getHeight() > 0) {
            int[] at = new int[2], from = new int[2];
            v.getLocationInWindow(at);
            captions.getLocationInWindow(from);
            clear = Math.min(clear, at[1] - from[1]);
        }
        captions.clear(clear);
        // Whoever has stopped it may want to read them
        int[] at = new int[2], from = new int[2];
        play.getLocationInWindow(at);
        captions.getLocationInWindow(from);
        inTheWay = controlsShown && frameBar.getVisibility() == View.VISIBLE
                   && captions.covers(at[0] - from[0], at[1] - from[1], at[0] - from[0] + play.getWidth(), at[1] - from[1] + play.getHeight());
        fadePlay();
    }

    private void fadePlay() {
        Steps s = PlayerService.steps();
        play.setAlpha(inTheWay || s != null && s.active() ? FAINT : 1);
    }

    /** In one row with the other buttons if there's room, so more of the picture is free. And of what's written on it */
    private void placeFrameBar() {
        float dp = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) frameBar.getLayoutParams();
        int above = Math.round((root.getWidth() >= (Queue.of(this).playing() ? 950 : 900) * dp ? 52 : 108) * dp);
        if (p.bottomMargin == above) return;
        p.bottomMargin = above;
        frameBar.setLayoutParams(p);
    }

    /** What the small window doesn't show either */
    private Bars shownBars() {
        return zoom.step() == Zoom.Step.BARS ? Bars.NONE : bars.now();
    }

    private void show(boolean smoothly) {
        placeCaptions();
        Zoom z = inPip() ? inSmall : zoom;
        float scale = z.all(), x = z.offsetX(), y = z.offsetY();
        stage.animate().cancel();
        if (smoothly) stage.animate().scaleX(scale).scaleY(scale).translationX(x).translationY(y).setDuration(STEP_MS).start();
        else {
            stage.setScaleX(scale);
            stage.setScaleY(scale);
            stage.setTranslationX(x);
            stage.setTranslationY(y);
        }
    }

    /** Times the size at which all of the video is visible: where it's going, if it's still on its way */
    float size() {
        return zoom.all();
    }

    private int shownWidth() {
        return Math.round(stage.getWidth() * zoom.all() * shownBars().across());
    }

    private int shownHeight() {
        return Math.round(stage.getHeight() * zoom.all() * shownBars().down());
    }

    private void step(Zoom.Step to) {
        zoom.go(to);
        rememberBars();
        show(true);
        sayStep();
        update();
    }

    private void sayStep() {
        int lost = Fit.lost(zoom.pictureW(), zoom.pictureH(), root.getWidth(), root.getHeight());
        say(zoom.step() == Zoom.Step.BARS ? getString(R.string.bubble_bars) : zoom.step() == Zoom.Step.WHOLE ? getString(R.string.bubble_whole)
                : lost > 0 ? getString(R.string.bubble_fills_lost, lost) : getString(R.string.bubble_fills), TOP);
    }

    private void fullScreen() {
        Page.fullScreen(getWindow());
    }

    // ---- Picture in picture

    private boolean canPip() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
               && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    /**
     * Android's own answer isn't enough: when the screen changes its size while the window shrinks or grows, it may never
     * tell that this is over, and says yes forever. But what's in front is never the small window
     */
    private boolean inPip() {
        return isInPictureInPictureMode() && !inFront;
    }

    /** Whoever hears of it first: Android doesn't always call onPictureInPictureModeChanged */
    private void smallOrNot() {
        if (small == inPip()) return;
        small = !small;
        wasSmall |= small;
        Now.INSTANCE.note(small ? "small window" : "back from the small window");
        holder.setVisibility(small ? View.GONE : View.VISIBLE);
        if (small) closeSheet();
        calmUntil = SystemClock.uptimeMillis() + (small ? CALM_SMALL_MS : CALM_BACK_MS);
        picture.animate().cancel();
        picture.setTranslationY(0);
        turn();
        decidePanel();
        place();
        showBanner();
        showProblem();
    }

    private boolean playingVideo() {
        return controller != null && controller.isPlaying() && (videoWidth > 0 || cover.on());
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private PictureInPictureParams pipParams() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
        if (videoWidth > 0) {
            // The system takes 1:2.39 to 2.39:1
            float ratio = Math.max(1 / 2.39f, Math.min(2.39f, videoWidth * shownBars().across() / (videoHeight * shownBars().down())));
            b.setAspectRatio(new Rational(Math.round(ratio * 1000), 1000));
            android.graphics.Rect at = new android.graphics.Rect();
            if (!inPip() && shownBars().any()) {
                int[] p = zoom.visible();
                at.set(p[0], p[1], p[2], p[3]);
                b.setSourceRectHint(at);
            } else if (stage.getGlobalVisibleRect(at)) b.setSourceRectHint(at);
        } else if (cover.on()) b.setAspectRatio(new Rational(16, 9));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setAutoEnterEnabled(playingVideo() && !Choices.leaving(this).equals(Choices.LEAVING_SOUND));
            b.setSeamlessResizeEnabled(true);
        }
        return b.build();
    }

    private void updatePip() {
        if (canPip() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isFinishing()) {
            try {
                setPictureInPictureParams(pipParams());
            } catch (RuntimeException ignored) {
                // Switched off for this app
            }
        }
    }

    /** With the button or a finger. On older Androids the screen goes back to its normal size first (see WAITS) */
    private void goSmall(Runnable orElse) {
        if (goingSmall) return;
        if (!canPip() || videoWidth <= 0) {
            orElse.run();
            return;
        }
        goingSmall = true;
        Now.INSTANCE.note("to the small window, screen " + panel.now());
        if (!WAITS) {
            if (enterPip(false)) return;
            goingSmall = false;
            orElse.run();
            return;
        }
        decidePanel();
        goSmall(orElse, SystemClock.uptimeMillis() + SHRINK_MS, panel.isHigh());
    }

    private void goSmall(Runnable orElse, long until, boolean wait) {
        main.postDelayed(() -> {
            // Left some other way meanwhile
            if (!goingSmall || isFinishing()) return;
            boolean high = panel.isHigh();
            if (wait && SystemClock.uptimeMillis() < until) {
                // Once more when it's done, for everything to be in its place
                goSmall(orElse, until, high);
                return;
            }
            if (enterPip(false)) return;
            goingSmall = false;
            decidePanel();
            orElse.run();
        }, wait ? 120 : 0);
    }

    private boolean enterPip(boolean onlyPlaying) {
        if (!canPip() || videoWidth <= 0 || (onlyPlaying && !playingVideo()) || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            return enterPictureInPictureMode(pipParams());
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        // Newer ones do it by themselves (see pipParams)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !Choices.leaving(this).equals(Choices.LEAVING_SOUND)) enterPip(true);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean on, @NonNull Configuration config) {
        super.onPictureInPictureModeChanged(on, config);
        smallOrNot();
    }

    // ---- Fingers (see Touches)

    @Override
    public void tap() {
        if (sheet.getVisibility() == View.VISIBLE) closeSheet();
        else showControls(!controlsShown);
    }

    @SuppressLint("RtlHardcoded") // The right half is ahead in every language
    @Override
    public void jump(boolean ahead, int times) {
        if (controller == null) return;
        long to = controller.getCurrentPosition() + (ahead ? JUMP_MS : -JUMP_MS);
        long length = controller.getDuration();
        controller.seekTo(Math.max(0, length == C.TIME_UNSET ? to : Math.min(to, length)));
        long sum = times * JUMP_MS / 1000;
        say(getString(ahead ? R.string.bubble_ahead : R.string.bubble_back, sum),
            Gravity.CENTER_VERTICAL | (ahead ? Gravity.RIGHT : Gravity.LEFT));
        update();
    }

    @Override
    public void hold(boolean on) {
        if (controller == null) return;
        if (on) {
            if (!controller.isPlaying()) return;
            speedBefore = controller.getPlaybackParameters().speed;
            controller.setPlaybackSpeed(FAST);
            showControls(false);
            say(getString(R.string.bubble_fast), TOP);
            // Until the finger goes
            main.removeCallbacks(bubbleGoes);
        } else if (speedBefore > 0) {
            controller.setPlaybackSpeed(speedBefore);
            bubbleGoes.run();
            speedBefore = 0;
        }
    }

    @Override
    public void pinchStarts() {
        zoom.start();
    }

    @Override
    public void pinch(float factor, float x, float y, float dx, float dy) {
        if (videoWidth <= 0 || inPip()) return;
        boolean stepped = zoom.pinch(factor, x, y, dx, dy);
        if (stepped) sayStep();
        else if (zoom.step() == Zoom.Step.FREE) say(getString(R.string.bubble_zoom, zoom.scale()), TOP);
        else return;
        show(stepped);
    }

    @Override
    public void pinchEnds() {
        zoom.end();
        rememberBars();
        update();
    }

    @Override
    public boolean movable() {
        return zoom.step() == Zoom.Step.FREE && !inPip();
    }

    @Override
    public void move(float dx, float dy) {
        zoom.move(dx, dy);
        show(false);
    }

    @Override
    public void drag(float down) {
        picture.setTranslationY(down * 0.6f);
    }

    @Override
    public void drop(boolean far) {
        if (far) goSmall(this::finish);
        picture.animate().translationY(0).setDuration(150).start();
    }

    // ---- Controls

    private void makeOver() {
        density = getResources().getConfiguration().densityDpi;
        holder.removeAllViews();
        getLayoutInflater().inflate(R.layout.player_over, holder, true);
        controls = findViewById(R.id.controls);
        busy = findViewById(R.id.busy);
        banner = findViewById(R.id.banner);
        bannerText = findViewById(R.id.banner_text);
        problem = findViewById(R.id.problem);
        problemText = findViewById(R.id.problem_text);
        sheet = findViewById(R.id.sheet);
        sheetBack = findViewById(R.id.sheet_back);
        sheetTitle = findViewById(R.id.sheet_title);
        sheetRows = findViewById(R.id.sheet_rows);
        title = findViewById(R.id.title);
        where = findViewById(R.id.where);
        time = findViewById(R.id.time);
        pill4k = findViewById(R.id.pill_4k);
        pillDecoder = findViewById(R.id.pill_decoder);
        bubble = findViewById(R.id.bubble);
        pills = findViewById(R.id.pills);
        charge = new Pill(R.id.charge, R.id.charge_pinned, Choices.CHARGE_PINNED, R.string.charge_stays, R.string.charge_goes);
        heat = new Pill(R.id.heat, R.id.heat_pinned, Choices.HEAT_PINNED, R.string.heat_stays, R.string.heat_goes);
        battery = new Pill(R.id.battery, R.id.battery_pinned, Choices.BATTERY_PINNED, R.string.battery_stays, R.string.battery_goes);
        clock = new Pill(R.id.clock, R.id.clock_pinned, Choices.CLOCK_PINNED, R.string.clock_stays, R.string.clock_goes);
        placePills();
        heatAlert = findViewById(R.id.heat_alert);
        heatText = findViewById(R.id.heat_text);
        play = findViewById(R.id.play);
        previous = findViewById(R.id.previous);
        next = findViewById(R.id.next);
        previous.setOnClickListener(v -> {
            if (controller != null) controller.seekToPrevious();
            showControls(true);
        });
        next.setOnClickListener(v -> goNext());
        problemNext = findViewById(R.id.problem_next);
        problemNext.setOnClickListener(v -> goNext());
        queueButton = findViewById(R.id.queue);
        queueButton.setOnClickListener(v -> openSheet(this::queueSheet));
        findViewById(R.id.shuffle).setOnClickListener(v -> Queue.of(this).shuffle());
        findViewById(R.id.repeat).setOnClickListener(v -> Queue.of(this).repeat(!Queue.of(this).repeats()));
        entries = null;
        fill = findViewById(R.id.fill);
        buttons = findViewById(R.id.buttons);
        // The first time they're there, nobody knows yet how high they are
        buttons.addOnLayoutChangeListener((v, l, t, right, b, ol, ot, or, ob) -> {
            if (t != ot || b != ob) root.post(this::placeCaptions);
        });
        captionsButton = findViewById(R.id.captions);
        captionsButton.setOnClickListener(v -> {
            // There may be new ones beside it by now
            subtitles.look(true);
            openSheet(subtitleSheets::choose);
        });
        turn = findViewById(R.id.turn);
        turn.setVisibility(Choices.on(this, Choices.TURNS) ? View.GONE : View.VISIBLE);
        turn.setOnClickListener(v -> turnOver());
        bar = findViewById(R.id.bar);
        dragging = false;

        View small = findViewById(R.id.small_window);
        small.setVisibility(canPip() ? View.VISIBLE : View.GONE);
        small.setOnClickListener(v -> {
            goSmall(() -> say(getString(R.string.small_window_off), TOP));
        });
        findViewById(R.id.close).setOnClickListener(v -> finish());
        findViewById(R.id.share).setOnClickListener(this::share);
        frameBar = findViewById(R.id.frames);
        frameTime = findViewById(R.id.frame_time);
        stepper(findViewById(R.id.frame_back), -1);
        stepper(findViewById(R.id.frame_on), 1);
        findViewById(R.id.shot_save).setOnClickListener(v -> shoot(For.SAVE));
        findViewById(R.id.shot_save).setOnLongClickListener(v -> {
            shoot(For.SAVE_AS);
            return true;
        });
        findViewById(R.id.shot_copy).setOnClickListener(v -> shoot(For.COPY));
        saved = findViewById(R.id.saved);
        savedText = findViewById(R.id.saved_text);
        findViewById(R.id.saved_close).setOnClickListener(v -> savedGoes.run());
        findViewById(R.id.saved_share).setOnClickListener(v -> {
            savedGoes.run();
            if (savedPicture != null) Share.send(this, savedPicture, null, "image/png");
        });
        findViewById(R.id.saved_as).setOnClickListener(v -> {
            savedGoes.run();
            if (savedPicture != null) startActivityForResult(SaveActivity.picture(this, savedPicture, savedName, false, false), SAVE_PICTURE);
        });
        findViewById(R.id.settings).setOnClickListener(v -> openSheet(this::mainSheet));
        fill.setOnClickListener(v -> {
            step(zoom.next());
            showControls(true);
        });
        play.setOnClickListener(v -> playOrPause());
        pill4k.setOnClickListener(v -> {
            highAllowed = !highAllowed;
            decidePanel();
            showControls(true);
        });
        charge.up.setOnClickListener(v -> chargeTapped());
        findViewById(R.id.heat_dismiss).setOnClickListener(v -> heatAlert.setVisibility(View.GONE));
        findViewById(R.id.heat_pause).setOnClickListener(v -> {
            heatAlert.setVisibility(View.GONE);
            if (controller != null) controller.pause();
        });
        if (reading != null) showHeat(reading);
        showCharge(heard);
        minute = -1;
        showClock();
        pillDecoder.setOnClickListener(v -> openSheet(this::detailsSheet));
        findViewById(R.id.banner_details).setOnClickListener(v -> openSheet(this::detailsSheet));
        findViewById(R.id.banner_close).setOnClickListener(v -> {
            bannerSays = null;
            showBanner();
        });
        findViewById(R.id.problem_again).setOnClickListener(v -> {
            if (controller == null) return;
            controller.prepare();
            controller.play();
        });
        findViewById(R.id.problem_copy).setOnClickListener(v -> report(this::copy));
        findViewById(R.id.problem_close).setOnClickListener(v -> finish());
        sheetBack.setOnClickListener(v -> openSheet(sheetUp));
        findViewById(R.id.sheet_close).setOnClickListener(v -> closeSheet());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (!fromUser || controller == null) return;
                showTime(progress);
                controller.seekTo(progress);
                subtitles.again();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
                PlayerService.scrubbing(true);
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                PlayerService.scrubbing(false);
                showControls(true);
            }
        });

        showCaptionsButton();
        showTitle();
        controls.setVisibility(controlsShown ? View.VISIBLE : View.GONE);
        showBanner();
        showProblem();
        if (sheetNow != null) openSheet(sheetNow);
        followWave();
        update();
    }

    private void goNext() {
        if (controller == null || !controller.hasNextMediaItem()) return;
        controller.seekToNextMediaItem();
        if (controller.getPlaybackState() == Player.STATE_IDLE) controller.prepare();
        controller.play();
        showControls(true);
    }

    private void playOrPause() {
        if (controller == null) return;
        if (controller.isPlaying()) controller.pause();
        else {
            // The queue from its beginning, or the video if there's just that
            if (controller.getPlaybackState() == Player.STATE_ENDED) controller.seekTo(0, 0);
            if (controller.getPlaybackState() == Player.STATE_IDLE) controller.prepare();
            controller.play();
        }
        showControls(true);
    }

    // ---- One picture at a time, while it's paused (see Steps)

    @SuppressLint("ClickableViewAccessibility") // Only to see when the finger goes. A click is still a click
    private void stepper(View button, int by) {
        button.setOnClickListener(v -> PlayerService.step(by));
        button.setOnLongClickListener(v -> {
            holds = by;
            stepOn.run();
            return true;
        });
        button.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) holds = 0;
            return false;
        });
    }

    /** As quick as they come, but never one more than somebody has seen: it stops right there */
    private final Runnable stepOn = new Runnable() {
        @Override
        public void run() {
            main.removeCallbacks(this);
            Steps s = PlayerService.steps();
            if (holds == 0 || s == null) return;
            if (s.left() == 0) PlayerService.step(holds);
            main.postDelayed(this, HOLD_MS);
        }
    };

    private final Steps.Told stepped = new Steps.Told() {
        @Override
        public void moved() {
            update();
            subtitles.again();
        }

        @Override
        public void end(boolean last) {
            holds = 0;
            say(getString(last ? R.string.last_picture : R.string.first_picture), TOP);
        }
    };

    /** Where the picture on the screen is in the video, or -1 if nobody goes through them one by one */
    private long steppedTo() {
        Steps s = PlayerService.steps();
        long at = Frames.INSTANCE.shown();
        return s == null || !s.active() || at == Frames.NONE ? -1 : Math.max(0, at / 1000);
    }

    private enum For { COPY, SAVE, SAVE_AS }

    private void shoot(For what) {
        Steps s = PlayerService.steps();
        // Not the one before the one that's meant
        if (controller == null || shooting || s != null && s.left() != 0) return;
        long at = Frames.INSTANCE.shown();
        String called = Shot.name(name, at == Frames.NONE ? controller.getCurrentPosition() : at / 1000);
        Spots.Spot in = what == For.SAVE ? Spots.last(this, called, true) : null;
        // The usual place isn't there now: a card that's not in the phone, for example
        boolean gone = what == For.SAVE && in == null;
        // The first time nobody has said yet where they want it. Or it's full there. Nothing is saved before somebody has chosen
        boolean ask = gone || what == For.SAVE_AS || what == For.SAVE && (!Spots.isChosen(this, true) || !in.takes(Shot.size(videoWidth, videoHeight)));
        // If it's asked, the box takes care of that
        if (!ask && in != null && in.isPhone() && !Store.allowed(this)) {
            Saving.allowed(this, a -> shoot(what));
            return;
        }
        shooting = true;
        say(getString(R.string.backup_moment), TOP, 10_000);
        Shot.take(stage, videoWidth, videoHeight, zoom.step() == Zoom.Step.BARS ? Bars.NONE : bars.now(),
                  called, ask ? null : in, ask, (picture, says) -> {
            shooting = false;
            bubbleGoes.run();
            if (isFinishing() || isDestroyed()) return;
            if (picture == null) notSaved(what, ask, says);
            else if (ask) startActivityForResult(SaveActivity.picture(this, picture, called, true, gone), SAVE_PICTURE);
            else if (what == For.COPY) say(getString(R.string.shot_copied), TOP, 2000);
            else isSaved(picture, called, says);
        });
    }

    private void notSaved(For what, boolean asked, String why) {
        Now.INSTANCE.note("the frame wasn't saved: " + why);
        long needs = Shot.size(videoWidth, videoHeight), free = Spots.free(getCacheDir());
        // It got full meanwhile, or that place takes nothing: another one may do
        if (what == For.SAVE && !asked) shoot(For.SAVE_AS);
        else if (free < needs)
            new AlertDialog.Builder(this).setTitle(R.string.save_failed).setMessage(getString(R.string.save_too_little, Words.size(this, free)))
                    .setPositiveButton(R.string.make_space, (d, which) -> Saving.makeSpace(this)).setNegativeButton(R.string.close, null).show();
        else say(getString(R.string.report_failed, why), TOP, 4000);
    }

    private void isSaved(Uri picture, String called, String where) {
        savedPicture = picture;
        savedName = called;
        savedText.setText(getString(R.string.saved_in, where));
        saved.setVisibility(View.VISIBLE);
        main.removeCallbacks(savedGoes);
        main.postDelayed(savedGoes, SAVED_MS);
    }

    private final Runnable savedGoes = () -> saved.setVisibility(View.GONE);

    /** Paused for that: another app comes in front, and nobody wants to miss something */
    private void share(View from) {
        if (uri == null || controller == null) return;
        controller.pause();
        if (!Contract.isFile(uri)) {
            Share.video(this, uri, name);
            return;
        }
        PopupMenu menu = new PopupMenu(this, from, Gravity.END);
        Share.choices(this, menu.getMenu(), uri, name);
        menu.show();
    }

    private void showControls(boolean on) {
        controlsShown = on;
        hideAt = SystemClock.uptimeMillis() + HIDE_MS;
        controls.setVisibility(on ? View.VISIBLE : View.GONE);
        for (Pill p : new Pill[]{charge, heat, battery, clock}) p.place();
        update();
        placeCaptions();
    }

    // ---- The temperature

    private void showHeat(@Nullable Heat.Reading r) {
        if (r == null) return;
        reading = r;
        int warn = Choices.warnFrom(this), alert = Choices.alertFrom(this);
        level = Heat.level(r, warn, alert);
        String says = Float.isNaN(r.battery) ? getString(level == Heat.HOT ? R.string.heat_hot : level == Heat.WARM ? R.string.heat_warm : R.string.heat_fine)
                : Words.degrees(this, r.battery);
        if (r.isThere()) heat.show(true, says, getString(R.string.heat) + ": " + says, 0, level == Heat.HOT ? R.color.danger : level == Heat.WARM ? R.color.software : R.color.text);
        else heat.gone();
        showBattery(r);
        // It's better now
        if (level < Heat.HOT) heatAlert.setVisibility(View.GONE);

        int news = WATCH.next(r, warn, alert);
        if (news == Heat.HOT && Choices.on(this, Choices.HEAT_ALERT)) {
            heatText.setText(getString(R.string.heat_alert, says) + (software() ? "\n" + getString(R.string.heat_software) : ""));
            heatAlert.setVisibility(View.VISIBLE);
            // It's at the same place
            main.removeCallbacks(bubbleGoes);
            bubble.animate().cancel();
            bubble.setAlpha(0);
        } else if (news != Heat.FINE && Choices.on(this, Choices.HEAT_WARN)) {
            say(getString(R.string.heat_warning, says), TOP, 4000);
        }
    }

    // ---- The small ones at the top: they're there with the buttons, and if somebody wants that, also without them

    private final class Pill {
        /** The one with the buttons, and the one that stays. That one is at the same place, so nothing jumps */
        final TextView up, stay;
        private final String choice;
        private final int stays, goes;
        private boolean there, can;
        private int icon, color;

        Pill(int up, int stay, String choice, int stays, int goes) {
            this.up = findViewById(up);
            this.stay = findViewById(stay);
            this.choice = choice;
            this.stays = stays;
            this.goes = goes;
            for (View v : new View[]{this.up, this.stay}) v.setOnClickListener(x -> turn());
        }

        /** Can: there's something that's worth to stay */
        void show(boolean can, String text, String about, int icon, int color) {
            there = true;
            this.can = can;
            this.icon = icon;
            this.color = color;
            for (TextView t : new TextView[]{up, stay}) {
                t.setText(text);
                t.setContentDescription(about);
                t.setCompoundDrawablePadding(text.isEmpty() || icon == 0 ? 0 : Math.round(4 * getResources().getDisplayMetrics().density));
            }
            place();
        }

        void gone() {
            there = false;
            place();
        }

        private boolean on() {
            return can && Choices.on(PlayerActivity.this, choice);
        }

        void place() {
            for (TextView t : new TextView[]{up, stay}) {
                boolean marked = t == up && on();
                int c = getColor(marked ? R.color.on_accent : color == 0 ? R.color.text : color);
                t.setSelected(marked);
                t.setTextColor(c);
                t.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
                t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(c));
            }
            up.setVisibility(there ? View.VISIBLE : View.GONE);
            // The room stays taken, for the others beside it
            stay.setVisibility(!there ? View.GONE : on() && !controlsShown ? View.VISIBLE : View.INVISIBLE);
        }

        void turn() {
            boolean pin = !Choices.on(PlayerActivity.this, choice);
            Choices.set(PlayerActivity.this, choice, pin);
            place();
            say(getString(pin ? stays : goes), TOP);
        }
    }

    /** Whoever watches a long movie doesn't see the ones of the phone */
    private void showBattery(Heat.Reading r) {
        if (r.level < 0) {
            battery.gone();
            return;
        }
        String says = Words.percent(this, r.level);
        battery.show(true, says, getString(R.string.heat_battery) + ": " + says + (r.charging ? ", " + getString(R.string.charging) : ""),
                     r.charging ? R.drawable.ic_battery_charging : r.level <= 25 ? R.drawable.ic_battery_low : r.level <= 65 ? R.drawable.ic_battery_half : R.drawable.ic_battery,
                     r.charging || r.level > Ears.LOW ? R.color.text : r.level > Ears.EMPTY ? R.color.software : R.color.danger);
    }

    private void showClock() {
        long now = System.currentTimeMillis();
        if (now / 60_000 == minute) return;
        minute = now / 60_000;
        String says = Words.clock(this, new java.util.Date(now));
        clock.show(true, says, says, 0, R.color.text);
    }

    // ---- Where the sound goes, and how much charge that has

    /** On a narrow screen there's a row of their own for them. The ones that stay are at the same place */
    private void placePills() {
        boolean narrow = getResources().getConfiguration().screenWidthDp < 600;
        LinearLayout row = findViewById(R.id.top_row);
        ViewGroup to = narrow ? findViewById(R.id.pills_below) : row;
        float dp = getResources().getDisplayMetrics().density;
        if (pills.getParent() != to) {
            ((ViewGroup) pills.getParent()).removeView(pills);
            ViewGroup.MarginLayoutParams p = narrow ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                                                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.setMarginEnd(Math.round(4 * dp));
            p.topMargin = narrow ? Math.round(4 * dp) : 0;
            to.addView(pills, narrow ? 0 : row.indexOfChild(findViewById(R.id.captions)), p);
        }
        ViewGroup stay = findViewById(R.id.pinned);
        // Four of them are a lot for a narrow one
        int beside = Math.round((narrow ? 8 : 12) * dp), between = Math.round((narrow ? 4 : 8) * dp);
        for (ViewGroup g : new ViewGroup[]{(ViewGroup) pills, stay}) for (int n = 0; n < g.getChildCount(); n++) {
            View v = g.getChildAt(n);
            v.setPaddingRelative(beside, 0, beside, 0);
            // With big letters the time would be cut off
            if (narrow) ((TextView) v).setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, PILL_DP * Math.min(1.15f, getResources().getConfiguration().fontScale));
            else ((TextView) v).setTextSize(PILL_DP);
            LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) v.getLayoutParams();
            l.setMarginStart(between);
            v.setLayoutParams(l);
        }
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) stay.getLayoutParams();
        // In narrow ones below the buttons, in wide ones in the middle of them and beside the last ones
        p.topMargin = Math.round((narrow ? 8 + 48 + 4 : 8 + 8) * dp);
        p.setMarginEnd(Math.round((narrow ? 12 + 4 : 12 + (captionsButton != null && captionsButton.getVisibility() == View.VISIBLE ? 3 : 2) * 48 + 4) * dp));
        stay.setLayoutParams(p);
    }

    private void showCharge(@Nullable Ears.Reading r) {
        if (r == null) return;
        heard = r;
        boolean told = r.charge >= 0;
        // It could be there, and there's a way to get it
        String says = told ? Words.percent(this, r.charge) : r.charge == Ears.MAY_NOT && !Choices.on(this, Choices.CHARGE_ASKED) ? "?" : "";
        int icon = r.kind == Ears.Kind.BLUETOOTH ? R.drawable.ic_to_bluetooth : r.kind == Ears.Kind.CABLE ? R.drawable.ic_to_headphones
                : r.kind == Ears.Kind.SCREEN ? R.drawable.ic_to_screen : R.drawable.ic_to_speaker;
        charge.show(told, says, getString(R.string.output_now, outputName(r.to)) + (told ? ", " + says : ""), icon,
                    !told || r.charge > Ears.LOW ? R.color.text : r.charge > Ears.EMPTY ? R.color.software : R.color.danger);
    }

    private void chargeTapped() {
        if (heard == null) return;
        if (heard.charge >= 0) {
            charge.turn();
        } else if (heard.charge == Ears.MAY_NOT) {
            new AlertDialog.Builder(this).setTitle(R.string.charge_ask).setMessage(R.string.charge_ask_about)
                    .setPositiveButton(R.string.access_allow, (d, which) -> allowCharge()).setNegativeButton(R.string.cancel, null)
                    // Known now. From here on there's just the icon, and it can still be tapped
                    .setOnDismissListener(d -> {
                        Choices.set(this, Choices.CHARGE_ASKED, true);
                        showCharge(heard);
                    }).show();
        } else say(heard.to.bluetooth ? getString(R.string.charge_not_told, outputName(heard.to)) : getString(R.string.output_now, outputName(heard.to)), TOP, 2500);
    }

    private void allowCharge() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        askedCharge = SystemClock.uptimeMillis();
        requestPermissions(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT}, ASK_CHARGE);
    }

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        // An empty answer: it was interrupted
        if (request != ASK_CHARGE || results.length == 0) return;
        if (Ears.allowed(this)) ears.ask();
        // Nobody can say no that fast: after two of them Android doesn't ask anymore, and only its settings are left
        else if (SystemClock.uptimeMillis() - askedCharge < 400) startActivity(Access.settings(this));
    }

    private boolean software() {
        return Boolean.FALSE.equals(Decoders.hardware(Now.INSTANCE.videoDecoder));
    }

    // ---- A preview for next time

    /** Videos on the phone don't need one: Android makes those */
    private void preparePreview() {
        previewWanted = false;
        previewTries = 0;
        Uri video = uri;
        if (!Contract.isFile(video) || Choices.keep(this) == Kept.NOTHING) return;
        Context app = getApplicationContext();
        new Thread(() -> {
            String of = null;
            // No network needed for that: the add-on knows it
            try (Cursor c = app.getContentResolver().query(video, null, null, null, null)) {
                int at = c == null ? -1 : c.getColumnIndex(Contract.ORIGIN);
                if (at >= 0 && c.moveToFirst()) of = c.getString(at);
            } catch (RuntimeException e) {
                Now.INSTANCE.note("no preview: " + e.getClass());
            }
            if (of == null || !Previews.needsOne(app, of, video)) return;
            String is = of;
            main.post(() -> {
                if (!video.equals(uri)) return;
                origin = is;
                previewWanted = true;
            });
        }, "preview").start();
    }

    private void takePreview() {
        if (!previewWanted || controller == null || videoWidth <= 0 || !controller.isPlaying() || inPip() || SystemClock.uptimeMillis() < previewAt) return;
        long length = controller.getDuration(), at = controller.getCurrentPosition();
        // Not the title at the beginning, but short ones don't have more than that
        if (at < Math.min(PREVIEW_FROM_MS, Math.max(0, length) / 10)) return;
        previewAt = SystemClock.uptimeMillis() + PREVIEW_AGAIN_MS;
        if (++previewTries > PREVIEW_TRIES) previewWanted = false;
        Uri video = uri;
        Previews.take(stage, videoHeight == 0 ? 0 : (float) videoWidth / videoHeight, video, origin, good -> {
            Now.INSTANCE.note(good ? "preview kept" : "no good picture for a preview");
            if (good && video.equals(uri)) previewWanted = false;
        });
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            SoundDelay.screen(PlayerActivity.this, panel.isHigh());
            decidePanel();
            panel.insist();
            showClock();
            if (!panel.now().equals(screenSize)) Now.INSTANCE.note("screen " + (screenSize = panel.now()));
            if (controlsShown && controller != null && controller.isPlaying() && !dragging && sheetNow == null
                && SystemClock.uptimeMillis() > hideAt) showControls(false);
            else update();
            takePreview();
            whichVideo();
            followWave();
            subtitles.again();
            if (controlsShown) placeCaptions();
            // Not while it's on its way to the small window or back
            if (controller != null && videoWidth > 0 && controller.isPlaying() && !dragging && !inPip() && SystemClock.uptimeMillis() > calmUntil)
                bars.look(controller.getCurrentPosition(), controller.getDuration(), SystemClock.uptimeMillis());
            main.postDelayed(this, TICK_MS);
        }
    };

    private void update() {
        Steps steps = PlayerService.steps();
        boolean stepping = steps != null && steps.active();
        // From one picture to the next it's only worth to be said if it takes long
        boolean waiting = controller != null && controller.getPlaybackState() == Player.STATE_BUFFERING && (!stepping || steps.waitsMs() > SLOW_STEP_MS);
        busy.setVisibility(waiting && !dragging ? View.VISIBLE : View.GONE);
        if (!controlsShown) return;
        boolean playing = controller != null && controller.isPlaying();
        boolean ended = controller != null && controller.getPlaybackState() == Player.STATE_ENDED;
        play.setImageResource(ended ? R.drawable.ic_replay : playing ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
        play.setContentDescription(getString(ended ? R.string.play_again : playing ? R.string.pause : R.string.play));
        boolean stuck = problem.getVisibility() == View.VISIBLE, many = controller != null && controller.getMediaItemCount() > 1;
        play.setVisibility(waiting && !dragging || stuck ? View.GONE : View.VISIBLE);
        // Whoever looks for the right picture wants to see it, and that's often a face in the middle
        fadePlay();
        previous.setVisibility(many && !stuck ? View.VISIBLE : View.GONE);
        next.setVisibility(many && !stuck ? View.VISIBLE : View.GONE);
        next.setEnabled(many && controller.hasNextMediaItem());
        next.setAlpha(next.isEnabled() ? 1 : 0.4f);
        problemNext.setVisibility(many && controller.hasNextMediaItem() ? View.VISIBLE : View.GONE);
        queueButton.setVisibility(Queue.of(this).playing() ? View.VISIBLE : View.GONE);
        long at = steppedTo();
        boolean paused = controller != null && videoWidth > 0 && !cover.on() && !stuck && !dragging && !inPip() && banner.getVisibility() != View.VISIBLE
                         && (stepping || ended || controller.getPlaybackState() == Player.STATE_READY && !controller.getPlayWhenReady());
        placeFrameBar();
        if ((frameBar.getVisibility() == View.VISIBLE) != paused) root.post(this::placeCaptions);
        frameBar.setVisibility(paused ? View.VISIBLE : View.GONE);
        if (paused) frameTime.setText(Words.exactly(at >= 0 ? at : Frames.INSTANCE.shown() == Frames.NONE ? controller.getCurrentPosition() : Frames.INSTANCE.shown() / 1000));
        fill.setVisibility(cover.on() ? View.GONE : View.VISIBLE);
        Zoom.Step next = zoom.next();
        fill.setImageResource(next == Zoom.Step.FILLS || zoom.step() == Zoom.Step.BARS ? R.drawable.ic_fill : R.drawable.ic_fit);
        fill.setContentDescription(getString(next == Zoom.Step.FILLS ? R.string.fill_screen : next == Zoom.Step.BARS ? R.string.bubble_bars : R.string.whole_picture));
        if (!dragging && controller != null) {
            long length = Math.max(0, controller.getDuration());
            bar.setMax((int) Math.max(1, length));
            if (at < 0) at = controller.getCurrentPosition();
            bar.setProgress((int) at);
            showTime(at);
        }

        boolean high = panel.isHigh();
        pill4k.setVisibility(videoWidth > 0 && panel.worthIt(videoWidth, videoHeight) ? View.VISIBLE : View.GONE);
        pill4k.setText(high ? R.string.pill_4k_on : highAllowed ? R.string.pill_4k_waiting : R.string.pill_4k_off);
        pill4k.setSelected(high);
        pill4k.setTextColor(getColor(high ? R.color.on_accent : R.color.text));
        Boolean hardware = Decoders.hardware(Now.INSTANCE.videoDecoder);
        pillDecoder.setVisibility(hardware == null ? View.GONE : View.VISIBLE);
        if (hardware != null) {
            pillDecoder.setText(hardware ? R.string.pill_hardware : R.string.pill_software);
            pillDecoder.setContentDescription(getString(hardware ? R.string.decoder_hardware : R.string.decoder_software));
            pillDecoder.setTextColor(getColor(hardware ? R.color.hardware : R.color.software));
        }
    }

    /** So long the player can do without anything new, from the phone and from a server */
    private static final long EASY_MS = 2000, EASY_NETWORK_MS = 8000;

    /** How loud it is where, on the slider. It's made while the video plays, when the player has enough for a while */
    private void followWave() {
        MediaItem now = controller == null || controller.isCurrentMediaItemLive() ? null : controller.getCurrentMediaItem();
        Uri of = now == null ? null : now.requestMetadata.mediaUri;
        long length = now == null ? 0 : controller.getDuration();
        if (of == null || length <= 0 || !Choices.on(this, Choices.WAVE)) {
            Waves.leave();
            bar.wave(null);
            return;
        }
        boolean far = Contract.isFile(of);
        Context app = getApplicationContext();
        // The same video from another place, or under another address the next time, is still the same
        bar.wave(Waves.of(app, PlayerService.fileName(now) + "|" + length, of, Reading.beside(app, "wave"), Files.beside(), length, far,
                          () -> far ? Making.metered(app, of) : Place.isCloud(app, of), !far || Choices.keep(app) != Kept.NOTHING));
        long loaded = controller.getBufferedPosition();
        if (controller.getPlaybackState() == Player.STATE_ENDED || controller.getPlaybackState() == Player.STATE_READY
            && (loaded - controller.getCurrentPosition() >= (far ? EASY_NETWORK_MS : EASY_MS) || loaded >= length - 1000)) Waves.easy();
    }

    private void showTime(long at) {
        time.setText(getString(R.string.time_of, Words.time(at), Words.time(controller == null ? 0 : Math.max(0, controller.getDuration()))));
    }

    private void say(String text, int gravity) {
        say(text, gravity, 900);
    }

    private void say(String text, int gravity, int ms) {
        bubble.setText(text);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) bubble.getLayoutParams();
        p.gravity = gravity;
        bubble.setLayoutParams(p);
        bubble.animate().cancel();
        bubble.setAlpha(1);
        // Not as a part of the animation: with those switched off in Android it would be gone at once
        main.removeCallbacks(bubbleGoes);
        main.postDelayed(bubbleGoes, ms);
    }

    private final Runnable bubbleGoes = () -> bubble.animate().alpha(0).setDuration(300).start();

    // ---- The box on the side

    void openSheet(Runnable content) {
        sheetNow = content;
        sheet.setVisibility(View.VISIBLE);
        content.run();
        listenForBack(true);
    }

    void closeSheet() {
        sheetNow = null;
        sheet.setVisibility(View.GONE);
        listenForBack(false);
        showControls(controlsShown);
    }

    private void listenForBack(boolean on) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (on && backCallback == null) {
            OnBackInvokedCallback c = this::closeSheet;
            backCallback = c;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, c);
        } else if (!on && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (sheetNow != null) closeSheet();
        else super.onBackPressed();
    }

    /** One level below another one: that's where the arrow leads */
    void sheet(int titleId, Runnable up) {
        sheet(titleId, false);
        sheetUp = up;
    }

    private void sheet(int titleId, boolean isMain) {
        sheetUp = this::mainSheet;
        sheetTitle.setText(titleId);
        sheetBack.setVisibility(isMain ? View.GONE : View.VISIBLE);
        sheetRows.removeAllViews();
        for (int id : new int[]{R.id.sheet_entries, R.id.sheet_hint, R.id.shuffle, R.id.repeat}) findViewById(id).setVisibility(View.GONE);
        entries = null;
    }

    /** What comes next. It's the same list as on the page for it */
    private void queueSheet() {
        Queue q = Queue.of(this);
        if (!q.playing()) {
            // Cleared meanwhile
            closeSheet();
            return;
        }
        if (entries == null) {
            sheet(R.string.queue, true);
            for (int id : new int[]{R.id.sheet_entries, R.id.sheet_hint, R.id.shuffle, R.id.repeat}) findViewById(id).setVisibility(View.VISIBLE);
            entries = new Entries(findViewById(R.id.sheet_entries), true, new Entries.Does() {
                @Override
                public void tapped(int at) {
                    PlayerService.goTo(at);
                }

                @Override
                public void menu(View row, int at) {
                    PopupMenu menu = new PopupMenu(PlayerActivity.this, row, Gravity.END);
                    PlaylistActivity.ofQueue(menu.getMenu(), at, Queue.of(PlayerActivity.this));
                    menu.show();
                }

                @Override
                public void moved(int from, int to) {
                    Queue.of(PlayerActivity.this).move(from, to);
                }

                @Override
                public void removed(int at) {
                    Queue.of(PlayerActivity.this).remove(at);
                }
            });
        }
        sheetTitle.setText(getString(R.string.queue_count, q.at() + 1, q.size()));
        PlaylistActivity.paint(findViewById(R.id.repeat), q.repeats());
        entries.show(Entries.of(q), q.at());
    }

    void row(String text, @Nullable String detail, boolean checked, @Nullable Runnable does) {
        View row = getLayoutInflater().inflate(R.layout.row, sheetRows, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(text);
        TextView d = row.findViewById(R.id.row_detail);
        d.setText(detail);
        d.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        row.findViewById(R.id.row_check).setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        if (does != null) row.setOnClickListener(v -> does.run());
        sheetRows.addView(row);
    }

    /** One of the settings for the whole app */
    private void toggle(int text, String what, @Nullable Runnable then) {
        boolean on = Choices.on(this, what);
        row(getString(text), getString(on ? R.string.on : R.string.off), on, () -> {
            Choices.set(this, what, !on);
            if (then != null) then.run();
            mainSheet();
        });
    }

    void mainSheet() {
        if (controller == null) return;
        sheet(R.string.settings, true);
        row(getString(R.string.subtitles), subtitleSheets.now(), false, captionsButton::performClick);
        row(getString(R.string.sound_track), selectedSound(), false, () -> openSheet(this::soundSheet));
        row(getString(R.string.sound_delay), Words.delay(this, SoundDelay.now()), false,
            () -> openSheet(this::delaySheet));
        row(getString(R.string.speed), speed(controller.getPlaybackParameters().speed), false, () -> openSheet(this::speedSheet));
        toggle(R.string.turns, Choices.TURNS, this::turn);
        toggle(R.string.cut_bars, Choices.CUT_BARS, () -> bars.on(Choices.on(this, Choices.CUT_BARS)));
        toggle(R.string.wave, Choices.WAVE, this::followWave);
        row(getString(R.string.leaving), getString(Choices.leavingWords(Choices.leaving(this))), false, () -> openSheet(this::leavingSheet));
        row(getString(R.string.details), null, false, () -> openSheet(this::detailsSheet));
    }

    private void leavingSheet() {
        sheet(R.string.leaving, false);
        String now = Choices.leaving(this);
        for (String what : Choices.LEAVING)
            row(getString(Choices.leavingWords(what)), null, what.equals(now), () -> {
                Choices.leaving(this, what);
                updatePip();
                closeSheet();
            });
    }

    /** What's chosen, in words */
    private String selectedSound() {
        for (Tracks.Group g : controller.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int n = 0; n < g.length; n++) if (g.isTrackSelected(n)) return trackName(g.getTrackFormat(n), 0);
        }
        return getString(controller.getCurrentTracks().containsType(C.TRACK_TYPE_AUDIO) ? R.string.off : R.string.none);
    }

    String trackName(Format f, int number) {
        List<String> parts = new ArrayList<>();
        if (f.label != null && !f.label.isEmpty()) parts.add(f.label);
        String what = f.channelCount > 0 ? Tech.audio(f) : Tech.language(f.language);
        if (what != null && !what.isEmpty() && !what.equals(f.label)) parts.add(what);
        return parts.isEmpty() ? getString(R.string.track_number, Math.max(1, number)) : String.join(" · ", parts);
    }

    private void soundSheet() {
        if (controller == null) return;
        sheet(R.string.sound_track, false);
        int number = 0;
        List<Runnable> rows = new ArrayList<>();
        for (Tracks.Group g : controller.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int n = 0; n < g.length; n++) {
                int track = n;
                boolean can = g.isTrackSupported(n), on = g.isTrackSelected(n);
                String called = trackName(g.getTrackFormat(n), ++number);
                rows.add(() -> row(can ? called : getString(R.string.track_unplayable, called), null, on, !can ? null : () -> {
                    if (controller == null) return;
                    controller.setTrackSelectionParameters(controller.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), track)).build());
                    closeSheet();
                }));
            }
        }
        for (Runnable r : rows) r.run();
        if (number == 0) row(getString(R.string.none), null, false, null);
    }

    private void speedSheet() {
        if (controller == null) return;
        sheet(R.string.speed, false);
        float now = controller.getPlaybackParameters().speed;
        for (float s : new float[]{0.5f, 0.75f, 1, 1.25f, 1.5f, 2})
            row(speed(s), null, Math.abs(now - s) < 0.01f, () -> {
                if (controller != null) controller.setPlaybackSpeed(s);
                closeSheet();
            });
    }

    private String speed(float s) {
        if (Math.abs(s - 1) < 0.01f) return getString(R.string.normal_speed);
        return (s == (int) s ? String.valueOf((int) s) : String.format(Locale.getDefault(), "%.2f", s).replaceAll("0$", "")) + "×";
    }

    private void delaySheet() {
        sheet(R.string.sound_delay, false);
        View v = getLayoutInflater().inflate(R.layout.sheet_delay, sheetRows, false);
        sheetRows.addView(v);
        SoundDelay.Output to = SoundDelay.output(this);
        // Only Bluetooth has a value for everything: a cable or the phone's speaker has none, unless it gets its own
        boolean own = !to.bluetooth || SoundDelay.hasOwn(this, to);
        int now = SoundDelay.of(this, to);
        ((TextView) v.findViewById(R.id.delay_output)).setText(getString(R.string.output_now, outputName(to)));
        ((TextView) v.findViewById(R.id.delay_value)).setText(Words.delay(this, SoundDelay.now()));
        LinearLayout buttons = v.findViewById(R.id.delay_buttons);
        for (int by : new int[]{-5 * SoundDelay.STEP, -SoundDelay.STEP, SoundDelay.STEP, 5 * SoundDelay.STEP}) {
            Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
            b.setText(String.format(Locale.getDefault(), "%+d", by));
            b.setTextSize(17);
            b.setOnClickListener(x -> {
                SoundDelay.set(this, to, now + by, own);
                delaySheet();
            });
            buttons.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        Switch mine = v.findViewById(R.id.delay_own);
        mine.setVisibility(to.bluetooth ? View.VISIBLE : View.GONE);
        mine.setText(getString(R.string.delay_for_this, outputName(to)));
        mine.setChecked(own);
        mine.setOnCheckedChangeListener((x, on) -> {
            SoundDelay.setOwn(this, to, on);
            delaySheet();
        });
        v.findViewById(R.id.delay_for_all).setVisibility(to.bluetooth && !own ? View.VISIBLE : View.GONE);
        // The screen's own delay, whatever the sound goes to
        boolean high = panel.isHigh();
        v.findViewById(R.id.delay_full_size).setVisibility(high ? View.VISIBLE : View.GONE);
        int extra = SoundDelay.inFullSize(this);
        ((TextView) v.findViewById(R.id.delay_full_size_value)).setText(
                extra == 0 ? getString(R.string.delay_full_size_none) : getString(R.string.delay_full_size, Words.delay(this, extra)));
        fullSizeButton(v.findViewById(R.id.delay_full_size_less), extra, -SoundDelay.SMALL_STEP);
        fullSizeButton(v.findViewById(R.id.delay_full_size_more), extra, SoundDelay.SMALL_STEP);
        View reset = v.findViewById(R.id.delay_reset);
        reset.setVisibility(now == 0 && (!high || extra == SoundDelay.USUAL_IN_FULL_SIZE) ? View.GONE : View.VISIBLE);
        reset.setOnClickListener(x -> {
            SoundDelay.set(this, to, 0, own);
            if (high) SoundDelay.setInFullSize(this, SoundDelay.USUAL_IN_FULL_SIZE);
            delaySheet();
        });
    }

    private void fullSizeButton(Button b, int now, int by) {
        b.setText(String.format(Locale.getDefault(), "%+d", by));
        b.setOnClickListener(x -> {
            SoundDelay.setInFullSize(this, now + by);
            delaySheet();
        });
    }

    private String outputName(SoundDelay.Output to) {
        if (!to.name.isEmpty()) return to.name;
        boolean wired = to.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || to.type == AudioDeviceInfo.TYPE_WIRED_HEADSET;
        return getString(wired ? R.string.output_wired : R.string.output_phone);
    }

    // ---- Technical details and the report

    private void detailsSheet() {
        sheet(R.string.details, false);
        TextView text = new TextView(this);
        int side = Math.round(16 * getResources().getDisplayMetrics().density);
        text.setPadding(side, 0, side, 0);
        text.setTextColor(getColor(R.color.text));
        text.setTextSize(14);
        text.setLineSpacing(0, 1.15f);
        text.setText(details());
        text.setTextIsSelectable(true);
        text.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        sheetRows.addView(text);
        String mime = Now.INSTANCE.videoFormat == null ? null : Now.INSTANCE.videoFormat.sampleMimeType;
        boolean phones = Now.INSTANCE.videoDecoder != null && !Now.INSTANCE.videoDecoder.startsWith(Soft.NAME);
        if (Soft.decoder(mime) != null && (phones || own))
            row(getString(R.string.decode_own), getString(R.string.decode_own_about), own, () -> {
                own = !own;
                PlayerService.decodeOwn(mime, own);
                closeSheet();
            });
        row(getString(R.string.report_copy), null, false, () -> report(this::copy));
        row(getString(R.string.report_save), null, false, () -> report(this::save));
        row(getString(R.string.report_share), null, false, () -> report(this::share));
    }

    private String details() {
        Now now = Now.INSTANCE;
        List<String> lines = new ArrayList<>();
        lines.add(getString(R.string.info_video, now.videoFormat == null ? getString(R.string.unknown) : Tech.video(now.videoFormat)));
        Boolean hardware = Decoders.hardware(now.videoDecoder);
        if (hardware != null) {
            lines.add(getString(R.string.info_decoder, getString(hardware ? R.string.decoder_hardware : R.string.decoder_software),
                                now.videoDecoder));
            if (!hardware && !own && now.videoFormat != null) {
                boolean has = false;
                for (Decoders.One d : Decoders.video())
                    has |= d.hardware && d.mime.equalsIgnoreCase(now.videoFormat.sampleMimeType);
                lines.add(getString(has ? R.string.info_software_refused : R.string.info_software_no_hardware));
            }
        }
        if (videoWidth > 0) lines.add(getString(R.string.info_shown, shownWidth(), shownHeight()));
        if (bars.now().any() && zoom.step() != Zoom.Step.BARS) lines.add(getString(R.string.info_bars_cut, Math.round(videoWidth * bars.now().across()), Math.round(videoHeight * bars.now().down())));
        else if (bars.moving()) lines.add(getString(R.string.info_bars_move));
        lines.add(getString(panel.isHigh() ? R.string.info_panel_full
                            : videoWidth > 0 && panel.hasHigh() && !panel.worthIt(videoWidth, videoHeight) ? R.string.info_panel_enough
                            : R.string.info_panel, panel.now()));
        lines.add(getString(R.string.info_dropped, now.dropped));
        OnTime.Said said = OnTime.said;
        lines.add(said == null ? getString(OnTime.silent ? R.string.info_timing_silent : R.string.info_timing_not_yet)
                  : said.soonerMs == 0 ? getString(R.string.info_timing, Math.round(said.lateMs))
                  : getString(R.string.info_timing_corrected, Math.round(said.lateMs), Math.round(said.soonerMs)));
        lines.add(getString(R.string.info_sound, now.audioFormat == null ? getString(R.string.unknown) : Tech.audio(now.audioFormat)));
        SoundDelay.Output to = SoundDelay.output(this);
        lines.add(getString(R.string.info_output, outputName(to), SoundDelay.now() == 0 ? getString(R.string.delay_none_inside) : Words.delay(this, SoundDelay.now())));
        return String.join("\n", lines);
    }

    private interface Handing {
        void over(String report);
    }

    private void report(Handing then) {
        Uri of = uri;
        if (of == null) return;
        String called = name;
        Now now = Now.INSTANCE;
        String player = "Video decoder: " + now.videoDecoder + "\nSound decoder: " + now.audioDecoder + "\nDropped: " + now.dropped
                        + (controller == null ? "" : "\nAt " + controller.getCurrentPosition() + " of " + controller.getDuration() + " ms");
        OnTime.Said said = OnTime.said;
        String screen = "Video " + videoWidth + "x" + videoHeight + ", shown at " + shownWidth() + "x" + shownHeight()
                        + (zoom.step() == Zoom.Step.WHOLE ? "" : zoom.step() == Zoom.Step.BARS ? " (with its bars)" : zoom.step() == Zoom.Step.FILLS ? " (filling the screen)" : " (zoomed)") + ", panel " + panel.now() + (panel.isHigh() ? " (full size)" : "")
                        + "\nBlack bars: " + bars + "\nSound delay " + SoundDelay.now() + " ms\nPicture timing: "
                        + (said == null ? OnTime.silent ? "the phone doesn't say" : "not measured yet"
                           : String.format(Locale.ROOT, "%+.1f ms, sent %.1f ms earlier", said.lateMs, said.soonerMs));
        List<String> events = now.events();
        say(getString(R.string.report_writing), TOP);
        new Thread(() -> {
            String text = Report.make(getApplicationContext(), of, called, events, player, screen);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    then.over(text);
                } catch (RuntimeException e) {
                    say(getString(R.string.report_failed, String.valueOf(e.getMessage())), TOP);
                }
            });
        }, "report").start();
    }

    private void copy(String report) {
        ClipboardManager board = getSystemService(ClipboardManager.class);
        if (board == null) return;
        board.setPrimaryClip(ClipData.newPlainText(getString(R.string.report_subject), report));
        say(getString(R.string.report_copied), TOP);
    }

    private void save(String report) {
        toSave = report;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, getString(R.string.report_name, name.replaceAll("[\\\\/:*?\"<>|]", "_"))), SAVE);
    }

    private void share(String report) {
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.report_subject)).putExtra(Intent.EXTRA_TEXT, report), null));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SAVE_PICTURE && result == RESULT_OK && data != null && data.getData() != null)
            isSaved(data.getData(), String.valueOf(data.getStringExtra(SaveActivity.CALLED)), String.valueOf(data.getStringExtra(SaveActivity.WHERE)));
        if (subtitleSheets.picked(request, result, data)) return;
        if (request != SAVE || result != RESULT_OK || data == null || data.getData() == null || toSave == null) return;
        String said;
        try (OutputStream o = getContentResolver().openOutputStream(data.getData())) {
            if (o == null) throw new IOException();
            o.write(toSave.getBytes(StandardCharsets.UTF_8));
            said = getString(R.string.report_saved);
        } catch (IOException | RuntimeException e) {
            said = getString(R.string.report_failed, String.valueOf(e.getMessage()));
        }
        toSave = null;
        say(said, TOP);
    }
}
