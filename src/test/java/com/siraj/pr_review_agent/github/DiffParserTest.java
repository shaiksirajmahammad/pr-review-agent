package com.siraj.pr_review_agent.github;

import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiffParserTest {

    @Test
    void findsAddedLinesInSandboxPatch() {
        String patch = String.join("\n",
                "@@ -7,4 +7,8 @@ class UserService {",
                "     String findEmail(int userId) {",
                "         return emails.get(userId);",
                "     }",
                "+    String getEmailDomain(int userId) {",
                "+        String email = findEmail(userId);",
                "+        return email.substring(email.indexOf('@') + 1);",
                "+    }",
                " }");

        assertEquals(Set.of(10, 11, 12, 13), DiffParser.addedLines(patch));
    }

    @Test
    void removedLinesDoNotAdvanceNewLineNumbers() {
        String patch = String.join("\n",
                "@@ -1,3 +1,3 @@",
                " a",
                "-b",
                "+B",
                " c");

        assertEquals(Set.of(2), DiffParser.addedLines(patch));
    }

    @Test
    void handlesMultipleHunks() {
        String patch = String.join("\n",
                "@@ -1,2 +1,3 @@",
                " a",
                "+b",
                " c",
                "@@ -20,2 +21,3 @@ void m() {",
                " x",
                "+y",
                " z");

        assertEquals(Set.of(2, 22), DiffParser.addedLines(patch));
    }

    @Test
    void ignoresNoNewlineMarker() {
        String patch = String.join("\n",
                "@@ -1 +1,2 @@",
                " a",
                "+b",
                "\\ No newline at end of file");

        assertEquals(Set.of(2), DiffParser.addedLines(patch));
    }

    @Test
    void annotateLabelsAddedLinesWithNewFileNumbers() {
        String patch = String.join("\n",
                "@@ -7,4 +7,6 @@ class UserService {",
                "     String findEmail(int userId) {",
                "-        return null;",
                "+        String email = emails.get(userId);",
                "+        return email;",
                "     }");

        String expected = String.join("\n",
                "@@ -7,4 +7,6 @@ class UserService {",
                "     String findEmail(int userId) {",
                "-        return null;",
                "L8: +        String email = emails.get(userId);",
                "L9: +        return email;",
                "     }") + "\n";

        assertEquals(expected, DiffParser.annotate(patch));
    }

    @Test
    void annotatedLabelsMatchAddedLines() {
        String patch = String.join("\n",
                "@@ -1,2 +1,3 @@", " a", "+b", " c",
                "@@ -20,2 +21,3 @@", " x", "+y", " z");

        String annotated = DiffParser.annotate(patch);

        for (int line : DiffParser.addedLines(patch)) {
            assertEquals(true, annotated.contains("L" + line + ": +"), "missing label for line " + line);
        }
    }

    @Test
    void emptyOrNullPatchHasNoAddedLines() {
        assertEquals(Set.of(), DiffParser.addedLines(null));
        assertEquals(Set.of(), DiffParser.addedLines(""));
    }
}
