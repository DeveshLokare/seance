      *================================================================
      * GRADE-CALCULATOR: averages three scores and assigns a letter
      * grade with nested IF statements.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. GRADE-CALCULATOR.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-SCORES.
           05  WS-SCORE-1        PIC 999.
           05  WS-SCORE-2        PIC 999.
           05  WS-SCORE-3        PIC 999.
       01  WS-RESULT.
           05  WS-TOTAL          PIC 9(4)   VALUE ZERO.
           05  WS-AVERAGE        PIC 999V99 VALUE ZERO.
           05  WS-GRADE          PIC X      VALUE SPACE.
           05  WS-REMARK         PIC X(20)  VALUE SPACES.
       77  WS-SUBJECTS           PIC 9      VALUE 3.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ACCEPT WS-SCORE-1
           ACCEPT WS-SCORE-2
           ACCEPT WS-SCORE-3
           IF WS-SCORE-1 > 100 OR WS-SCORE-2 > 100 OR WS-SCORE-3 > 100
               DISPLAY 'WARNING: A SCORE IS ABOVE 100'
           END-IF
           ADD WS-SCORE-1 WS-SCORE-2 WS-SCORE-3 TO WS-TOTAL
           DIVIDE WS-SUBJECTS INTO WS-TOTAL GIVING WS-AVERAGE ROUNDED
           IF WS-AVERAGE >= 90
               MOVE 'A' TO WS-GRADE
           ELSE
               IF WS-AVERAGE >= 80
                   MOVE 'B' TO WS-GRADE
               ELSE
                   IF WS-AVERAGE >= 70
                       MOVE 'C' TO WS-GRADE
                   ELSE
                       IF WS-AVERAGE IS LESS THAN 60
                           MOVE 'F' TO WS-GRADE
                       ELSE
                           MOVE 'D' TO WS-GRADE
                       END-IF
                   END-IF
               END-IF
           END-IF
           IF WS-GRADE EQUAL TO 'A' OR WS-GRADE = 'B'
               MOVE 'EXCELLENT' TO WS-REMARK
           ELSE
               IF (WS-GRADE NOT = 'F') AND NOT WS-AVERAGE < 60
                   MOVE 'PASSED' TO WS-REMARK
               ELSE
                   MOVE 'NEEDS IMPROVEMENT' TO WS-REMARK
               END-IF
           END-IF
           IF WS-TOTAL <= 0
               DISPLAY 'NO SCORES ENTERED'
           END-IF
           DISPLAY 'AVERAGE: ' WS-AVERAGE
           DISPLAY 'GRADE:   ' WS-GRADE
           DISPLAY 'REMARK:  ' WS-REMARK
           STOP RUN.
