       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N20C-DIVIDE-ZERO-MORE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 Z PIC 9 VALUE 0.
       01 Y PIC 99 VALUE 42.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE Y = 5 / Z + 1
           DISPLAY 'COMPUTE-PLUS [' Y ']'
           IF -1 / Z < 0
               DISPLAY 'NEG-LT TRUE'
           ELSE
               DISPLAY 'NEG-LT FALSE'
           END-IF
           IF 0 / Z = 0
               DISPLAY 'ZERO-EQ TRUE'
           ELSE
               DISPLAY 'ZERO-EQ FALSE'
           END-IF
           IF 5 / Z = 5
               DISPLAY 'FIVE-EQ TRUE'
           ELSE
               DISPLAY 'FIVE-EQ FALSE'
           END-IF
           IF 5 / Z > 100000
               DISPLAY 'BIG-GT TRUE'
           ELSE
               DISPLAY 'BIG-GT FALSE'
           END-IF
           IF 1 / Z + 1 > 0
               DISPLAY 'PLUS-GT TRUE'
           ELSE
               DISPLAY 'PLUS-GT FALSE'
           END-IF
           IF 1 / Z IS POSITIVE
               DISPLAY 'POSITIVE TRUE'
           ELSE
               DISPLAY 'POSITIVE FALSE'
           END-IF
           IF 1 / Z IS ZERO
               DISPLAY 'ZERO TRUE'
           ELSE
               DISPLAY 'ZERO FALSE'
           END-IF
           IF 1 / Z < 0
               DISPLAY 'LT TRUE'
           ELSE
               DISPLAY 'LT FALSE'
           END-IF
           IF Y / Z > 0
               DISPLAY 'Y-GT TRUE'
           ELSE
               DISPLAY 'Y-GT FALSE'
           END-IF
           IF 1 / Z > 0 AND 2 / Z > 0
               DISPLAY 'AND TRUE'
           ELSE
               DISPLAY 'AND FALSE'
           END-IF
           IF 1 / 3 > 0
               DISPLAY 'AFTER-FIRST TRUE'
           ELSE
               DISPLAY 'AFTER-FIRST FALSE'
           END-IF
           STOP RUN.
