package dev.hyperdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulesTest {
    @Test
    fun noRuleForAnUnknownApp() = assertNull(Rules.resolve("com.example.app", emptyList()))

    @Test
    fun shippedRulesFloatSettingsAndPrompts() {
        assertEquals(FloatMode.Always, Rules.resolve("com.android.settings", emptyList())?.float)
        assertEquals(FloatMode.Always, Rules.resolve("com.android.permissioncontroller", emptyList())?.float)
    }

    @Test
    fun aUserRuleBeatsTheShippedOne() {
        val user = listOf(AppRule("com.android.settings", float = FloatMode.Never))
        assertEquals(FloatMode.Never, Rules.resolve("com.android.settings", user)?.float)
    }

    @Test
    fun actionsMergeAcrossRules() {
        val user = listOf(AppRule("com.android.settings", workspace = 3))
        val r = Rules.resolve("com.android.settings", user)!!
        assertEquals(FloatMode.Always, r.float) // from the shipped rule
        assertEquals(3, r.workspace) // from the user's
    }

    @Test
    fun theFirstOpinionWins() {
        val user = listOf(AppRule("com.example", float = FloatMode.Never), AppRule("com.example", float = FloatMode.Always))
        assertEquals(FloatMode.Never, Rules.resolve("com.example", user)?.float)
    }

    @Test
    fun putReplacesAndDropsEmptyRules() {
        var list = Rules.put(emptyList(), AppRule("com.example", workspace = 2))
        assertEquals(1, list.size)
        list = Rules.put(list, AppRule("com.example", float = FloatMode.Always))
        assertEquals(1, list.size)
        assertEquals(FloatMode.Always, list.single().float)
        assertEquals(0, list.single().workspace) // a rule is replaced as a whole
        list = Rules.put(list, AppRule("com.example"))
        assertEquals(emptyList<AppRule>(), list)
    }

    @Test
    fun summaryNamesTheActions() {
        assertEquals(
            "floats · opens on workspace 2 · remembers its size",
            Rules.summary(AppRule("a", FloatMode.Always, 2, remember = true)),
        )
        assertEquals("no actions", Rules.summary(AppRule("a")))
    }
}
