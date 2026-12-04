//Vmax
package org.lineageos.settings.device.dac;

import android.os.Bundle;
import android.widget.CompoundButton;

import androidx.preference.PreferenceFragment;

import com.android.settingslib.widget.MainSwitchPreference;
import com.android.settingslib.widget.TopIntroPreference;

import org.lineageos.settings.device.dac.ui.DecibelSeekBarPreference;
import org.lineageos.settings.device.dac.ui.TwoButtonPreference;
import org.lineageos.settings.device.dac.utils.DualSpeakers;
import org.lineageos.settings.device.dac.utils.TestSound;

public class DualSpeakersFragment extends PreferenceFragment
        implements CompoundButton.OnCheckedChangeListener {
    private MainSwitchPreference mainSwitch;
    private TopIntroPreference intro;
    private DecibelSeekBarPreference offset;
    private TwoButtonPreference buttons;
    private final TestSound testSound = new TestSound();

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.dual_speakers);
        mainSwitch = findPreference("dual_speakers_switch");
        intro = findPreference("dual_speakers_intro");
        offset = findPreference("dual_speakers_offset");
        buttons = findPreference("dual_speakers_buttons");

        mainSwitch.addOnSwitchChangeListener(this);
        offset.setHalfSteps(true); // value is in 0.5 dB units
        offset.setMin(Math.round(DualSpeakers.MIN_OFFSET * 2));
        offset.setMax(Math.round(DualSpeakers.MAX_OFFSET * 2));
        offset.setOnPreferenceChangeListener((pref, value) -> {
            DualSpeakers.setOffset(getContext(), (Integer) value / 2f);
            updateIntro();
            return true;
        });
        buttons.setStartButton(getString(R.string.dual_speakers_reset), v -> {
            DualSpeakers.setOffset(getContext(), DualSpeakers.DEFAULT_OFFSET);
            refresh();
        });
        buttons.setEndButton(getString(R.string.dual_speakers_test_sound), v -> testSound.play());
    }

    @Override
    public void onPause() {
        super.onPause();
        testSound.stop();
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onCheckedChanged(CompoundButton button, boolean checked) {
        if (checked == DualSpeakers.isEnabled())
            return;
        DualSpeakers.setEnabled(getContext(), checked);
        SettingsSwitchProvider.notifyChanged(getContext(), SettingsSwitchProvider.KEY_DUAL_SPEAKERS);
        refresh();
    }

    private void refresh() {
        boolean on = DualSpeakers.isEnabled();
        mainSwitch.setChecked(on);
        offset.setValue(Math.round(DualSpeakers.getOffset() * 2));
        offset.setEnabled(on);
        buttons.setEnabled(on);
        updateIntro();
    }

    private void updateIntro() {
        intro.setTitle(getString(R.string.dual_speakers_intro,
                DualSpeakers.lastStereoStep(getContext())));
    }
}
