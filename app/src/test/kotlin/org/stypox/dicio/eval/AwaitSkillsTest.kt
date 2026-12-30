package org.stypox.dicio.eval

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.dicio.skill.skill.Specificity
import org.stypox.dicio.MockSkill
import org.stypox.dicio.MockSkillContext

@OptIn(ExperimentalCoroutinesApi::class)
class AwaitSkillsTest : StringSpec({
    val fallback = MockSkill(Specificity.LOW, 0.0f)

    "an input before the skills are built waits for them and matches" {
        runTest {
            val skill = MockSkill(Specificity.HIGH, 1.0f)
            val empty = SkillRanker(listOf(), fallback)
            val rankers = MutableStateFlow(empty)
            empty.getBest(MockSkillContext, "clock me out") shouldBe null

            val match = async {
                rankers.awaitReplaced(empty, 10_000L) shouldBe true
                rankers.value.getBest(MockSkillContext, "clock me out")
            }
            runCurrent()
            match.isCompleted shouldBe false

            rankers.value = SkillRanker(listOf(skill), fallback)
            (match.await()?.skill === skill) shouldBe true
        }
    }

    "does not wait once the skills are built" {
        runTest {
            val empty = SkillRanker(listOf(), fallback)
            val rankers = MutableStateFlow(SkillRanker(listOf(), fallback))
            rankers.awaitReplaced(empty, 10_000L) shouldBe true
            currentTime shouldBe 0L
        }
    }

    "gives up after the timeout" {
        runTest {
            val empty = SkillRanker(listOf(), fallback)
            MutableStateFlow(empty).awaitReplaced(empty, 10_000L) shouldBe false
            currentTime shouldBe 10_000L
        }
    }
})
