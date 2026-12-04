       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N3-MOVE-TO-ALNUM.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 N PIC 9(5) VALUE 42.
       01 T1 PIC X(8).
       01 T2 PIC X(3).
       01 T3 PIC X(5).
       01 T4 PIC X(5).
       01 T5 PIC X(4) VALUE 'XXXX'.
       01 T6 PIC X(4) VALUE 'XXXX'.
       01 Z PIC 9(3) VALUE 55.
       PROCEDURE DIVISION.
       MAIN-PARA.
           MOVE N TO T1
           MOVE N TO T2
           MOVE 007 TO T3
           MOVE 42 TO T4
           MOVE ZERO TO T5
           MOVE SPACES TO T6
           MOVE ZERO TO Z
           DISPLAY 'T1 [' T1 ']'
           DISPLAY 'T2 [' T2 ']'
           DISPLAY 'T3 [' T3 ']'
           DISPLAY 'T4 [' T4 ']'
           DISPLAY 'T5 [' T5 ']'
           DISPLAY 'T6 [' T6 ']'
           DISPLAY 'Z [' Z ']'
           STOP RUN.
