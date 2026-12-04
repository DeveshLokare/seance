       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N18C-UNARY-MINUS-POWER.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 X PIC S9 VALUE 2.
       01 R1 PIC S99.
       01 R2 PIC S99.
       01 R3 PIC S99.
       01 R4 PIC S99.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE R1 = - X ** 2
           COMPUTE R2 = -X ** 2
           COMPUTE R3 = - (X ** 2)
           COMPUTE R4 = (- X) ** 2
           DISPLAY 'MINUS-X-POW [' R1 ']'
           DISPLAY 'MINUS-X-POW-NOSPACE [' R2 ']'
           DISPLAY 'MINUS-PAREN-POW [' R3 ']'
           DISPLAY 'PAREN-MINUS-POW [' R4 ']'
           STOP RUN.
