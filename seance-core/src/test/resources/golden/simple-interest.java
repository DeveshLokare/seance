import dev.seance.runtime.*;

/**
 * Translated from COBOL program SIMPLE-INTEREST by Seance.
 */
public final class SimpleInterest {
    // L12: 01 WS-LOAN (group)
    // L13: 05 WS-PRINCIPAL PIC 9(7)V9(2) VALUE ZERO
    private final CobolNumeric wsPrincipal = new CobolNumeric(7, 2, false);
    // L14: 05 WS-RATE PIC 9(2)V9(2) VALUE ZERO
    private final CobolNumeric wsRate = new CobolNumeric(2, 2, false);
    // L15: 05 WS-YEARS PIC 9(2) VALUE ZERO
    private final CobolNumeric wsYears = new CobolNumeric(2, 0, false);
    // L16: 01 WS-RESULTS (group)
    // L17: 05 WS-INTEREST PIC 9(9)V9(2) VALUE 0
    private final CobolNumeric wsInterest = new CobolNumeric(9, 2, false, "0");
    // L18: 05 WS-TOTAL PIC 9(9)V9(2) VALUE 0
    private final CobolNumeric wsTotal = new CobolNumeric(9, 2, false, "0");
    // L19: 77 WS-TITLE PIC X(20) VALUE 'SIMPLE INTEREST'
    private final CobolAlphanumeric wsTitle = new CobolAlphanumeric(20, "SIMPLE INTEREST");

    public static void main(String[] args) {
        try {
            new SimpleInterest().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
    }

    // L21: MAIN-PARA.
    private void mainPara() {
        // L22: DISPLAY WS-TITLE
        CobolIO.display(wsTitle);
        // L23: DISPLAY 'PRINCIPAL: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("PRINCIPAL: ");
        // L24: ACCEPT WS-PRINCIPAL
        CobolIO.acceptInto(wsPrincipal);
        // L25: DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("ANNUAL RATE IN PERCENT: ");
        // L26: ACCEPT WS-RATE
        CobolIO.acceptInto(wsRate);
        // L27: DISPLAY 'YEARS: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("YEARS: ");
        // L28: ACCEPT WS-YEARS
        CobolIO.acceptInto(wsYears);
        // L29: COMPUTE WS-INTEREST ROUNDED = WS-PRINCIPAL * WS-RATE * WS-YEARS / 100
        wsInterest.storeRounded(CobolMath.divide(wsPrincipal.value().multiply(wsRate.value())
                .multiply(wsYears.value()), CobolMath.decimal("100")));
        // L31: ADD WS-PRINCIPAL WS-INTEREST GIVING WS-TOTAL
        wsTotal.store(wsPrincipal.value().add(wsInterest.value()));
        // L32: DISPLAY 'INTEREST: ' WS-INTEREST
        CobolIO.display("INTEREST: ", wsInterest);
        // L33: DISPLAY 'TOTAL:    ' WS-TOTAL
        CobolIO.display("TOTAL:    ", wsTotal);
        // L34: STOP RUN
        StopRun.raise();
    }
}
