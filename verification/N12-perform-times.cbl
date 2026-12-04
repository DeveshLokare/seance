       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N12-PERFORM-TIMES.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 N PIC 9 VALUE 3.
       01 C1 PIC 99 VALUE 0.
       01 S PIC S9 VALUE -3.
       01 C3 PIC 99 VALUE 0.
       01 Z PIC 9 VALUE 0.
       01 C4 PIC 99 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           PERFORM N TIMES
               ADD 1 TO C1
               MOVE 5 TO N
           END-PERFORM
           DISPLAY 'CHANGED-COUNT [' C1 ']'
           PERFORM S TIMES
               ADD 1 TO C3
           END-PERFORM
           DISPLAY 'NEGATIVE-COUNT [' C3 ']'
           PERFORM Z TIMES
               ADD 1 TO C4
           END-PERFORM
           DISPLAY 'ZERO-COUNT [' C4 ']'
           STOP RUN.
