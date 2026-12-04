       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T8-ROUNDED-NEGATIVE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 S PIC S9.
       01 S2 PIC S9.
       01 S3 PIC S9.
       01 S4 PIC S9.
       PROCEDURE DIVISION.
       MAIN-PARA.
           COMPUTE S ROUNDED = -2.5
           COMPUTE S2 = -2.5
           COMPUTE S3 ROUNDED = 2.5
           COMPUTE S4 = 2.5
           DISPLAY 'NEG-ROUNDED [' S ']'
           DISPLAY 'NEG-TRUNC [' S2 ']'
           DISPLAY 'POS-ROUNDED [' S3 ']'
           DISPLAY 'POS-TRUNC [' S4 ']'
           STOP RUN.
