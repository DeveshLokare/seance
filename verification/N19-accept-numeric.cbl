       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N19-ACCEPT-NUMERIC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 N PIC S9(5)V99.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ACCEPT N
           DISPLAY '+5 [' N ']'
           ACCEPT N
           DISPLAY 'SPACES [' N ']'
           ACCEPT N
           DISPLAY '.5 [' N ']'
           ACCEPT N
           DISPLAY '5. [' N ']'
           ACCEPT N
           DISPLAY '007 [' N ']'
           ACCEPT N
           DISPLAY '1,5 [' N ']'
           ACCEPT N
           DISPLAY '--5 [' N ']'
           ACCEPT N
           DISPLAY '1E3 [' N ']'
           ACCEPT N
           DISPLAY 'LONG [' N ']'
           ACCEPT N
           DISPLAY '-0 [' N ']'
           STOP RUN.
