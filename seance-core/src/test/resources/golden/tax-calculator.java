import dev.seance.runtime.*;

/**
 * Translated from COBOL program TAX-CALCULATOR by Seance.
 */
public final class TaxCalculator {
    // L9: 01 WS-INCOME-DATA (group)
    // L10: 05 WS-INCOME PIC 9(7)V9(2)
    private final CobolNumeric wsIncome = new CobolNumeric(7, 2, false);
    // L11: 05 WS-DEPENDENTS PIC 9(1)
    private final CobolNumeric wsDependents = new CobolNumeric(1, 0, false);
    // L12: 01 WS-TAX-DATA (group)
    // L13: 05 WS-ALLOWANCE PIC 9(6)V9(2) VALUE 0
    private final CobolNumeric wsAllowance = new CobolNumeric(6, 2, false, "0");
    // L14: 05 WS-TAXABLE PIC S9(7)V9(2) VALUE 0
    private final CobolNumeric wsTaxable = new CobolNumeric(7, 2, true, "0");
    // L15: 05 WS-TAX PIC 9(7)V9(2) VALUE 0
    private final CobolNumeric wsTax = new CobolNumeric(7, 2, false, "0");
    // L16: 05 WS-SURCHARGE PIC 9(6)V9(2) VALUE 0
    private final CobolNumeric wsSurcharge = new CobolNumeric(6, 2, false, "0");
    // L17: 05 WS-MONTHLY-TAX PIC 9(6)V9(2) VALUE 0
    private final CobolNumeric wsMonthlyTax = new CobolNumeric(6, 2, false, "0");
    // L18: 05 WS-EFFECTIVE PIC 9(2)V9(2) VALUE 0
    private final CobolNumeric wsEffective = new CobolNumeric(2, 2, false, "0");
    // L19: 05 WS-BRACKET PIC 9(1) VALUE 0
    private final CobolNumeric wsBracket = new CobolNumeric(1, 0, false, "0");
    // L20: 05 WS-STAR PIC 9(1) VALUE 0
    private final CobolNumeric wsStar = new CobolNumeric(1, 0, false, "0");
    // L21: 77 WS-MONTHS PIC 9(2) VALUE 12
    private final CobolNumeric wsMonths = new CobolNumeric(2, 0, false, "12");
    // L22: 77 WS-PER-DEPENDENT PIC 9(4) VALUE 2500
    private final CobolNumeric wsPerDependent = new CobolNumeric(4, 0, false, "2500");

