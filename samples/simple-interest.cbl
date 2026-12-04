      *================================================================
      * SIMPLE-INTEREST: interest = principal * rate * years / 100
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. SIMPLE-INTEREST.
       AUTHOR. SEANCE SAMPLES.
       ENVIRONMENT DIVISION.
       CONFIGURATION SECTION.
       SOURCE-COMPUTER. GNUCOBOL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-LOAN.
           05  WS-PRINCIPAL      PIC 9(7)V99 VALUE ZERO.
           05  WS-RATE           PIC 99V99   VALUE ZEROS.
           05  WS-YEARS          PIC 99      VALUE ZEROES.
       01  WS-RESULTS.
           05  WS-INTEREST       PIC 9(9)V99 VALUE 0.
           05  WS-TOTAL          PIC 9(9)V99 VALUE 0.
       77  WS-TITLE              PIC X(20)   VALUE 'SIMPLE INTEREST'.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY WS-TITLE
           DISPLAY 'PRINCIPAL: ' WITH NO ADVANCING
           ACCEPT WS-PRINCIPAL
           DISPLAY 'ANNUAL RATE IN PERCENT: ' WITH NO ADVANCING
           ACCEPT WS-RATE
           DISPLAY 'YEARS: ' WITH NO ADVANCING
           ACCEPT WS-YEARS
           COMPUTE WS-INTEREST ROUNDED =
               WS-PRINCIPAL * WS-RATE * WS-YEARS / 100
           ADD WS-PRINCIPAL WS-INTEREST GIVING WS-TOTAL
           DISPLAY 'INTEREST: ' WS-INTEREST
           DISPLAY 'TOTAL:    ' WS-TOTAL
           STOP RUN.
