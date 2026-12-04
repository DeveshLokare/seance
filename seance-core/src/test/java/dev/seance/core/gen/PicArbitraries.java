package dev.seance.core.gen;

import java.util.Random;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;

/** Valid PIC strings together with the values used to build them (Property 6). */
public final class PicArbitraries {

    private PicArbitraries() {
    }

    /**
     * @param numeric   numeric (true) or alphanumeric (false)
     * @param intDigits integer digits (numeric only)
     * @param decDigits decimal digits (numeric only)
     * @param signed    leading S (numeric only)
     * @param length    X positions (alphanumeric only)
     */
    public record GeneratedPic(String text, boolean numeric, int intDigits, int decDigits, boolean signed, int length) {
    }

    public static Arbitrary<GeneratedPic> arbitraryPic() {
        return Arbitraries.randomValue(PicArbitraries::generate);
    }

    static GeneratedPic generate(Random r) {
        if (r.nextInt(3) == 0) {
            int length = 1 + r.nextInt(300);
            return new GeneratedPic(render('X', length, r), false, 0, 0, false, length);
        }
        int total = 1 + r.nextInt(18);
        int dec = r.nextInt(total + 1);
        int intDigits = total - dec;
        boolean signed = r.nextBoolean();
        boolean showV = dec > 0 || r.nextInt(4) == 0; // "9V" (empty fraction) is also valid
        StringBuilder sb = new StringBuilder();
        if (signed) {
            sb.append(r.nextBoolean() ? 'S' : 's');
        }
        sb.append(render('9', intDigits, r));
        if (showV) {
            sb.append(r.nextBoolean() ? 'V' : 'v');
        }
        sb.append(render('9', dec, r));
        return new GeneratedPic(sb.toString(), true, intDigits, dec, signed, 0);
    }

    /** Renders {@code count} positions of {@code symbol} as a random mix of single symbols and (n) groups. */
    private static String render(char symbol, int count, Random r) {
        StringBuilder sb = new StringBuilder();
        int left = count;
        while (left > 0) {
            int chunk = 1 + r.nextInt(left);
            char c = symbol == 'X' && r.nextBoolean() ? 'x' : symbol;
            if (chunk == 1 && r.nextBoolean()) {
                sb.append(c);
            } else if (r.nextInt(3) == 0 && chunk <= 4) {
                sb.append(String.valueOf(c).repeat(chunk));
            } else {
                String n = Integer.toString(chunk);
                if (r.nextInt(5) == 0) {
                    n = "0" + n; // leading zero in the count
                }
                sb.append(c).append('(').append(n).append(')');
            }
            left -= chunk;
        }
        return sb.toString();
    }
}
