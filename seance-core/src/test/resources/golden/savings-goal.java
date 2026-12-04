import dev.seance.runtime.*;

/**
 * Translated from COBOL program SAVINGS-GOAL by Seance.
 */
public final class SavingsGoal {
    // L9: 01 WS-PLAN (group)
    // L10: 05 WS-GOAL PIC 9(7)V9(2)
    private final CobolNumeric wsGoal = new CobolNumeric(7, 2, false);
    // L11: 05 WS-DEPOSIT PIC 9(5)V9(2)
    private final CobolNumeric wsDeposit = new CobolNumeric(5, 2, false);
    // L12: 05 WS-RATE PIC 9(2)V9(2)
    private final CobolNumeric wsRate = new CobolNumeric(2, 2, false);
    // L13: 01 WS-STATE (group)
    // L14: 05 WS-BALANCE PIC 9(9)V9(2) VALUE ZERO
    private final CobolNumeric wsBalance = new CobolNumeric(9, 2, false);
    // L15: 05 WS-INTEREST PIC 9(7)V9(2) VALUE ZERO
    private final CobolNumeric wsInterest = new CobolNumeric(7, 2, false);
    // L16: 05 WS-MONTHS PIC 9(3) VALUE ZERO
    private final CobolNumeric wsMonths = new CobolNumeric(3, 0, false);
    // L17: 05 WS-MONTH-RATE PIC 9(1)V9(6)
    private final CobolNumeric wsMonthRate = new CobolNumeric(1, 6, false);
    // L18: 05 WS-SHORTFALL PIC S9(9)V9(2)
    private final CobolNumeric wsShortfall = new CobolNumeric(9, 2, true);
    // L19: 05 WS-COUNTER PIC 9(1) VALUE ZERO
    private final CobolNumeric wsCounter = new CobolNumeric(1, 0, false);
    // L20: 77 WS-MAX-MONTHS PIC 9(3) VALUE 600
    private final CobolNumeric wsMaxMonths = new CobolNumeric(3, 0, false, "600");

    public static void main(String[] args) {
        try {
            new SavingsGoal().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
        saveOneMonth();
    }

    // L22: MAIN-PARA.
    private void mainPara() {
        // L23: DISPLAY 'SAVINGS GOAL: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("SAVINGS GOAL: ");
        // L24: ACCEPT WS-GOAL
        CobolIO.acceptInto(wsGoal);
        // L25: DISPLAY 'MONTHLY DEPOSIT: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("MONTHLY DEPOSIT: ");
        // L26: ACCEPT WS-DEPOSIT
        CobolIO.acceptInto(wsDeposit);
        // L27: DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("ANNUAL RATE IN PERCENT: ");
        // L28: ACCEPT WS-RATE
        CobolIO.acceptInto(wsRate);
        // L29: COMPUTE WS-MONTH-RATE = WS-RATE / 1200
        wsMonthRate.store(CobolMath.divide(wsRate.value(), CobolMath.decimal("1200")));
        // L30: PERFORM SAVE-ONE-MONTH UNTIL WS-BALANCE >= WS-GOAL OR WS-MONTHS = WS-MAX-MONTHS
        while (!(wsBalance.value().compareTo(wsGoal.value()) >= 0 || wsMonths.value()
                .compareTo(wsMaxMonths.value()) == 0)) {
            saveOneMonth();
        }
        // L32: COMPUTE WS-SHORTFALL = WS-GOAL - WS-BALANCE
        wsShortfall.store(wsGoal.value().subtract(wsBalance.value()));
        // L33: IF WS-SHORTFALL IS NEGATIVE OR WS-SHORTFALL IS ZERO
        if (wsShortfall.value().signum() < 0 || wsShortfall.value().signum() == 0) {
            // L34: DISPLAY 'GOAL REACHED IN ' WS-MONTHS ' MONTHS'
            CobolIO.display("GOAL REACHED IN ", wsMonths, " MONTHS");
        } else {
            // L36: DISPLAY 'GOAL NOT REACHED AFTER ' WS-MONTHS ' MONTHS'
            CobolIO.display("GOAL NOT REACHED AFTER ", wsMonths, " MONTHS");
        }
        // L38: PERFORM UNTIL WS-COUNTER NOT LESS THAN 3
        while (!(wsCounter.value().compareTo(CobolMath.decimal("3")) >= 0)) {
            // L39: ADD 1 TO WS-COUNTER
            wsCounter.store(wsCounter.value().add(CobolMath.decimal("1")));
            // L40: DISPLAY 'KEEP SAVING ' WS-COUNTER
            CobolIO.display("KEEP SAVING ", wsCounter);
        }
        // L42: DISPLAY 'FINAL BALANCE: ' WS-BALANCE
        CobolIO.display("FINAL BALANCE: ", wsBalance);
        // L43: GOBACK
        StopRun.raise();
    }

    // L44: SAVE-ONE-MONTH.
    private void saveOneMonth() {
        // L45: MULTIPLY WS-BALANCE BY WS-MONTH-RATE GIVING WS-INTEREST
        wsInterest.store(wsBalance.value().multiply(wsMonthRate.value()));
        // L46: ADD WS-DEPOSIT WS-INTEREST TO WS-BALANCE
        wsBalance.store(wsBalance.value().add(wsDeposit.value().add(wsInterest.value())));
        // L47: ADD 1 TO WS-MONTHS
        wsMonths.store(wsMonths.value().add(CobolMath.decimal("1")));
    }
}
