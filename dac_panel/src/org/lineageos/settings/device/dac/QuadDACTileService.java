package org.lineageos.settings.device.dac;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

import org.lineageos.settings.device.dac.utils.Constants;
import org.lineageos.settings.device.dac.utils.DacStatus;
import org.lineageos.settings.device.dac.utils.QuadDAC;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class QuadDACTileService extends TileService {

    private final static String TAG = "QuadDACTileService";

    private HeadsetPluggedTileReceiver headsetPluggedTileReceiver = new HeadsetPluggedTileReceiver();

    private QuadDAC DacControlInterface = new QuadDAC();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateSubtitleRunnable = this::updateSubtitle;
    private final Runnable pollSubtitleRunnable = this::pollSubtitle;
    private final ExecutorService statusExecutor = Executors.newSingleThreadExecutor();
    private boolean listening;
    private boolean readInFlight;
    private int pollGeneration;
    private long pollUntil;
    private String lastSubtitle;
    private boolean subtitlePublished;

    private final AudioManager.AudioPlaybackCallback playbackCallback =
            new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            scheduleSubtitleUpdate();
        }
    };

    //Vmax: SystemUI can keep the tile listening across an unlock, so toggles made elsewhere need their own signal
    private final ContentObserver switchObserver = new ContentObserver(handler) {
        @Override
        public void onChange(boolean selfChange) {
            refreshTile();
            if (listening)
                scheduleSubtitleUpdate();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        getContentResolver().registerContentObserver(
                SettingsSwitchProvider.checkedUri(SettingsSwitchProvider.KEY_QUAD_DAC),
                false, switchObserver);
    }

    @Override
    public void onClick() {
        super.onClick();
        try {
            if (DacControlInterface.isEnabled()) {
                DacControlInterface.disable();
                setTileInactive();
            } else {
                DacControlInterface.enable();
                setTileActive();
                scheduleSubtitleUpdate();
            }
            SettingsSwitchProvider.notifyChanged(this, SettingsSwitchProvider.KEY_QUAD_DAC); //Vmax
        } catch(Exception e) {}
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        try {
            DacControlInterface.initialize();
        } catch(Exception e) {}
        IntentFilter filter = new IntentFilter(Intent.ACTION_HEADSET_PLUG);
        registerReceiver(headsetPluggedTileReceiver, filter);
        getSystemService(AudioManager.class).registerAudioPlaybackCallback(playbackCallback, handler);
        listening = true;
        refreshTile();
        startPoll();
    }

    @Override
    public void onStopListening() {
        super.onStopListening();
        listening = false;
        stopPoll();
        lastSubtitle = null;
        subtitlePublished = false;
        unregisterReceiver(headsetPluggedTileReceiver);
        getSystemService(AudioManager.class).unregisterAudioPlaybackCallback(playbackCallback);
        handler.removeCallbacks(updateSubtitleRunnable);
    }

    @Override
    public void onDestroy() {
        listening = false;
        stopPoll();
        getContentResolver().unregisterContentObserver(switchObserver);
        handler.removeCallbacks(updateSubtitleRunnable);
        statusExecutor.shutdownNow();
        super.onDestroy();
    }

    private void stopPoll() {
        handler.removeCallbacks(pollSubtitleRunnable);
        pollGeneration++;
    }

    private boolean shouldPoll() {
        if (!listening || SystemClock.uptimeMillis() > pollUntil || !isPlugged())
            return false;
        try {
            return DacControlInterface.isEnabled();
        } catch(Exception e) {
            return false;
        }
    }

    //Vmax: bounded, the tile can be left listening with the shade closed; playback changes have their own callback
    private void startPoll() {
        pollUntil = SystemClock.uptimeMillis() + Constants.TILE_POLL_WINDOW_MS;
        schedulePoll();
    }

    private void schedulePoll() {
        handler.removeCallbacks(pollSubtitleRunnable);
        if (shouldPoll())
            handler.postDelayed(pollSubtitleRunnable, 1000);
        else
            stopPoll();
    }

    private void pollSubtitle() {
        if (!shouldPoll()) {
            stopPoll();
            return;
        }
        if (readInFlight) {
            schedulePoll();
            return;
        }
        final int generation = pollGeneration;
        readInFlight = true;
        statusExecutor.execute(() -> {
            String subtitle = getSubtitle();
            handler.post(() -> {
                readInFlight = false;
                if (generation != pollGeneration)
                    return;
                if (!shouldPoll()) {
                    stopPoll();
                    return;
                }
                Tile tile = getQsTile();
                if (tile != null && tile.getState() == Tile.STATE_ACTIVE)
                    publishSubtitle(tile, subtitle);
                schedulePoll();
            });
        });
    }

    private void publishSubtitle(Tile tile, String subtitle) {
        if (subtitlePublished && Objects.equals(lastSubtitle, subtitle))
            return;
        tile.setSubtitle(subtitle);
        tile.updateTile();
        lastSubtitle = subtitle;
        subtitlePublished = true;
    }

    private boolean isPlugged() {
        return getSystemService(AudioManager.class).isWiredHeadsetOn();
    }

    private void refreshTile() {
        if (getQsTile() == null)
            return;
        if (!DacControlInterface.dac_service_available) {
            setTileUnavailable();
        } else {
            try {
                if (DacControlInterface.isEnabled())
                    setTileActive();
                else
                    setTileInactive();
            } catch(Exception e) {}
        }
    }

    private void scheduleSubtitleUpdate() {
        handler.removeCallbacks(updateSubtitleRunnable);
        handler.postDelayed(updateSubtitleRunnable, Constants.STATUS_SETTLE_DELAY_MS);
        handler.postDelayed(updateSubtitleRunnable, Constants.STATUS_STANDBY_DELAY_MS);
    }

    private String getSubtitle() {
        // Nothing plugged in: the DAC powers up on the next plug
        if (!isPlugged())
            return getResources().getString(R.string.dac_tile_powered_off);
        try {
            return DacStatus.tileSubtitle(this, DacControlInterface.getOutputStatus());
        } catch(Exception e) {
            return null;
        }
    }

    private void updateSubtitle()
    {
        Tile quaddactile = getQsTile();
        if (quaddactile == null || quaddactile.getState() != Tile.STATE_ACTIVE)
            return;
        publishSubtitle(quaddactile, getSubtitle());
    }

    private void setTileActive()
    {
        Tile quaddactile = getQsTile();
        quaddactile.setState(Tile.STATE_ACTIVE);
        quaddactile.setLabel(getResources().getString(R.string.quad_dac_tile));
        lastSubtitle = getSubtitle();
        subtitlePublished = true;
        quaddactile.setSubtitle(lastSubtitle);
	    quaddactile.updateTile();
        startPoll();
    }

    private void setTileInactive()
    {
        stopPoll();
        Tile quaddactile = getQsTile();
        quaddactile.setState(Tile.STATE_INACTIVE);
        quaddactile.setLabel(getResources().getString(R.string.quad_dac_tile));
        lastSubtitle = getResources().getString(R.string.dac_tile_off);
        subtitlePublished = true;
        quaddactile.setSubtitle(lastSubtitle);
	    quaddactile.updateTile();
    }

    private void setTileUnavailable()
    {
        stopPoll();
        Tile quaddactile = getQsTile();
        quaddactile.setState(Tile.STATE_UNAVAILABLE);
        quaddactile.setLabel(getResources().getString(R.string.quad_dac_tile));
        lastSubtitle = null;
        subtitlePublished = true;
        quaddactile.setSubtitle(null);
	    quaddactile.updateTile();
    }

    private class HeadsetPluggedTileReceiver extends BroadcastReceiver {

        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getAction().equals(Intent.ACTION_HEADSET_PLUG)) {
                refreshTile();
                scheduleSubtitleUpdate();
            }
        }
    }
}
