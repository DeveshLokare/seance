       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N20B-DIVIDE-IN-UNTIL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 Z PIC 9 VALUE 0.
       01 C PIC 99 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           PERFORM UNTIL 1 / Z = 0 OR C >= 3
               ADD 1 TO C
           END-PERFORM
           DISPLAY 'C [' C ']'
           STOP RUN.
