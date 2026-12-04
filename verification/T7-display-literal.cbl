       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T7-DISPLAY-LITERAL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 DUMMY PIC 9 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY 'T7 [' 12.50 ']'
           DISPLAY 'T7 [' -3 ']'
           DISPLAY 'T7 [' 007 ']'
           DISPLAY 'T7 [' +4.0 ']'
           DISPLAY 'T7 [' 0.5 ']'
           DISPLAY 'T7 [' ZERO ']'
           DISPLAY 'T7 [' SPACES ']'
           STOP RUN.
