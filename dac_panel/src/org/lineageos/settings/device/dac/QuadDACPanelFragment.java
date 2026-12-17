package org.lineageos.settings.device.dac;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragment;
import androidx.preference.Preference.OnPreferenceChangeListener;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreference;
import androidx.preference.ListPreference;
import androidx.preference.SeekBarPreference;

import android.util.Log;
import android.view.MenuItem;

import org.lineageos.settings.device.dac.dsp.FilterResponse;
import org.lineageos.settings.device.dac.ui.BalancePreference;
import org.lineageos.settings.device.dac.ui.FilterPlotPreference;
import org.lineageos.settings.device.dac.ui.StatusPreference;
import org.lineageos.settings.device.dac.utils.Constants;
import org.lineageos.settings.device.dac.utils.DacStatus;
import org.lineageos.settings.device.dac.utils.FilterCatalog;
import org.lineageos.settings.device.dac.utils.QuadDAC;
import org.lineageos.settings.device.dac.utils.TrackWatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vendor.lge.hardware.audio.dac.control.V2_0.Feature;
import vendor.lge.hardware.audio.dac.control.V2_0.IDacControl;
import vendor.lge.hardware.audio.dac.control.V2_0.Range;
import vendor.lge.hardware.audio.dac.control.V2_1.OutputStatus;

