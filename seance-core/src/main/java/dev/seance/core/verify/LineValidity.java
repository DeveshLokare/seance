package dev.seance.core.verify;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;
import java.util.regex.Pattern;

/** The Valid_Input_Line definition. The generator, the Shrinker and the tests all use it. */
final class LineValidity {

    private static final Pattern NUMERIC = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)");

    private LineValidity() {
    }

    static boolean isValid(SchemaEntry entry, String line) {
        return isValid(entry.pic(), line);
    }

    static boolean isValid(TypedPic pic, String line) {
        return switch (pic) {
            case AlphanumericPic a -> line.length() <= a.length() && line.chars().allMatch(c -> c >= 0x20 && c <= 0x7E);
            case NumericPic n -> n.intDigits() == 0 ? line.isEmpty() : isValidNumeric(n, line);
        };
    }

    private static boolean isValidNumeric(NumericPic n, String line) {
        if (line.length() > n.intDigits() + n.decDigits() || !NUMERIC.matcher(line).matches()) {
            return false;
        }
        String body = line;
        char first = line.charAt(0);
        if (first == '-' || first == '+') {
            if (!n.signed()) {
                return false;
            }
            body = line.substring(1);
        }
        int dot = body.indexOf('.');
        int integerDigits = dot < 0 ? body.length() : dot;
        int decimalDigits = dot < 0 ? 0 : body.length() - dot - 1;
        return integerDigits <= n.intDigits() && decimalDigits <= n.decDigits();
    }
}