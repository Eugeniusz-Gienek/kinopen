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

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Objects;

/**
 * Saves a video from a server to where somebody wants it (see SaveActivity), one after the other. It goes on when Kinopen isn't on the screen anymore, and
 * after the connection was gone for a moment. If it doesn't work, nothing of it stays.
 *
 * While somebody looks at it there's a box with how far it is, and otherwise a notification. In both one can stop it.
 */
public final class Saving extends Service {
    private static final String NAME = "name", SPOT = "spot", STOP = "stop", CHANNEL = "saving";
    private static final int NOW = 41, RESULT = 42, ASK = 43;
    private static final int PIECE = 1 << 20;
    /** Without a single byte in between */
    private static final int TRIES = 6;
    private static final long TELL_MS = 300, NOTIFY_MS = 1000, LONGEST_MS = 6 * 3600_000L;

    private static final class Job {
        final Uri from;
        final String name;
        final Spots.Spot in;
        volatile long size, done;
        volatile boolean stop;

        Job(Uri from, String name, Spots.Spot in) {
            this.from = from;
            this.name = name;
            this.in = in;
        }

        String says() {
            return size <= 0 ? "" : String.format(Locale.getDefault(), "%d%%", Math.min(100, done * 100 / size));
        }
    }

    interface Go {
        void on(Activity a);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // For the main thread
    private static final ArrayDeque<Job> JOBS = new ArrayDeque<>();
    /** The page that's in front, and the box on it */
    @Nullable private static Activity front;
    @Nullable private static AlertDialog box;
    private static boolean watching, wanted;
    /** Waits for a permission that only old Androids want */
    @Nullable private static Go waiting;
    /** What to say as soon as somebody's there */
    @Nullable private static Runnable news;

    // ---- From a page

    /** First of all it's asked where */
    static void start(Activity from, Uri video, String name) {
        if (Addon.stops(from, video)) return;
        watch(from);
        from.startActivity(SaveActivity.video(from, video, name));
    }

    /** As soon as Kinopen may save something: right now, or after a question that only old Androids have */
    static void allowed(Activity from, Go then) {
        watch(from);
        if (Store.allowed(from)) then.on(from);
        else {
            waiting = then;
            from.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, ASK);
        }
    }

