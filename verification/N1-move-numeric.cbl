       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N1-MOVE-NUMERIC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC 999.
       01 B PIC 9V99.
       01 C PIC S9V99.
       01 D PIC 9.
       01 E PIC S9V99 VALUE 1.
       PROCEDURE DIVISION.
       MAIN-PARA.
           MOVE 12345 TO A
           MOVE 1.239 TO B
           MOVE -1.239 TO C
           MOVE -5 TO D
           MOVE -0.001 TO E
           DISPLAY 'A [' A ']'
           DISPLAY 'B [' B ']'
           DISPLAY 'C [' C ']'
           DISPLAY 'D [' D ']'
           DISPLAY 'E [' E ']'
           STOP RUN.
