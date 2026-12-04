       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T3-OVERFLOW.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 X PIC 99 VALUE 95.
       01 S PIC S99 VALUE 10.
       01 Z PIC 99 VALUE 50.
       01 W PIC 9(3) VALUE 500.
       01 Q PIC 99 VALUE 0.
       01 T PIC 99 VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           ADD 10 TO X
           DISPLAY 'ADD [' X ']'
           SUBTRACT 150 FROM S
           DISPLAY 'SUBTRACT [' S ']'
           MULTIPLY 20 BY Z
           DISPLAY 'MULTIPLY [' Z ']'
           DIVIDE 2 INTO W GIVING Q
           DISPLAY 'DIVIDE [' Q ']'
           COMPUTE T = 60 * 2
           DISPLAY 'COMPUTE [' T ']'
           STOP RUN.
