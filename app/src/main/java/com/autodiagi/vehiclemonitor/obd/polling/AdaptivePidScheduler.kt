package com.autodiagi.vehiclemonitor.obd.polling

import java.util.concurrent.ConcurrentHashMap

class AdaptivePidScheduler(
    private val fastPids: List<String> = listOf("010C", "0111", "010D", "0110"),
    private val mediumPids: List<String> = listOf("0106", "0107", "0114", "0104"),
    private val slowPids: List<String> = listOf("0105", "0142", "010F")
) {
    private val backoffMap = ConcurrentHashMap<String, Long>()
    private var cycleCounter = 0

    fun getNextBatch(): List<String> {
        val result = mutableListOf<String>()
        val now = System.currentTimeMillis()

        result.addAll(fastPids.filter { (backoffMap[it] ?: 0L) <= now })

        if (cycleCounter % 2 == 0) {
            result.addAll(mediumPids.filter { (backoffMap[it] ?: 0L) <= now })
        }

        if (cycleCounter % 4 == 0) {
            result.addAll(slowPids.filter { (backoffMap[it] ?: 0L) <= now })
        }

        cycleCounter++
        return result
    }

    fun handleResponse(pid: String, responseCode: String) {
        if (responseCode.startsWith("7F")) {
            backoffMap[pid] = System.currentTimeMillis() + 10_000L
        } else {
            backoffMap.remove(pid)
        }
    }
}
