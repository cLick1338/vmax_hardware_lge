//Vmax FIR maths for the OSF filter designer: FFT, Kaiser window, lowpass design, phase blending
package org.lineageos.settings.device.dac.dsp;

import java.util.function.DoubleUnaryOperator;

public final class Fir {
    private Fir() {}

    // in-place radix-2 complex FFT, inverse scales by 1/n
    public static void fft(double[] re, double[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len >> 1;
            double ang = 2 * Math.PI / len * (inverse ? 1 : -1);
            for (int k = 0; k < half; k++) {
                double cr = Math.cos(ang * k), ci = Math.sin(ang * k);
                for (int a = k; a < n; a += len) {
                    int b = a + half;
                    double xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                }
            }
        }
        if (inverse) for (int i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
    }

    static double i0(double x) {
        double s = 1, t = 1, q = x * x / 4;
        for (int k = 1; k < 500 && t > 1e-17 * s; k++) { t *= q / ((double) k * k); s += t; }
        return s;
    }

    public static double kaiserBeta(double att) {
        if (att > 50) return 0.1102 * (att - 8.7);
        if (att > 21) return 0.5842 * Math.pow(att - 21, 0.4) + 0.07886 * (att - 21);
        return 0;
    }

    // Kaiser estimate of the transition width (in units of the filter's own rate) for n taps
    public static double kaiserWidth(double att, int n) {
        return (att - 7.95) / (14.36 * (n - 1));
    }

    public static double[] kaiser(int n, double beta) {
        double[] w = new double[n];
        double d = i0(beta);
        for (int i = 0; i < n; i++) {
            double r = n == 1 ? 0 : 2.0 * i / (n - 1) - 1;
            w[i] = i0(beta * Math.sqrt(Math.max(0, 1 - r * r))) / d;
        }
        return w;
    }

    // n-tap linear-phase lowpass at rate x fs, -6 dB at fc (fs units); comp(f) shapes the passband; DC gain 1
    public static double[] lowpass(int n, int rate, double fc, double beta, DoubleUnaryOperator comp) {
        double c = (n - 1) / 2.0, wc = 2 * Math.PI * fc / rate;
        double[] w = kaiser(n, beta), h = new double[n];
        if (comp == null) {
            for (int t = 0; t < n; t++) {
                double x = t - c;
                h[t] = x == 0 ? wc / Math.PI : Math.sin(wc * x) / (Math.PI * x);
            }
        } else {
            int K = 1024; // Simpson panels over 0..fc
            double[] d = new double[K + 1];
            for (int k = 0; k <= K; k++) d[k] = comp.applyAsDouble(fc * k / K);
            for (int t = 0; t < n; t++) {
                double x = t - c, s = 0;
                for (int k = 0; k <= K; k++) {
                    double wt = (k == 0 || k == K) ? 1 : ((k & 1) == 1 ? 4 : 2);
                    s += wt * d[k] * Math.cos(wc * k / K * x);
                }
                h[t] = s * (wc / K) / 3 / Math.PI;
            }
        }
        double sum = 0;
        for (int t = 0; t < n; t++) { h[t] *= w[t]; sum += h[t]; }
        for (int t = 0; t < n; t++) h[t] /= sum;
        return h;
    }

        // same magnitude, minimum phase (cepstral method)
    public static double[] minPhase(double[] lin) {
        int n = lin.length;
        int m = Math.max(8192, Math.min(1 << 16, Integer.highestOneBit(n) * 128));
        double[] re = new double[m], im = new double[m];
        System.arraycopy(lin, 0, re, 0, n);
        fft(re, im, false);
        double max = 0;
        for (int k = 0; k < m; k++) { re[k] = Math.hypot(re[k], im[k]); max = Math.max(max, re[k]); }
        for (int k = 0; k < m; k++) { re[k] = Math.log(Math.max(re[k], max * 1e-9)); im[k] = 0; }
        fft(re, im, true); // real cepstrum
        for (int k = 1; k < m / 2; k++) re[k] *= 2;
        for (int k = m / 2 + 1; k < m; k++) re[k] = 0;
        for (int k = 0; k < m; k++) im[k] = 0;
        fft(re, im, false); // re = log|H|, im = minimum phase
        for (int k = 0; k < m; k++) {
            double a = Math.exp(re[k]);
            re[k] = a * Math.cos(im[k]); im[k] = a * Math.sin(im[k]);
        }
        fft(re, im, true);
        double[] h = new double[n];
        System.arraycopy(re, 0, h, 0, n);
        return h;
    }

    public static double[] convolve(double[] a, double[] b) {
        double[] y = new double[a.length + b.length - 1];
        for (int i = 0; i < a.length; i++)
            for (int j = 0; j < b.length; j++) y[i + j] += a[i] * b[j];
        return y;
    }

    // n-tap lowpass, phase from minimum (p = 0) to linear (p = 1): a linear-phase part of about p * n taps
    // cascaded with a minimum-phase part, both with the transition width a single n-tap Kaiser design
    // would have for att; the longer part also corrects the shorter part's passband.
    // minimise = false returns the all-linear equivalent (same magnitude), for cheap fitting.
    public static double[] mixedPhase(int n, int rate, double fc, double att, double p,
            DoubleUnaryOperator comp, boolean minimise) {
        int nl = (int) Math.round(Math.max(0, Math.min(1, p)) * (n - 1)) + 1, nm = n + 1 - nl;
        double w = kaiserWidth(att, n);
        int ns = Math.min(nl, nm), nlong = n + 1 - ns;
        double[] s = new double[]{1};
        if (ns > 1) { // at least 50 dB so its ripple stays small; passband edge aligned with the long part's
            double as = Math.max(50, 7.95 + 14.36 * w * (ns - 1)), ws = kaiserWidth(as, ns);
            s = lowpass(ns, rate, Math.min(rate / 2.0 * 0.98, fc + (ws - w) * rate / 2), kaiserBeta(as), null);
        }
        final double[] sh = s;
        final double fp = fc - w * rate / 2; // passband edge: hold the correction beyond it
        DoubleUnaryOperator c = ns > 1
                ? f -> (comp == null ? 1 : comp.applyAsDouble(f)) / Math.max(0.25, mag(sh, rate, Math.min(f, fp)))
                : comp;
        double[] l = lowpass(nlong, rate, fc, kaiserBeta(7.95 + 14.36 * w * (nlong - 1)), c);
        if (!minimise || nl == n) return ns > 1 ? convolve(l, s) : l;
        if (nl >= nm) return ns > 1 ? convolve(l, minPhase(s)) : l; // linear part is the long one
        return ns > 1 ? convolve(minPhase(l), s) : minPhase(l);
    }

    // |H(f)| of taps running at rate x fs, f in fs units
    public static double mag(double[] h, int rate, double f) {
        double re = 0, im = 0, w = 2 * Math.PI * f / rate;
        for (int k = 0; k < h.length; k++) { re += h[k] * Math.cos(w * k); im -= h[k] * Math.sin(w * k); }
        return Math.hypot(re, im);
    }
}
