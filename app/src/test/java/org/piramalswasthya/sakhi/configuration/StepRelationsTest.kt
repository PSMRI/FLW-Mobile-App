package org.piramalswasthya.sakhi.configuration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.utils.HelperUtil
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * FLW-1289: Stepson / Stepdaughter / Step-grandson / Step-granddaughter.
 *
 * The relation with the HoF is synced as `familyHeadRelationPosition` = index in
 * (`nbr_relationship_to_head_src` + canonical items not in `_src`) + 1. The new relations must get
 * positions 23-26 in every language, and no existing position may move.
 */
class StepRelationsTest {

    // ---------- resources ----------

    private val resDir = listOf(File("src/main/res"), File("app/src/main/res")).first { it.exists() }

    private fun arrays(locale: String): Map<String, List<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(resDir, "$locale/strings_ben.xml"))
        val nodes = doc.getElementsByTagName("string-array")
        return (0 until nodes.length).associate { i ->
            val el = nodes.item(i) as org.w3c.dom.Element
            val items = el.getElementsByTagName("item")
            el.getAttribute("name") to (0 until items.length).map { items.item(it).textContent.trim() }
        }
    }

    private fun combined(a: Map<String, List<String>>): List<String> {
        val src = a.getValue("nbr_relationship_to_head_src")
        return src + a.getValue("nbr_relationship_to_head").filter { it !in src }
    }

    private val locales = listOf("values", "values-hi", "values-as", "values-bn")
    private val english by lazy { arrays("values") }
    private val englishCombined by lazy { combined(english) }

    @Test
    fun `english positions 1 to 22 are unchanged and step relations are 23 to 26`() {
        val expected = listOf(
            "Mother", "Father", "Brother", "Sister", "Wife", "Husband", "Nephew", "Niece", "Son",
            "Daughter", "Grand Father", "Grand Mother", "Father in Law", "Mother in Law", "Grand Son",
            "Grand Daughter", "Son in Law", "Daughter in Law", "Self", "Sister in Law", "Other",
            "Brother in Law", "Stepson", "Stepdaughter", "Step-grandson", "Step-granddaughter"
        )
        assertEquals(expected, englishCombined)
    }

    @Test
    fun `every locale gives the same position as english for every relation label`() {
        val names = listOf(
            "nbr_relationship_to_head",
            "nbr_relationship_to_head_male",
            "nbr_relationship_to_head_female",
            "nbr_relationship_to_head_unmarried_filter"
        )
        locales.forEach { locale ->
            val a = arrays(locale)
            val comb = combined(a)
            assertEquals("$locale combined size", 26, comb.size)
            assertEquals("$locale has duplicate labels", comb.size, comb.toSet().size)
            names.forEach { name ->
                val en = english.getValue(name)
                val loc = a.getValue(name)
                assertEquals("$locale $name size", en.size, loc.size)
                en.indices.forEach { i ->
                    assertEquals(
                        "$locale $name[$i] (${en[i]}) position",
                        englishCombined.indexOf(en[i]),
                        comb.indexOf(loc[i])
                    )
                }
            }
        }
    }

    @Test
    fun `other stays last in the gender lists and the src list`() {
        locales.forEach { locale ->
            val a = arrays(locale)
            val other = a.getValue("nbr_relationship_to_head_src").last()
            assertEquals(other, a.getValue("nbr_relationship_to_head_male").last())
            assertEquals(other, a.getValue("nbr_relationship_to_head_female").last())
            assertEquals(other, a.getValue("nbr_relationship_to_head").last())
        }
    }

    @Test
    fun `step relations are hidden for a never-married HoF`() {
        val filter = english.getValue("nbr_relationship_to_head_unmarried_filter")
        listOf("Stepson", "Stepdaughter", "Step-grandson", "Step-granddaughter").forEach {
            assertTrue(it, it in filter)
        }
    }

    @Test
    fun `male list has stepson and step-grandson, female list has stepdaughter and step-granddaughter`() {
        val male = english.getValue("nbr_relationship_to_head_male")
        val female = english.getValue("nbr_relationship_to_head_female")
        assertTrue("Stepson" in male && "Step-grandson" in male)
        assertFalse("Stepdaughter" in male || "Step-granddaughter" in male)
        assertTrue("Stepdaughter" in female && "Step-granddaughter" in female)
        assertFalse("Stepson" in female || "Step-grandson" in female)
    }

    // ---------- age rules ----------

    @Test
    fun `stepchild only needs the older parent to be 15 years older`() {
        // HoF 30, spouse 45: a 28-year-old stepchild is fine (45 - 15 = 30 >= 28).
        assertTrue(BenRegFormDataset.isRelationAgeEligible(23, memberAge = 28, hofAge = 30, spouseAge = 45))
        assertTrue(BenRegFormDataset.isRelationAgeEligible(24, memberAge = 30, hofAge = 30, spouseAge = 45))
        assertFalse(BenRegFormDataset.isRelationAgeEligible(24, memberAge = 31, hofAge = 30, spouseAge = 45))
        // No spouse: HoF age decides.
        assertTrue(BenRegFormDataset.isRelationAgeEligible(23, memberAge = 15, hofAge = 30))
        assertFalse(BenRegFormDataset.isRelationAgeEligible(23, memberAge = 16, hofAge = 30))
    }

    @Test
    fun `stepchild ignores the marriage-date limit that applies to son`() {
        // Married 2 years ago at 28 (HoF 30): a 10-year-old son is not allowed, a stepson is.
        assertFalse(
            BenRegFormDataset.isRelationAgeEligible(
                9, memberAge = 10, hofAge = 30, hofAgeAtMarriage = 28
            )
        )
        assertTrue(
            BenRegFormDataset.isRelationAgeEligible(
                23, memberAge = 10, hofAge = 30, hofAgeAtMarriage = 28
            )
        )
    }

    @Test
    fun `step-grandchild follows the grandchild rule`() {
        assertTrue(BenRegFormDataset.isRelationAgeEligible(25, memberAge = 5, hofAge = 20))
        assertFalse(BenRegFormDataset.isRelationAgeEligible(26, memberAge = 6, hofAge = 20))
        assertEquals(
            BenRegFormDataset.isRelationAgeEligible(15, memberAge = 6, hofAge = 20),
            BenRegFormDataset.isRelationAgeEligible(25, memberAge = 6, hofAge = 20)
        )
    }

    // ---------- add spouse of a step-child ----------

    @Test
    fun `wife of a stepson is daughter in law and husband of a stepdaughter is son in law`() {
        val daughterInLawIndex = englishCombined.indexOf("Daughter in Law")
        val sonInLawIndex = englishCombined.indexOf("Son in Law")
        assertEquals(daughterInLawIndex, HelperUtil.getFemaleRelationId(23))
        assertEquals(sonInLawIndex, HelperUtil.getMaleRelationId(24))
    }
}
