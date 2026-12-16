package za.route.domain.timer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import za.route.domain.AttemptId
import za.route.domain.AttemptState
import za.route.domain.ExerciseSeed
import za.route.domain.JohannesburgDay
import za.route.domain.Ledger
import za.route.domain.OccurrenceId
import za.route.domain.OccurrenceOutcome
import za.route.domain.RoutineDefinition
import za.route.domain.VariantDefinition
import za.route.domain.VariantId

class GuidedExerciseEngineTest {
    @Test fun standardShortAndPriorityProgressToUnsubmittedReview() {
        val seed = ExerciseSeed
        for (variant in listOf(seed.standard, seed.short, seed.priority)) {
            val run = Run(variant)
            run.finishAll()
            val expected = run.state.attempt.definition.targets
            val work = run.results(IntervalKind.EXERCISE)
            assertEquals(expected, work.map { it.interval.exercise })
            assertEquals(expected.map { it.seconds * 1_000L }, work.map { it.interval.accountedMillis })
            assertTrue(work.all { it.outcome == IntervalOutcome.ELAPSED })
            val rests = run.results(IntervalKind.REST)
            assertEquals(expected.size - 1, rests.size)
            assertTrue(rests.all { it.interval.plannedMillis == 10_000L && it.interval.accountedMillis == 10_000L })
            assertEquals(AttemptState.REVIEW_READY, run.state.attempt.state)
            assertNull(run.state.interval)
            assertTrue(run.ledger.completions.isEmpty())
        }
    }

    @Test fun lateCallbacksNeverCreditUnpresentedIntervals() {
        val run = Run()
        run.send(GuidedAction.Present)
        run.move(180_000)
        run.send(GuidedAction.Tick)
        assertEquals(IntervalKind.EXERCISE, run.interval.kind)
        assertFalse(run.interval.presented)
        assertEquals(0L, run.interval.accountedMillis)
        assertEquals(3_000L, run.results(IntervalKind.COUNTDOWN).single().interval.accountedMillis)

        run.move(180_000)
        run.send(GuidedAction.Tick)
        assertEquals(0L, run.interval.accountedMillis)
        run.send(GuidedAction.Present)
        run.move(180_000)
        run.send(GuidedAction.Tick)
        assertEquals(60_000L, run.results(IntervalKind.EXERCISE).single().interval.accountedMillis)
        assertEquals(IntervalKind.REST, run.interval.kind)
        assertFalse(run.interval.presented)
        run.move(180_000)
        run.send(GuidedAction.Tick)
        assertTrue(run.results(IntervalKind.REST).isEmpty())
        assertEquals(0L, run.interval.accountedMillis)

        run.send(GuidedAction.Present)
        run.move(180_000)
        run.send(GuidedAction.Tick)
        assertEquals(10_000L, run.results(IntervalKind.REST).single().interval.accountedMillis)
        assertEquals(IntervalKind.EXERCISE, run.interval.kind)
        assertEquals(0L, run.interval.accountedMillis)
        assertFalse(run.interval.presented)
    }

    @Test fun pauseResumeAndExtensionSettleBetweenTicks() {
        val run = Run()
        run.enterFirstExercise()
        run.move(4_321)
        run.send(GuidedAction.Extend(8_000))
        assertEquals(4_321L, run.interval.accountedMillis)
        assertEquals(60_000L, run.interval.plannedMillis)
        assertEquals(68_000L, run.interval.targetMillis)
        run.move(6_544)
        run.send(GuidedAction.Pause)
        assertEquals(10_865L, run.interval.accountedMillis)
        assertEquals(AttemptState.PAUSED, run.state.attempt.state)

        run.move(7_987)
        run.send(GuidedAction.Resume)
        assertFalse(run.interval.presented)
        assertEquals(10_865L, run.interval.accountedMillis)
        val pause = run.state.suspensionResults.single()
        assertEquals(SuspensionReason.USER_PAUSE, pause.suspension.reason)
        assertEquals(7_987L, pause.suspension.accountedPauseMillis)
        assertEquals(SuspensionEnd.RESUMED, pause.end)
        assertTrue(pause.fullPauseDurationKnown)

        run.move(500)
        run.finishInterval()
        val work = run.results(IntervalKind.EXERCISE).single().interval
        assertEquals(60_000L, work.plannedMillis)
        assertEquals(60, work.exercise?.seconds)
        assertEquals(68_000L, work.accountedMillis)
        assertEquals(8_000L, work.extensions.single().millis)
    }