    public static void main(String[] args) {
        try {
            new TaxCalculator().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
        readInput();
        addAllowance();
        calcTax();
        showStar();
    }

    // L24: MAIN-PARA.
    private void mainPara() {
        // L25: PERFORM READ-INPUT
        readInput();
        // L26: PERFORM ADD-ALLOWANCE WS-DEPENDENTS TIMES
        for (long i = 0, iMax = CobolMath.timesCount(wsDependents.value()); i < iMax; i++) {
            addAllowance();
        }
        // L27: COMPUTE WS-TAXABLE = WS-INCOME - WS-ALLOWANCE - 10000
        wsTaxable.store(wsIncome.value().subtract(wsAllowance.value())
                .subtract(CobolMath.decimal("10000")));
        // L28: IF WS-TAXABLE IS NOT POSITIVE
        if (wsTaxable.value().signum() <= 0) {
            // L29: MOVE ZERO TO WS-TAXABLE WS-TAX
            wsTaxable.store(CobolMath.ZERO);
            wsTax.store(CobolMath.ZERO);
        } else {
            // L31: PERFORM CALC-TAX
            calcTax();
        }
        // L33: COMPUTE WS-SURCHARGE ROUNDED = WS-TAX * 0.01 * WS-BRACKET ** 2
        wsSurcharge.storeRounded(wsTax.value().multiply(CobolMath.decimal("0.01"))
                .multiply(CobolMath.power(wsBracket.value(), 2L)));
        // L35: IF WS-DEPENDENTS <= 2
        if (wsDependents.value().compareTo(CobolMath.decimal("2")) <= 0) {
            // L36: CONTINUE
        } else {
            // L38: DIVIDE 2 INTO WS-SURCHARGE ROUNDED
            wsSurcharge.storeRounded(CobolMath.divide(wsSurcharge.value(), CobolMath.decimal("2")));
        }
        // L40: ADD WS-SURCHARGE TO WS-TAX
        wsTax.store(wsTax.value().add(wsSurcharge.value()));
        // L41: DIVIDE WS-TAX BY WS-MONTHS GIVING WS-MONTHLY-TAX ROUNDED
        try {
            wsMonthlyTax.storeRounded(CobolMath.divide(wsTax.value(), wsMonths.value()));
        } catch (SizeError ignored) {
            // Division by zero: WS-MONTHLY-TAX keeps its value, as in GnuCOBOL.
        }
        // L42: IF WS-INCOME > ZERO
        if (wsIncome.value().compareTo(CobolMath.ZERO) > 0) {
            // L43: COMPUTE WS-EFFECTIVE ROUNDED = WS-TAX * 100 / WS-INCOME
            try {
                wsEffective.storeRounded(CobolMath.divide(wsTax.value()
                        .multiply(CobolMath.decimal("100")), wsIncome.value()));
            } catch (SizeError ignored) {
                // Division by zero: WS-EFFECTIVE keeps its value, as in GnuCOBOL.
            }
        }
        // L44: DISPLAY 'TAXABLE INCOME: ' WS-TAXABLE
        CobolIO.display("TAXABLE INCOME: ", wsTaxable);
        // L45: DISPLAY 'ANNUAL TAX:     ' WS-TAX
        CobolIO.display("ANNUAL TAX:     ", wsTax);
        // L46: DISPLAY 'MONTHLY TAX:    ' WS-MONTHLY-TAX
        CobolIO.display("MONTHLY TAX:    ", wsMonthlyTax);
        // L47: DISPLAY 'EFFECTIVE RATE: ' WS-EFFECTIVE
        CobolIO.display("EFFECTIVE RATE: ", wsEffective);
        // L48: DISPLAY 'BRACKET: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("BRACKET: ");
        // L49: PERFORM SHOW-STAR VARYING WS-STAR FROM 1 BY 1 UNTIL WS-STAR > WS-BRACKET
        wsStar.store(CobolMath.decimal("1"));
        while (!(wsStar.value().compareTo(wsBracket.value()) > 0)) {
            showStar();
            wsStar.store(wsStar.value().add(CobolMath.decimal("1")));
        }
        // L51: DISPLAY SPACE
        CobolIO.display(" ");
        // L52: PERFORM 3 TIMES
        for (int i = 0; i < 3; i++) {
            // L53: DISPLAY '-' WITH NO ADVANCING
            CobolIO.displayNoAdvancing("-");
        }
        // L55: DISPLAY SPACE
        CobolIO.display(" ");
        // L56: IF WS-BRACKET NOT = 0
        if (wsBracket.value().compareTo(CobolMath.decimal("0")) != 0) {
            // L57: DISPLAY 'TAX IS DUE'
            CobolIO.display("TAX IS DUE");
        }
        // L59: STOP RUN
        StopRun.raise();
    }

    // L60: READ-INPUT.
    private void readInput() {
        // L61: DISPLAY 'ANNUAL INCOME: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("ANNUAL INCOME: ");
        // L62: ACCEPT WS-INCOME
        CobolIO.acceptInto(wsIncome);
        // L63: DISPLAY 'DEPENDENTS: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("DEPENDENTS: ");
        // L64: ACCEPT WS-DEPENDENTS
        CobolIO.acceptInto(wsDependents);
    }

    // L65: ADD-ALLOWANCE.
    private void addAllowance() {
        // L66: ADD WS-PER-DEPENDENT TO WS-ALLOWANCE
        wsAllowance.store(wsAllowance.value().add(wsPerDependent.value()));
    }

    // L67: CALC-TAX.
    private void calcTax() {
        // L68: IF WS-TAXABLE LESS 40000
        if (wsTaxable.value().compareTo(CobolMath.decimal("40000")) < 0) {
            // L69: COMPUTE WS-TAX ROUNDED = WS-TAXABLE * 0.10
            wsTax.storeRounded(wsTaxable.value().multiply(CobolMath.decimal("0.10")));
            // L70: MOVE 1 TO WS-BRACKET
            wsBracket.store(CobolMath.decimal("1"));
        } else {
            // L72: IF WS-TAXABLE GREATER 100000
            if (wsTaxable.value().compareTo(CobolMath.decimal("100000")) > 0) {
                // L73: COMPUTE WS-TAX ROUNDED = 16000 + ( WS-TAXABLE - 100000 ) * 0.30
                wsTax.storeRounded(CobolMath.decimal("16000").add(wsTaxable.value()
                        .subtract(CobolMath.decimal("100000"))
                        .multiply(CobolMath.decimal("0.30"))));
                // L75: MOVE 3 TO WS-BRACKET
                wsBracket.store(CobolMath.decimal("3"));
            } else {
                // L77: COMPUTE WS-TAX ROUNDED = 4000 + ( WS-TAXABLE - 40000 ) * 0.20
                wsTax.storeRounded(CobolMath.decimal("4000").add(wsTaxable.value()
                        .subtract(CobolMath.decimal("40000")).multiply(CobolMath.decimal("0.20"))));
                // L79: MOVE 2 TO WS-BRACKET
                wsBracket.store(CobolMath.decimal("2"));
            }
        }
    }

    // L82: SHOW-STAR.
    private void showStar() {
        // L83: DISPLAY '*' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("*");
    }
}
