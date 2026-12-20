package com.example.kbell.workout

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The workout in progress, shared between screens until it is saved. */
class WorkoutSessionManager(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _groups = MutableStateFlow<List<ExerciseGroup>>(emptyList())

    /** Exercises finished so far in the current workout. */
    val groups: StateFlow<List<ExerciseGroup>> = _groups.asStateFlow()

    /** The exercise the pick screen chose and the workout screen is about to run. */
    var selection: ExerciseSelection? = null
        private set

    /** Weight of an exercise that the workout screen has to recognise from the movement itself. */
    var autoWeightKg: Int? = null
        private set

    /** Wall-clock time of the first exercise; 0 until the workout begins. */
    var startedAtMs: Long = 0
        private set

    private val _queue = MutableStateFlow<List<ExerciseSelection>>(emptyList())

    /** Exercises of the chosen set that have not started yet, the next one first. */
    val queue: StateFlow<List<ExerciseSelection>> = _queue.asStateFlow()

    /** How many exercises the chosen set had; 0 when a single exercise was chosen. */
    var setTotal: Int = 0
        private set

    /** True when the exercise about to start followed the last one by itself. */
    private var spokenNext = false

    val isEmpty: Boolean get() = _groups.value.isEmpty()

    val hasNext: Boolean get() = _queue.value.isNotEmpty()

    /** The exercise that starts after the current one, when a set was chosen. */
    val next: ExerciseSelection? get() = _queue.value.firstOrNull()

    /** Place of the current exercise in the chosen set, from 1; 0 for a single exercise. */
    val setPosition: Int get() = setTotal - _queue.value.size

    fun begin() {
        if (startedAtMs == 0L) startedAtMs = clock()
    }

    fun add(group: ExerciseGroup) {
        begin()
        _groups.update { it + group }
    }

    /** The next exercise is known; any pending automatic recognition and set are dropped. */
    fun choose(selection: ExerciseSelection) {
        begin()
        this.selection = selection
        autoWeightKg = null
        spokenNext = false
        dropSet()
    }

    /** The exercise about to start and the ones that follow it in the chosen set. */
    fun chooseAll(first: ExerciseSelection, rest: List<ExerciseSelection>) {
        begin()
        selection = first
        autoWeightKg = null
        spokenNext = false
        _queue.value = rest
        setTotal = 1 + rest.size
    }

    /** The next exercise will be recognised from the movement; only its weight is known. */
    fun chooseAuto(weightKg: Int) {
        begin()
        selection = null
        autoWeightKg = weightKg
        spokenNext = false
        dropSet()
    }

    /**
     * Makes the first waiting exercise the current one. Returns false when nothing waits. With
     * [spoken] the exercise follows the last one by itself: nobody is at the phone to read its
     * name, so the workout screen speaks it.
     */
    fun advance(spoken: Boolean = false): Boolean {
        val waiting = _queue.value
        val upcoming = waiting.firstOrNull() ?: return false
        selection = upcoming
        _queue.value = waiting.drop(1)
        spokenNext = spoken
        return true
    }

    /** Drops the first waiting exercise; the set goes on with the one after it. */
    fun skipNext() {
        _queue.update { it.drop(1) }
    }

    /**
     * The current exercise was left undone, as when "back" leaves its framing screen: it is the
     * first of the set again. Nothing happens without a set.
     */
    fun putBack() {
        val current = selection ?: return
        if (setTotal == 0) return
        _queue.update { listOf(current) + it }
        spokenNext = false
    }

    /** True once for an exercise that followed the last one by itself, as set by [advance]. */
    fun takeSpokenNext(): Boolean {
        val spoken = spokenNext
        spokenNext = false
        return spoken
    }

    private fun dropSet() {
        _queue.value = emptyList()
        setTotal = 0
    }

    fun reset() {
        _groups.value = emptyList()
        startedAtMs = 0
        selection = null
        autoWeightKg = null
        spokenNext = false
        dropSet()
    }
}
