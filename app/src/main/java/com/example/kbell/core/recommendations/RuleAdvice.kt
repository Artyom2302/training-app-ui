package com.example.kbell.core.recommendations

import com.example.kbell.core.model.Exercise

/** Everything the rules say about the workouts around a moment, as lines ready to show or to send. */
object RuleAdvice {
    /**
     * Balance and sides come from the window [AdviceWindow] picks around [now]; progression from
     * the whole log, oldest first.
     */
    fun evaluate(workoutsOldToNew: List<WorkoutLog>, inventory: List<Int>, catalog: List<Exercise>, now: Long): List<Advice> {
        val windowSets = AdviceWindow.select(workoutsOldToNew, now).flatMap { it.sets }
        return BalanceRule.evaluate(windowSets, catalog).filter { it.lagging }.map(AdviceText::balance) +
            SideBalanceRule.evaluate(windowSets).map(AdviceText::side) +
            ProgressionRule.evaluate(workoutsOldToNew, inventory, catalog).map(AdviceText::progression)
    }
}
