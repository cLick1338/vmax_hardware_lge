//Vmax
package org.lineageos.settings.device.dac.utils;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/* Reports track and play state changes of media apps. Players that keep one stream open across
   tracks (Poweramp) change the DAC rate without any AudioPlaybackCallback */
public class TrackWatcher {

    private final MediaSessionManager manager;
    private final Handler handler;
    private final Runnable onChange;
    private final Map<MediaSession.Token, Session> sessions = new HashMap<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::setSessions;

    public TrackWatcher(Context context, Handler handler, Runnable onChange) {
        this.manager = context.getSystemService(MediaSessionManager.class);
        this.handler = handler;
        this.onChange = onChange;
    }

    public void start() {
        manager.addOnActiveSessionsChangedListener(sessionsListener, null, handler);
        setSessions(manager.getActiveSessions(null));
    }

    public void stop() {
        manager.removeOnActiveSessionsChangedListener(sessionsListener);
        setSessions(null);
    }

    private void setSessions(List<MediaController> controllers) {
        Map<MediaSession.Token, Session> old = new HashMap<>(sessions);
        sessions.clear();
        if (controllers != null) {
            for (MediaController controller : controllers) {
                Session session = old.remove(controller.getSessionToken());
                sessions.put(controller.getSessionToken(),
                        session != null ? session : new Session(controller));
            }
        }
        for (Session session : old.values())
            session.controller.unregisterCallback(session);
    }

    private class Session extends MediaController.Callback {
        final MediaController controller;
        private int state;

        Session(MediaController controller) {
            this.controller = controller;
            state = stateOf(controller.getPlaybackState());
            controller.registerCallback(this, handler);
        }

        private int stateOf(PlaybackState playback) {
            return playback == null ? PlaybackState.STATE_NONE : playback.getState();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            onChange.run();
        }

        // Apps also post this for every position update
        @Override
        public void onPlaybackStateChanged(PlaybackState playback) {
            int newState = stateOf(playback);
            if (newState == state)
                return;
            state = newState;
            onChange.run();
        }
    }
}
