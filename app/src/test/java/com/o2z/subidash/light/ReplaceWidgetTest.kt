package com.o2z.subidash.light

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** «Заменить» in the long-press menu of a widget: the list of «Добавить», the pick takes the card's place. */
class ReplaceWidgetTest {
    private val ui = File("src/main/java/com/o2z/subidash/light/ui")
    private val editor = File(ui, "HomeEditor.kt").readText()

    @Test fun theMenuOffersReplaceBeforeRemove() {
        val menu = editor.substring(editor.indexOf("fun BoxScope.TileEditOverlay"))
        val replace = menu.indexOf("\"Заменить\"")
        val remove = menu.indexOf("\"Убрать с экрана\"")
        assertTrue(replace in 0 until remove)
    }

    @Test fun theListIsTheSameAsAdd() {
        assertTrue("CardPickList(edit, names) { edit.add(it); onClose() }" in editor)
        assertTrue("CardPickList(edit, names) { edit.replace(cfgId, it); onClose() }" in editor)
    }

    @Test fun everyScreenWithTheMenuPassesItsNames() {
        assertTrue("names = names)" in editor)
        assertTrue("free = true, names = names)" in editor)
        assertTrue("names = HomeTileInfo - \"player\")" in File(ui, "HomeScreen.kt").readText())
    }
}
