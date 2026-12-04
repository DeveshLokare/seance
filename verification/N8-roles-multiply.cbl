       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N8-ROLES-MULTIPLY.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC 99 VALUE 3.
       01 B PIC 99 VALUE 5.
       01 C PIC 999 VALUE 0.
       01 D PIC 99V9 VALUE 2.5.
       01 E PIC 99V9 VALUE 4.
       PROCEDURE DIVISION.
       MAIN-PARA.
           MULTIPLY A BY B
           DISPLAY 'BY [' A '][' B ']'
           MULTIPLY A BY D GIVING C
           DISPLAY 'GIVING [' A '][' D '][' C ']'
           MULTIPLY D BY E
           DISPLAY 'BY-2 [' D '][' E ']'
           STOP RUN.
