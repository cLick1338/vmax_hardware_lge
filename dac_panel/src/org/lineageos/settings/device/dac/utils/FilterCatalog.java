//Vmax Plot data per OSF list entry: datasheet approximations of the built-ins (cached), exact programmable sets
package org.lineageos.settings.device.dac.utils;

import android.util.Log;

import org.lineageos.settings.device.dac.dsp.Es9218pFilter;
import org.lineageos.settings.device.dac.dsp.FilterResponse;

public final class FilterCatalog {
    // R7 FILTER_SHAPE per DacControl filter index; -1 = Customizable Filter (programmable)
    private static final int[] SHAPE = {5, 0, 1, -1, 4, 2, 3, 6, 7};
    private static final FilterResponse[] cache = new FilterResponse[8];

    private FilterCatalog() {}

    public static boolean isApproximation(int index) {
        return index >= 0 && index < SHAPE.length && SHAPE[index] >= 0;
    }

    public static synchronized FilterResponse builtin(int index) {
        int shape = SHAPE[index];
        if (cache[shape] == null) cache[shape] = new FilterResponse(Es9218pFilter.builtinImpulse(shape));
        return cache[shape];
    }

    public static FilterResponse of(int symmetry, int[] stage1, int[] stage2) {
        return new FilterResponse(Es9218pFilter.composite(stage1, stage2, symmetry));
    }

    // what a DacControl filter index plays; null if unknown. Blocking (HAL call, maths): not on the main thread
    public static FilterResponse forIndex(int index) {
        if (isApproximation(index)) return builtin(index);
        if (index != Constants.CUSTOM_FILTER) return null;
        try {
            QuadDAC.CustomFilter f = QuadDAC.getCustomFilter();
            return f == null ? null : of(f.symmetry, f.stage1, f.stage2);
        } catch (Exception e) {
            Log.w("FilterCatalog", "custom filter", e);
            return null;
        }
    }
}
