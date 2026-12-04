       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N19C-ACCEPT-TRUNCATION.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 X PIC X(3).
       01 N PIC 9(3).
       01 M PIC 9(5).
       01 S PIC S9(3).
       PROCEDURE DIVISION.
       MAIN-PARA.
           ACCEPT X
           ACCEPT N
           ACCEPT M
           ACCEPT S
           DISPLAY 'X [' X ']'
           DISPLAY 'N [' N ']'
           DISPLAY 'M [' M ']'
           DISPLAY 'S [' S ']'
           STOP RUN.
