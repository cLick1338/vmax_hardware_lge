//Vmax OSF filter designer: presets, phase/cutoff/roll-off/headroom, live plot, apply, compare, export/import
package org.lineageos.settings.device.dac;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Log;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import androidx.preference.PreferenceManager;
import androidx.preference.SwitchPreference;

import org.lineageos.settings.device.dac.dsp.Es9218pFilter;
import org.lineageos.settings.device.dac.dsp.FilterFile;
import org.lineageos.settings.device.dac.dsp.FilterResponse;
import org.lineageos.settings.device.dac.dsp.LgFilters;
import org.lineageos.settings.device.dac.ui.FilterPlotPreference;
import org.lineageos.settings.device.dac.ui.FilterText;
import org.lineageos.settings.device.dac.ui.LabeledSeekBarPreference;
import org.lineageos.settings.device.dac.ui.TwoButtonPreference;
import org.lineageos.settings.device.dac.utils.Constants;
import org.lineageos.settings.device.dac.utils.FilterCatalog;
import org.lineageos.settings.device.dac.utils.QuadDAC;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FilterDesignerFragment extends PreferenceFragment {
    private static final String TAG = "FilterDesigner";
    static final String KEY_LAST_BUILTIN = "filter_last_builtin";
    private static final String KEY_PHASE = "filter_designer_phase", KEY_CUTOFF = "filter_designer_cutoff",
            KEY_TRANSITION = "filter_designer_transition", KEY_APODIZING = "filter_designer_apodizing",
            KEY_HEADROOM = "filter_designer_headroom";
    private static final int REQ_EXPORT = 1, REQ_IMPORT = 2;
    // slider ranges, fs units
    private static final double CUT_MIN = 0.300, CUT_STEP = 0.001, TR_MIN = 0.010, TR_STEP = 0.002;
    private static final int CUT_STEPS = 199, TR_STEPS = 145, HR_STEPS = 12;
    private static final double APOD_CUT_MAX = 0.49, STOP_MAX = 0.98;

    private static final int[] PRESET_NAMES = {
            R.string.digital_filter_lin_fast, R.string.digital_filter_lin_slow,
            R.string.digital_filter_lin_apodizing, R.string.digital_filter_brick_wall,
            R.string.digital_filter_min_fast, R.string.digital_filter_min_slow,
            R.string.digital_filter_min_apodizing, R.string.digital_filter_hybrid,
            R.string.filter_preset_intermediate, R.string.filter_preset_intermediate_apodizing,
            R.string.filter_preset_lg_stock, R.string.filter_preset_lg_slot0, R.string.filter_preset_lg_slot2};
    // phase, cutoff, stop (0.5 = apodizing): 128-tap takes on the built-ins' datasheet specs, then our picks
    private static final double[][] PRESET_PARAMS = {
            {1, .484, .55}, {1, .45, .639}, {1, .461, .5}, {1, .451, .5}, {0, .491, .547},
            {0, .435, .634}, {0, .461, .5}, {.5, .43, .504}, {.5, .47, .55}, {.5, .44, .5}};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingDesign;
    private int generation;

    private FilterPlotPreference plot;
    private Preference warnings;
    private LabeledSeekBarPreference phase, cutoff, rolloff, headroom;
    private SwitchPreference apodizing;
    private TwoButtonPreference buttons;

    private final Es9218pFilter.Params params = new Es9218pFilter.Params();
    private double transition;
    private boolean apod;
    // what the plot shows
    private int symmetry;
    private int[] stage1, stage2;
    private boolean stock, fromParams;
    private double designHeadroom;
    private FilterResponse shown;
    private boolean applied, comparing;
    private int previous = -1;
    private String previousName;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.filter_designer);
        plot = (FilterPlotPreference) findPreference("designer_plot");
        warnings = findPreference("designer_warnings");
        phase = (LabeledSeekBarPreference) findPreference("designer_phase");
        cutoff = (LabeledSeekBarPreference) findPreference("designer_cutoff");
        rolloff = (LabeledSeekBarPreference) findPreference("designer_rolloff");
        headroom = (LabeledSeekBarPreference) findPreference("designer_headroom");
        apodizing = (SwitchPreference) findPreference("designer_apodizing");
        buttons = (TwoButtonPreference) findPreference("designer_buttons");

        phase.setMax(100);
        phase.setLabels(getString(R.string.filter_phase_minimum), getString(R.string.filter_phase_linear));
        cutoff.setMax(CUT_STEPS);
        rolloff.setMax(TR_STEPS);
        rolloff.setLabels(getString(R.string.filter_rolloff_sharp), getString(R.string.filter_rolloff_gentle));
        headroom.setMax(HR_STEPS);
        LabeledSeekBarPreference.Listener l = (p, v) -> onControls();
        phase.setListener(l);
        cutoff.setListener(l);
        rolloff.setListener(l);
        headroom.setListener(l);
        apodizing.setOnPreferenceChangeListener((p, v) -> {
            apodizing.setChecked((Boolean) v);
            onControls();
            return false;
        });
        TwoButtonPreference fileButtons = (TwoButtonPreference) findPreference("designer_file_buttons");
        fileButtons.setStartButton(getString(R.string.filter_load_preset), v -> showPresets());
        fileButtons.setExtraEndButton(getString(R.string.filter_export), v -> exportFile());
        fileButtons.setEndButton(getString(R.string.filter_import), v -> importFile());
        plot.setOnRateChangeListener(r -> {
            updateTexts();
            updateWarnings();
        });

        SharedPreferences sp = prefs();
        setControls(sp.getFloat(KEY_PHASE, 1), sp.getFloat(KEY_CUTOFF, 0.47f),
                sp.getFloat(KEY_TRANSITION, 0.08f), sp.getBoolean(KEY_APODIZING, false),
                sp.getFloat(KEY_HEADROOM, 1));
        onControls();
        updateButtons();
        loadReference();
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(getContext());
    }

    // ---- controls

    private void setControls(double ph, double cut, double tr, boolean ap, double hr) {
        phase.setProgress((int) Math.round(ph * 100));
        cutoff.setProgress((int) Math.round((cut - CUT_MIN) / CUT_STEP));
        rolloff.setProgress((int) Math.round((tr - TR_MIN) / TR_STEP));
        apodizing.setChecked(ap);
        headroom.setProgress((int) Math.round(hr * 2));
    }

    private void readControls() {
        params.phase = phase.getProgress() / 100.0;
        params.cutoff = CUT_MIN + cutoff.getProgress() * CUT_STEP;
        transition = TR_MIN + rolloff.getProgress() * TR_STEP;
        apod = apodizing.isChecked();
        params.headroom = headroom.getProgress() / 2.0;
        if (apod) {
            params.cutoff = Math.min(params.cutoff, APOD_CUT_MAX);
            params.stop = 0.5;
        } else {
            params.stop = Math.min(STOP_MAX, params.cutoff + transition);
        }
    }

    private void onControls() {
        readControls();
        prefs().edit().putFloat(KEY_PHASE, (float) params.phase).putFloat(KEY_CUTOFF, (float) params.cutoff)
                .putFloat(KEY_TRANSITION, (float) transition).putBoolean(KEY_APODIZING, apod)
                .putFloat(KEY_HEADROOM, (float) params.headroom).apply();
        updateTexts();
        scheduleDesign();
    }

    private void updateTexts() {
        int rate = plot.getRate();
        int p = phase.getProgress();
        phase.setValueText(p == 0 ? getString(R.string.filter_phase_minimum) : p == 100
                ? getString(R.string.filter_phase_linear) : getString(R.string.filter_phase_intermediate, p));
        cutoff.setValueText(FilterText.khz(getContext(), params.cutoff, rate));
        rolloff.setValueText(getString(R.string.filter_fully_attenuated,
                FilterText.khz(getContext(), params.stop, rate)));
        rolloff.setEnabled(!apod);
        apodizing.setSummary(getString(R.string.filter_apodizing_summary, FilterText.nyquist(getContext(), rate)));
        headroom.setValueText(getString(R.string.filter_db,
                String.format(Locale.getDefault(), "%.1f", params.headroom)));
    }

    // ---- design and display

    private void scheduleDesign() {
        final Es9218pFilter.Params p = new Es9218pFilter.Params();
        p.phase = params.phase;
        p.cutoff = params.cutoff;
        p.stop = params.stop;
        p.headroom = params.headroom;
        final int gen = ++generation;
        if (pendingDesign != null) handler.removeCallbacks(pendingDesign);
        pendingDesign = () -> worker.execute(() -> {
            if (gen != generation) return;
            Es9218pFilter.Design d = Es9218pFilter.design(p);
            FilterResponse r = FilterCatalog.of(d.symmetry, d.stage1, d.stage2);
            handler.post(() -> {
                if (gen != generation || !isAdded()) return;
                show(d.symmetry, d.stage1, d.stage2, false, true, r);
                designHeadroom = d.headroom;
                updateWarnings();
            });
        });
        handler.postDelayed(pendingDesign, 120);
    }

    private void showCoefficients(int sym, int[] s1, int[] s2, boolean isStock) {
        final int gen = ++generation;
        if (pendingDesign != null) handler.removeCallbacks(pendingDesign);
        worker.execute(() -> {
            FilterResponse r = FilterCatalog.of(sym, s1, s2);
            handler.post(() -> {
                if (gen != generation || !isAdded()) return;
                show(sym, s1, s2, isStock, false, r);
                updateWarnings();
            });
        });
    }

    private void show(int sym, int[] s1, int[] s2, boolean isStock, boolean designed, FilterResponse r) {
        symmetry = sym;
        stage1 = s1;
        stage2 = s2;
        stock = isStock;
        fromParams = designed;
        shown = r;
        applied = false;
        plot.setResponse(r, false);
        updateButtons();
    }

    private void updateWarnings() {
        if (shown == null) return;
        List<String> w = new ArrayList<>();
        if (shown.images(plot.getRate()) > -60) w.add(getString(R.string.filter_warn_leaky));
        if (fromParams && Math.abs(shown.f3 - params.cutoff) > 0.002) w.add(getString(R.string.filter_warn_cutoff));
        if (fromParams && designHeadroom > params.headroom + 0.05)
            w.add(getString(R.string.filter_warn_headroom,
                    String.format(Locale.getDefault(), "%.1f", designHeadroom)));
        warnings.setSummary(String.join("\n", w));
        warnings.setVisible(!w.isEmpty());
    }

    // the filter playing now: reference curve and the one Compare switches to
    private void loadReference() {
        worker.execute(() -> {
            int cur = -1;
            try {
                if (!QuadDAC.dac_service_available) QuadDAC.initialize(); // opened without the panel
                cur = QuadDAC.getDigitalFilter();
            } catch (Exception e) {
                Log.d(TAG, "getDigitalFilter: " + e);
            }
            FilterResponse ref = cur < 0 ? null : FilterCatalog.forIndex(cur);
            final int c = cur;
            handler.post(() -> {
                if (!isAdded()) return;
                if (c >= 0 && c != Constants.CUSTOM_FILTER)
                    prefs().edit().putInt(KEY_LAST_BUILTIN, c).apply();
                previous = prefs().getInt(KEY_LAST_BUILTIN, -1);
                previousName = previous < 0 ? null : filterName(previous);
                if (ref != null) plot.setReference(ref, filterName(c));
                updateButtons();
            });
        });
    }

    private String filterName(int index) {
        String[] names = getResources().getStringArray(R.array.digital_filter_entries);
        String[] values = getResources().getStringArray(R.array.digital_filter_entry_values);
        for (int i = 0; i < values.length; i++)
            if (values[i].equals(String.valueOf(index))) return names[i];
        return null;
    }

    private void updateButtons() {
        buttons.setStartButton(getString(R.string.filter_apply), stage1 == null ? null : v -> apply());
        String compare = previousName == null ? null : comparing
                ? getString(R.string.filter_back_to_design) : getString(R.string.filter_compare, previousName);
        buttons.setEndButton(compare, applied ? v -> compare() : null);
    }

    // ---- actions

    private void apply() {
        QuadDAC.CustomFilter f = new QuadDAC.CustomFilter();
        f.symmetry = symmetry;
        f.stage1 = stock ? new int[0] : stage1;
        f.stage2 = stage2;
        final int gen = generation;
        worker.execute(() -> {
            boolean ok = false;
            try {
                ok = QuadDAC.setCustomFilter(f);
                if (ok) QuadDAC.setDigitalFilter(Constants.CUSTOM_FILTER);
            } catch (Exception e) {
                Log.e(TAG, "apply: " + e);
            }
            final boolean done = ok;
            handler.post(() -> {
                if (!isAdded()) return;
                applied = done && gen == generation;
                comparing = false;
                updateButtons();
                if (!done) Toast.makeText(getContext(), R.string.filter_apply_failed, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void compare() {
        final int target = comparing ? Constants.CUSTOM_FILTER : previous;
        worker.execute(() -> {
            try {
                QuadDAC.setDigitalFilter(target);
            } catch (Exception e) {
                Log.e(TAG, "compare: " + e);
                return;
            }
            handler.post(() -> {
                if (!isAdded()) return;
                comparing = target != Constants.CUSTOM_FILTER;
                updateButtons();
            });
        });
    }

    private void showPresets() {
        String[] names = new String[PRESET_NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = getString(PRESET_NAMES[i]);
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.filter_load_preset)
                .setItems(names, (d, which) -> loadPreset(which))
                .show();
    }

    private void loadPreset(int i) {
        if (i < PRESET_PARAMS.length) {
            double[] p = PRESET_PARAMS[i];
            boolean ap = p[2] == 0.5;
            setControls(p[0], p[1], ap ? TR_MIN + rolloff.getProgress() * TR_STEP : p[2] - p[1], ap,
                    headroom.getProgress() / 2.0);
            onControls();
            return;
        }
        switch (i - PRESET_PARAMS.length) {
            case 0:
                showCoefficients(LgFilters.SLOT3_SYMMETRY, LgFilters.SLOT3_STAGE1, LgFilters.SLOT3_STAGE2, true);
                break;
            case 1:
                showCoefficients(LgFilters.SLOT0_SYMMETRY, LgFilters.SLOT0_STAGE1, LgFilters.SLOT0_STAGE2, false);
                break;
            default:
                showCoefficients(LgFilters.SLOT2_SYMMETRY, LgFilters.SLOT2_STAGE1, LgFilters.SLOT2_STAGE2, false);
        }
    }

    // ---- export, import

    private void exportFile() {
        if (stage1 == null) return;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, getString(R.string.filter_export_name)), REQ_EXPORT);
    }

    private void importFile() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream"}),
                REQ_IMPORT);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) exportTo(uri);
        else if (requestCode == REQ_IMPORT) importFrom(uri);
    }

    private void exportTo(Uri uri) {
        String text = FilterFile.format(symmetry, stage1, stage2, fromParams ? params : null);
        try (OutputStream out = getContext().getContentResolver().openOutputStream(uri, "wt")) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.e(TAG, "export: " + e);
            return;
        }
        Toast.makeText(getContext(), getString(R.string.filter_exported, displayName(uri)),
                Toast.LENGTH_SHORT).show();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContext().getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    private void importFrom(Uri uri) {
        FilterFile.Contents c;
        try (InputStream in = getContext().getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0 && buf.size() < 256 * 1024; ) buf.write(b, 0, n);
            c = FilterFile.parse(buf.toString(StandardCharsets.UTF_8.name()));
        } catch (FilterFile.ParseException e) {
            importFailed(e.error);
            return;
        } catch (Exception e) {
            Log.e(TAG, "import: " + e);
            importFailed(FilterFile.Error.NOT_FILTER);
            return;
        }
        if (c.params != null) {
            boolean ap = c.params.stop == 0.5;
            setControls(c.params.phase, c.params.cutoff,
                    ap ? TR_MIN + rolloff.getProgress() * TR_STEP : c.params.stop - c.params.cutoff, ap,
                    c.params.headroom);
            readControls();
            updateTexts();
        }
        showCoefficients(c.symmetry, c.stage1, c.stage2, false);
    }

    private void importFailed(FilterFile.Error e) {
        int reason;
        switch (e) {
            case STAGE1_LONG: reason = R.string.filter_import_stage1_long; break;
            case STAGE2_COUNT: reason = R.string.filter_import_stage2_count; break;
            case RANGE: reason = R.string.filter_import_range; break;
            case ZERO: reason = R.string.filter_import_zero; break;
            default: reason = R.string.filter_import_not_filter;
        }
        Toast.makeText(getContext(), getString(R.string.filter_import_failed, getString(reason)),
                Toast.LENGTH_LONG).show();
    }
}
