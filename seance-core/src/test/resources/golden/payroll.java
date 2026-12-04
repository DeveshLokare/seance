import dev.seance.runtime.*;

/**
 * Translated from COBOL program PAYROLL by Seance.
 */
public final class Payroll {
    // L9: 01 WS-EMPLOYEE (group)
    // L10: 05 WS-NAME PIC X(20) VALUE SPACES
    private final CobolAlphanumeric wsName = new CobolAlphanumeric(20);
    // L11: 05 WS-HOURS PIC 9(2)V9(1)
    private final CobolNumeric wsHours = new CobolNumeric(2, 1, false);
    // L12: 05 WS-RATE PIC 9(3)V9(2)
    private final CobolNumeric wsRate = new CobolNumeric(3, 2, false);
    // L13: 01 WS-PAY (group)
    // L14: 05 WS-REGULAR-HOURS PIC 9(2)V9(1)
    private final CobolNumeric wsRegularHours = new CobolNumeric(2, 1, false);
    // L15: 05 WS-OVERTIME-HOURS PIC 9(2)V9(1) VALUE ZERO
    private final CobolNumeric wsOvertimeHours = new CobolNumeric(2, 1, false);
    // L16: 05 WS-OVERTIME-RATE PIC 9(4)V9(2)
    private final CobolNumeric wsOvertimeRate = new CobolNumeric(4, 2, false);
    // L17: 05 WS-REGULAR-PAY PIC 9(5)V9(2)
    private final CobolNumeric wsRegularPay = new CobolNumeric(5, 2, false);
    // L18: 05 WS-OVERTIME-PAY PIC 9(5)V9(2) VALUE ZERO
    private final CobolNumeric wsOvertimePay = new CobolNumeric(5, 2, false);
    // L19: 05 WS-GROSS PIC 9(6)V9(2)
    private final CobolNumeric wsGross = new CobolNumeric(6, 2, false);
    // L20: 05 WS-DEDUCTION PIC 9(5)V9(2)
    private final CobolNumeric wsDeduction = new CobolNumeric(5, 2, false);
    // L21: 05 WS-NET PIC S9(6)V9(2)
    private final CobolNumeric wsNet = new CobolNumeric(6, 2, true);
    // L22: 77 WS-STANDARD-HOURS PIC 9(2) VALUE 40
    private final CobolNumeric wsStandardHours = new CobolNumeric(2, 0, false, "40");

    public static void main(String[] args) {
        try {
            new Payroll().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
    }

    // L24: MAIN-PARA.
    private void mainPara() {
        // L25: DISPLAY 'EMPLOYEE NAME: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("EMPLOYEE NAME: ");
        // L26: ACCEPT WS-NAME
        CobolIO.acceptInto(wsName);
        // L27: DISPLAY 'HOURS WORKED: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("HOURS WORKED: ");
        // L28: ACCEPT WS-HOURS
        CobolIO.acceptInto(wsHours);
        // L29: DISPLAY 'HOURLY RATE: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("HOURLY RATE: ");
        // L30: ACCEPT WS-RATE
        CobolIO.acceptInto(wsRate);
        // L31: IF WS-HOURS GREATER THAN WS-STANDARD-HOURS
        if (wsHours.value().compareTo(wsStandardHours.value()) > 0) {
            // L32: MOVE WS-STANDARD-HOURS TO WS-REGULAR-HOURS
            wsRegularHours.store(wsStandardHours.value());
            // L33: SUBTRACT WS-STANDARD-HOURS FROM WS-HOURS GIVING WS-OVERTIME-HOURS
            wsOvertimeHours.store(wsHours.value().subtract(wsStandardHours.value()));
            // L35: MULTIPLY WS-RATE BY 1.5 GIVING WS-OVERTIME-RATE ROUNDED
            wsOvertimeRate.storeRounded(wsRate.value().multiply(CobolMath.decimal("1.5")));
            // L36: MULTIPLY WS-OVERTIME-HOURS BY WS-OVERTIME-RATE GIVING WS-OVERTIME-PAY ROUNDED
            wsOvertimePay.storeRounded(wsOvertimeHours.value().multiply(wsOvertimeRate.value()));
        } else {
            // L39: MOVE WS-HOURS TO WS-REGULAR-HOURS
            wsRegularHours.store(wsHours.value());
            // L40: MOVE ZERO TO WS-OVERTIME-HOURS WS-OVERTIME-PAY
            wsOvertimeHours.store(CobolMath.ZERO);
            wsOvertimePay.store(CobolMath.ZERO);
        }
        // L42: MULTIPLY WS-REGULAR-HOURS BY WS-RATE GIVING WS-REGULAR-PAY ROUNDED
        wsRegularPay.storeRounded(wsRegularHours.value().multiply(wsRate.value()));
        // L44: ADD WS-REGULAR-PAY WS-OVERTIME-PAY GIVING WS-GROSS
        wsGross.store(wsRegularPay.value().add(wsOvertimePay.value()));
        // L45: COMPUTE WS-DEDUCTION ROUNDED = WS-GROSS * 0.12
        wsDeduction.storeRounded(wsGross.value().multiply(CobolMath.decimal("0.12")));
        // L46: MOVE WS-GROSS TO WS-NET
        wsNet.store(wsGross.value());
        // L47: SUBTRACT WS-DEDUCTION FROM WS-NET
        wsNet.store(wsNet.value().subtract(wsDeduction.value()));
        // L48: DISPLAY 'EMPLOYEE:      ' WS-NAME
        CobolIO.display("EMPLOYEE:      ", wsName);
        // L49: DISPLAY 'REGULAR PAY:   ' WS-REGULAR-PAY
        CobolIO.display("REGULAR PAY:   ", wsRegularPay);
        // L50: DISPLAY 'OVERTIME PAY:  ' WS-OVERTIME-PAY
        CobolIO.display("OVERTIME PAY:  ", wsOvertimePay);
        // L51: DISPLAY 'GROSS PAY:     ' WS-GROSS
        CobolIO.display("GROSS PAY:     ", wsGross);
        // L52: IF WS-NET IS POSITIVE
        if (wsNet.value().signum() > 0) {
            // L53: DISPLAY 'NET PAY:       ' WS-NET
            CobolIO.display("NET PAY:       ", wsNet);
        }
        // L54: IF WS-NET IS ZERO
        if (wsNet.value().signum() == 0) {
            // L55: DISPLAY 'NO PAY THIS PERIOD'
            CobolIO.display("NO PAY THIS PERIOD");
        }
        // L56: GOBACK
        StopRun.raise();
    }
}
