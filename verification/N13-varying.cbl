       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-N13-VARYING.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 I PIC 9.
       01 CNT PIC 99 VALUE 0.
       01 J PIC 9.
       01 ST PIC 9 VALUE 1.
       01 K PIC 9.
       PROCEDURE DIVISION.
       MAIN-PARA.
           PERFORM VARYING I FROM 1 BY 4 UNTIL I = 3 OR CNT >= 9
               ADD 1 TO CNT
               DISPLAY 'I [' I ']'
           END-PERFORM
           DISPLAY 'AFTER-I [' I '] CNT [' CNT ']'
           PERFORM VARYING K FROM 2.7 BY 1 UNTIL K > 4
               DISPLAY 'K [' K ']'
           END-PERFORM
           MOVE 0 TO CNT
           PERFORM VARYING J FROM 0 BY ST UNTIL J > 5 OR CNT >= 9
               ADD 1 TO CNT
               ADD 2 TO ST
               DISPLAY 'J [' J ']'
           END-PERFORM
           DISPLAY 'AFTER-J [' J ']'
           STOP RUN.
