//Vmax
package org.lineageos.settings.device.dac.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import org.lineageos.settings.device.dac.R;

// One row with a button at the start and one at the end
public class TwoButtonPreference extends Preference {
    private CharSequence startText, endText;
    private View.OnClickListener startListener, endListener;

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

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        bind((Button) holder.findViewById(R.id.button_start), startText, startListener);
        bind((Button) holder.findViewById(R.id.button_end), endText, endListener);
    }

    private void bind(Button button, CharSequence text, View.OnClickListener listener) {
        button.setText(text);
        button.setOnClickListener(listener);
        button.setEnabled(isEnabled());
    }
}
