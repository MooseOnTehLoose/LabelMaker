package io.github.mooseontehloose.labelmaker

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The emoji are read from Android's own Unicode data and font. */
@RunWith(AndroidJUnit4::class)
class SystemEmojiTest {
    @Test
    fun theSystemHasHundredsOfEmojiWithNames() {
        val all = SystemEmoji.all()
        val count = all.values.sumOf { it.size }
        assertTrue("found $count", count > 1000)
        SystemEmoji.Group.entries.forEach { assertTrue("$it is empty", all.getValue(it).isNotEmpty()) }
        val texts = all.values.flatten().map { it.text }
        assertTrue("📦" in texts)
        assertTrue("❤️" in texts) // asked for in colour
        assertEquals(texts.size, texts.distinct().size)
        // Parts of other emoji, such as skin tones, aren't offered alone.
        assertTrue("🏻" !in texts)
    }

    @Test
    fun emojiAreFoundByName() {
        val found = SystemEmoji.search("recycling").map { it.text }
        assertTrue(found.toString(), "♻️" in found)
        assertTrue(SystemEmoji.search("face grinning").any { it.text == "😀" })
        assertTrue(SystemEmoji.search("flag canada").any { it.text == "🇨🇦" })
        assertTrue(SystemEmoji.search("zzzzqqq").isEmpty())
    }

    @Test
    fun typedEmojiAreRecognised() {
        assertTrue(SystemEmoji.hasEmoji("👍🏽"))
        assertTrue(SystemEmoji.hasEmoji("👨‍👩‍👧"))
        assertTrue(!SystemEmoji.hasEmoji("box 42"))
    }
}
