       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N18E-POWER-ITEMS.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 B3 PIC 9 VALUE 3.
       01 T PIC 99 VALUE 10.
       01 T2 PIC 9 VALUE 2.
       01 R1 PIC S9(18) VALUE 7.
       01 R2 PIC S9(18) VALUE 7.
       01 R3 PIC S9(18) VALUE 7.
       01 R4 PIC S9(18) VALUE 7.
       01 R5 PIC S9(18) VALUE 7.
       01 R6 PIC S9(18) VALUE 7.
       01 R7 PIC S9(18) VALUE 7.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE R1 = B3 ** 40
           COMPUTE R2 = B3 ** 41
           COMPUTE R3 = T ** 19
           COMPUTE R4 = T2 ** 64
           COMPUTE R5 = (1 + 1) ** 64
           COMPUTE R6 = 2.0 ** 64
           COMPUTE R7 = 3 ** 40
           DISPLAY 'R1 [' R1 ']'
           DISPLAY 'R2 [' R2 ']'
           DISPLAY 'R3 [' R3 ']'
           DISPLAY 'R4 [' R4 ']'
           DISPLAY 'R5 [' R5 ']'
           DISPLAY 'R6 [' R6 ']'
           DISPLAY 'R7 [' R7 ']'
           STOP RUN.
