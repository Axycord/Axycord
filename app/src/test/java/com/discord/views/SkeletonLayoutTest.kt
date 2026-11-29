package com.discord.views

import java.io.File
import java.lang.reflect.Modifier
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class SkeletonLayoutTest {
    @Test fun `body loaders show three avatar and text placeholder rows at every density`() {
        for (density in listOf(1f, 2f, 2.75f, 4f)) {
            val bones = SkeletonLayout.bones(320 * density, 176 * density, density)
            assertEquals(9, bones.size)
            assertEquals(32 * density, bones.first().width, 0.01f)
            assertEquals(bones.first().width, bones.first().height, 0.01f)
        }
    }

    @Test fun `compact controls keep a compact placeholder instead of allocating body rows`() {
        assertEquals(1, SkeletonLayout.bones(16f, 16f, 1f).size)
        assertEquals(2, SkeletonLayout.bones(48f, 48f, 1f).size)
        assertTrue(SkeletonLayout.bones(0f, 100f, 1f).isEmpty())
        assertTrue(SkeletonLayout.bones(100f, 0f, 1f).isEmpty())
    }

    @Test fun `all placeholder bounds fit small large and non-square loaders`() {
        for (density in listOf(1f, 2.75f)) for (width in listOf(1f, 16f, 48f, 120f, 200f, 320f)) {
            for (height in listOf(1f, 16f, 48f, 72f, 160f, 300f)) {
                for (rtl in listOf(false, true)) for (bone in SkeletonLayout.bones(width * density, height * density, density, rtl)) {
                    assertTrue(bone.x >= -0.01f && bone.y >= -0.01f)
                    assertTrue(bone.width > 0 && bone.height > 0)
                    assertTrue(bone.x + bone.width <= width * density + 0.01f)
                    assertTrue(bone.y + bone.height <= height * density + 0.01f)
                }
            }
        }
    }

    @Test fun `rtl mirrors placeholder positions without changing their geometry`() {
        val ltr = SkeletonLayout.bones(320f, 176f, 1f)
        val rtl = SkeletonLayout.bones(320f, 176f, 1f, rtl = true)
        ltr.zip(rtl).forEach { (left, right) ->
            assertEquals(320f - left.x - left.width, right.x, 0.01f)
            assertEquals(left.width, right.width, 0.01f)
            assertEquals(left.y, right.y, 0.01f)
        }
    }

    @Test fun `theme inflater can be constructed reflectively and stays binding compatible`() {
        val root = sequenceOf(File("."), File("..")).first { File(it, "app/src/main").isDirectory }
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(root, "app/src/main/res/values/axycord_theme.xml"))
        val items = xml.getElementsByTagName("item")
        val className = (0 until items.length).map { items.item(it) as Element }
            .single { it.getAttribute("name") == "viewInflaterClass" }.textContent.trim()
        val inflater = Class.forName(className, false, javaClass.classLoader)
        assertTrue(Modifier.isPublic(inflater.getDeclaredConstructor().modifiers))
        assertTrue(androidx.appcompat.app.AppCompatViewInflater::class.java.isAssignableFrom(inflater))
        assertTrue(android.widget.ProgressBar::class.java.isAssignableFrom(SkeletonProgressBar::class.java))
        assertTrue(File(root, "app/proguard-rules.pro").readText().contains("-keep class $className { public <init>(); }"))
    }
}
