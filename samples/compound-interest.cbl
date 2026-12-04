      *================================================================
      * COMPOUND-INTEREST: balance = principal * (1 + rate/100) ** years
      * The power is computed by repeated multiplication in a PERFORM.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. COMPOUND-INTEREST.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-INPUT.
           05  WS-PRINCIPAL      PIC 9(7)V99.
           05  WS-RATE           PIC 99V99.
           05  WS-YEARS          PIC 9.
       01  WS-WORK.
           05  WS-GROWTH         PIC 9V9(6).
           05  WS-FACTOR         PIC 9(3)V9(6) VALUE 1.
           05  WS-BALANCE        PIC 9(11)V99.
           05  WS-EARNED         PIC 9(11)V99.
           05  WS-YEAR           PIC 99.
       PROCEDURE DIVISION.
           PERFORM READ-INPUT.
           DIVIDE WS-RATE BY 100 GIVING WS-GROWTH.
           ADD 1 TO WS-GROWTH.
           PERFORM APPLY-ONE-YEAR WS-YEARS TIMES.
           MULTIPLY WS-PRINCIPAL BY WS-FACTOR GIVING WS-BALANCE ROUNDED.
           SUBTRACT WS-PRINCIPAL FROM WS-BALANCE GIVING WS-EARNED.
           PERFORM SHOW-YEARS.
           DISPLAY 'FINAL BALANCE:   ' WS-BALANCE.
           DISPLAY 'INTEREST EARNED: ' WS-EARNED.
           STOP RUN.
       READ-INPUT.
           DISPLAY 'PRINCIPAL: ' WITH NO ADVANCING.
           ACCEPT WS-PRINCIPAL.
           DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING.
           ACCEPT WS-RATE.
           DISPLAY 'YEARS (0-9): ' WITH NO ADVANCING.
           ACCEPT WS-YEARS.
       APPLY-ONE-YEAR.
           MULTIPLY WS-GROWTH BY WS-FACTOR.
       SHOW-YEARS.
           PERFORM VARYING WS-YEAR FROM 1 BY 1 UNTIL WS-YEAR > WS-YEARS
               DISPLAY 'COMPOUNDED YEAR ' WS-YEAR
           END-PERFORM.
