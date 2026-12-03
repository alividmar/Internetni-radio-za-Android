package si.radio.internetni;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Storitev v ospredju + medijska seja:
 *  - ohrani proces živ, ko je zaslon ugasnjen (wake lock, dokler igra)
 *  - prikaže obvestilo z gumbi Nazaj / Predvajaj-Ustavi / Naprej tudi na zaklenjenem zaslonu
 * Zvok še vedno predvaja WebView; gumbi pošljejo dogodek v JS (plugin RadioNative -> "mediaAction").
 */
public class RadioService extends Service {
    private static final String CHANNEL_ID = "radioklic_playback";
    private static final int NOTIF_ID = 4711;

    static final String A_PLAY = "si.radio.internetni.PLAY";
    static final String A_STOP = "si.radio.internetni.STOP";
    static final String A_NEXT = "si.radio.internetni.NEXT";
    static final String A_PREV = "si.radio.internetni.PREV";
    static final String A_DISMISS = "si.radio.internetni.DISMISS";

    private PowerManager.WakeLock wakeLock;
    private MediaSession session;

    @Override
    public void onCreate() {
        super.onCreate();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "radioklic:playback");
            wakeLock.setReferenceCounted(false);
        }
        session = new MediaSession(this, "RadioKlic");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { RadioNativePlugin.dispatch("play"); }
            @Override public void onPause() { RadioNativePlugin.dispatch("stop"); }
            @Override public void onStop() { RadioNativePlugin.dispatch("stop"); }
            @Override public void onSkipToNext() { RadioNativePlugin.dispatch("next"); }
            @Override public void onSkipToPrevious() { RadioNativePlugin.dispatch("prev"); }
        });
        session.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        // Gumbi iz obvestila: posreduj v JS, obvestilo posodobi JS sam
        if (action != null) {
            switch (action) {
                case A_PLAY: RadioNativePlugin.dispatch("play"); break;
                case A_STOP: RadioNativePlugin.dispatch("stop"); break;
                case A_NEXT: RadioNativePlugin.dispatch("next"); break;
                case A_PREV: RadioNativePlugin.dispatch("prev"); break;
                case A_DISMISS:
                    stopForeground(true);
                    stopSelf();
                    break;
                default: break;
            }
            return START_NOT_STICKY;
        }

        String station = intent != null ? intent.getStringExtra("station") : null;
        String title = intent != null ? intent.getStringExtra("title") : null;
        boolean playing = intent == null || intent.getBooleanExtra("playing", true);
        if (station == null || station.isEmpty()) station = "RadioKlic";
        if (title == null) title = "";

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Predvajanje radia", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }

        // Medijska seja (zaklenjen zaslon, slušalke, Bluetooth)
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title.isEmpty() ? station : title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, station)
                .build());
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build());

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(title.isEmpty() ? "RadioKlic" : title)
                .setContentText(station)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setDeleteIntent(actionIntent(A_DISMISS, 5))
                .addAction(action(android.R.drawable.ic_media_previous, "Nazaj", A_PREV, 1))
                .addAction(playing
                        ? action(android.R.drawable.ic_media_pause, "Ustavi", A_STOP, 2)
                        : action(android.R.drawable.ic_media_play, "Predvajaj", A_PLAY, 3))
                .addAction(action(android.R.drawable.ic_media_next, "Naprej", A_NEXT, 4))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        Notification n = b.build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }

        if (playing) {
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire();
        } else {
            // Ustavljeno: sprosti wake lock, obvestilo ostane (lahko ga odmakneš) z gumbom Predvajaj
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
            stopForeground(Service.STOP_FOREGROUND_DETACH);
            if (nm != null) nm.notify(NOTIF_ID, n);
        }
        return START_NOT_STICKY;
    }

    private PendingIntent actionIntent(String action, int code) {
        Intent i = new Intent(this, RadioService.class).setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action action(int iconRes, String label, String action, int code) {
        return new Notification.Action.Builder(
                Icon.createWithResource(this, iconRes), label, actionIntent(action, code)).build();
    }

    @Override
    public void onDestroy() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (session != null) {
            session.setActive(false);
            session.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
