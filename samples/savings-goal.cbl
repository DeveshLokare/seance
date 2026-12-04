      *================================================================
      * SAVINGS-GOAL: counts the months of deposits plus monthly
      * interest needed to reach a savings goal (at most 600 months).
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. SAVINGS-GOAL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-PLAN.
           05  WS-GOAL           PIC 9(7)V99.
           05  WS-DEPOSIT        PIC 9(5)V99.
           05  WS-RATE           PIC 99V99.
       01  WS-STATE.
           05  WS-BALANCE        PIC 9(9)V99 VALUE ZERO.
           05  WS-INTEREST       PIC 9(7)V99 VALUE ZERO.
           05  WS-MONTHS         PIC 999     VALUE ZERO.
           05  WS-MONTH-RATE     PIC 9V9(6).
           05  WS-SHORTFALL      PIC S9(9)V99.
           05  WS-COUNTER        PIC 9       VALUE ZERO.
       77  WS-MAX-MONTHS         PIC 999     VALUE 600.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY 'SAVINGS GOAL: ' WITH NO ADVANCING
           ACCEPT WS-GOAL
           DISPLAY 'MONTHLY DEPOSIT: ' WITH NO ADVANCING
           ACCEPT WS-DEPOSIT
           DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING
           ACCEPT WS-RATE
           COMPUTE WS-MONTH-RATE = WS-RATE / 1200
           PERFORM SAVE-ONE-MONTH
               UNTIL WS-BALANCE >= WS-GOAL OR WS-MONTHS = WS-MAX-MONTHS
           COMPUTE WS-SHORTFALL = WS-GOAL - WS-BALANCE
           IF WS-SHORTFALL IS NEGATIVE OR WS-SHORTFALL IS ZERO
               DISPLAY 'GOAL REACHED IN ' WS-MONTHS ' MONTHS'
           ELSE
               DISPLAY 'GOAL NOT REACHED AFTER ' WS-MONTHS ' MONTHS'
           END-IF
           PERFORM UNTIL WS-COUNTER NOT LESS THAN 3
               ADD 1 TO WS-COUNTER
               DISPLAY 'KEEP SAVING ' WS-COUNTER
           END-PERFORM
           DISPLAY 'FINAL BALANCE: ' WS-BALANCE
           GOBACK.
       SAVE-ONE-MONTH.
           MULTIPLY WS-BALANCE BY WS-MONTH-RATE GIVING WS-INTEREST
           ADD WS-DEPOSIT WS-INTEREST TO WS-BALANCE
           ADD 1 TO WS-MONTHS.