    static void begin(Context context, Uri video, String name, Spots.Spot in) {
        Job j = new Job(video, name, in);
        wanted = true;
        for (Job o : JOBS) if (o.from.equals(j.from)) {
            // It's at it already
            show();
            return;
        }
        JOBS.add(j);
        Intent i = new Intent(context, Saving.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i);
            else context.startService(i);
        } catch (IllegalStateException e) {
            // Android doesn't allow it at this moment, so not in the background
            JOBS.remove(j);
            Log.w("Kinopen", "Can't start saving: " + e);
            return;
        }
        show();
    }

    /** Which page is in front, for as long as the app runs */
    private static void watch(Activity from) {
        front = from;
        if (watching) return;
        watching = true;
        from.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(@NonNull Activity a) {
                front = a;
                Go then = waiting;
                if (then != null) {
                    waiting = null;
                    if (Store.allowed(a)) then.on(a);
                    else new AlertDialog.Builder(a).setTitle(R.string.save_not_allowed).setMessage(R.string.save_not_allowed_about)
                            .setPositiveButton(R.string.access_allow, (d, which) -> {
                                if (a.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) allowed(a, then);
                                else a.startActivity(Access.settings(a));
                            }).setNegativeButton(R.string.cancel, null).show();
                } else if (news != null && !(a instanceof PlayerActivity)) {
                    news.run();
                    news = null;
                } else show();
            }

            @Override
            public void onActivityPaused(@NonNull Activity a) {
                if (front != a) return;
                front = null;
                closeBox();
            }

            @Override
            public void onActivityCreated(@NonNull Activity a, @Nullable Bundle state) { }

            @Override
            public void onActivityStarted(@NonNull Activity a) { }

            @Override
            public void onActivityStopped(@NonNull Activity a) { }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle out) { }

            @Override
            public void onActivityDestroyed(@NonNull Activity a) { }
        });
    }

    private static void closeBox() {
        if (box != null) box.dismiss();
        box = null;
    }

    /** How far it is, for whoever hasn't sent it to the background */
    private static void show() {
        Job j = JOBS.peek();
        if (j == null || front == null || front.isFinishing() || front instanceof SaveActivity || !wanted) return;
        if (box == null) {
            Activity in = front;
            View v = in.getLayoutInflater().inflate(R.layout.saving, null);
            box = new AlertDialog.Builder(in).setTitle(R.string.saving).setView(v)
                    .setPositiveButton(R.string.in_background, (d, which) -> {
                        wanted = false;
                        box = null;
                        // Only now there's a reason for it
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            && in.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            in.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK);
                    })
                    .setNegativeButton(R.string.stop, (d, which) -> {
                        box = null;
                        for (Job o : JOBS) o.stop = true;
                    })
                    .setCancelable(false).create();
            box.show();
        }
        ((TextView) box.findViewById(R.id.saving_name)).setText(j.name);
        ((TextView) box.findViewById(R.id.saving_done)).setText(j.size <= 0 ? box.getContext().getString(R.string.backup_moment)
                : box.getContext().getString(R.string.watched_of, Words.size(box.getContext(), j.done), Words.size(box.getContext(), j.size)));
        ProgressBar b = box.findViewById(R.id.saving_bar);
        b.setIndeterminate(j.size <= 0);
        b.setProgress(j.size <= 0 ? 0 : (int) (j.done * b.getMax() / j.size));
    }

    // ---- The service

    private boolean working;
    private NotificationManager notes;
    @Nullable private PowerManager.WakeLock awake;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notes = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            notes.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.saving), NotificationManager.IMPORTANCE_LOW));
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null) awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinopen:saving");
    }

    @Override
    public int onStartCommand(@Nullable Intent i, int flags, int id) {
        if (i != null && i.getBooleanExtra(STOP, false)) for (Job j : JOBS) j.stop = true;
        // Once more, from the notification
        if (i != null && i.getData() != null && !working) {
            String name = Objects.toString(i.getStringExtra(NAME), "");
            Spots.Spot in = Spots.byId(this, i.getStringExtra(SPOT), name, false);
            if (in != null) JOBS.add(new Job(i.getData(), name, in));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOW, progress(JOBS.peek()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOW, progress(JOBS.peek()));
        if (!working) next();
        return START_NOT_STICKY;
    }

    /** Android only gives it a few hours a day */
    @Override
    public void onTimeout(int id, int type) {
        for (Job j : JOBS) j.stop = true;
    }

    private void next() {
        Job j = JOBS.peek();
        if (j == null) {
            working = false;
            if (awake != null && awake.isHeld()) awake.release();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        working = true;
        if (awake != null) awake.acquire(LONGEST_MS);
        new Thread(() -> {
            Result r = j.stop ? new Result(null, null, 0) : save(j);
            MAIN.post(() -> {
                JOBS.remove(j);
                over(j, r);
                next();
            });
        }, "saving").start();
    }

    private static final class Result {
        /** Null: it isn't there. And without a reason somebody has stopped it */
        @Nullable final Uri saved;
        @Nullable final String why;
        /** What helps then: once more, or another place */
        final int helps;

        Result(@Nullable Uri saved, @Nullable String why, int helps) {
            this.saved = saved;
            this.why = why;
            this.helps = helps;
        }
    }

    private static final int AGAIN = 1, ELSEWHERE = 2, SPACE = 3;

    /** Writing doesn't work, and there's no use in reading that part again */
    private static final class NotThere extends IOException {
        NotThere(IOException e) {
            super(e.getMessage(), e);
        }
    }

    private Result noSpace(Job j, Spots.Spot in) {
        return new Result(null, getString(R.string.save_no_space, Words.size(this, j.size), Words.size(this, Math.max(0, in.free))), in.isPhone() ? SPACE : ELSEWHERE);
    }

    // ---- Not on the main thread

    private Result save(Job j) {
        Store.Target to = null;
        ParcelFileDescriptor in = null;
        String gone = getString(R.string.save_lost);
        try {
            in = open(j.from);
            j.size = in.getStatSize();
            Spots.Spot there = Spots.byId(this, j.in.id, j.name, false);
            if (there == null) return new Result(null, getString(R.string.save_gone), ELSEWHERE);
            if (!there.takes(j.size)) return noSpace(j, there);
            try {
                to = Store.file(this, there, j.name, false);
            } catch (IOException e) {
                throw new NotThere(e);
            }
            byte[] b = new byte[PIECE];
            long told = 0, noted = 0;
            for (int tries = 0; !j.stop; ) {
                int n;
                try {
                    if (in == null) in = open(j.from);
                    n = Os.pread(in.getFileDescriptor(), b, 0, b.length, j.done);
                    if (n <= 0 && j.size > 0 && j.done < j.size) throw new IOException("It ends at " + j.done + " of " + j.size);
                } catch (IOException | ErrnoException | RuntimeException e) {
                    Log.w("Kinopen", "Saving broke off at " + j.done + ": " + e);
                    if (e instanceof FileNotFoundException && e.getMessage() != null) gone = e.getMessage();
                    close(in);
                    in = null;
                    if (++tries > TRIES) return new Result(null, gone, AGAIN);
                    for (int k = 0; k < tries * 10 && !j.stop; k++) SystemClock.sleep(200);
                    continue;
                }
                if (n <= 0) break;
                tries = 0;
                try {
                    to.out.write(b, 0, n);
                } catch (IOException e) {
                    throw new NotThere(e);
                }
                j.done += n;
                long now = SystemClock.elapsedRealtime();
                if (now - told > TELL_MS) {
                    told = now;
                    MAIN.post(Saving::show);
                }
                if (now - noted > NOTIFY_MS) {
                    noted = now;
                    MAIN.post(() -> {
                        if (JOBS.peek() == j) notes.notify(NOW, progress(j));
                    });
                }
            }
            if (j.stop) return new Result(null, null, 0);
            Uri saved;
            try {
                saved = to.done();
            } catch (IOException e) {
                throw new NotThere(e);
            }
            to = null;
            return new Result(saved, null, 0);
        } catch (NotThere e) {
            Log.w("Kinopen", "Can't write there: " + e);
            Spots.Spot now = Spots.byId(this, j.in.id, j.name, false);
            Throwable t = e.getCause() == null ? null : e.getCause().getCause();
            int error = t instanceof ErrnoException ? ((ErrnoException) t).errno : 0;
            if (now == null) return new Result(null, getString(R.string.save_gone), ELSEWHERE);
            if (error == OsConstants.EFBIG) return new Result(null, getString(R.string.save_too_big), ELSEWHERE);
            if (error == OsConstants.ENOSPC || !now.takes(j.size - j.done)) return noSpace(j, now);
            return new Result(null, getString(R.string.report_failed, String.valueOf(e.getMessage())), ELSEWHERE);
        } catch (FileNotFoundException e) {
            // The add-on says why, in words
            return new Result(null, e.getMessage() == null ? gone : e.getMessage(), AGAIN);
        } catch (IOException | RuntimeException e) {
            Log.w("Kinopen", "Not saved: " + e);
            return new Result(null, getString(R.string.report_failed, String.valueOf(e.getMessage())), AGAIN);
        } finally {
            close(in);
            if (to != null) to.drop();
        }
    }

    /** Unstable: if the add-on ends, Kinopen doesn't end with it */
    @NonNull
    private ParcelFileDescriptor open(Uri from) throws IOException {
        try (ContentProviderClient c = getContentResolver().acquireUnstableContentProviderClient(from)) {
            ParcelFileDescriptor f = c == null ? null : c.openFile(from, "r");
            if (f == null) throw new FileNotFoundException(getString(R.string.gone));
            return f;
        } catch (RemoteException e) {
            throw new IOException(e);
        }
    }

    private static void close(@Nullable ParcelFileDescriptor f) {
        if (f != null) try {
            f.close();
        } catch (IOException ignored) {
            // It's of no use anymore
        }
    }

    // ---- What to say about it

    private void over(Job j, Result r) {
        closeBox();
        if (r.saved == null && r.why == null) return;
        Runnable say = () -> tell(front, j, r);
        // Nobody wants a box in the middle of the video they watch meanwhile
        if (front != null && (wanted || !(front instanceof PlayerActivity))) say.run();
        else {
            news = say;
            result(j, r);
        }
    }

    private void tell(@Nullable Activity in, Job j, Result r) {
        if (in == null) return;
        notes.cancel(RESULT);
        AlertDialog.Builder b = new AlertDialog.Builder(in);
        if (r.saved != null) {
            b.setTitle(in.getString(R.string.saved_in, j.in.says())).setMessage(j.name).setNegativeButton(R.string.close, null)
                    .setNeutralButton(R.string.report_share, (d, which) -> Share.send(in, r.saved, j.name, type(j.name)));
            // Whoever saves something wants to find it again
            if (j.in.dir != null && Folders.isVideo(j.name)) b.setPositiveButton(R.string.open_folder, (d, which) -> {
                Folders.forgetAll();
                in.startActivity(VideosActivity.at(in, j.in.dir));
            });
        } else {
            b.setTitle(R.string.save_failed).setMessage(j.name + "\n\n" + r.why).setNegativeButton(R.string.close, null)
                    .setPositiveButton(r.helps == AGAIN ? R.string.try_again : R.string.save_elsewhere, (d, which) -> {
                        if (r.helps == AGAIN) begin(in, j.from, j.name, j.in);
                        else start(in, j.from, j.name);
                    });
            if (r.helps == SPACE) b.setNeutralButton(R.string.make_space, (d, which) -> makeSpace(in));
        }
        b.show();
    }

    private static String type(String name) {
        String type = Store.type(name);
        return type == null ? "video/*" : type;
    }

    static void makeSpace(Activity from) {
        try {
            from.startActivity(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        } catch (ActivityNotFoundException e) {
            from.startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder note() {
        return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this))
                .setSmallIcon(R.drawable.ic_notification).setColor(getColor(R.color.accent));
    }

    private static final int KEEPS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    private Notification progress(@Nullable Job j) {
        Notification.Builder b = note().setOngoing(true).setOnlyAlertOnce(true).setContentTitle(j == null ? getString(R.string.saving) : j.name)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), KEEPS));
        if (j == null) return b.build();
        boolean known = j.size > 0;
        b.setProgress(1000, known ? (int) (j.done * 1000 / j.size) : 0, !known);
        if (known) b.setContentText(j.says() + " · " + getString(R.string.watched_of, Words.size(this, j.done), Words.size(this, j.size)));
        b.addAction(new Notification.Action.Builder(null, getString(R.string.stop),
                                                    PendingIntent.getService(this, 1, new Intent(this, Saving.class).putExtra(STOP, true), KEEPS)).build());
        return b.build();
    }

    private void result(Job j, Result r) {
        Notification.Builder b = note().setAutoCancel(true).setContentTitle(r.saved != null ? getString(R.string.saved_in, j.in.says()) : getString(R.string.save_failed))
                .setContentText(r.saved != null ? j.name : j.name + ": " + r.why).setStyle(new Notification.BigTextStyle().bigText(r.saved != null ? j.name : j.name + "\n" + r.why));
        if (r.saved != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 2, new Intent(this, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(r.saved), KEEPS));
            b.addAction(new Notification.Action.Builder(null, getString(R.string.report_share),
                                                        PendingIntent.getActivity(this, 3, Share.intent(this, r.saved, j.name, type(j.name)), KEEPS)).build());
        } else {
            b.setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), KEEPS));
            Intent again = new Intent(this, Saving.class).setData(j.from).putExtra(NAME, j.name).putExtra(SPOT, j.in.id);
            if (r.helps == AGAIN) b.addAction(new Notification.Action.Builder(null, getString(R.string.try_again),
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? PendingIntent.getForegroundService(this, 4, again, KEEPS) : PendingIntent.getService(this, 4, again, KEEPS)).build());
        }
        notes.notify(RESULT, b.build());
    }
}
