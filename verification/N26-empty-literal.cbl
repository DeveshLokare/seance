       IDENTIFICATION DIVISION.
       PROGRAM-ID. N26-EMPTY-LITERAL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       77 X PIC X(3) VALUE 'ABC'.
       PROCEDURE DIVISION.
           DISPLAY 'A' '' 'B'
           DISPLAY '[' '' ']'
           MOVE '' TO X
           DISPLAY '[' X ']'
           IF X = '' DISPLAY 'EQ' END-IF
           DISPLAY '' WITH NO ADVANCING
           DISPLAY '|'
           STOP RUN.