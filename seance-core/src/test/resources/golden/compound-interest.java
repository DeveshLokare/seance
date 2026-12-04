import dev.seance.runtime.*;

/**
 * Translated from COBOL program COMPOUND-INTEREST by Seance.
 */
public final class CompoundInterest {
    // L9: 01 WS-INPUT (group)
    // L10: 05 WS-PRINCIPAL PIC 9(7)V9(2)
    private final CobolNumeric wsPrincipal = new CobolNumeric(7, 2, false);
    // L11: 05 WS-RATE PIC 9(2)V9(2)
    private final CobolNumeric wsRate = new CobolNumeric(2, 2, false);
    // L12: 05 WS-YEARS PIC 9(1)
    private final CobolNumeric wsYears = new CobolNumeric(1, 0, false);
    // L13: 01 WS-WORK (group)
    // L14: 05 WS-GROWTH PIC 9(1)V9(6)
    private final CobolNumeric wsGrowth = new CobolNumeric(1, 6, false);
    // L15: 05 WS-FACTOR PIC 9(3)V9(6) VALUE 1
    private final CobolNumeric wsFactor = new CobolNumeric(3, 6, false, "1");
    // L16: 05 WS-BALANCE PIC 9(11)V9(2)
    private final CobolNumeric wsBalance = new CobolNumeric(11, 2, false);
    // L17: 05 WS-EARNED PIC 9(11)V9(2)
    private final CobolNumeric wsEarned = new CobolNumeric(11, 2, false);
    // L18: 05 WS-YEAR PIC 9(2)
    private final CobolNumeric wsYear = new CobolNumeric(2, 0, false);

    public static void main(String[] args) {
        try {
            new CompoundInterest().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        procedureStart();
        readInput();
        applyOneYear();
        showYears();
    }

    /** Statements before the first paragraph. */
    private void procedureStart() {
        // L20: PERFORM READ-INPUT
        readInput();
        // L21: DIVIDE WS-RATE BY 100 GIVING WS-GROWTH
        wsGrowth.store(CobolMath.divide(wsRate.value(), CobolMath.decimal("100")));
        // L22: ADD 1 TO WS-GROWTH
        wsGrowth.store(wsGrowth.value().add(CobolMath.decimal("1")));
        // L23: PERFORM APPLY-ONE-YEAR WS-YEARS TIMES
        for (long i = 0, iMax = CobolMath.timesCount(wsYears.value()); i < iMax; i++) {
            applyOneYear();
        }
        // L24: MULTIPLY WS-PRINCIPAL BY WS-FACTOR GIVING WS-BALANCE ROUNDED
        wsBalance.storeRounded(wsPrincipal.value().multiply(wsFactor.value()));
        // L25: SUBTRACT WS-PRINCIPAL FROM WS-BALANCE GIVING WS-EARNED
        wsEarned.store(wsBalance.value().subtract(wsPrincipal.value()));
        // L26: PERFORM SHOW-YEARS
        showYears();
        // L27: DISPLAY 'FINAL BALANCE:   ' WS-BALANCE
        CobolIO.display("FINAL BALANCE:   ", wsBalance);
        // L28: DISPLAY 'INTEREST EARNED: ' WS-EARNED
        CobolIO.display("INTEREST EARNED: ", wsEarned);
        // L29: STOP RUN
        StopRun.raise();
    }

    // L30: READ-INPUT.
    private void readInput() {
        // L31: DISPLAY 'PRINCIPAL: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("PRINCIPAL: ");
        // L32: ACCEPT WS-PRINCIPAL
        CobolIO.acceptInto(wsPrincipal);
        // L33: DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("ANNUAL RATE IN PERCENT: ");
        // L34: ACCEPT WS-RATE
        CobolIO.acceptInto(wsRate);
        // L35: DISPLAY 'YEARS (0-9): ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("YEARS (0-9): ");
        // L36: ACCEPT WS-YEARS
        CobolIO.acceptInto(wsYears);
    }

    // L37: APPLY-ONE-YEAR.
    private void applyOneYear() {
        // L38: MULTIPLY WS-GROWTH BY WS-FACTOR
        wsFactor.store(wsGrowth.value().multiply(wsFactor.value()));
    }

    // L39: SHOW-YEARS.
    private void showYears() {
        // L40: PERFORM VARYING WS-YEAR FROM 1 BY 1 UNTIL WS-YEAR > WS-YEARS
        wsYear.store(CobolMath.decimal("1"));
        while (!(wsYear.value().compareTo(wsYears.value()) > 0)) {
            // L41: DISPLAY 'COMPOUNDED YEAR ' WS-YEAR
            CobolIO.display("COMPOUNDED YEAR ", wsYear);
            wsYear.store(wsYear.value().add(CobolMath.decimal("1")));
        }
    }
}
