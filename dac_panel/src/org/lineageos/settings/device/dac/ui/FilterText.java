//Vmax Number formatting for the OSF plot and designer (real minus sign, kHz at a sample rate)
package org.lineageos.settings.device.dac.ui;

import android.content.Context;

import org.lineageos.settings.device.dac.R;

import java.util.Locale;

public final class FilterText {
    public static final int[] RATES = {44100, 48000, 88200, 96000, 176400, 192000};

    private FilterText() {}

    static String num(String fmt, double v) {
        return String.format(Locale.getDefault(), fmt, v).replace('-', '−');
    }

    // 44100 -> "44.1", 48000 -> "48"
    static String khzNumber(double hz) {
        double k = hz / 1000;
        if (Math.abs(k - Math.round(k)) < 1e-6) return num("%.0f", k);
        return num(Math.abs(k * 10 - Math.round(k * 10)) < 1e-6 ? "%.1f" : "%.2f", k);
    }

    public static String rate(Context c, int rate) {
        return c.getString(R.string.filter_khz, khzNumber(rate));
    }

    public static String nyquist(Context c, int rate) {
        return c.getString(R.string.filter_khz, khzNumber(rate / 2.0));
    }

    // f in fs units
    public static String khz(Context c, double f, int rate) {
        return c.getString(R.string.filter_khz, num("%.1f", f * rate / 1000));
    }

    public static String db(Context c, double db) {
        return c.getString(R.string.filter_db, num("%.0f", db));
    }

    public static String dbTenth(Context c, double db) {
        return num("%.1f", db);
    }

    // input samples -> ms
    public static String ms(Context c, double samples, int rate) {
        return c.getString(R.string.filter_ms, num("%.2f", samples * 1000 / rate));
    }
}