    @Test fun skipRecordsPartialRestAndLateSkipRecordsElapsedRest() {
        val skipped = Run()
        skipped.enterRest()
        skipped.move(3_245)
        skipped.send(GuidedAction.SkipRest)
        val result = skipped.results(IntervalKind.REST).single()
        assertEquals(IntervalOutcome.SKIPPED, result.outcome)
        assertEquals(10_000L, result.interval.plannedMillis)
        assertEquals(3_245L, result.interval.accountedMillis)
        assertFalse(skipped.interval.presented)

        val ended = Run()
        ended.enterRest()
        ended.move(35_000)
        ended.send(GuidedAction.SkipRest)
        val elapsed = ended.results(IntervalKind.REST).single()
        assertEquals(IntervalOutcome.ELAPSED, elapsed.outcome)
        assertEquals(10_000L, elapsed.interval.accountedMillis)
        assertEquals(0L, ended.interval.accountedMillis)
    }

    @Test fun pauseOneMillisecondBeforeDeadlineAndResumeWithoutCrossingBoundary() {
        val run = Run()
        run.enterFirstExercise()
        run.move(59_999)
        run.send(GuidedAction.Pause)
        val exercise = run.interval.id
        run.move(100_000)
        run.send(GuidedAction.Resume)
        assertEquals(exercise, run.interval.id)
        assertEquals(1L, run.interval.remainingMillis)
        run.send(GuidedAction.Present)
        run.move(1)
        run.send(GuidedAction.Pause)
        assertEquals(AttemptState.RUNNING_REST, run.state.attempt.state)
        assertNull(run.state.suspension)
        assertEquals(0L, run.interval.accountedMillis)
        assertFalse(run.interval.presented)
        assertEquals(60_000L, run.results(IntervalKind.EXERCISE).single().interval.accountedMillis)
    }

    @Test fun extensionAtDeadlineDoesNotRetroactivelyExtendOrApplyToNextInterval() {
        val run = Run()
        run.enterFirstExercise()
        run.move(60_000)
        run.send(GuidedAction.Extend())
        assertTrue(run.results(IntervalKind.EXERCISE).single().interval.extensions.isEmpty())
        assertEquals(IntervalKind.REST, run.interval.kind)
        assertEquals(10_000L, run.interval.targetMillis)
    }

    @Test fun zeroRestProducesAnIndividualOutcomeWithoutPresentingOrCreditingTheNextExercise() {
        val run = Run(restSeconds = 0)
        run.enterFirstExercise()
        run.move(150_000)
        run.send(GuidedAction.Tick)
        val rest = run.results(IntervalKind.REST).single()
        assertEquals(IntervalOutcome.ZERO_DURATION, rest.outcome)
        assertEquals(0L, rest.interval.plannedMillis)
        assertEquals(0L, rest.interval.accountedMillis)
        assertNull(rest.interval.firstPresentedAtWallMillis)
        assertEquals(3L, run.interval.id.ordinal)
        assertEquals(0L, run.interval.accountedMillis)
        assertFalse(run.interval.presented)
        run.finishAll()
        assertEquals(AttemptState.REVIEW_READY, run.state.attempt.state)
    }

    @Test fun repeatedActionsWrongTargetsAndStaleControlsCannotChangeEvidence() {
        val run = Run()
        run.enterFirstExercise()
        val start = run.state.target
        run.move(1_050)
        val wrongAttempt = start.copy(attemptId = AttemptId("another"))
        val wrongInterval = start.copy(intervalId = run.interval.id.copy(ordinal = 2))
        assertSame(run.state, run.send(GuidedAction.Pause, wrongAttempt).checkpoint)
        assertSame(run.state, run.send(GuidedAction.Extend(), wrongInterval).checkpoint)
        run.send(GuidedAction.Tick)
        run.send(GuidedAction.Tick)
        assertEquals(1_050L, run.interval.accountedMillis)
        run.send(GuidedAction.Extend(), start)
        assertSame(run.state, run.send(GuidedAction.Extend(), start).checkpoint)
        assertEquals(1, run.interval.extensions.size)

        val beforePause = run.state.target
        run.send(GuidedAction.Pause)
        assertSame(run.state, run.send(GuidedAction.Pause, beforePause).checkpoint)
        val paused = run.state.target
        run.send(GuidedAction.Resume)
        assertSame(run.state, run.send(GuidedAction.Resume, paused).checkpoint)
        run.send(GuidedAction.Present)
        assertSame(run.state, run.send(GuidedAction.Interrupt, beforePause).checkpoint)
        val work = run.state.target
        run.finishInterval()
        assertSame(run.state, run.send(GuidedAction.SkipRest, work).checkpoint)

        run.send(GuidedAction.Present)
        val rest = run.state.target
        run.send(GuidedAction.SkipRest)
        assertSame(run.state, run.send(GuidedAction.SkipRest, rest).checkpoint)
        assertEquals(1, run.results(IntervalKind.REST).size)
    }

