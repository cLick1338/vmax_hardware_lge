package org.lineageos.settings.device.dac.utils;

import android.content.Context;
import android.media.AudioSystem;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemProperties;

import org.lineageos.settings.device.dac.dsp.LgFilters;

import java.util.ArrayList;
import java.util.Arrays;

import vendor.lge.hardware.audio.dac.control.V2_0.Feature;
import vendor.lge.hardware.audio.dac.control.V2_0.FeatureStates;
import vendor.lge.hardware.audio.dac.control.V2_0.IDacControl;
import vendor.lge.hardware.audio.dac.control.V2_1.OutputStatus;

public class QuadDAC {

    private static final String TAG = "QuadDAC";

    public QuadDAC() {}

    private static IDacControl dac;

    private static vendor.lge.hardware.audio.dac.control.V2_1.IDacControl dac21;

    private static ArrayList<Integer> dac_features;

    public static boolean dac_service_available = false;

    public static void initialize() throws RemoteException {
        dac = IDacControl.getService(true);
        dac21 = vendor.lge.hardware.audio.dac.control.V2_1.IDacControl.castFrom(dac);
        dac_features = dac.getSupportedFeatures();
        dac_service_available = true;
    }

    public static void enable() throws RemoteException
    {
        try {
            dac.setHifiDacState(true);
            notifyAudioService();

            int mode = getDACMode();
            int left_balance = getLeftBalance();
            int right_balance = getRightBalance();
            int avc_vol = getAVCVolume();
            int digital_filter = getDigitalFilter();
            setDACMode(mode);
            setLeftBalance(left_balance);
            setRightBalance(right_balance);
            setAVCVolume(avc_vol);
            setDigitalFilter(digital_filter);

            // Sound presets are disabled on the open-source audio HAL.
            if(dac_features.contains(Feature.SoundPreset)) {
                int sound_preset = getSoundPreset();
                setSoundPreset(sound_preset);
            }

            // Kernel-side implementation needed for custom filters
            if(dac_features.contains(Feature.CustomFilter)) {
                int custom_filter_shape = getCustomFilterShape();
                int custom_filter_symmetry = getCustomFilterSymmetry();
                int[] custom_filter_coefficients = new int[14];
                int i;
                for(i = 0; i < 14; i++) {
                    custom_filter_coefficients[i] = getCustomFilterCoeff(i);
                }
                setCustomFilterShape(custom_filter_shape);
                setCustomFilterSymmetry(custom_filter_symmetry);
                for(i = 0; i < 14; i++) {
                    setCustomFilterCoeff(i, custom_filter_coefficients[i]);
                }
            }
        } catch(Exception e) {}
    }

    public static void disable() throws RemoteException
    {
        dac.setHifiDacState(false);
        notifyAudioService();
    }

    // AudioService switches the music volume grid when it sees the property change
    private static void notifyAudioService() {
        IBinder audio = ServiceManager.getService(Context.AUDIO_SERVICE);
        if (audio == null) return;
        Parcel data = Parcel.obtain();
        try {
            audio.transact(IBinder.SYSPROPS_TRANSACTION, data, null, 0);
        } catch (RemoteException e) {
        } finally {
            data.recycle();
        }
    }

    public static ArrayList<Integer> getSupportedFeatures() {
        return dac_features;
    }

    public static FeatureStates getSupportedFeatureValues(int feature) throws RemoteException
    {
        return dac.getSupportedFeatureValues(feature);
    }

    public static void setDACMode(int mode) throws RemoteException
    {
        dac.setFeatureValue(Feature.HifiMode, mode);
    }

    public static int getDACMode() throws RemoteException
    {
        return dac.getFeatureValue(Feature.HifiMode);
    }

    public static void setAVCVolume(int avc_volume) throws RemoteException
    {
        dac.setFeatureValue(Feature.AVCVolume, avc_volume);
    }

    public static int getAVCVolume() throws RemoteException
    {
        return dac.getFeatureValue(Feature.AVCVolume);
    }

    public static void setDigitalFilter(int filter) throws RemoteException
    {
        dac.setFeatureValue(Feature.DigitalFilter, filter);
        if(dac_features.contains(Feature.CustomFilter) && filter == 3) {/* Custom filter */
            /*
            * If it's a custom filter, we need to apply its settings. Any of the functions
            * below should suffice since it'll load all settings from memory by parsing its
            * data.
            */
            setCustomFilterShape(getCustomFilterShape());
        }
    }

    public static int getDigitalFilter() throws RemoteException
    {
        return dac.getFeatureValue(Feature.DigitalFilter);
    }

