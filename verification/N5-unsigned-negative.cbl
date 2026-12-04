       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N5-UNSIGNED-NEGATIVE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC S99 VALUE -5.
       01 U1 PIC 99 VALUE 2.
       01 U2 PIC 99 VALUE 2.
       01 U3 PIC 99 VALUE 3.
       01 U4 PIC 99 VALUE 10.
       01 U5 PIC 99 VALUE 0.
       01 U6 PIC 9 VALUE 0.
       01 U7 PIC 9 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ADD A TO U1
           DISPLAY 'ADD [' U1 ']'
           SUBTRACT 7 FROM U2
           DISPLAY 'SUBTRACT [' U2 ']'
           MULTIPLY A BY U3
           DISPLAY 'MULTIPLY [' U3 ']'
           DIVIDE A INTO U4
           DISPLAY 'DIVIDE [' U4 ']'
           COMPUTE U5 = 2 - 9
           DISPLAY 'COMPUTE [' U5 ']'
           COMPUTE U6 ROUNDED = -2.5
           DISPLAY 'COMPUTE-ROUNDED [' U6 ']'
           COMPUTE U7 = -2.5
           DISPLAY 'COMPUTE-TRUNC [' U7 ']'
           STOP RUN.
