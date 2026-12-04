# Manual UI checklist: open a file, download the Java

Run before a release that touches the COBOL editor or the Java panel. Start a local instance with
the runtime jar configured (`SEANCE_RUNTIME_JAR=seance-runtime/target/seance-runtime-*.jar`, then
`java -jar seance-web/target/seance-web.jar`), or use `docker run -p 8080:8080 seance`.

Test files: a copy of `samples/payroll.cbl` renamed `my-payroll.cbl`; the same file with one tab
character in it; a file over 50 KB (51,201 bytes or more); a file with Latin-1 bytes (for example
`é` saved as the single byte `0xE9`); any `.pdf` or `.docx`.

## Open a file
- [ ] **Button, keyboard only.** Tab from "Sample program" to **Open .cbl file**, press Enter, pick
      `my-payroll.cbl`. The editor shows the file, the COBOL header shows `my-payroll.cbl`, the sample
      picker is blank, and a note says "Opened my-payroll.cbl."
- [ ] **Drag and drop.** Drag `my-payroll.cbl` over the editor: a dashed amber frame and "Drop the
      COBOL file to open it" appear, and disappear when the file is dragged away again. Drop it: the
      file opens as above. Dropping a file elsewhere on the page does not navigate away.
- [ ] **Over 50 KB.** Open the large file: "... was not opened: it is N KB and the limit is 50 KB."
      The editor keeps its text.
- [ ] **Wrong type.** Open a `.pdf`: "... was not opened: choose a .cbl, .cob, .cobol or .txt file."
- [ ] **Tabs.** Open the file with a tab: a yellow warning about column positions; the tab is still in
      the text (not replaced). Summon reports the tab as an error with its line.
- [ ] **Not UTF-8.** Open the Latin-1 file: a yellow warning that the file may not be UTF-8 or ASCII
      (EBCDIC and other encodings are not supported).
- [ ] **Unsaved edits.** Summon, Verify, then type in the editor and open a file. A confirm dialog
      appears. Cancel: nothing changes. Accept: the file loads and the Java, explanation and
      verification result are cleared. Opening a file right after loading a sample (no edits) does
      not ask.

## Download the Java
- [ ] **Disabled before Summon.** On first load **Download .java** is disabled with "Available after
      a successful Summon."
- [ ] **Name and content.** Summon `payroll`, press **Download .java**: the file is `Payroll.java`,
      UTF-8, LF line endings, and identical to the Java shown (and to `java` from `/api/translate`).
- [ ] **Out of date.** Type one character in the COBOL editor: "Out of date: press Summon" appears
      and **Download .java** is disabled with a hint. Summon again: it is enabled.
- [ ] **Failed Summon.** Break the COBOL and Summon: the download stays disabled.
- [ ] **Runtime jar and How to run.** **Download runtime jar** saves `seance-runtime.jar`. "How to
      run" shows the `javac` / `java` commands with the current class name and the MIT note. In a
      folder with both files, `javac -cp seance-runtime.jar Payroll.java` then
      `java -cp seance-runtime.jar:. Payroll` (Windows: `"seance-runtime.jar;."`) runs the program.
- [ ] **CSP.** The browser console shows no Content-Security-Policy errors during any of the above.
