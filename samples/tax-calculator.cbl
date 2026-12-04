      *================================================================
      * TAX-CALCULATOR: progressive income tax with a dependent
      * allowance, a bracket surcharge and the monthly withholding.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. TAX-CALCULATOR.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-INCOME-DATA.
           05  WS-INCOME         PIC 9(7)V99.
           05  WS-DEPENDENTS     PIC 9.
       01  WS-TAX-DATA.
           05  WS-ALLOWANCE      PIC 9(6)V99 VALUE 0.
           05  WS-TAXABLE        PIC S9(7)V99 VALUE 0.
           05  WS-TAX            PIC 9(7)V99 VALUE 0.
           05  WS-SURCHARGE      PIC 9(6)V99 VALUE 0.
           05  WS-MONTHLY-TAX    PIC 9(6)V99 VALUE 0.
           05  WS-EFFECTIVE      PIC 99V99   VALUE 0.
           05  WS-BRACKET        PIC 9       VALUE 0.
           05  WS-STAR           PIC 9       VALUE 0.
       77  WS-MONTHS             PIC 99      VALUE 12.
       77  WS-PER-DEPENDENT      PIC 9(4)    VALUE 2500.
       PROCEDURE DIVISION.
       MAIN-PARA.
           PERFORM READ-INPUT
           PERFORM ADD-ALLOWANCE WS-DEPENDENTS TIMES
           COMPUTE WS-TAXABLE = WS-INCOME - WS-ALLOWANCE - 10000
           IF WS-TAXABLE IS NOT POSITIVE
               MOVE ZERO TO WS-TAXABLE WS-TAX
           ELSE
               PERFORM CALC-TAX
           END-IF
           COMPUTE WS-SURCHARGE ROUNDED =
               WS-TAX * 0.01 * WS-BRACKET ** 2
           IF WS-DEPENDENTS <= 2
               CONTINUE
           ELSE
               DIVIDE 2 INTO WS-SURCHARGE ROUNDED
           END-IF
           ADD WS-SURCHARGE TO WS-TAX
           DIVIDE WS-TAX BY WS-MONTHS GIVING WS-MONTHLY-TAX ROUNDED
           IF WS-INCOME > ZERO
               COMPUTE WS-EFFECTIVE ROUNDED = WS-TAX * 100 / WS-INCOME.
           DISPLAY 'TAXABLE INCOME: ' WS-TAXABLE
           DISPLAY 'ANNUAL TAX:     ' WS-TAX
           DISPLAY 'MONTHLY TAX:    ' WS-MONTHLY-TAX
           DISPLAY 'EFFECTIVE RATE: ' WS-EFFECTIVE
           DISPLAY 'BRACKET: ' WITH NO ADVANCING
           PERFORM SHOW-STAR
               VARYING WS-STAR FROM 1 BY 1 UNTIL WS-STAR > WS-BRACKET
           DISPLAY SPACE
           PERFORM 3 TIMES
               DISPLAY '-' WITH NO ADVANCING
           END-PERFORM
           DISPLAY SPACE
           IF WS-BRACKET NOT = 0
               DISPLAY 'TAX IS DUE'
           END-IF
           STOP RUN.
       READ-INPUT.
           DISPLAY 'ANNUAL INCOME: ' WITH NO ADVANCING
           ACCEPT WS-INCOME
           DISPLAY 'DEPENDENTS: ' WITH NO ADVANCING
           ACCEPT WS-DEPENDENTS.
       ADD-ALLOWANCE.
           ADD WS-PER-DEPENDENT TO WS-ALLOWANCE.
       CALC-TAX.
           IF WS-TAXABLE LESS 40000
               COMPUTE WS-TAX ROUNDED = WS-TAXABLE * 0.10
               MOVE 1 TO WS-BRACKET
           ELSE
               IF WS-TAXABLE GREATER 100000
                   COMPUTE WS-TAX ROUNDED =
                       16000 + (WS-TAXABLE - 100000) * 0.30
                   MOVE 3 TO WS-BRACKET
               ELSE
                   COMPUTE WS-TAX ROUNDED =
                       4000 + (WS-TAXABLE - 40000) * 0.20
                   MOVE 2 TO WS-BRACKET
               END-IF
           END-IF.
       SHOW-STAR.
           DISPLAY '*' WITH NO ADVANCING.
