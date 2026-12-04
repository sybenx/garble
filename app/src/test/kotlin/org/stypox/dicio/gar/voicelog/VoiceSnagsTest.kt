package org.stypox.dicio.gar.voicelog

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class VoiceSnagsTest : StringSpec({
    "suspect turns close together are one snag" {
        val snags = VoiceSnags(windowMillis = 180_000)
        snags.place("t3", 0, 5_000) shouldBe VoiceSnags.Place("t3", 1)
        snags.place("t4", 20_000, 25_000) shouldBe VoiceSnags.Place("t3", 2)
        snags.place("t5", 90_000, 100_000) shouldBe VoiceSnags.Place("t3", 3)
    }

    "a long gap starts a new snag" {
        val snags = VoiceSnags(windowMillis = 180_000)
        snags.place("t1", 0, 1_000)
        snags.place("t9", 400_000, 401_000) shouldBe VoiceSnags.Place("t9", 1)
    }

    "reset forgets the open snag" {
        val snags = VoiceSnags()
        snags.place("t1", 0, 1_000)
        snags.reset()
        snags.place("t2", 2_000, 3_000) shouldBe VoiceSnags.Place("t2", 1)
    }
})
