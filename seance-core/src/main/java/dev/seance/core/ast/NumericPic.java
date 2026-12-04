package dev.seance.core.ast;

/** {@code PIC [S]9(intDigits)[V9(decDigits)]}. */
public record NumericPic(int intDigits, int decDigits, boolean signed) implements TypedPic {

    public NumericPic {
        if (intDigits < 0 || decDigits < 0 || intDigits + decDigits < 1 || intDigits + decDigits > 18) {
            throw new IllegalArgumentException("invalid digit counts " + intDigits + "/" + decDigits);
        }
    }

    public int totalDigits() {
        return intDigits + decDigits;
    }
}
