//Vmax Frequency or impulse response of an OSF filter, with an optional reference curve behind it
package org.lineageos.settings.device.dac.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import org.lineageos.settings.device.dac.R;
import org.lineageos.settings.device.dac.dsp.FilterResponse;

public class FilterPlotView extends View {
    public static final int FREQUENCY = 0, IMPULSE = 1;
    private static final double X_MAX = 1.5;  // fs
    private static final double DB_MIN = -150;

    private FilterResponse main, ref;
    private int mode = FREQUENCY, rate = 44100;
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mainPaint = new Paint(Paint.ANTI_ALIAS_FLAG), refPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    public FilterPlotView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        int accent = themeColor(android.R.attr.colorAccent);
        int secondary = themeColor(android.R.attr.textColorSecondary);
        grid.setColor(secondary);
        grid.setAlpha(50);
        grid.setStrokeWidth(dp);
        marker.set(grid);
        marker.setAlpha(110);
        marker.setStyle(Paint.Style.STROKE);
        marker.setPathEffect(new DashPathEffect(new float[]{4 * dp, 3 * dp}, 0));
        text.setColor(secondary);
        text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11,
                getResources().getDisplayMetrics()));
        mainPaint.setColor(accent);
        mainPaint.setStyle(Paint.Style.STROKE);
        mainPaint.setStrokeWidth(2 * dp);
        mainPaint.setStrokeJoin(Paint.Join.ROUND);
        refPaint.set(mainPaint);
        refPaint.setColor(secondary);
        refPaint.setAlpha(140);
        refPaint.setStrokeWidth(1.5f * dp);
        setLayerType(LAYER_TYPE_HARDWARE, null); // curves rasterised once, scrolling just moves the layer
    }

    public static int themeColor(Context c, int attr) {
        TypedArray a = c.obtainStyledAttributes(new int[]{attr});
        int color = a.getColor(0, 0xff808080);
        a.recycle();
        return color;
    }

    private int themeColor(int attr) {
        return themeColor(getContext(), attr);
    }

    // rebinds pass the same values: skip the redraw so the layer is kept
    public void setData(FilterResponse main, FilterResponse ref) {
        if (this.main == main && this.ref == ref) return;
        this.main = main;
        this.ref = ref;
        invalidate();
    }

    public void setMode(int mode) {
        if (this.mode == mode) return;
        this.mode = mode;
        invalidate();
    }

    public void setRate(int rate) {
        if (this.rate == rate) return;
        this.rate = rate;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (main == null && ref == null) return;
        float th = text.getTextSize();
        float l = text.measureText("−150") + 6 * dp, t = th, r = getWidth() - 4 * dp,
                b = getHeight() - th - 6 * dp;
        if (mode == FREQUENCY) drawFrequency(c, l, t, r, b, th);
        else drawImpulse(c, l, t, r, b, th);
    }

    private static double niceStep(double span, int ticks) {
        double raw = span / ticks, p = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double m : new double[]{1, 2, 2.5, 5, 10}) if (m * p >= raw) return m * p;
        return 10 * p;
    }

    private static int decimals(double step) {
        int d = 0;
        while (d < 4 && Math.abs(step * Math.pow(10, d) - Math.round(step * Math.pow(10, d))) > 1e-6) d++;
        return d;
    }

    private void xLabels(Canvas c, float l, float r, float b, float th, double max, String unit) {
        double step = niceStep(max, 6);
        text.setTextAlign(Paint.Align.CENTER);
        for (double v = 0; v <= max + 1e-9; v += step) {
            float x = (float) (l + (r - l) * v / max);
            c.drawLine(x, 0, x, b, grid);
            String s = FilterText.num("%." + decimals(step) + "f", v);
            if (x + text.measureText(s) / 2 < r - text.measureText(unit) - 4 * dp)
                c.drawText(s, x, b + th + 3 * dp, text);
        }
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(unit, r, b + th + 3 * dp, text);
    }

    private void drawFrequency(Canvas c, float l, float t, float r, float b, float th) {
        double kmax = X_MAX * rate / 1000;
        xLabels(c, l, r, b, th, kmax, getContext().getString(R.string.filter_unit_khz));
        text.setTextAlign(Paint.Align.RIGHT);
        for (int d = 0; d >= DB_MIN; d -= 30) {
            float y = (float) (t + (b - t) * d / DB_MIN);
            c.drawLine(l, y, r, y, grid);
            c.drawText(d == 0 ? getContext().getString(R.string.filter_unit_db) : FilterText.num("%.0f", d),
                    l - 4 * dp, y + th / 3, text);
        }
        for (double f : new double[]{20000.0 / rate, 0.5}) {
            float x = (float) (l + (r - l) * f / X_MAX);
            path.reset();
            path.moveTo(x, t);
            path.lineTo(x, b);
            c.drawPath(path, marker);
        }
        c.save();
        c.clipRect(l, 0, r, b);
        if (ref != null) drawMagnitude(c, ref, refPaint, l, t, r, b);
        if (main != null) drawMagnitude(c, main, mainPaint, l, t, r, b);
        c.restore();
    }

    // upper envelope per pixel column, so stopband lobes aren't aliased away
    private void drawMagnitude(Canvas c, FilterResponse fr, Paint p, float l, float t, float r, float b) {
        path.reset();
        int cols = Math.max(2, (int) (r - l));
        for (int i = 0; i < cols; i++) {
            double f0 = X_MAX * i / cols, f1 = X_MAX * (i + 1) / cols, m = -999;
            int k0 = (int) (f0 / fr.binFs), k1 = Math.max(k0, (int) (f1 / fr.binFs));
            for (int k = k0; k <= k1 && k < fr.db.length; k++) m = Math.max(m, fr.db[k]);
            float y = (float) (t + (b - t) * Math.min(1.02, Math.max(-0.02, m / DB_MIN)));
            if (i == 0) path.moveTo(l + i, y);
            else path.lineTo(l + i, y);
        }
        c.drawPath(path, p);
    }

    private static int[] extent(FilterResponse fr) {
        double[] h = fr.impulse;
        double pk = 0;
        for (double v : h) pk = Math.max(pk, Math.abs(v));
        int a = 0, z = h.length - 1;
        while (a < z && Math.abs(h[a]) < pk * 1e-3) a++;
        while (z > a && Math.abs(h[z]) < pk * 1e-3) z--;
        return new int[]{a, z};
    }

    private void drawImpulse(Canvas c, float l, float t, float r, float b, float th) {
        int end = 0;
        double amp = 0;
        for (FilterResponse fr : new FilterResponse[]{ref, main}) {
            if (fr == null) continue;
            end = Math.max(end, extent(fr)[1] + FilterResponse.OS);
            for (double v : fr.impulse) amp = Math.max(amp, Math.abs(v));
        }
        double msMax = end * 1000.0 / (FilterResponse.OS * rate);
        xLabels(c, l, r, b, th, msMax, getContext().getString(R.string.filter_unit_ms));
        float mid = (t + b) / 2;
        c.drawLine(l, mid, r, mid, grid);
        c.save();
        c.clipRect(l, 0, r, b);
        for (FilterResponse fr : new FilterResponse[]{ref, main}) {
            if (fr == null) continue;
            path.reset();
            for (int i = 0; i <= end && i < fr.impulse.length; i++) {
                float x = l + (r - l) * i / end, y = (float) (mid - (mid - t) * fr.impulse[i] / (amp * 1.05));
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            c.drawPath(path, fr == main ? mainPaint : refPaint);
        }
        c.restore();
    }
}
