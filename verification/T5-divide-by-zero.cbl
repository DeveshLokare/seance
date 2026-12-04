       IDENTIFICATION DIVISION.
       PROGRAM-ID. P-T5-DIVIDE-BY-ZERO.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 Z PIC 9 VALUE 0.
       01 X PIC 99 VALUE 42.
       01 Y PIC 99 VALUE 42.
       01 G PIC 99 VALUE 42.
       01 H PIC 99 VALUE 42.
       01 W PIC 99 VALUE 8.
       PROCEDURE DIVISION.
       MAIN-PARA.
           DIVIDE Z INTO X
           DISPLAY 'INTO [' X ']'
           DIVIDE Z INTO W GIVING G
           DISPLAY 'INTO-GIVING [' G ']'
           DIVIDE W BY Z GIVING H
           DISPLAY 'BY-GIVING [' H ']'
           COMPUTE Y = 5 / Z
           DISPLAY 'COMPUTE [' Y ']'
           DISPLAY 'AFTER'
           STOP RUN.
