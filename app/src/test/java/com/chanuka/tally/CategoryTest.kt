package com.chanuka.tally

import com.chanuka.tally.data.chat.ChatTools
import com.chanuka.tally.domain.Category
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryTest {
    @After fun reset() = Category.setCustom(emptyList())

    @Test fun yourOwnCategoriesComeAfterTheBuiltInOnes() {
        Category.setCustom(listOf(Triple("c1", "Gym", 0xFF4F8A8B)))
        assertEquals(Category.builtIn.size + 1, Category.entries.size)
        val gym = Category.find("gym")!!
        assertTrue(gym.custom)
        assertEquals("Gym", gym.label)
        assertEquals(gym, Category.valueOf("c1"))
        assertEquals(Category.builtIn.size, gym.ordinal)
        assertFalse(Category.Food.custom)
    }

    @Test fun aRemovedCategoryReadsAsOther() {
        Category.setCustom(listOf(Triple("c1", "Gym", 0xFF4F8A8B)))
        Category.setCustom(emptyList())
        assertEquals(Category.Other, Category.valueOf("c1"))
    }

    @Test fun deepSeekIsOfferedYourCategoriesByName() {
        Category.setCustom(listOf(Triple("c1", "Kids", 0xFFC4677A)))
        val tools = ChatTools(object : com.chanuka.tally.data.chat.ChatData by ChatTest.Companion.anyData() {}).definitions.toString()
        assertTrue(tools.contains("\"Kids\""))
        assertTrue(com.chanuka.tally.domain.ai.AiText.receiptSystem.contains("Kids"))
        assertEquals("Kids", com.chanuka.tally.domain.ai.AiText.readReceipt(
            """{"is_receipt": true, "merchant": "Toy Town", "amount": 80, "currency": "QAR", "category": "Kids"}""")!!.receipt.category.label)
    }
}
