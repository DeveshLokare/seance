       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N20D-DIVIDE-ZERO-ARITH.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 Z PIC 9 VALUE 0.
       01 X PIC S99 VALUE 42.
       PROCEDURE DIVISION.
       MAIN-PARA.
           IF 1 / Z > -5
               DISPLAY 'GT-NEG TRUE'
           ELSE
               DISPLAY 'GT-NEG FALSE'
           END-IF
           IF 3 / Z > 1 / Z
               DISPLAY 'Q-GT-Q TRUE'
           ELSE
               DISPLAY 'Q-GT-Q FALSE'
           END-IF
           IF 1 / Z - 1 / Z = 0
               DISPLAY 'Q-MINUS-Q TRUE'
           ELSE
               DISPLAY 'Q-MINUS-Q FALSE'
           END-IF
           IF 1 / Z * 0 = 0
               DISPLAY 'Q-TIMES-0 TRUE'
           ELSE
               DISPLAY 'Q-TIMES-0 FALSE'
           END-IF
           IF 1 / Z * -1 < 0
               DISPLAY 'Q-TIMES-NEG TRUE'
           ELSE
               DISPLAY 'Q-TIMES-NEG FALSE'
           END-IF
           IF X = 1 / Z
               DISPLAY 'X-EQ-Q TRUE'
           ELSE
               DISPLAY 'X-EQ-Q FALSE'
           END-IF
           IF X < 1 / Z
               DISPLAY 'X-LT-Q TRUE'
           ELSE
               DISPLAY 'X-LT-Q FALSE'
           END-IF
           IF 1 / Z IS NEGATIVE
               DISPLAY 'NEGATIVE TRUE'
           ELSE
               DISPLAY 'NEGATIVE FALSE'
           END-IF
           IF 7 / Z + 1 / 2 > 0
               DISPLAY 'MIXED TRUE'
           ELSE
               DISPLAY 'MIXED FALSE'
           END-IF
           STOP RUN.
