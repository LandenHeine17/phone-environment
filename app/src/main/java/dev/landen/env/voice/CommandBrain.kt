package dev.landen.env.voice

import java.time.ZonedDateTime

/** What the shake screen does next, with the person already looked up. */
sealed interface Outcome {
    data class AddTodo(val task: String) : Outcome
    /** [text] null = ask what the note is. */
    data class AddNote(val text: String?) : Outcome
    data class Call(val person: Person, val number: Int) : Outcome
    data class CallNumber(val number: String) : Outcome
    /** [say] null = ask what to say. */
    data class Text(val person: Person, val number: Int, val say: String?) : Outcome
    /** [seconds] null = ask how long. */
    data class Timer(val seconds: Int?, val label: String?) : Outcome
    data class SetAlarm(val wish: SpokenAlarm.Wish) : Outcome
    /** Two or more people fit: you pick. */
    data class Pick(val people: List<Person>, val calling: Boolean, val say: String?, val wanted: PhoneNumber.Kind?) : Outcome
    /** Nobody in your contacts fits. [todo] is offered instead. */
    data class NoSuchPerson(val who: String, val todo: String) : Outcome
    data class Unclear(val heard: String?) : Outcome
}

/** Turns the recognizer's guesses into one [Outcome]. Pure, tested. */
object CommandBrain {

    data class Decision(val outcome: Outcome, val sure: Boolean, val heard: String?)

    /**
     * Rules only. Every guess the recognizer had is tried, so a name it spelled right in its
     * second guess still counts. When [Decision.sure] is false and there's a model, ask it.
     */
    fun rules(guesses: List<String>, people: List<Person>, now: ZonedDateTime): Decision {
        val heard = guesses.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        val isPerson: (String) -> Float = { w -> PeopleMatcher.best(w, people) }
        var fallback: Decision? = null
        for (g in heard) {
            val r = CommandRules.read(g, now, isPerson) ?: continue
            val d = Decision(resolve(r.command, g, people), r.sure, g)
            if (r.sure && d.outcome !is Outcome.NoSuchPerson) return d
            if (fallback == null) fallback = d.copy(sure = false)
        }
        return fallback ?: Decision(Outcome.Unclear(heard.firstOrNull()), false, heard.firstOrNull())
    }

    /** The model's answer, checked, on top of the rules' reading. The rules' stands when the model has nothing usable. */
    fun withModel(output: String?, rules: Decision, people: List<Person>, now: ZonedDateTime): Decision {
        val heard = rules.heard ?: return rules
        val c = CommandPrompt.parse(output, heard, now) { w -> PeopleMatcher.best(w, people) } ?: return rules
        val o = resolve(c, heard, people)
        // A name nobody has is no better than what the rules had.
        if (o is Outcome.NoSuchPerson && rules.outcome !is Outcome.Unclear) return rules
        return Decision(o, true, heard)
    }

    /** Contacts whose first name or nickname is in what you said (so the model knows who's a person). */
    fun namesIn(heard: String, people: List<Person>): List<String> {
        val words = PeopleMatcher.norm(heard).split(' ').filter { it.length > 2 }
        return words.filter { w -> PeopleMatcher.best(w, people) >= 0.94f }
            .map { it.replaceFirstChar { c -> c.uppercase() } }.distinct().take(3)
    }

    private fun resolve(c: Command, heard: String, people: List<Person>): Outcome = when (c) {
        is Command.Todo -> Outcome.AddTodo(c.task)
        is Command.Note -> Outcome.AddNote(c.text)
        is Command.Timer -> Outcome.Timer(c.seconds, c.label)
        is Command.Alarm -> Outcome.SetAlarm(c.wish)
        is Command.Call -> CommandRules.number(c.who)?.let { Outcome.CallNumber(it) } ?: person(c.who, heard, people, calling = true, say = null)
        is Command.Text -> person(c.who, heard, people, calling = false, say = c.say)
    }

    private fun person(who: String, heard: String, people: List<Person>, calling: Boolean, say: String?): Outcome {
        val found = PeopleMatcher.find(who, people)
        val wanted = if (calling) CommandRules.wantedNumber(heard) else PhoneNumber.Kind.Mobile
        return when (found.size) {
            0 -> Outcome.NoSuchPerson(who, CommandRules.tidy(heard).replaceFirstChar { it.uppercase() })
            1 -> found.single().person.let { p ->
                val n = PeopleMatcher.pickNumber(p, wanted)
                if (calling) Outcome.Call(p, n) else Outcome.Text(p, n, say)
            }
            else -> Outcome.Pick(found.map { it.person }, calling, say, wanted)
        }
    }
}
