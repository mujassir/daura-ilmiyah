package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.family.FamilyAccount
import com.mujassir.daura.core.data.family.FamilySession
import javax.inject.Inject

/** The parent signed in to Family on this phone, to fill in who registers. Nothing else of Family goes to the quiz, and never its key. */
class QuizParent(private val account: () -> FamilyAccount?) {
    @Inject constructor(session: FamilySession) : this({ session.now.takeIf { it.isParent }?.info?.account })

    /** The first name alone, as other players may see it. */
    val name get() = account()?.name.orEmpty().trim().split(Regex("\\s+")).first().takeIf { it.length <= 20 }.orEmpty()
    /** Not an address that hides the real one: the organiser would not know who it is. */
    val email get() = account()?.email.orEmpty().trim().takeUnless { it.endsWith("@privaterelay.appleid.com", ignoreCase = true) }.orEmpty()
}
