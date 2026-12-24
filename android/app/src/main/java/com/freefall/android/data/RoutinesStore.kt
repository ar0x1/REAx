package com.freefall.android.data

import android.content.Context
import com.freefall.android.protocol.FreefallProtocol
import com.freefall.android.protocol.RoutinePlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer

/**
 * Local saved routines matching Freefall protocol `routines.set` rules.
 * Candidates from `task.updated.routine` are queued in [pendingCandidate]
 * and only persisted after explicit user review.
 */
class RoutinesStore(context: Context) {
    private val prefs = context.getSharedPreferences("freefall_routines", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(RoutinePlan.serializer())

    private val _routines = MutableStateFlow(load())
    val routines: StateFlow<List<RoutinePlan>> = _routines.asStateFlow()

    private val _pendingCandidate = MutableStateFlow<RoutinePlan?>(null)
    val pendingCandidate: StateFlow<RoutinePlan?> = _pendingCandidate.asStateFlow()

    private fun load(): List<RoutinePlan> {
        val raw = prefs.getString("saved_routines_json", null) ?: return emptyList()
        return runCatching {
            FreefallProtocol.json.decodeFromString(serializer, raw)
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<RoutinePlan>) {
        prefs.edit()
            .putString("saved_routines_json", FreefallProtocol.strictEncoder.encodeToString(serializer, list))
            .apply()
    }

    fun offerCandidate(plan: RoutinePlan) {
        _pendingCandidate.value = plan
    }

    fun dismissCandidate() {
        _pendingCandidate.value = null
    }

    fun approveCandidate() {
        val plan = _pendingCandidate.value ?: return
        _pendingCandidate.value = null
        save(plan)
    }

    fun save(plan: RoutinePlan) {
        val updated = _routines.value.filterNot {
            it.request.equals(plan.request, ignoreCase = true) && it.target == plan.target
        } + plan
        _routines.value = updated
        persist(updated)
    }

    fun delete(plan: RoutinePlan) {
        val updated = _routines.value.filterNot {
            it.request == plan.request && it.target == plan.target
        }
        _routines.value = updated
        persist(updated)
    }
}
