//Vmax response of an 8x oversampling filter: plot data and key figures (frequencies in fs units)
package org.lineageos.settings.device.dac.dsp;

public final class FilterResponse {
    public static final int OS = 8;
    private static final int NFFT = 1 << 15;

    public final double[] impulse; // at 8 fs, input-rate DC gain 1
    public final double[] db;      // magnitude relative to DC, bin k = k * binFs, 0..4 fs
    public final double binFs;
    public final double dcDb;      // level at DC
    public final double f3;        // -3 dB point
    public final double flatTo;    // first frequency more than 0.1 dB off the DC level
    public final double atNyquist;  // dB relative to DC
    public final double delay;     // main peak, input samples
    public final double preRing;   // strongest ringing before the main lobe, dB relative to the peak (-inf: none)
    public final double preRingLen; // input samples from the first ringing above -60 dB to the main lobe
    public final double overshoot; // step response overshoot, fraction of the step

    public FilterResponse(double[] h8) {
        impulse = h8;
        double[] re = new double[NFFT], im = new double[NFFT];
        System.arraycopy(h8, 0, re, 0, Math.min(h8.length, NFFT));
        Fir.fft(re, im, false);
        binFs = (double) OS / NFFT;
        db = new double[NFFT / 2 + 1];
        double dc = Math.hypot(re[0], im[0]);
        for (int k = 0; k < db.length; k++)
            db[k] = 20 * Math.log10(Math.max(Math.hypot(re[k], im[k]) / dc, 1e-12));
        dcDb = 20 * Math.log10(dc / OS);

        double f = Double.NaN;
        for (int k = 1; k < db.length; k++)
            if (db[k] < -3) { f = (k - 1 + (-3 - db[k - 1]) / (db[k] - db[k - 1])) * binFs; break; }
        f3 = f;
        int k1 = 1;
        while (k1 < db.length && Math.abs(db[k1]) <= 0.1) k1++;
        flatTo = (k1 - 1) * binFs;
        atNyquist = dbAt(0.5);

        int pk = 0;
        for (int i = 1; i < h8.length; i++) if (Math.abs(h8[i]) > Math.abs(h8[pk])) pk = i;
        delay = pk / (double) OS;
        int lobe = pk;
        while (lobe > 0 && h8[lobe - 1] * h8[pk] > 0) lobe--;
        double pre = 0;
        int first = lobe;
        double peak = Math.abs(h8[pk]);
        for (int i = 0; i < lobe; i++) {
            pre = Math.max(pre, Math.abs(h8[i]));
            if (first == lobe && Math.abs(h8[i]) > peak * 1e-3) first = i;
        }
        preRing = pre > 0 ? 20 * Math.log10(pre / peak) : Double.NEGATIVE_INFINITY;
        preRingLen = (lobe - first) / (double) OS;

        double os = 0;
        double[] acc = new double[OS];
        double fin = 0;
        for (double v : h8) fin += v;
        fin /= OS;
        for (int i = 0; i < h8.length; i++) {
            acc[i % OS] += h8[i];
            for (int p = 0; p < OS; p++) os = Math.max(os, acc[p] / fin - 1);
        }
        overshoot = os;
    }

    // strongest image of 0..20 kHz content (k fs +- 20 kHz, up to 4 fs), dB relative to DC
    public double images(double rateHz) {
        double f20 = Math.min(0.5, 20000 / rateHz), w = -999;
        for (int k = 1; k <= OS / 2; k++) w = Math.max(w, maxDb(k - f20, Math.min(k + f20, OS / 2.0)));
        return w;
    }

    public double dbAt(double f) {
        double x = f / binFs;
        int k = (int) Math.floor(x);
        if (k >= db.length - 1) return db[db.length - 1];
        return db[k] + (db[k + 1] - db[k]) * (x - k);
    }

    private double maxDb(double lo, double hi) {
        double m = -999;
        for (int k = (int) Math.ceil(lo / binFs); k <= Math.min(db.length - 1, (int) (hi / binFs)); k++)
            m = Math.max(m, db[k]);
        return m;
    }
}
