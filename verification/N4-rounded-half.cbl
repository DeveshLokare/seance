       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N4-ROUNDED-HALF.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC S9.
       01 A2 PIC S9.
       01 B PIC V99.
       01 C PIC SV99.
       01 D PIC 9V99.
       01 E PIC 9.
       01 F PIC 9.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE A ROUNDED = 2.5
           COMPUTE A2 ROUNDED = -2.5
           COMPUTE B ROUNDED = 0.125
           COMPUTE C ROUNDED = -0.125
           COMPUTE D ROUNDED = 9.995
           ADD 1.5 TO E ROUNDED F
           DISPLAY 'A [' A ']'
           DISPLAY 'A2 [' A2 ']'
           DISPLAY 'B [' B ']'
           DISPLAY 'C [' C ']'
           DISPLAY 'D [' D ']'
           DISPLAY 'E [' E ']'
           DISPLAY 'F [' F ']'
           STOP RUN.
