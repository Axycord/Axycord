package com.discord.utilities.textprocessing

import com.discord.utilities.textprocessing.CodeSyntaxHighlighter.Kind
import org.junit.Assert.*
import org.junit.Test

class CodeSyntaxHighlighterTest {
    private fun tokens(tag: String, text: String) =
        CodeSyntaxHighlighter.tokenize(tag, text).map { text.substring(it.start, it.end) to it.kind }

    @Test fun cppAndJavaGetDesktopStyleRoles() {
        val cpp = "#include <iostream>\nint main() { std::cout << \"Hello\"; return 42; } // end"
        val c = tokens("C++", cpp)
        assertTrue(("#include <iostream>" to Kind.META) in c)
        assertTrue(("int" to Kind.TYPE) in c)
        assertTrue(("main" to Kind.FUNCTION) in c)
        assertTrue(("\"Hello\"" to Kind.STRING) in c)
        assertTrue(("return" to Kind.KEYWORD) in c)
        assertTrue(("42" to Kind.NUMBER) in c)
        assertTrue(("// end" to Kind.COMMENT) in c)
        val j = tokens("java", "public class Main { String s = \"class\"; }")
        assertTrue(("public" to Kind.KEYWORD) in j)
        assertTrue(("String" to Kind.TYPE) in j)
        assertTrue(("\"class\"" to Kind.STRING) in j)
    }

    @Test fun commentsAndQuotedKeywordsRemainSingleTokens() {
        val code = "def greet():\n    print(\"return # not a comment\") # return"
        val actual = tokens("python", code)
        assertTrue(("def" to Kind.KEYWORD) in actual)
        assertTrue(("\"return # not a comment\"" to Kind.STRING) in actual)
        assertTrue(("# return" to Kind.COMMENT) in actual)
        assertFalse(("return" to Kind.KEYWORD) in actual)
        assertEquals(listOf("/* int return */" to Kind.COMMENT), tokens("cpp", "/* int return */"))
    }

    @Test fun jsonHtmlAndSqlUseTheirOwnSyntax() {
        assertTrue(("\"count\"" to Kind.PROPERTY) in tokens("json", "{\"count\": 20}"))
        assertTrue(("20" to Kind.NUMBER) in tokens("json", "{\"count\": 20}"))
        assertTrue(("div" to Kind.TAG) in tokens("html", "<div class=\"box\">literal</div>"))
        assertFalse(tokens("html", "<div>literal</div>").any { it.first == "literal" })
        assertTrue(("SELECT" to Kind.KEYWORD) in tokens("sql", "SELECT * FROM users"))
        assertTrue(("-- comment" to Kind.COMMENT) in tokens("sql", "SELECT 4 -- comment"))
    }

    @Test fun unknownUntypedAndMathFencesAreNotHighlighted() {
        for (tag in listOf("", "text", "latex", "math", "ansi", "not-a-language")) {
            assertFalse(CodeSyntaxHighlighter.supports(tag))
            assertTrue(CodeSyntaxHighlighter.tokenize(tag, "return 1").isEmpty())
        }
    }

    @Test fun tokenOffsetsNeverLoseSourceTextOrOverlap() {
        val code = "const greeting = \"\uD83D\uDE00\"; // emoji\n" +
            "let value = 123e-5;\n".repeat(2_000)
        val spans = CodeSyntaxHighlighter.tokenize("js", code)
        assertTrue(spans.isNotEmpty())
        assertTrue(spans.all { it.start >= 0 && it.end <= code.length && it.start < it.end })
        assertTrue(spans.zipWithNext().all { (a,b) -> a.end <= b.start })
        assertTrue(("\"\uD83D\uDE00\"" to Kind.STRING) in tokens("js", code))
    }
}
