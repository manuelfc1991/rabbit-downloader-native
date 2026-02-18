package com.rabbit.downloader.service.core

data class PolicyGateDecision(
    val rulesSatisfied: Boolean,
    val blockedReason: String?
)

object PolicyGateEvaluator {
    fun evaluate(
        policyAllowed: Boolean,
        internetOk: Boolean,
        wifiOk: Boolean,
        batteryOk: Boolean,
        nightOwlEnabled: Boolean
    ): PolicyGateDecision {
        if (policyAllowed && internetOk) {
            return PolicyGateDecision(rulesSatisfied = true, blockedReason = null)
        }

        val reason = when {
            !wifiOk -> "Waiting for Wi-Fi"
            !internetOk -> "Waiting"
            !batteryOk -> "Waiting (Low Battery)"
            nightOwlEnabled -> "Waiting (Scheduled)"
            else -> "Waiting"
        }
        return PolicyGateDecision(rulesSatisfied = false, blockedReason = reason)
    }
}

