package ua.olex.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.olex.battery.ui.selectedFacts
import ua.olex.battery.ui.summaryPrompt

class SummaryTest {
    private val facts = listOf("Charge time", "Temperature", "Drain")
    @Test fun onlyKnownObservationsCanBeReturnedInTheModelsOrder() {
        assertEquals(listOf("Drain", "Charge time"), selectedFacts(facts, " C, a\n"))
        assertTrue(summaryPrompt(facts).contains("B. Temperature"))
        for (response in listOf("", "A,A", "A,B,C,D", "D", "A, more than 50%", "AA", "1", "C. Bad cable", "П")) {
            assertNull(selectedFacts(facts, response))
        }
    }
}
