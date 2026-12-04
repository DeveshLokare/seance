       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N9-ROLES-DIVIDE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC 99 VALUE 8.
       01 B PIC 99V9 VALUE 20.
       01 B2 PIC 99V9 VALUE 20.
       01 C PIC 99V9 VALUE 0.
       01 D PIC 99V9 VALUE 0.
       01 E PIC 99V9 VALUE 0.
       01 R PIC 9V9 VALUE 0.
       01 R2 PIC 9V9 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DIVIDE A INTO B
           DISPLAY 'INTO [' B ']'
           DIVIDE A INTO B2 GIVING C
           DISPLAY 'INTO-GIVING [' B2 '][' C ']'
           DIVIDE B2 BY A GIVING D
           DISPLAY 'B-BY-A [' D ']'
           DIVIDE A BY B2 GIVING E
           DISPLAY 'A-BY-B [' E ']'
           DIVIDE 7 BY 8 GIVING R ROUNDED
           DISPLAY 'ROUNDED [' R ']'
           DIVIDE 7 BY 8 GIVING R2
           DISPLAY 'TRUNC [' R2 ']'
           STOP RUN.
