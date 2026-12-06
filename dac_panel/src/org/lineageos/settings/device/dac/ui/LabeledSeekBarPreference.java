//Vmax Slider with its value next to the title and optional labels under its ends
package org.lineageos.settings.device.dac.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import org.lineageos.settings.device.dac.R;

public class LabeledSeekBarPreference extends Preference {
    public interface Listener {
        void onProgress(LabeledSeekBarPreference pref, int progress);
    }

    private int max = 100, progress;
    private CharSequence value, startLabel, endLabel;
    private Listener listener;
    private TextView valueView;
    private SeekBar seekBar;

    public LabeledSeekBarPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.labeled_seekbar_preference);
        setSelectable(false);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setMax(int max) {
        this.max = max;
        notifyChanged();
    }

    public int getProgress() {
        return progress;
    }

    // no rebind, so a drag in progress isn't interrupted
    public void setProgress(int p) {
        progress = Math.max(0, Math.min(max, p));
        if (seekBar != null && seekBar.getProgress() != progress) seekBar.setProgress(progress);
    }

    public void setValueText(CharSequence v) {
        value = v;
        if (valueView != null) valueView.setText(v);
    }

    public void setLabels(CharSequence start, CharSequence end) {
        startLabel = start;
        endLabel = end;
        notifyChanged();
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        valueView = (TextView) holder.findViewById(R.id.seekbar_value);
        valueView.setText(value);
        seekBar = (SeekBar) holder.findViewById(R.id.seekbar);
        seekBar.setOnSeekBarChangeListener(null);
        seekBar.setMax(max);
        seekBar.setProgress(progress);
        seekBar.setEnabled(isEnabled());
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                progress = p;
                if (listener != null) listener.onProgress(LabeledSeekBarPreference.this, p);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        holder.findViewById(R.id.seekbar_labels).setVisibility(
                startLabel == null && endLabel == null ? View.GONE : View.VISIBLE);
        ((TextView) holder.findViewById(R.id.seekbar_start)).setText(startLabel);
        ((TextView) holder.findViewById(R.id.seekbar_end)).setText(endLabel);
    }
}
