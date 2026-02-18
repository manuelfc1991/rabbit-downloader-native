package com.rabbit.downloader.service.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyGateEvaluatorTest {

    @Test
    fun `rules satisfied when policy and internet are ok`() {
        val result = PolicyGateEvaluator.evaluate(
            policyAllowed = true,
            internetOk = true,
            wifiOk = true,
            batteryOk = true,
            nightOwlEnabled = false
        )
        assertTrue(result.rulesSatisfied)
        assertEquals(null, result.blockedReason)
    }

    @Test
    fun `returns waiting when internet is down`() {
        val result = PolicyGateEvaluator.evaluate(
            policyAllowed = true,
            internetOk = false,
            wifiOk = true,
            batteryOk = true,
            nightOwlEnabled = false
        )
        assertFalse(result.rulesSatisfied)
        assertEquals("Waiting", result.blockedReason)
    }
}

