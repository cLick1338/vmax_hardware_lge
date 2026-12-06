//Vmax
package org.lineageos.settings.device.dac.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import org.lineageos.settings.device.dac.R;

// One row with a button at the start and one (or two) at the end
public class TwoButtonPreference extends Preference {
    private CharSequence startText, endText, extraText;
    private View.OnClickListener startListener, endListener, extraListener;

    public TwoButtonPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.two_button_preference);
        setSelectable(false);
    }

    public void setStartButton(CharSequence text, View.OnClickListener listener) {
        startText = text;
        startListener = listener;
        notifyChanged();
    }

    public void setEndButton(CharSequence text, View.OnClickListener listener) {
        endText = text;
        endListener = listener;
        notifyChanged();
    }

    // shown before the end button; gone without text
    public void setExtraEndButton(CharSequence text, View.OnClickListener listener) {
        extraText = text;
        extraListener = listener;
        notifyChanged();
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        bind((Button) holder.findViewById(R.id.button_start), startText, startListener);
        bind((Button) holder.findViewById(R.id.button_end), endText, endListener);
        Button extra = (Button) holder.findViewById(R.id.button_end_extra);
        bind(extra, extraText, extraListener);
        if (extraText == null) extra.setVisibility(View.GONE);
    }

    private void bind(Button button, CharSequence text, View.OnClickListener listener) {
        button.setText(text);
        button.setOnClickListener(listener);
        button.setEnabled(isEnabled() && listener != null);
        button.setVisibility(text == null ? View.INVISIBLE : View.VISIBLE);
    }
}
