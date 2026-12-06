//Vmax ES9218P programmable OSF: stage 1 (128 taps at 2 fs) designer, exact response of a coefficient set
package org.lineageos.settings.device.dac.dsp;

public final class Es9218pFilter {
    public static final double SCALE = 1 << 23;
    public static final int MAX = (1 << 23) - 1;
    public static final int STAGE1_TAPS = 128;
    public static final int SINE = 0, COSINE = 1;
    // LG custom slot 2 stage 2 (sine, 27 taps), shared by every design
    public static final int[] STAGE2 = {0, 0, 0, 8997, 47076, 154163, 392557, 819728, 1472724,
            2329930, 3284770, 4177061, 4814439, 5043562};

    private Es9218pFilter() {}

    public static double[] stage2Full(int[] c, int symmetry) {
        int n = symmetry == COSINE ? 28 : 27;
        double[] b = new double[n];
        for (int i = 0; i < n; i++) b[i] = c[i < 14 ? i : n - 1 - i] / SCALE;
        return b;
    }

    // 8x impulse of stage 1 (2x) followed by stage 2 (4x); input-rate DC gain 1 = 0 dB
    public static double[] composite(int[] stage1, int[] stage2, int symmetry) {
        double[] b = stage2Full(stage2, symmetry);
        double[] h = new double[stage1.length * 4 + b.length];
        for (int i = 0; i < stage1.length; i++)
            if (stage1[i] != 0)
                for (int j = 0; j < b.length; j++) h[4 * i + j] += stage1[i] / SCALE * b[j];
        return h;
    }

    public static final class Params {
        public double phase = 1;      // 0 minimum .. 1 linear
        public double cutoff = 0.47;  // -3 dB point, fs units
        public double stop = 0.55;    // stopband edge, fs units (0.5 = apodizing)
        public double headroom = 1;   // dB below full scale at DC
    }

    public static final class Design {
        public int[] stage1;
        public int[] stage2 = STAGE2.clone();
        public int symmetry = SINE;
        public double headroom; // actual, raised if the taps would overflow 24 bits
        public int taps; // non-zero stage 1 length the fit settled on
    }

    static int taps(double x) {
        return x <= 1 ? STAGE1_TAPS : Math.max(8, (int) Math.round(STAGE1_TAPS / x));
    }

    static double[] stage1(double x, Params p, java.util.function.DoubleUnaryOperator comp, boolean minimise) {
        int n = taps(x);
        double att = x <= 1 ? 10 + 130 * x : 140;
        double fc = p.stop - Fir.kaiserWidth(att, n); // stop edge minus half the width (2 fs rate)
        return java.util.Arrays.copyOf(Fir.mixedPhase(n, 2, fc, att, p.phase, comp, minimise), STAGE1_TAPS);
    }

    public static Design design(Params p) {
        double[] b = stage2Full(STAGE2, SINE);
        double b0 = 0;
        for (double v : b) b0 += v;
        final double sum2 = b0;
        // stage 1 pre-compensates stage 2's passband droop (capped at +6 dB)
        java.util.function.DoubleUnaryOperator comp =
                f -> Math.min(2, sum2 / Math.max(1e-9, Fir.mag(b, 8, f)));
        // one knob x widens the transition: Kaiser attenuation 10..140 dB on 128 taps, then fewer taps
        // (a gentle roll-off is a short filter); pick the x that puts -3 dB on cutoff with the
        // transition ending at stop
        double lo = 0, hi = 8;
        for (int i = 0; i < 22; i++) {
            double x = (lo + hi) / 2;
            if (f3(stage1(x, p, comp, false), b) > p.cutoff) lo = x; else hi = x;
        }
        double x = (lo + hi) / 2;
        double[] a = stage1(x, p, comp, true);
        double sa = 0;
        for (double v : a) sa += v;
        double g = 8 * Math.pow(10, -p.headroom / 20) / sum2 / sa;
        double peak = 0;
        for (double v : a) peak = Math.max(peak, Math.abs(v * g));
        double hr = p.headroom;
        if (peak * SCALE > MAX) {
            double k = MAX / (peak * SCALE);
            g *= k;
            hr -= 20 * Math.log10(k);
        }
        Design d = new Design();
        d.stage1 = new int[STAGE1_TAPS];
        for (int i = 0; i < STAGE1_TAPS; i++) d.stage1[i] = (int) Math.round(a[i] * g * SCALE);
        d.headroom = hr;
        d.taps = taps(x);
        return d;
    }

    // -3 dB point of stage 1 (2 fs) x stage 2 (8 fs)
    static double f3(double[] a, double[] b) {
        double d0 = Fir.mag(a, 2, 0) * Fir.mag(b, 8, 0), lim = d0 * Math.pow(10, -3 / 20.0), prev = d0;
        for (double f = 0.002; f < 1; f += 0.002) {
            double m = Fir.mag(a, 2, f) * Fir.mag(b, 8, f);
            if (m < lim) return f - 0.002 * (lim - m) / (prev - m);
            prev = m;
        }
        return 1;
    }

    // datasheet approximations of the eight R7 filters (their coefficients are in ROM): single 8x stage
    public static final class Builtin {
        final double cutoff, attenuation, phase;
        final int taps;
        public Builtin(double cutoff, double attenuation, double phase, int taps) {
            this.cutoff = cutoff; this.attenuation = attenuation; this.phase = phase; this.taps = taps;
        }
    }

    // indexed by R7 FILTER_SHAPE (kernel filter number - 4)
    public static final Builtin[] BUILTINS = {
            new Builtin(0.484, 120, 1, 561),   // linear fast
            new Builtin(0.450, 82, 1, 141),    // linear slow
            new Builtin(0.491, 100, 0, 561),   // minimum fast
            new Builtin(0.435, 97, 0, 185),    // minimum slow
            new Builtin(0.461, 80, 1, 641),    // apodizing 1
            new Builtin(0.461, 81, 0, 641),    // apodizing 2
            new Builtin(0.430, 100, 0.5, 513), // hybrid
            new Builtin(0.451, 100, 1, 641),   // brick wall
    };

    public static double[] builtinImpulse(int shape) {
        Builtin s = BUILTINS[shape];
        double lo = 0.2, hi = 0.8;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) / 2;
            double[] h = Fir.mixedPhase(s.taps, 8, mid, s.attenuation, s.phase, null, false);
            double d0 = Fir.mag(h, 8, 0), lim = d0 * Math.pow(10, -3 / 20.0);
            if (Fir.mag(h, 8, s.cutoff) > lim) hi = mid; else lo = mid;
        }
        double[] h = Fir.mixedPhase(s.taps, 8, (lo + hi) / 2, s.attenuation, s.phase, null, true);
        double sum = 0;
        for (double v : h) sum += v;
        for (int i = 0; i < h.length; i++) h[i] *= 8 / sum;
        return h;
    }
}
