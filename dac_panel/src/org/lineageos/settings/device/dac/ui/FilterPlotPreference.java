//Vmax OSF response card: frequency/impulse plot, rate caption (tap to cycle), legend, key figures
package org.lineageos.settings.device.dac.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceViewHolder;

import org.lineageos.settings.device.dac.R;
import org.lineageos.settings.device.dac.dsp.FilterResponse;

public class FilterPlotPreference extends Preference {
    private static final String KEY_RATE = "filter_plot_rate", KEY_MODE = "filter_plot_mode";

    public interface OnRateChangeListener {
        void onRateChanged(int rate);
    }

    private FilterResponse main, ref;
    private boolean approximation;
    private CharSequence refName;
    private OnRateChangeListener rateListener;

    public FilterPlotPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.filter_plot_preference);
        setSelectable(false);
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(getContext());
    }

    public int getRate() {
        int r = prefs().getInt(KEY_RATE, FilterText.RATES[0]);
        for (int v : FilterText.RATES) if (v == r) return r;
        return FilterText.RATES[0];
    }

    public void setOnRateChangeListener(OnRateChangeListener l) {
        rateListener = l;
    }

    public void setResponse(FilterResponse response, boolean approximation) {
        main = response;
        this.approximation = approximation;
        notifyChanged();
    }

    // designer: the filter playing now, drawn behind the design
    public void setReference(FilterResponse response, CharSequence name) {
        ref = response;
        refName = name;
        notifyChanged();
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        Context c = getContext();
        int rate = getRate(), mode = prefs().getInt(KEY_MODE, FilterPlotView.FREQUENCY);

        FilterPlotView plot = (FilterPlotView) holder.findViewById(R.id.plot);
        plot.setRate(rate);
        plot.setMode(mode);
        plot.setData(main, ref);

        RadioGroup modes = (RadioGroup) holder.findViewById(R.id.plot_mode);
        modes.setOnCheckedChangeListener(null);
        modes.check(mode == FilterPlotView.IMPULSE ? R.id.plot_impulse : R.id.plot_frequency);
        modes.setOnCheckedChangeListener((g, id) -> setMode(
                id == R.id.plot_impulse ? FilterPlotView.IMPULSE : FilterPlotView.FREQUENCY));
        int accent = FilterPlotView.themeColor(c, android.R.attr.colorAccent);

        TextView caption = (TextView) holder.findViewById(R.id.plot_caption);
        String r = FilterText.rate(c, rate);
        caption.setText(approximation ? c.getString(R.string.filter_plot_approximation, r) : r);
        caption.setOnClickListener(v -> cycleRate());

        View legend = holder.findViewById(R.id.plot_legend);
        legend.setVisibility(ref != null && main != null ? View.VISIBLE : View.GONE);
        ((TextView) holder.findViewById(R.id.plot_legend_main)).setTextColor(accent);
        ((TextView) holder.findViewById(R.id.plot_legend_ref)).setText(
                refName == null ? "" : c.getString(R.string.filter_legend_current, refName));

        LinearLayout figures = (LinearLayout) holder.findViewById(R.id.plot_figures);
        figures.removeAllViews();
        if (main == null) return;
        FilterResponse m = main;
        row(figures, R.string.filter_minus_3db, FilterText.khz(c, m.f3, rate));
        row(figures, R.string.filter_flat_to, FilterText.khz(c, m.flatTo, rate));
        row(figures, c.getString(R.string.filter_at_nyquist, FilterText.nyquist(c, rate)),
                FilterText.db(c, m.atNyquist));
        row(figures, R.string.filter_images, FilterText.db(c, m.images(rate)));
        row(figures, R.string.filter_pre_ringing, m.preRingLen <= 0
                ? c.getString(R.string.filter_none) : FilterText.ms(c, m.preRingLen, rate));
        row(figures, R.string.filter_delay, FilterText.ms(c, m.delay, rate));
        row(figures, R.string.filter_overshoot,
                c.getString(R.string.filter_percent, (int) Math.round(m.overshoot * 100)));
    }

    private void row(LinearLayout parent, int label, String value) {
        row(parent, getContext().getString(label), value);
    }

    private void row(LinearLayout parent, String label, String value) {
        View v = LayoutInflater.from(getContext()).inflate(R.layout.filter_figure_row, parent, false);
        ((TextView) v.findViewById(R.id.figure_label)).setText(label);
        ((TextView) v.findViewById(R.id.figure_value)).setText(value);
        parent.addView(v);
    }

    private void setMode(int mode) {
        prefs().edit().putInt(KEY_MODE, mode).apply();
        notifyChanged();
    }

    private void cycleRate() {
        int rate = getRate(), next = FilterText.RATES[0];
        for (int i = 0; i < FilterText.RATES.length; i++)
            if (FilterText.RATES[i] == rate) next = FilterText.RATES[(i + 1) % FilterText.RATES.length];
        prefs().edit().putInt(KEY_RATE, next).apply();
        notifyChanged();
        if (rateListener != null) rateListener.onRateChanged(next);
    }
}
