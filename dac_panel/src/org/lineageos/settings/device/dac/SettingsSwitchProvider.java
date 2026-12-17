//Vmax
package org.lineageos.settings.device.dac;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import org.lineageos.settings.device.dac.utils.DualSpeakers;
import org.lineageos.settings.device.dac.utils.QuadDAC;

// Backs the switches on the Sound & vibration rows (Settings "switch_uri" tiles)
public class SettingsSwitchProvider extends ContentProvider {
    private static final String TAG = "SettingsSwitchProvider";
    public static final String AUTHORITY = "org.lineageos.settings.device.dac.switches";
    public static final String KEY_QUAD_DAC = "quad_dac";
    public static final String KEY_DUAL_SPEAKERS = "dual_speakers";

    // SettingsLib EntriesProvider / TileUtils contract
    private static final String METHOD_IS_CHECKED = "isChecked";
    private static final String METHOD_ON_CHECKED_CHANGED = "onCheckedChanged";
    private static final String EXTRA_KEYHINT = "com.android.settings.keyhint";
    private static final String EXTRA_CHECKED = "checked_state";
    private static final String EXTRA_ERROR = "set_checked_error";

    public static void notifyChanged(Context context, String key) {
        context.getContentResolver().notifyChange(checkedUri(key), null);
    }

    public static Uri checkedUri(String key) {
        return Uri.parse("content://" + AUTHORITY + "/" + METHOD_IS_CHECKED + "/" + key);
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (Binder.getCallingUid() != Process.SYSTEM_UID)
            throw new SecurityException("Settings only");
        String key = extras != null ? extras.getString(EXTRA_KEYHINT) : null;
        Bundle result = new Bundle();
        final long token = Binder.clearCallingIdentity();
        try {
            if (METHOD_IS_CHECKED.equals(method)) {
                result.putBoolean(EXTRA_CHECKED, isChecked(key));
            } else if (METHOD_ON_CHECKED_CHANGED.equals(method)) {
                if (!setChecked(key, extras.getBoolean(EXTRA_CHECKED)))
                    result.putBoolean(EXTRA_ERROR, true);
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return result;
    }

    private boolean isChecked(String key) {
        if (KEY_DUAL_SPEAKERS.equals(key))
            return DualSpeakers.isEnabled();
        if (KEY_QUAD_DAC.equals(key)) {
            try {
                QuadDAC.initialize();
                return QuadDAC.isEnabled();
            } catch (Exception e) {
                Log.w(TAG, "DAC state: " + e);
            }
        }
        return false;
    }

    private boolean setChecked(String key, boolean checked) {
        if (KEY_DUAL_SPEAKERS.equals(key)) {
            DualSpeakers.setEnabled(getContext(), checked);
            return true;
        }
        if (KEY_QUAD_DAC.equals(key)) {
            // Same rule as the panel's switch: only with wired headphones plugged in
            if (!getContext().getSystemService(AudioManager.class).isWiredHeadsetOn())
                return false;
            try {
                QuadDAC.initialize();
                if (checked)
                    QuadDAC.enable();
                else
                    QuadDAC.disable();
                return true;
            } catch (Exception e) {
                Log.w(TAG, "DAC toggle: " + e);
            }
        }
        return false;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
            String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
