import dev.seance.runtime.*;

/**
 * Translated from COBOL program GRADE-CALCULATOR by Seance.
 */
public final class GradeCalculator {
    // L9: 01 WS-SCORES (group)
    // L10: 05 WS-SCORE-1 PIC 9(3)
    private final CobolNumeric wsScore1 = new CobolNumeric(3, 0, false);
    // L11: 05 WS-SCORE-2 PIC 9(3)
    private final CobolNumeric wsScore2 = new CobolNumeric(3, 0, false);
    // L12: 05 WS-SCORE-3 PIC 9(3)
    private final CobolNumeric wsScore3 = new CobolNumeric(3, 0, false);
    // L13: 01 WS-RESULT (group)
    // L14: 05 WS-TOTAL PIC 9(4) VALUE ZERO
    private final CobolNumeric wsTotal = new CobolNumeric(4, 0, false);
    // L15: 05 WS-AVERAGE PIC 9(3)V9(2) VALUE ZERO
    private final CobolNumeric wsAverage = new CobolNumeric(3, 2, false);
    // L16: 05 WS-GRADE PIC X(1) VALUE SPACES
    private final CobolAlphanumeric wsGrade = new CobolAlphanumeric(1);
    // L17: 05 WS-REMARK PIC X(20) VALUE SPACES
    private final CobolAlphanumeric wsRemark = new CobolAlphanumeric(20);
    // L18: 77 WS-SUBJECTS PIC 9(1) VALUE 3
    private final CobolNumeric wsSubjects = new CobolNumeric(1, 0, false, "3");

    public static void main(String[] args) {
        try {
            new GradeCalculator().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
    }

    // L20: MAIN-PARA.
    private void mainPara() {
        // L21: ACCEPT WS-SCORE-1
        CobolIO.acceptInto(wsScore1);
        // L22: ACCEPT WS-SCORE-2
        CobolIO.acceptInto(wsScore2);
        // L23: ACCEPT WS-SCORE-3
        CobolIO.acceptInto(wsScore3);
        // L24: IF WS-SCORE-1 > 100 OR WS-SCORE-2 > 100 OR WS-SCORE-3 > 100
        if (wsScore1.value().compareTo(CobolMath.decimal("100")) > 0 || wsScore2.value()
                .compareTo(CobolMath.decimal("100")) > 0 || wsScore3.value()
                .compareTo(CobolMath.decimal("100")) > 0) {
            // L25: DISPLAY 'WARNING: A SCORE IS ABOVE 100'
            CobolIO.display("WARNING: A SCORE IS ABOVE 100");
        }
        // L27: ADD WS-SCORE-1 WS-SCORE-2 WS-SCORE-3 TO WS-TOTAL
        wsTotal.store(wsTotal.value().add(wsScore1.value().add(wsScore2.value())
                .add(wsScore3.value())));
        // L28: DIVIDE WS-SUBJECTS INTO WS-TOTAL GIVING WS-AVERAGE ROUNDED
        try {
            wsAverage.storeRounded(CobolMath.divide(wsTotal.value(), wsSubjects.value()));
        } catch (SizeError ignored) {
            // Division by zero: WS-AVERAGE keeps its value, as in GnuCOBOL.
        }
        // L29: IF WS-AVERAGE >= 90
        if (wsAverage.value().compareTo(CobolMath.decimal("90")) >= 0) {
            // L30: MOVE 'A' TO WS-GRADE
            wsGrade.store("A");
        } else {
            // L32: IF WS-AVERAGE >= 80
            if (wsAverage.value().compareTo(CobolMath.decimal("80")) >= 0) {
                // L33: MOVE 'B' TO WS-GRADE
                wsGrade.store("B");
            } else {
                // L35: IF WS-AVERAGE >= 70
                if (wsAverage.value().compareTo(CobolMath.decimal("70")) >= 0) {
                    // L36: MOVE 'C' TO WS-GRADE
                    wsGrade.store("C");
                } else {
                    // L38: IF WS-AVERAGE IS LESS THAN 60
                    if (wsAverage.value().compareTo(CobolMath.decimal("60")) < 0) {
                        // L39: MOVE 'F' TO WS-GRADE
                        wsGrade.store("F");
                    } else {
                        // L41: MOVE 'D' TO WS-GRADE
                        wsGrade.store("D");
                    }
                }
            }
        }
        // L46: IF WS-GRADE EQUAL TO 'A' OR WS-GRADE = 'B'
        if (CobolAlphanumeric.compare(wsGrade.value(),
                "A") == 0 || CobolAlphanumeric.compare(wsGrade.value(), "B") == 0) {
            // L47: MOVE 'EXCELLENT' TO WS-REMARK
            wsRemark.store("EXCELLENT");
        } else {
            // L49: IF ( WS-GRADE NOT = 'F' ) AND NOT WS-AVERAGE < 60
            if (CobolAlphanumeric.compare(wsGrade.value(), "F") != 0 && !(wsAverage.value()
                    .compareTo(CobolMath.decimal("60")) < 0)) {
                // L50: MOVE 'PASSED' TO WS-REMARK
                wsRemark.store("PASSED");
            } else {
                // L52: MOVE 'NEEDS IMPROVEMENT' TO WS-REMARK
                wsRemark.store("NEEDS IMPROVEMENT");
            }
        }
        // L55: IF WS-TOTAL <= 0
        if (wsTotal.value().compareTo(CobolMath.decimal("0")) <= 0) {
            // L56: DISPLAY 'NO SCORES ENTERED'
            CobolIO.display("NO SCORES ENTERED");
        }
        // L58: DISPLAY 'AVERAGE: ' WS-AVERAGE
        CobolIO.display("AVERAGE: ", wsAverage);
        // L59: DISPLAY 'GRADE:   ' WS-GRADE
        CobolIO.display("GRADE:   ", wsGrade);
        // L60: DISPLAY 'REMARK:  ' WS-REMARK
        CobolIO.display("REMARK:  ", wsRemark);
        // L61: STOP RUN
        StopRun.raise();
    }
}
