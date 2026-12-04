       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N18-POWER.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 R1 PIC 9(5).
       01 R3 PIC 9V99.
       01 R4 PIC S9.
       01 R5 PIC 9(18).
       01 R6 PIC 9(5).
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE R1 = 2 ** 10
           COMPUTE R3 = 1.5 ** 2
           COMPUTE R4 = - 2 ** 2
           COMPUTE R5 = 2 ** 100
           COMPUTE R6 = 10 ** 40
           DISPLAY 'R1 [' R1 ']'
           DISPLAY 'R3 [' R3 ']'
           DISPLAY 'R4 [' R4 ']'
           DISPLAY 'R5 [' R5 ']'
           DISPLAY 'R6 [' R6 ']'
           STOP RUN.
