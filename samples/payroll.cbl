      *================================================================
      * PAYROLL: gross pay with time-and-a-half overtime above 40 hours,
      * a 12 percent deduction, and the resulting net pay.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. PAYROLL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-EMPLOYEE.
           05  WS-NAME             PIC X(20) VALUE SPACES.
           05  WS-HOURS            PIC 99V9.
           05  WS-RATE             PIC 9(3)V99.
       01  WS-PAY.
           05  WS-REGULAR-HOURS    PIC 99V9.
           05  WS-OVERTIME-HOURS   PIC 99V9 VALUE ZERO.
           05  WS-OVERTIME-RATE    PIC 9(4)V99.
           05  WS-REGULAR-PAY      PIC 9(5)V99.
           05  WS-OVERTIME-PAY     PIC 9(5)V99 VALUE ZERO.
           05  WS-GROSS            PIC 9(6)V99.
           05  WS-DEDUCTION        PIC 9(5)V99.
           05  WS-NET              PIC S9(6)V99.
       77  WS-STANDARD-HOURS       PIC 99 VALUE 40.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY 'EMPLOYEE NAME: ' WITH NO ADVANCING
           ACCEPT WS-NAME
           DISPLAY 'HOURS WORKED: ' WITH NO ADVANCING
           ACCEPT WS-HOURS
           DISPLAY 'HOURLY RATE: ' WITH NO ADVANCING
           ACCEPT WS-RATE
           IF WS-HOURS GREATER THAN WS-STANDARD-HOURS
               MOVE WS-STANDARD-HOURS TO WS-REGULAR-HOURS
               SUBTRACT WS-STANDARD-HOURS FROM WS-HOURS
                   GIVING WS-OVERTIME-HOURS
               MULTIPLY WS-RATE BY 1.5 GIVING WS-OVERTIME-RATE ROUNDED
               MULTIPLY WS-OVERTIME-HOURS BY WS-OVERTIME-RATE
                   GIVING WS-OVERTIME-PAY ROUNDED
           ELSE
               MOVE WS-HOURS TO WS-REGULAR-HOURS
               MOVE ZERO TO WS-OVERTIME-HOURS WS-OVERTIME-PAY
           END-IF
           MULTIPLY WS-REGULAR-HOURS BY WS-RATE
               GIVING WS-REGULAR-PAY ROUNDED
           ADD WS-REGULAR-PAY WS-OVERTIME-PAY GIVING WS-GROSS
           COMPUTE WS-DEDUCTION ROUNDED = WS-GROSS * 0.12
           MOVE WS-GROSS TO WS-NET
           SUBTRACT WS-DEDUCTION FROM WS-NET
           DISPLAY 'EMPLOYEE:      ' WS-NAME
           DISPLAY 'REGULAR PAY:   ' WS-REGULAR-PAY
           DISPLAY 'OVERTIME PAY:  ' WS-OVERTIME-PAY
           DISPLAY 'GROSS PAY:     ' WS-GROSS.
           IF WS-NET IS POSITIVE
               DISPLAY 'NET PAY:       ' WS-NET.
           IF WS-NET IS ZERO
               DISPLAY 'NO PAY THIS PERIOD'.
           GOBACK.
