       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T6-ACCEPT-INVALID.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 N1 PIC 9(3) VALUE 111.
       01 N2 PIC 9(3) VALUE 222.
       01 N3 PIC 9(3) VALUE 333.
       01 N4 PIC 9(3) VALUE 444.
       01 A1 PIC X(5) VALUE 'KEEP1'.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ACCEPT N1
           ACCEPT N2
           ACCEPT N3
           ACCEPT N4
           ACCEPT A1
           DISPLAY 'ABC [' N1 ']'
           DISPLAY '4.5X [' N2 ']'
           DISPLAY 'EMPTY [' N3 ']'
           DISPLAY 'EOF-NUM [' N4 ']'
           DISPLAY 'EOF-ALNUM [' A1 ']'
           STOP RUN.