    @Test fun wallClockCorrectionsWithinServiceDayDoNotAffectElapsedEvidence() {
        val run = Run()
        run.enterFirstExercise()
        run.clock.wall += 3_600_000
        run.clock.monotonic += 123
        run.send(GuidedAction.Tick)
        run.clock.wall -= 7_200_000
        run.clock.monotonic += 456
        run.send(GuidedAction.Pause)
        assertEquals(579L, run.interval.accountedMillis)
        run.clock.wall += 3_600_000
        run.clock.monotonic += 789
        run.send(GuidedAction.Resume)
        assertEquals(789L, run.state.suspensionResults.single().suspension.accountedPauseMillis)
    }

    @Test fun backwardsMonotonicSameEpochCannotAwardTime() {
        val run = Run()
        run.enterFirstExercise()
        run.move(2_000)
        run.send(GuidedAction.Tick)
        run.clock.monotonic -= 1_500
        run.send(GuidedAction.Extend())
        assertEquals(2_000L, run.interval.accountedMillis)
        assertTrue(run.interval.extensions.isEmpty())
        assertEquals(AttemptState.INTERRUPTED, run.state.attempt.state)
        assertEquals(SuspensionReason.CLOCK_DISCONTINUITY, run.state.suspension?.reason)
    }

    @Test fun changedEpochWithLargerClockAndUntrustedSamplesRequireExplicitResume() {
        val run = Run()
        run.enterFirstExercise()
        run.move(3_000)
        run.send(GuidedAction.Tick)
        run.clock.epoch = "rebooted"
        run.clock.monotonic += 180_000
        run.send(GuidedAction.Tick)
        assertEquals(3_000L, run.interval.accountedMillis)
        assertEquals(AttemptState.INTERRUPTED, run.state.attempt.state)
        run.clock.trusted = false
        assertSame(run.state, run.send(GuidedAction.Resume).checkpoint)
        run.clock.trusted = true
        assertSame(run.state, run.send(GuidedAction.Present).checkpoint)
        run.send(GuidedAction.Resume)
        run.move(40_000)
        run.send(GuidedAction.Present)
        run.move(1_000)
        run.send(GuidedAction.Tick)
        assertEquals(4_000L, run.interval.accountedMillis)
        run.clock.trusted = false
        run.move(900)
        run.send(GuidedAction.Tick)
        assertEquals(4_000L, run.interval.accountedMillis)
        assertEquals(AttemptState.INTERRUPTED, run.state.attempt.state)
    }

    @Test fun lifecycleInterruptionSettlesPartialExerciseAndRestBeforeSuspending() {
        for (kind in listOf(IntervalKind.EXERCISE, IntervalKind.REST)) {
            val run = Run()
            if (kind == IntervalKind.REST) run.enterRest() else run.enterFirstExercise()
            run.move(1_234)
            val id = run.interval.id
            run.send(GuidedAction.Interrupt)
            assertEquals(1_234L, run.interval.accountedMillis)
            assertEquals(AttemptState.INTERRUPTED, run.state.attempt.state)
            assertEquals(SuspensionReason.LIFECYCLE, run.state.suspension?.reason)
            run.move(100_000)
            run.send(GuidedAction.Tick)
            assertEquals(1_234L, run.interval.accountedMillis)
            run.send(GuidedAction.Resume)
            assertEquals(id, run.state.suspensionResults.single().suspension.intervalId)
            assertNull(run.state.suspensionResults.single().suspension.accountedPauseMillis)
            run.finishInterval()
            val result = run.results(kind).last().interval
            assertEquals(id, result.id)
            assertEquals(result.plannedMillis, result.accountedMillis)
        }
    }

