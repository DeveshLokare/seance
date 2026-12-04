       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N2-MOVE-ALNUM.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC X(3).
       01 B PIC X(5).
       01 C PIC X(5) VALUE 'HELLO'.
       01 D PIC X(3).
       01 E PIC X(8).
       PROCEDURE DIVISION.
       MAIN-PARA.
           MOVE 'ABCDEFG' TO A
           MOVE 'AB' TO B
           MOVE C TO D
           MOVE D TO E
           DISPLAY 'A [' A ']'
           DISPLAY 'B [' B ']'
           DISPLAY 'D [' D ']'
           DISPLAY 'E [' E ']'
           STOP RUN.
