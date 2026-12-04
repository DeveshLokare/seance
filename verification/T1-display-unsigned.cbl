       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T1-DISPLAY-UNSIGNED.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC 9(3)V99 VALUE 12.5.
       01 B PIC V99 VALUE 0.5.
       01 C PIC 9(3) VALUE 7.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DISPLAY 'A [' A ']'
           DISPLAY 'B [' B ']'
           DISPLAY 'C [' C ']'
           STOP RUN.
