       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N20-DIVIDE-IN-CONDITION.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 Z PIC 9 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           IF 1 / Z > 0
               DISPLAY 'GT TRUE'
           ELSE
               DISPLAY 'GT FALSE'
           END-IF
           IF 1 / Z = 0
               DISPLAY 'EQ TRUE'
           ELSE
               DISPLAY 'EQ FALSE'
           END-IF
           IF NOT 1 / Z > 0
               DISPLAY 'NOT-GT TRUE'
           ELSE
               DISPLAY 'NOT-GT FALSE'
           END-IF
           DISPLAY 'AFTER'
           STOP RUN.
