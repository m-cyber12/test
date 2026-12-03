package ai.opencode.android.client

import ai.opencode.android.client.HunkApply.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HunkApplyTest {

    private val original = listOf(
        "one", "two", "three", "four", "five", "six",
        "seven", "eight", "nine", "ten", "eleven",
    ).joinToString("\n") + "\n"

    private val patch = listOf(
        "--- a/numbers.txt",
        "+++ b/numbers.txt",
        "@@ -1,3 +1,3 @@",
        " one",
        "-two",
        "+TWO",
        " three",
        "@@ -10,2 +10,3 @@",
        " ten",
        "+inserted",
        " eleven",
    ).joinToString("\n") + "\n"

    private val expectedAll = listOf(
        "one", "TWO", "three", "four", "five", "six",
        "seven", "eight", "nine", "ten", "inserted", "eleven",
    ).joinToString("\n") + "\n"

    @Test
    fun `accepting every hunk gives the reviewed file`() {
        val result = HunkApply.apply(original, HunkReview.parse(patch), setOf(0, 1))
        assertEquals(Result.Applied(expectedAll), result)
    }

    @Test
    fun `a reversed patch applied to the new text gives back the old text`() {
        val forward = HunkApply.apply(original, HunkReview.parse(patch), setOf(0, 1))
        assertEquals(Result.Applied(expectedAll), forward)
        val reversed = HunkReview.reverse(HunkReview.parse(patch))
        assertEquals(Result.Applied(original), HunkApply.apply(expectedAll, reversed, setOf(0, 1)))
    }

    @Test
    fun `reversing only one hunk keeps the other change`() {
        val reversed = HunkReview.reverse(HunkReview.parse(patch))
        val result = HunkApply.apply(expectedAll, reversed, setOf(1))
        assertEquals(Result.Applied(expectedAll.replace("ten\ninserted\neleven", "ten\neleven")), result)
    }

    @Test
    fun `accepting one hunk changes only that hunk`() {
        val result = HunkApply.apply(original, HunkReview.parse(patch), setOf(1))
        val expected = original.replace("ten\neleven", "ten\ninserted\neleven")
        assertEquals(Result.Applied(expected), result)
    }

    @Test
    fun `accepting nothing returns the original text`() {
        val result = HunkApply.apply(original, HunkReview.parse(patch), emptySet())
        assertEquals(Result.Applied(original), result)
    }

    @Test
    fun `a changed accepted hunk is a conflict and produces no text`() {
        val edited = original.replace("two", "2")
        val result = HunkApply.apply(edited, HunkReview.parse(patch), setOf(0, 1))
        assertTrue(result is Result.Conflict)
        assertEquals(0, (result as Result.Conflict).hunk)
    }

    @Test
    fun `a change in a rejected hunk does not block the accepted one`() {
        // The "ten" line changed, but only hunk 1 (lines 1-3) is accepted here.
        val edited = original.replace("ten", "TEN")
        val result = HunkApply.apply(edited, HunkReview.parse(patch), setOf(0))
        assertEquals(Result.Applied(edited.replace("two", "TWO")), result)
    }

    @Test
    fun `an insertion hunk with a zero-length old range inserts after its line`() {
        val text = "a\nb\n"
        val insert = "--- x\n+++ x\n@@ -1,0 +2 @@\n+x\n"
        val result = HunkApply.apply(text, HunkReview.parse(insert), setOf(0))
        assertEquals(Result.Applied("a\nx\nb\n"), result)
    }

    private val noNewlinePatch = listOf(
        "--- a/hello.py",
        "+++ b/hello.py",
        "@@ -1,1 +1,6 @@",
        "-print(\"Hello, World!\")",
        "\\ No newline at end of file",
        "+def say_hello():",
        "+    print(\"Hello, World!\")",
        "+",
        "+",
        "+if __name__ == \"__main__\":",
        "+    say_hello()",
        "\\ No newline at end of file",
    ).joinToString("\n") + "\n"

    private val printLine = "print(\"Hello, World!\")"
    private val helloEdited = "def say_hello():\n    print(\"Hello, World!\")\n\n\nif __name__ == \"__main__\":\n    say_hello()"

    @Test
    fun `an edit that ends a file without a newline applies and the file still ends without one`() {
        assertEquals(Result.Applied(helloEdited), HunkApply.apply(printLine, HunkReview.parse(noNewlinePatch), setOf(0)))
    }

    @Test
    fun `reverting that edit gives back the one-line file without a newline`() {
        val reversed = HunkReview.reverse(HunkReview.parse(noNewlinePatch))
        assertEquals(Result.Applied(printLine), HunkApply.apply(helloEdited, reversed, setOf(0)))
    }

    @Test
    fun `the marker on a file that does end with a newline is a conflict`() {
        assertTrue(HunkApply.apply("$printLine\n", HunkReview.parse(noNewlinePatch), setOf(0)) is Result.Conflict)
    }

    @Test
    fun `a marker in the middle of the file is refused`() {
        val midMarked = listOf(
            "--- a/numbers.txt",
            "+++ b/numbers.txt",
            "@@ -1,3 +1,3 @@",
            " one",
            "-two",
            "\\ No newline at end of file",
            "+TWO",
            " three",
        ).joinToString("\n") + "\n"
        assertTrue(HunkApply.apply(original, HunkReview.parse(midMarked), setOf(0)) is Result.Conflict)
    }

    @Test
    fun `an empty original file takes the content of a new file`() {
        val created = "--- /dev/null\n+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n"
        val result = HunkApply.apply("", HunkReview.parse(created), setOf(0))
        assertEquals(Result.Applied("hello\nworld\n"), result)
    }
}