    public static void setSoundPreset(int preset) throws RemoteException
    {
        if(dac_features.contains(Feature.SoundPreset))
            dac.setFeatureValue(Feature.SoundPreset, preset);
    }

    public static int getSoundPreset() throws RemoteException
    {
        if(!dac_features.contains(Feature.SoundPreset))
            return 0;
        return dac.getFeatureValue(Feature.SoundPreset);
    }

    public static void setLeftBalance(int balance) throws RemoteException
    {
        dac.setFeatureValue(Feature.BalanceLeft, balance);
    }

    public static int getLeftBalance() throws RemoteException
    {
        return dac.getFeatureValue(Feature.BalanceLeft);
    }

    public static void setRightBalance(int balance) throws RemoteException
    {
        dac.setFeatureValue(Feature.BalanceRight, balance);
    }

    public static int getRightBalance() throws RemoteException
    {
        return dac.getFeatureValue(Feature.BalanceRight);
    }

    public static boolean isEnabled() throws RemoteException
    {
        return dac.getHifiDacState();
    }

    public static boolean setCustomFilterShape(int shape) throws RemoteException
    {
        return dac.setCustomFilterShape(shape);
    }

    public static int getCustomFilterShape() throws RemoteException
    {
        return dac.getCustomFilterShape();
    }

    public static boolean setCustomFilterSymmetry(int symmetry) throws RemoteException
    {
        return dac.setCustomFilterSymmetry(symmetry);
    }

    public static int getCustomFilterSymmetry() throws RemoteException
    {
        return dac.getCustomFilterSymmetry();
    }

    public static boolean setCustomFilterCoeff(int coeffIndex, int coeff_val) throws RemoteException
    {
        return dac.setCustomFilterCoeff(coeffIndex, coeff_val);
    }

    public static int getCustomFilterCoeff(int coeffIndex) throws RemoteException
    {
        return dac.getCustomFilterCoeff(coeffIndex);
    }

    public static void resetCustomFilterCoeffs() throws RemoteException
    {
        dac.resetCustomFilterCoeffs();
    }

    /* Null when the service or kernel predates the status call */
    public static OutputStatus getOutputStatus() throws RemoteException
    {
        if (dac21 == null)
            return null;
        OutputStatus[] result = new OutputStatus[1];
        dac21.getOutputStatus((ok, status) -> {
            if (ok)
                result[0] = status;
        });
        return result[0];
    }

    /* Whole custom filter (slot 3): 24-bit coefficients, stage 1 at 2x (empty = built-in), 14 stage 2 at 4x */
    public static class CustomFilter {
        public int symmetry;
        public int[] stage1;
        public int[] stage2;
    }

    public static boolean setCustomFilter(CustomFilter filter) throws RemoteException
    {
        return dac21 != null && dac21.setCustomFilter(filter.symmetry,
                toList(filter.stage1), toList(filter.stage2));
    }

    /* As loaded in the driver (stage 1 always 128 taps); null if unavailable */
    public static CustomFilter getCustomFilter() throws RemoteException
    {
        if (dac21 == null)
            return legacyCustomFilter();
        CustomFilter[] result = new CustomFilter[1];
        try {
            dac21.getCustomFilter((ok, symmetry, stage1, stage2) -> {
                if (!ok)
                    return;
                CustomFilter f = new CustomFilter();
                f.symmetry = symmetry;
                f.stage1 = stage1.stream().mapToInt(Integer::intValue).toArray();
                f.stage2 = stage2.stream().mapToInt(Integer::intValue).toArray();
                result[0] = f;
            });
        } catch (RemoteException e) {
            return legacyCustomFilter(); // HAL 2.1 from before getCustomFilter
        }
        return result[0];
    }

    // HAL 2.0 / old kernel: LG's stock stage 1 with the panel's symmetry and stage 2
    private static CustomFilter legacyCustomFilter() throws RemoteException
    {
        if (dac == null || !getSupportedFeatures().contains(Feature.CustomFilter))
            return null;
        CustomFilter f = new CustomFilter();
        f.symmetry = getCustomFilterSymmetry();
        f.stage1 = Arrays.copyOf(LgFilters.SLOT3_STAGE1, 128);
        f.stage2 = new int[14];
        for (int i = 0; i < 14; i++)
            f.stage2[i] = getCustomFilterCoeff(i);
        return f;
    }

    private static ArrayList<Integer> toList(int[] values)
    {
        ArrayList<Integer> list = new ArrayList<>(values.length);
        for (int v : values)
            list.add(v);
        return list;
    }
}
