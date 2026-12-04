       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N6-ROLES-ADD.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 A PIC 99 VALUE 3.
       01 B PIC 99 VALUE 5.
       01 C1 PIC 99 VALUE 10.
       01 D1 PIC 99 VALUE 20.
       01 D2 PIC 99 VALUE 30.
       01 E PIC 99 VALUE 0.
       01 P PIC 99 VALUE 3.
       01 Q PIC 99 VALUE 5.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ADD A B TO C1
           DISPLAY 'ADD-TO [' C1 ']'
           ADD A B TO D1 D2
           DISPLAY 'ADD-TO-2 [' D1 '][' D2 ']'
           ADD A B GIVING E
           DISPLAY 'ADD-GIVING [' E ']'
           ADD P TO P Q
           DISPLAY 'ADD-SELF [' P '][' Q ']'
           STOP RUN.