    @Test fun lifecycleAtBoundaryBlocksNextIntervalUntilResumeAndPresentation() {
        val run = Run()
        run.enterFirstExercise()
        val work = run.interval.id
        run.move(60_000)
        run.send(GuidedAction.Interrupt)
        assertEquals(60_000L, run.results(IntervalKind.EXERCISE).single().interval.accountedMillis)
        assertEquals(IntervalKind.REST, run.interval.kind)
        assertEquals(work, run.state.suspension?.intervalId)
        assertEquals(AttemptState.INTERRUPTED, run.state.attempt.state)
        assertSame(run.state, run.send(GuidedAction.Present).checkpoint)
        run.send(GuidedAction.Resume)
        assertFalse(run.interval.presented)
    }

    @Test fun checkpointRecoverySameBootOrRebootNeverCreditsOfflineTime() {
        for (reboot in listOf(false, true)) {
            val run = Run()
            if (reboot) run.enterRest() else run.enterFirstExercise()
            run.move(2_500)
            run.send(GuidedAction.Tick)
            val checkpoint = run.state
            run.move(180_000)
            if (reboot) {
                run.clock.epoch = "after-reboot"
                run.clock.monotonic = 1
            }
            run.engine = GuidedExerciseEngine(run.clock)
            run.send(GuidedAction.Recover)
            assertEquals(checkpoint.results, run.state.results)
            assertEquals(2_500L, run.interval.accountedMillis)
            assertEquals(SuspensionReason.CHECKPOINT_RECOVERY, run.state.suspension?.reason)
            assertSame(run.state, run.send(GuidedAction.Tick, checkpoint.target).checkpoint)
            assertSame(run.state, run.send(GuidedAction.Recover).checkpoint)
            run.send(GuidedAction.Resume)
            run.send(GuidedAction.Present)
            run.move(100)
            run.send(GuidedAction.Tick)
            assertEquals(2_600L, run.interval.accountedMillis)
        }
    }

    @Test fun recoveryFromPausePreservesMeasuredPrefixAndMarksUnknownTail() {
        val run = Run()
        run.enterFirstExercise()
        run.move(2_000)
        run.send(GuidedAction.Pause)
        run.move(3_000)
        run.send(GuidedAction.Tick)
        run.move(80_000)
        run.send(GuidedAction.Recover)
        val pause = run.state.suspensionResults.single()
        assertEquals(3_000L, pause.suspension.accountedPauseMillis)
        assertFalse(pause.fullPauseDurationKnown)
        assertEquals(SuspensionEnd.RECOVERED, pause.end)
        assertEquals(2_000L, run.interval.accountedMillis)
    }

    @Test fun reviewRecoveryStaysUnsubmittedAndSubmissionIsExplicitAndOptionalEffort() {
        val run = Run()
        run.enterFirstExercise()
        assertNull(run.send(GuidedAction.Submit()).submission)
        run.finishAll()
        assertSame(run.state, run.send(GuidedAction.Recover).checkpoint)
        assertNull(run.send(GuidedAction.Submit(0)).submission)
        assertNull(run.send(GuidedAction.Submit(11)).submission)
        val target = run.state.target
        val requested = run.send(GuidedAction.Submit()).submission
        assertNotNull(requested)
        assertNull(requested!!.effort)
        assertEquals(run.state, requested.review)
        assertEquals(run.clock.wall, requested.requestedAtWallMillis)
        assertEquals(run.occurrence, requested.review.attempt.occurrenceId)
        assertEquals(AttemptState.REVIEW_READY, run.state.attempt.state)
        assertEquals(OccurrenceOutcome.OPEN, run.ledger.occurrences.getValue(run.occurrence).outcome)
        assertTrue(run.ledger.completions.isEmpty())
        assertNull(run.send(GuidedAction.Submit(), target).submission)
        assertEquals(8, run.send(GuidedAction.Submit(8)).submission?.effort)
    }

    @Test fun abandonmentSettlesPartialEvidenceAndPermanentlyBlocksSubmission() {
        val run = Run()
        run.enterFirstExercise()
        run.move(5_123)
        run.send(GuidedAction.Abandon)
        assertEquals(5_123L, run.interval.accountedMillis)
        assertEquals(AttemptState.ABANDONED, run.state.attempt.state)
        assertNull(run.send(GuidedAction.Submit()).submission)
        assertSame(run.state, run.send(GuidedAction.Recover).checkpoint)
        assertEquals(OccurrenceOutcome.OPEN, run.ledger.occurrences.getValue(run.occurrence).outcome)

        val review = Run()
        review.finishAll()
        review.send(GuidedAction.Abandon)
        assertNull(review.send(GuidedAction.Submit()).submission)
    }

