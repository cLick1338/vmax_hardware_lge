//Vmax
package org.lineageos.settings.device.dac.utils;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.SystemProperties;

import java.util.Locale;

// Dual speakers state: persisted in properties AudioPolicy reads at start, pushed live via parameters
public final class DualSpeakers {
    public static final String PROP_ENABLED = "persist.sys.vmax.dual_spk";
    public static final String PROP_OFFSET = "persist.sys.vmax.dual_spk_offset";
    public static final float BALANCE_DB = 35.5f; //earpiece sensitivity gap, as in AudioPolicy
    public static final float DEFAULT_OFFSET = -BALANCE_DB;
    public static final float MIN_OFFSET = -48f;
    public static final float MAX_OFFSET = -20f;

    private DualSpeakers() {}

    public static boolean isEnabled() {
        return SystemProperties.getBoolean(PROP_ENABLED, false);
    }

    public static float getOffset() {
        try {
            float v = Float.parseFloat(SystemProperties.get(PROP_OFFSET, ""));
            return Math.max(MIN_OFFSET, Math.min(MAX_OFFSET, v));
        } catch (NumberFormatException e) {
            return DEFAULT_OFFSET;
        }
    }

    public static void setEnabled(Context context, boolean enabled) {
        SystemProperties.set(PROP_ENABLED, enabled ? "true" : "false");
        push(context);
    }

    public static void setOffset(Context context, float offset) {
        SystemProperties.set(PROP_OFFSET, String.format(Locale.US, "%.1f", offset));
        push(context);
    }

    private static void push(Context context) {
        context.getSystemService(AudioManager.class).setParameters(String.format(Locale.US,
                "vmax_dual_spk=%d;vmax_dual_spk_offset=%.1f", isEnabled() ? 1 : 0, getOffset()));
    }

    // Highest media volume step at which the earpiece can still match the bottom speaker (stereo range)
    public static int lastStereoStep(Context context) {
        AudioManager am = context.getSystemService(AudioManager.class);
        int step = 0;
        for (int i = am.getStreamMinVolume(AudioManager.STREAM_MUSIC);
                i <= am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); i++) {
            if (am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, i,
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) <= -BALANCE_DB)
                step = i;
        }
        return step;
    }
}
