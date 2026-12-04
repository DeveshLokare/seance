       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N11-ALNUM-COMPARE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC X(4) VALUE 'AB'.
       01 B PIC X(3) VALUE '000'.
       01 C PIC X(3) VALUE SPACES.
       01 D PIC X(3) VALUE 'ABC'.
       PROCEDURE DIVISION.
       MAIN-PARA.
           IF 'AB' = 'AB  '
               DISPLAY 'C1 TRUE'
           ELSE
               DISPLAY 'C1 FALSE'
           END-IF
           IF A = 'AB'
               DISPLAY 'C2 TRUE'
           ELSE
               DISPLAY 'C2 FALSE'
           END-IF
           IF 'a' > 'B'
               DISPLAY 'C3 TRUE'
           ELSE
               DISPLAY 'C3 FALSE'
           END-IF
           IF B = ZERO
               DISPLAY 'C4 TRUE'
           ELSE
               DISPLAY 'C4 FALSE'
           END-IF
           IF C = SPACES
               DISPLAY 'C5 TRUE'
           ELSE
               DISPLAY 'C5 FALSE'
           END-IF
           IF D > A
               DISPLAY 'C6 TRUE'
           ELSE
               DISPLAY 'C6 FALSE'
           END-IF
           IF A = D
               DISPLAY 'C7 TRUE'
           ELSE
               DISPLAY 'C7 FALSE'
           END-IF
           IF C = ZERO
               DISPLAY 'C8 TRUE'
           ELSE
               DISPLAY 'C8 FALSE'
           END-IF
           STOP RUN.
