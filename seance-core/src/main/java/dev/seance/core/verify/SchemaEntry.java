package dev.seance.core.verify;

import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;

/**
 * One ACCEPT statement of a program: the target and the PIC that decides what the Input_Generator writes.
 *
 * @param index         position in the schema (0-based)
 * @param line          Original_Line_Number of the ACCEPT
 * @param divisorTarget the target occurs in a divisor somewhere in the program
 * @param repeatable    the ACCEPT can run more than once in one program run
 */
public record SchemaEntry(int index, String targetName, TypedPic pic, int line, boolean divisorTarget,
                          boolean repeatable) {

    /** A numeric target with no integer digit, such as {@code PIC V9} or {@code PIC SV9(3)}. */
    public boolean fractionOnly() {
        return pic instanceof NumericPic n && n.intDigits() == 0;
    }
}