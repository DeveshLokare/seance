      ******************************************************************
      * PROGRAM : SIMPLE-INTEREST
      * PURPOSE : Calculates simple interest and total amount.
      *           Formula: SI = (P * R * T) / 100
      *                    Total Amount = P + SI
      ******************************************************************
       IDENTIFICATION DIVISION.
       PROGRAM-ID. SIMPLE-INTEREST.

       DATA DIVISION.
       WORKING-STORAGE SECTION.
      *    Inputs
       01  WS-PRINCIPAL        PIC 9(9)V99   VALUE ZEROS.
       01  WS-RATE             PIC 9(3)V99   VALUE ZEROS.
       01  WS-TIME             PIC 9(3)V99   VALUE ZEROS.

      *    Results
       01  WS-INTEREST         PIC 9(11)V99  VALUE ZEROS.
       01  WS-TOTAL            PIC 9(12)V99  VALUE ZEROS.

      *    Loop control
       01  WS-AGAIN            PIC X         VALUE 'Y'.

       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY "========================================"
           DISPLAY "       SIMPLE INTEREST CALCULATOR       "
           DISPLAY "========================================"

           PERFORM CALCULATE-PARA
               UNTIL WS-AGAIN = 'N' OR WS-AGAIN = 'n'

           DISPLAY "Thank you for using the calculator!"
           STOP RUN.

       CALCULATE-PARA.
           DISPLAY " "
           DISPLAY "Enter Principal amount:"
           ACCEPT WS-PRINCIPAL

           DISPLAY "Enter Rate of interest (%):"
           ACCEPT WS-RATE

           DISPLAY "Enter Time (in years):"
           ACCEPT WS-TIME

           COMPUTE WS-INTEREST ROUNDED =
               (WS-PRINCIPAL * WS-RATE * WS-TIME) / 100
           COMPUTE WS-TOTAL = WS-PRINCIPAL + WS-INTEREST

           DISPLAY " "
           DISPLAY "---------------- RESULT ----------------"
           DISPLAY "Principal       : " WS-PRINCIPAL
           DISPLAY "Rate (%)        : " WS-RATE
           DISPLAY "Time (years)    : " WS-TIME
           DISPLAY "Simple Interest : " WS-INTEREST
           DISPLAY "Total Amount    : " WS-TOTAL
           DISPLAY "----------------------------------------"

           DISPLAY " "
           DISPLAY "Calculate again? (Y/N):"
           ACCEPT WS-AGAIN.
