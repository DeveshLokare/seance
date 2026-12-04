       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N18D-POWER-LARGE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 R1 PIC 9(18) VALUE 7.
       01 R2 PIC 9(18) VALUE 7.
       01 R3 PIC 9(18) VALUE 7.
       01 R4 PIC 9(18) VALUE 7.
       01 R5 PIC 9(18) VALUE 7.
       01 R6 PIC 9(18) VALUE 7.
       01 R7 PIC 9(18) VALUE 7.
       01 R8 PIC 9(18) VALUE 7.
       01 R9 PIC 9(18) VALUE 7.
       01 R10 PIC 9(18) VALUE 7.
       01 R11 PIC 9(18) VALUE 7.
       01 R12 PIC 9(18) VALUE 7.
       01 D1 PIC 9(9)V9(9) VALUE 7.
       01 D2 PIC 9(9)V9(9) VALUE 7.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE R1 = 2 ** 62
           COMPUTE R2 = 2 ** 63
           COMPUTE R3 = 2 ** 64
           COMPUTE R4 = 2 ** 65
           COMPUTE R5 = 3 ** 40
           COMPUTE R6 = 3 ** 41
           COMPUTE R7 = 10 ** 18
           COMPUTE R8 = 10 ** 19
           COMPUTE R9 = 10 ** 20
           COMPUTE R10 = 7 ** 22
           COMPUTE R11 = 7 ** 23
           COMPUTE R12 = 10 ** 17
           COMPUTE D1 = 1.5 ** 40
           COMPUTE D2 = 1.5 ** 100
           DISPLAY 'R1 [' R1 ']'
           DISPLAY 'R2 [' R2 ']'
           DISPLAY 'R3 [' R3 ']'
           DISPLAY 'R4 [' R4 ']'
           DISPLAY 'R5 [' R5 ']'
           DISPLAY 'R6 [' R6 ']'
           DISPLAY 'R7 [' R7 ']'
           DISPLAY 'R8 [' R8 ']'
           DISPLAY 'R9 [' R9 ']'
           DISPLAY 'R10 [' R10 ']'
           DISPLAY 'R11 [' R11 ']'
           DISPLAY 'R12 [' R12 ']'
           DISPLAY 'D1 [' D1 ']'
           DISPLAY 'D2 [' D2 ']'
           STOP RUN.
