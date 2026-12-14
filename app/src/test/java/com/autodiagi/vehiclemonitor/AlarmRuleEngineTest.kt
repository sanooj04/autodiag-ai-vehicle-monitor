package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.AlarmRuleEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRuleEngineTest {
    @Test
    fun coolantAlarmRequiresHighFreshValueAndResolvesWhenNormal() {
        assertTrue(AlarmRuleEngine.coolant(106f).shouldTrigger)
        assertTrue(AlarmRuleEngine.coolant(98f).shouldResolve)
        assertFalse(AlarmRuleEngine.coolant(null).shouldTrigger)
        assertFalse(AlarmRuleEngine.coolant(Float.NaN).shouldResolve)
    }

    @Test
    fun runningVoltageAlarmIsNotTriggeredWithoutEngineOrValidVoltage() {
        assertFalse(AlarmRuleEngine.voltage(false, 10f).shouldTrigger)
        assertFalse(AlarmRuleEngine.voltage(true, null).shouldTrigger)
        assertTrue(AlarmRuleEngine.voltage(true, 11f).shouldTrigger)
        assertTrue(AlarmRuleEngine.voltage(true, 13f).shouldResolve)
    }

    @Test
    fun lowFuelUsesVerifiedPercentageHysteresis() {
        assertTrue(AlarmRuleEngine.lowFuel(9f).shouldTrigger)
        assertFalse(AlarmRuleEngine.lowFuel(12f).shouldTrigger)
        assertTrue(AlarmRuleEngine.lowFuel(16f).shouldResolve)
        assertFalse(AlarmRuleEngine.lowFuel(null).shouldResolve)
    }
}
