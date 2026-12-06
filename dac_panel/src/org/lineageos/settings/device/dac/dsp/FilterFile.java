//Vmax Text file for the custom filter: '#' comments, "symmetry:", "stage1:", "stage2:" decimal lists
package org.lineageos.settings.device.dac.dsp;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FilterFile {
    public enum Error { NOT_FILTER, STAGE1_LONG, STAGE2_COUNT, RANGE, ZERO }

    public static final class ParseException extends Exception {
        public final Error error;
        ParseException(Error e) {
            super(e.name());
            error = e;
        }
    }

    public static final class Contents {
        public int symmetry;
        public int[] stage1, stage2;
        public Es9218pFilter.Params params; // designer settings, if the file has them
    }

    private FilterFile() {}

    public static String format(int symmetry, int[] stage1, int[] stage2, Es9218pFilter.Params p) {
        StringBuilder b = new StringBuilder();
        b.append("# ES9218P custom OSF filter (Quad DAC panel, Customizable Filter)\n");
        b.append("# stage1: up to 128 coefficients of the 2x stage (at 2 fs), missing ones are 0\n");
        b.append("# stage2: 14 coefficients of the symmetric 4x stage (at 8 fs): sine mirrors them\n");
        b.append("#   around the 14th (27 taps), cosine repeats it (28 taps)\n");
        b.append("# Coefficients are 24-bit signed integers, 8388608 = 1.0. Gain at DC is\n");
        b.append("#   sum(stage1) * sum(full stage2) / 2^46 / 8; LG's sets and the designer use -1 dB.\n");
        b.append("# Lines starting with # are ignored. Values are separated by commas, spaces or new lines.\n");
        if (p != null)
            b.append(String.format(Locale.US,
                    "# design: phase=%.2f cutoff=%.4f stop=%.4f headroom=%.1f (fs units; phase 0 minimum, 1 linear)\n",
                    p.phase, p.cutoff, p.stop, p.headroom));
        b.append("symmetry: ").append(symmetry == Es9218pFilter.COSINE ? "cosine" : "sine").append('\n');
        list(b, "stage1", stage1);
        list(b, "stage2", stage2);
        return b.toString();
    }

    private static void list(StringBuilder b, String key, int[] v) {
        b.append(key).append(':');
        for (int i = 0; i < v.length; i++) b.append(i == 0 ? " " : ", ").append(v[i]);
        b.append('\n');
    }

    private static final Pattern DESIGN = Pattern.compile(
            "#\\s*design:\\s*phase=([-\\d.]+)\\s+cutoff=([-\\d.]+)\\s+stop=([-\\d.]+)\\s+headroom=([-\\d.]+)");

    public static Contents parse(String text) throws ParseException {
        Contents c = new Contents();
        String key = null, sym = null;
        List<Long> s1 = null, s2 = null;
        for (String line : text.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("#")) {
                Matcher m = DESIGN.matcher(t);
                if (m.find()) {
                    try {
                        Es9218pFilter.Params p = new Es9218pFilter.Params();
                        p.phase = Double.parseDouble(m.group(1));
                        p.cutoff = Double.parseDouble(m.group(2));
                        p.stop = Double.parseDouble(m.group(3));
                        p.headroom = Double.parseDouble(m.group(4));
                        c.params = p;
                    } catch (NumberFormatException ignored) {
                    }
                }
                continue;
            }
            int colon = t.indexOf(':');
            if (colon >= 0) {
                key = t.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                t = t.substring(colon + 1).trim();
                if (key.equals("symmetry")) {
                    sym = t.toLowerCase(Locale.ROOT);
                    key = null;
                    continue;
                }
                if (key.equals("stage1")) s1 = new ArrayList<>();
                else if (key.equals("stage2")) s2 = new ArrayList<>();
                else key = null;
            }
            if (key == null || t.isEmpty()) continue;
            List<Long> dst = key.equals("stage1") ? s1 : s2;
            for (String tok : t.split("[,\\s]+")) {
                if (tok.isEmpty()) continue;
                try {
                    dst.add(Long.parseLong(tok));
                } catch (NumberFormatException e) {
                    throw new ParseException(Error.RANGE);
                }
            }
        }
        if (s1 == null || s2 == null) throw new ParseException(Error.NOT_FILTER);
        if (sym == null || sym.equals("sine") || sym.equals("0")) c.symmetry = Es9218pFilter.SINE;
        else if (sym.equals("cosine") || sym.equals("1")) c.symmetry = Es9218pFilter.COSINE;
        else throw new ParseException(Error.NOT_FILTER);
        if (s1.size() > Es9218pFilter.STAGE1_TAPS) throw new ParseException(Error.STAGE1_LONG);
        if (s2.size() != 14) throw new ParseException(Error.STAGE2_COUNT);
        c.stage1 = ints(s1);
        c.stage2 = ints(s2);
        if (allZero(c.stage1) || allZero(c.stage2)) throw new ParseException(Error.ZERO);
        return c;
    }

    private static int[] ints(List<Long> l) throws ParseException {
        int[] r = new int[l.size()];
        for (int i = 0; i < r.length; i++) {
            long v = l.get(i);
            if (v < -(1 << 23) || v > Es9218pFilter.MAX) throw new ParseException(Error.RANGE);
            r[i] = (int) v;
        }
        return r;
    }

    private static boolean allZero(int[] v) {
        for (int x : v) if (x != 0) return false;
        return true;
    }
}
