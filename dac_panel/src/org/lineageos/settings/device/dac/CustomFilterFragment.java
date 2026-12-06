//Vmax
package org.lineageos.settings.device.dac;

import android.os.Bundle;
import android.util.Log;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragment;
import androidx.preference.SeekBarPreference;

import org.lineageos.settings.device.dac.utils.Constants;
import org.lineageos.settings.device.dac.utils.QuadDAC;

// Custom filter (slot 3) editor; the future designer / paste / export UI lives here too
public class CustomFilterFragment extends PreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "CustomFilterFragment";
    private static final int COEFF_MIN = -8388608; // 24-bit signed, what the chip and DacControl accept
    private static final int COEFF_MAX = 8388607;

    private ListPreference symmetry;
    private final SeekBarPreference[] coeffs = new SeekBarPreference[Constants.CUSTOM_FILTER_COEFF_KEYS.length];

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        try {
            QuadDAC.initialize();
        } catch (Exception e) {
            Log.d(TAG, "onCreatePreferences: " + e);
        }
        addPreferencesFromResource(R.xml.custom_filter);

        symmetry = findPreference(Constants.CUSTOM_FILTER_SYMMETRY_KEY);
        symmetry.setOnPreferenceChangeListener(this);
        findPreference(Constants.RESET_COEFFICIENTS_KEY).setOnPreferenceChangeListener(this);

        PreferenceCategory category = findPreference(Constants.CUSTOM_FILTER_COEFFS_KEY);
        for (int i = 0; i < coeffs.length; i++) {
            SeekBarPreference p = new SeekBarPreference(getPreferenceManager().getContext());
            p.setKey(Constants.CUSTOM_FILTER_COEFF_KEYS[i]);
            p.setPersistent(false);
            p.setMin(COEFF_MIN);
            p.setMax(COEFF_MAX);
            p.setOnPreferenceChangeListener(this);
            category.addPreference(p);
            coeffs[i] = p;
        }
        load();
    }

    private void load() {
        try {
            symmetry.setValueIndex(QuadDAC.getCustomFilterSymmetry());
            for (int i = 0; i < coeffs.length; i++)
                showCoeff(i, QuadDAC.getCustomFilterCoeff(i));
        } catch (Exception e) {
            Log.d(TAG, "load: " + e);
        }
    }

    private void showCoeff(int index, int value) {
        coeffs[index].setValue(value);
        coeffs[index].setSummary("Coefficient " + index + " : 0." + value);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        try {
            String key = preference.getKey();
            if (key.equals(Constants.CUSTOM_FILTER_SYMMETRY_KEY)) {
                QuadDAC.setCustomFilterSymmetry(symmetry.findIndexOfValue((String) newValue));
                return true;
            }
            if (key.equals(Constants.RESET_COEFFICIENTS_KEY)) {
                QuadDAC.resetCustomFilterCoeffs();
                load(); // reset restores LG stock stage 2 + sine symmetry, not zeros
                return true;
            }
            for (int i = 0; i < coeffs.length; i++) {
                if (key.equals(Constants.CUSTOM_FILTER_COEFF_KEYS[i])) {
                    int value = (Integer) newValue;
                    QuadDAC.setCustomFilterCoeff(i, value);
                    showCoeff(i, value);
                    return true;
                }
            }
        } catch (Exception e) {
            Log.d(TAG, "onPreferenceChange: " + e);
        }
        return false;
    }
}
