       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T2-DISPLAY-SIGNED.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC S9(3) VALUE -5.
       01 B PIC S9(3) VALUE 5.
       01 C PIC S9(3) VALUE 0.
       01 D PIC S9(3)V99 VALUE -1.25.
       01 E PIC SV99 VALUE -0.5.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY 'A [' A ']'
           DISPLAY 'B [' B ']'
           DISPLAY 'C [' C ']'
           DISPLAY 'D [' D ']'
           DISPLAY 'E [' E ']'
           STOP RUN.
