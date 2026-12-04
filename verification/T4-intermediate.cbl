       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T4-INTERMEDIATE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 X PIC 9V99.
       01 X2 PIC 9V99.
       01 Y PIC S9V9.
       01 R PIC 9V9.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE X = 1 / 3 * 3
           COMPUTE X2 ROUNDED = 1 / 3 * 3
           COMPUTE Y = 10 / 3 * 3
           COMPUTE R ROUNDED = 2 / 3
           DISPLAY 'X [' X ']'
           DISPLAY 'X2 [' X2 ']'
           DISPLAY 'Y [' Y ']'
           DISPLAY 'R [' R ']'
           STOP RUN.
