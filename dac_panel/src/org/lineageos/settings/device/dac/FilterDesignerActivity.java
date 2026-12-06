//Vmax
package org.lineageos.settings.device.dac;

import android.os.Bundle;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

public class FilterDesignerActivity extends CollapsingToolbarBaseActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getFragmentManager().beginTransaction().replace(R.id.content_frame,
                new FilterDesignerFragment()).commit();
    }
}
