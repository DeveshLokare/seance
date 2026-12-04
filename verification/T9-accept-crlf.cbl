       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T9-ACCEPT-CRLF.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 X PIC X(10).
       01 N PIC 9(3)V99.
       01 M PIC 9(3)V99.
       01 U PIC 9(3).
       PROCEDURE DIVISION.
       MAIN-PARA.
           ACCEPT X
           ACCEPT N
           ACCEPT M
           ACCEPT U
           DISPLAY 'X [' X ']'
           DISPLAY 'N [' N ']'
           DISPLAY 'M [' M ']'
           DISPLAY 'U [' U ']'
           STOP RUN.