public class QuadDACPanelFragment extends PreferenceFragment
        implements OnPreferenceChangeListener {

    private static final String TAG = "QuadDACPanelFragment";

    private QuadDAC DacControlInterface = new QuadDAC();

    private SwitchPreference quaddac_switch;
    private ListPreference sound_preset_list, digital_filter_list, mode_list;
    private BalancePreference balance_preference;
    private SeekBarPreference avc_volume;
    private SeekBarPreference media_volume_steps;

    private PreferenceCategory status_category;
    private StatusPreference status_details;

    private FilterPlotPreference filter_plot; //Vmax
    private Preference filter_designer;
    private final ExecutorService plotWorker = Executors.newSingleThreadExecutor();
    private int plotGeneration;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateStatusRunnable = this::updateStatus;
    private TrackWatcher trackWatcher; //Vmax
    private long statusPollUntil;
    private long statusFastPollUntil;

    private final AudioManager.AudioPlaybackCallback playbackCallback =
            new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            startStatusPoll();
        }
    };

    private HeadsetPluggedFragmentReceiver headsetPluggedFragmentReceiver;

    //Vmax: the QS tile can toggle the DAC while the panel is open
    private final ContentObserver switchObserver = new ContentObserver(handler) {
        @Override
        public void onChange(boolean selfChange) {
            updateSwitch();
            scheduleStatusUpdate();
        }
    };

    private IDacControl dac;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        headsetPluggedFragmentReceiver = new HeadsetPluggedFragmentReceiver();
        trackWatcher = new TrackWatcher(getContext(), handler, this::startStatusPoll);
        try {
            DacControlInterface.initialize();
        } catch(Exception e) {
            Log.d(TAG, "onCreatePreferences: " + e.toString());
        }
        addPreferencesFromResource(R.xml.quaddac_panel);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {

        try {
            if (preference instanceof SwitchPreference) {

                boolean set_dac_on = (boolean) newValue;

                if (set_dac_on) {
                    DacControlInterface.enable();
                } else {
                    DacControlInterface.disable();
                }
                scheduleStatusUpdate();
                SettingsSwitchProvider.notifyChanged(getContext(),
                        SettingsSwitchProvider.KEY_QUAD_DAC); //Vmax
                return true;
            }
            if (preference.getKey().equals(Constants.MEDIA_VOLUME_STEPS_KEY)) {
                int steps = Constants.MEDIA_VOLUME_STEPS[(Integer) newValue];
                SystemProperties.set(Constants.MEDIA_VOLUME_STEPS_PROP, Integer.toString(steps));
                updateMediaVolumeSteps(steps);
                return true;
            }
            if (preference instanceof ListPreference) {
                if (preference.getKey().equals(Constants.HIFI_MODE_KEY)) {
                    int mode = Integer.parseInt((String) newValue);
                    DacControlInterface.setDACMode(mode);
                    scheduleStatusUpdate();
                    return true;

                } else if (preference.getKey().equals(Constants.DIGITAL_FILTER_KEY)) {
                    int digital_filter = Integer.parseInt((String) newValue);  // entry values are DacControl indices
                    DacControlInterface.setDigitalFilter(digital_filter);

                    if (digital_filter == Constants.CUSTOM_FILTER)
                        DacControlInterface.setCustomFilterShape(DacControlInterface.getCustomFilterShape()); // re-push slot 3
                    else
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
                                .putInt(FilterDesignerFragment.KEY_LAST_BUILTIN, digital_filter).apply();
                    updateFilterPlot(digital_filter);
                    return true;

                } else if (preference.getKey().equals(Constants.SOUND_PRESET_KEY)) {
                    ListPreference lp = (ListPreference) preference;

                    int sound_preset = lp.findIndexOfValue((String) newValue);
                    DacControlInterface.setSoundPreset(sound_preset);
                    return true;
                }
                return false;
            }

            if (preference instanceof SeekBarPreference) {
                if (preference.getKey().equals(Constants.AVC_VOLUME_KEY)) {
                    if (newValue instanceof Integer) {
                        Integer avc_vol = (Integer) newValue;
                        DacControlInterface.setAVCVolume(avc_vol);
                        return true;
                    } else {
                        return false;
                    }
                }
            }
        } catch (Exception e) {
            Log.d(TAG, "onPreferenceChange: " + e.toString());
        }
        return false;
    }

    @Override
    public void onResume() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_HEADSET_PLUG);
        getActivity().registerReceiver(headsetPluggedFragmentReceiver, filter);
        getContext().getSystemService(AudioManager.class)
                .registerAudioPlaybackCallback(playbackCallback, handler);
        trackWatcher.start();
        getContext().getContentResolver().registerContentObserver(
                SettingsSwitchProvider.checkedUri(SettingsSwitchProvider.KEY_QUAD_DAC),
                false, switchObserver);
        updateSwitch();
        updateStatus();
        try { //Vmax: the filter designer can change the filter and the custom coefficients
            if (filter_plot != null && filter_plot.isVisible()) {
                int f = DacControlInterface.getDigitalFilter();
                digital_filter_list.setValue(String.valueOf(f));
                updateFilterPlot(f);
            }
        } catch (Exception e) {
            Log.d(TAG, "onResume: " + e.toString());
        }
        super.onResume();
    }

    @Override
    public void onDestroy() {
        plotWorker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onPause() {
        getActivity().unregisterReceiver(headsetPluggedFragmentReceiver);
        getContext().getSystemService(AudioManager.class)
                .unregisterAudioPlaybackCallback(playbackCallback);
        trackWatcher.stop();
        getContext().getContentResolver().unregisterContentObserver(switchObserver);
        handler.removeCallbacks(updateStatusRunnable);
        super.onPause();
    }

    //Vmax: always show the DAC's real state, plugged or not
    private void updateSwitch() {
        try {
            quaddac_switch.setChecked(DacControlInterface.isEnabled());
        } catch (Exception e) {
            Log.d(TAG, "updateSwitch: " + e.toString());
        }
    }

    private void scheduleStatusUpdate() {
        handler.removeCallbacks(updateStatusRunnable);
        handler.postDelayed(updateStatusRunnable, Constants.STATUS_SETTLE_DELAY_MS);
        handler.postDelayed(updateStatusRunnable, Constants.STATUS_STANDBY_DELAY_MS);
    }

    //Vmax: read quickly for a few seconds after a track or playback change, then stop
    private void startStatusPoll() {
        long now = SystemClock.uptimeMillis();
        statusFastPollUntil = now + Constants.TRACK_FAST_POLL_WINDOW_MS;
        statusPollUntil = now + Constants.TRACK_POLL_WINDOW_MS;
        handler.removeCallbacks(updateStatusRunnable);
        handler.postDelayed(updateStatusRunnable, Constants.TRACK_FAST_POLL_MS);
    }

    private void updateStatus() {
        if (status_category == null || !status_category.isVisible())
            return;
        try {
            OutputStatus status = DacControlInterface.getOutputStatus();
            long now = SystemClock.uptimeMillis();
            boolean fast = now < statusFastPollUntil;
            // The DAC idles briefly between tracks, don't flash that
            if (!fast || !DacStatus.isSettling(status)) {
                status_details.setStatus(
                        DacStatus.output(getContext(), status, DacControlInterface.isEnabled()),
                        DacStatus.headphones(getContext(), status, DacControlInterface.getDACMode()));
            }
            if (now < statusPollUntil || DacStatus.isSettling(status)) {
                handler.removeCallbacks(updateStatusRunnable);
                handler.postDelayed(updateStatusRunnable,
                        fast ? Constants.TRACK_FAST_POLL_MS : Constants.STATUS_POLL_MS);
            }
        } catch (Exception e) {
            Log.d(TAG, "updateStatus: " + e.toString());
        }
    }

    @Override
    public void addPreferencesFromResource(int preferencesResId) {
        super.addPreferencesFromResource(preferencesResId);
        // Initialize preferences
        quaddac_switch = (SwitchPreference) findPreference(Constants.DAC_SWITCH_KEY);
        quaddac_switch.setOnPreferenceChangeListener(this);

        sound_preset_list = (ListPreference) findPreference(Constants.SOUND_PRESET_KEY);
        sound_preset_list.setOnPreferenceChangeListener(this);

        digital_filter_list = (ListPreference) findPreference(Constants.DIGITAL_FILTER_KEY);
        digital_filter_list.setOnPreferenceChangeListener(this);
        filter_plot = (FilterPlotPreference) findPreference("filter_plot");
        filter_designer = findPreference("filter_designer");
        filter_designer.setIntent(new Intent(getContext(), FilterDesignerActivity.class));


        mode_list = (ListPreference) findPreference(Constants.HIFI_MODE_KEY);
        mode_list.setOnPreferenceChangeListener(this);

        avc_volume = (SeekBarPreference) findPreference(Constants.AVC_VOLUME_KEY);
        avc_volume.setOnPreferenceChangeListener(this);

        balance_preference = (BalancePreference) findPreference(Constants.BALANCE_KEY);

        media_volume_steps = (SeekBarPreference) findPreference(Constants.MEDIA_VOLUME_STEPS_KEY);
        media_volume_steps.setOnPreferenceChangeListener(this);
        int chosen = SystemProperties.getInt(Constants.MEDIA_VOLUME_STEPS_PROP,
                Constants.DEFAULT_MEDIA_VOLUME_STEPS);
        int position = 0;
        for (int i = 0; i < Constants.MEDIA_VOLUME_STEPS.length; i++) {
            if (Constants.MEDIA_VOLUME_STEPS[i] == chosen)
                position = i;
        }
        media_volume_steps.setValue(position);
        updateMediaVolumeSteps(chosen);

        status_category = (PreferenceCategory) findPreference(Constants.STATUS_CATEGORY_KEY);
        status_details = (StatusPreference) findPreference(Constants.STATUS_DETAILS_KEY);

        try {
            if (DacControlInterface.getOutputStatus() != null) {
                status_category.setVisible(true);
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.QuadDAC)) {
                quaddac_switch.setVisible(true);
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.SoundPreset)) {
                sound_preset_list.setVisible(true);
                sound_preset_list.setValueIndex(DacControlInterface.getSoundPreset());
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.DigitalFilter)) {
                digital_filter_list.setVisible(true);
                digital_filter_list.setValue(String.valueOf(DacControlInterface.getDigitalFilter()));
                filter_plot.setVisible(true);
                filter_designer.setVisible(DacControlInterface.getSupportedFeatures().contains(Feature.CustomFilter));
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.BalanceLeft)
                    && DacControlInterface.getSupportedFeatures().contains(Feature.BalanceRight)) {
                balance_preference.setVisible(true);
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.AVCVolume)) {
                avc_volume.setVisible(true);
                Range range = DacControlInterface.getSupportedFeatureValues(Feature.AVCVolume).range;
                avc_volume.setMin((int)range.min);
                avc_volume.setMax((int)range.max);
                avc_volume.setValue(DacControlInterface.getAVCVolume());
            }
            if (DacControlInterface.getSupportedFeatures().contains(Feature.HifiMode)) {
                mode_list.setVisible(true);
                mode_list.setValue(Integer.toString(DacControlInterface.getDACMode()));
            }
        } catch(Exception e) {
            Log.d(TAG, "addPreferencesFromResource: " + e.toString());
        }

        updateSwitch();
    }

    //Vmax: response of the selected filter (built-ins: datasheet approximations; custom: as loaded)
    private void updateFilterPlot(int index) {
        if (filter_plot == null || !filter_plot.isVisible()) return;
        final int gen = ++plotGeneration;
        plotWorker.execute(() -> {
            FilterResponse r = FilterCatalog.forIndex(index);
            handler.post(() -> {
                if (gen == plotGeneration && isAdded())
                    filter_plot.setResponse(r, FilterCatalog.isApproximation(index));
            });
        });
    }

    private void updateMediaVolumeSteps(int steps) {
        media_volume_steps.setSummary(100 % steps == 0
                ? getString(R.string.media_volume_steps_fine, steps, 100 / steps)
                : getString(R.string.media_volume_steps_default, steps));
    }

    private class HeadsetPluggedFragmentReceiver extends BroadcastReceiver {

        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getAction().equals(Intent.ACTION_HEADSET_PLUG)) {
                scheduleStatusUpdate();
            }
        }
    }

    public IDacControl getDhc() { return dac; }

}