    @Test fun crossingJohannesburgDayExpiresReviewAndClockRollbackCannotReopenIt() {
        val run = Run()
        run.finishAll()
        val results = run.state.results
        val wall = run.clock.wall
        run.clock.wall = NEXT_DAY
        assertNull(run.send(GuidedAction.Submit()).submission)
        assertEquals(AttemptState.EXPIRED, run.state.attempt.state)
        assertEquals(results, run.state.results)
        run.clock.wall = wall
        assertNull(run.send(GuidedAction.Submit()).submission)
        assertEquals(AttemptState.EXPIRED, run.state.attempt.state)
    }

    @Test fun expiryDuringRecoveryPreservesPartialCheckpointAndBlocksResume() {
        val run = Run()
        run.enterRest()
        run.move(2_000)
        run.send(GuidedAction.Tick)
        run.clock.wall = NEXT_DAY
        run.clock.monotonic += 180_000
        run.send(GuidedAction.Recover)
        assertEquals(2_000L, run.interval.accountedMillis)
        assertEquals(AttemptState.EXPIRED, run.state.attempt.state)
        assertSame(run.state, run.send(GuidedAction.Resume).checkpoint)
    }

    @Test fun capturedCommandReadingDefinesSettlementEvenWhenDispatchIsDelayed() {
        val run = Run()
        run.enterFirstExercise()
        run.move(2_147)
        val captured = run.clock.read()
        run.move(80_000)
        run.state = run.engine.dispatch(run.state, run.state.target, GuidedAction.Pause, captured).checkpoint
        assertEquals(2_147L, run.interval.accountedMillis)
        assertEquals(captured.wallMillis, run.state.suspension?.startedAtWallMillis)
    }

    @Test fun invalidExtensionAmountsCannotOverflowOrReduceTargets() {
        val run = Run()
        run.enterFirstExercise()
        for (amount in listOf(-1L, 0L, Long.MAX_VALUE)) {
            run.send(GuidedAction.Extend(amount))
            assertEquals(60_000L, run.interval.targetMillis)
            assertTrue(run.interval.extensions.isEmpty())
        }
    }

    private class FakeClock : GuidedClock {
        var wall = NOON
        var monotonic = 50_000L
        var epoch = "boot"
        var trusted = true
        override fun read() = TimerReading(wall, if (trusted) MonotonicReading(epoch, monotonic) else null)
    }

    private class Run(variant: VariantId = ExerciseSeed.priority, restSeconds: Int? = null) {
        val clock = FakeClock()
        var engine = GuidedExerciseEngine(clock)
        val occurrence = OccurrenceId(ExerciseSeed.morning.id, JohannesburgDay.at(clock.wall))
        private val seed = ExerciseSeed.routine
        private val routine = if (restSeconds == null) seed else RoutineDefinition(
            seed.id, seed.habitId, seed.name, seed.variants.map {
                VariantDefinition(it.id, it.versionId, it.name, it.targets, restSeconds)
            },
        )
        val ledger = Ledger().materialize(ExerciseSeed.morning, routine, clock.wall)
            .start(occurrence, variant, clock.wall, AttemptId("attempt"))
        var state = engine.start(ledger.attempts.getValue(AttemptId("attempt")))
        val interval get() = checkNotNull(state.interval)

        fun send(action: GuidedAction, target: TimerTarget = state.target): GuidedUpdate =
            engine.dispatch(state, target, action).also { state = it.checkpoint }

        fun move(millis: Long) {
            clock.monotonic += millis
            clock.wall += millis
        }

        fun results(kind: IntervalKind) = state.results.filter { it.interval.kind == kind }

        fun finishInterval() {
            if (!interval.presented) send(GuidedAction.Present)
            move(interval.remainingMillis)
            send(GuidedAction.Tick)
        }

        fun enterFirstExercise() {
            finishInterval()
            send(GuidedAction.Present)
        }

        fun enterRest() {
            enterFirstExercise()
            finishInterval()
            send(GuidedAction.Present)
        }

        fun finishAll() {
            // Bounded so a regression that stalls progression fails instead of hanging.
            repeat(2 * state.attempt.definition.targets.size) {
                if (state.interval == null) return
                finishInterval()
            }
            assertEquals(AttemptState.REVIEW_READY, state.attempt.state)
        }
    }

    private companion object {
        const val NEXT_DAY = 1_765_922_400_000L // 2025-12-17 00:00 Johannesburg
        const val NOON = NEXT_DAY - 12 * 60 * 60 * 1_000L
    }
}
