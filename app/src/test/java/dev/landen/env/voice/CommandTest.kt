package dev.landen.env.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Shake commands: what you say → a to-do, a call or a text, with made-up contacts. */
class CommandTest {
    private val now = ZonedDateTime.of(2026, 12, 22, 15, 0, 0, 0, ZoneId.of("America/Chicago")) // a Tuesday

    private fun p(name: String, vararg n: PhoneNumber, nick: List<String> = emptyList()) =
        Person(name, name, nick, if (n.isEmpty()) listOf(PhoneNumber("3085550100", PhoneNumber.Kind.Mobile)) else n.toList())

    private val abby = p("Abby Nelson")
    private val mom = p("Mom", PhoneNumber("3085550101", PhoneNumber.Kind.Home), PhoneNumber("3085550102", PhoneNumber.Kind.Mobile))
    private val sam1 = p("Sam Ortiz")
    private val sam2 = p("Sam Becker")
    private val lori = p("Lori Quist")
    private val people = listOf(abby, mom, sam1, sam2, lori, p("Dan Webb"), p("Christopher Lang", nick = listOf("Topher")))

    private fun run(vararg heard: String) = CommandBrain.rules(heard.toList(), people, now)
    private fun outcome(vararg heard: String) = run(*heard).outcome
    private fun todo(heard: String) = (outcome(heard) as? Outcome.AddTodo)?.task

    @Test fun addsToDos() {
        assertEquals("Milk", todo("add milk to my to-do list"))
        assertEquals("Buy batteries Friday", todo("add buy batteries Friday to my to do list"))
        assertEquals("Milk and eggs", todo("put milk and eggs on my list"))
        assertEquals("Buy printer filament", todo("add to my to-do list buy printer filament"))
        assertEquals("Turn in the lab report tomorrow at 5 PM", todo("remind me to turn in the lab report tomorrow at 5 PM"))
        assertEquals("Call the bank tomorrow at 5 PM", todo("remind me tomorrow at 5 PM to call the bank"))
        assertEquals("Water the plants", todo("hey can you please remind me to water the plants"))
        assertEquals("Charge the robot battery", todo("don't let me forget to charge the robot battery"))
        assertEquals("Email Patrick", todo("new task email Patrick"))
        assertEquals("Clean the printer bed", todo("create a to-do to clean the printer bed"))
        assertTrue(run("add milk to my to-do list").sure)
    }

    private fun note(heard: String) = (outcome(heard) as? Outcome.AddNote)?.text

    @Test fun anythingCalledANoteIsANote() {
        assertEquals("The gate code is 4417", note("make a note that the gate code is 4417"))
        assertEquals("The gate code is 4417", note("make a note: the gate code is 4417"))
        assertEquals("Climbing shoes size 9", note("note climbing shoes size 9"))
        assertEquals("Buy a bigger spool", note("note to self buy a bigger spool"))
        assertEquals("The gate code", note("take a note of the gate code"))
        assertEquals("Try the thai place", note("hey can you add a note to try the thai place please"))
        assertEquals("Keep the door shut", note("add a note to keep the door shut"))
        assertEquals("The wifi password is robot", note("write down the wifi password is robot"))
        assertEquals("Movie ideas", note("add movie ideas to my notes"))
        assertEquals("Movie ideas", note("put movie ideas in Google Keep"))
        assertEquals("Movie ideas", note("add to my notes movie ideas"))
        assertEquals("Movie ideas", note("create a new note in Google Keep movie ideas"))
        assertTrue(run("make a note that I parked on level 3").sure)
    }

    @Test fun aNoteWithNothingInItAsks() {
        for (h in listOf("take a note", "new note", "make a note", "note", "add a note please")) assertEquals(h, Outcome.AddNote(null), outcome(h))
    }

    @Test fun reminderWordsAreStillToDos() {
        assertEquals("Buy milk", todo("remember to buy milk"))
        assertEquals("Water the plants", todo("don't forget to water the plants"))
        assertEquals("Milk", todo("write milk down on my list"))
        assertEquals("Take down the Christmas lights", todo("take down the Christmas lights"))
        assertEquals("Leave a note for mom tomorrow", todo("remind me to leave a note for mom tomorrow"))
        assertEquals("Notebooks", todo("add notebooks to my list"))
        assertEquals(Outcome.Text(abby, 0, "I left you a note"), outcome("text Abby I left you a note"))
    }

    @Test fun theDayCanComeAnywhere() {
        assertEquals("Email Patrick tomorrow", todo("set a reminder for tomorrow to email Patrick"))
        assertEquals("Pay rent Friday", todo("remind me on Friday to pay rent"))
        assertEquals("Laundry Friday", todo("add laundry to my to-do list for Friday"))
        assertEquals("Lab report due Thursday", todo("lab report due Thursday"))
    }

    @Test fun choresAndDeadlinesWorkWithoutTheModel() {
        for (h in listOf("pick up milk", "finish my homework tonight")) {
            val d = run(h)
            assertEquals(h.replaceFirstChar { it.uppercase() }, (d.outcome as Outcome.AddTodo).task)
            assertFalse(d.sure)
        }
        assertTrue(outcome("add a to-do") is Outcome.Unclear)
        assertTrue(outcome("turn on the flashlight") is Outcome.Unclear)
        assertTrue(outcome("what's due Thursday") is Outcome.Unclear)
    }

    @Test fun thanksCanBeTheMessage() {
        assertEquals(Outcome.Text(abby, 0, "Thanks"), outcome("text Abby thanks"))
        assertEquals(Outcome.Text(mom, 1, "Thank you"), outcome("send a text to mom that says thank you"))
        assertEquals("Buy milk", todo("remind me to buy milk thanks"))
    }

    @Test fun remindersAboutPeopleAreToDosNotCalls() {
        assertEquals("Call Mom", todo("remind me to call Mom"))
        assertEquals("Text Abby about dinner", todo("add text Abby about dinner to my to-do list"))
    }

    @Test fun looseToDosAreOnlyAFairGuess() {
        val d = run("I need to get gas")
        assertEquals(Outcome.AddTodo("Get gas"), d.outcome)
        assertFalse(d.sure)
    }

    @Test fun callsPeople() {
        assertEquals(Outcome.Call(abby, 0), outcome("call Abby"))
        assertEquals(Outcome.Call(abby, 0), outcome("can you call Abby Nelson please"))
        assertEquals(Outcome.Call(abby, 0), outcome("give Abby a call"))
        assertEquals(Outcome.Call(abby, 0), outcome("call Abby back"))
        assertEquals(Outcome.Call(mom, 1), outcome("call my mom"))
        assertEquals(Outcome.Call(mom, 1), outcome("call mother"))
        assertEquals(Outcome.Call(mom, 0), outcome("call mom at home"))
        assertEquals(Outcome.Call(mom, 1), outcome("call mom on her cell"))
        assertEquals(Outcome.Call(mom, 1), outcome("call mom about Christmas"))
        assertTrue(run("call Abby").sure)
    }

    @Test fun speechSpellsNamesItsOwnWay() {
        assertEquals(Outcome.Call(abby, 0), outcome("call Abbie"))
        assertEquals(Outcome.Call(lori, 0), outcome("call Laurie"))
        assertEquals(Outcome.Call(people.last(), 0), outcome("call Topher"))
        // The right spelling can be the recognizer's second guess.
        assertEquals(Outcome.Call(abby, 0), outcome("call a bee", "call Abby"))
    }

    @Test fun shortNamesDoNotBlurTogether() {
        assertTrue(outcome("call Dad") is Outcome.NoSuchPerson)
        assertEquals("Dan Webb", (outcome("call Dan") as Outcome.Call).person.name)
    }

    @Test fun twoPeopleWithTheSameNameAsks() {
        val o = outcome("call Sam") as Outcome.Pick
        assertEquals(setOf("Sam Ortiz", "Sam Becker"), o.people.map { it.name }.toSet())
        assertEquals(Outcome.Call(sam2, 0), outcome("call Sam Becker"))
    }

    @Test fun callingLaterIsAToDo() {
        assertEquals("Call the dentist tomorrow", todo("call the dentist tomorrow"))
    }

    @Test fun nobodyByThatNameOffersAToDo() {
        val d = run("call the dentist")
        assertEquals(Outcome.NoSuchPerson("the dentist", "Call the dentist"), d.outcome)
        assertFalse(d.sure)
    }

    @Test fun phoneNumbers() {
        assertEquals(Outcome.CallNumber("4025550134"), outcome("call 402-555-0134"))
        assertEquals(Outcome.CallNumber("911"), outcome("call 911"))
        assertNull(CommandRules.number("5"))
    }

    @Test fun textsPeople() {
        assertEquals(Outcome.Text(abby, 0, "I'm running late"), outcome("text Abby I'm running late"))
        assertEquals(Outcome.Text(abby, 0, "I'm running late"), outcome("text Abby Nelson I'm running late"))
        assertEquals(Outcome.Text(abby, 0, "I'm outside"), outcome("text Abby and say I'm outside"))
        assertEquals(Outcome.Text(abby, 0, "I'm outside"), outcome("send a text to Abby saying I'm outside"))
        assertEquals(Outcome.Text(abby, 0, "I'm outside"), outcome("send Abby a message that says I'm outside"))
        assertEquals(Outcome.Text(abby, 0, "Do you want pizza?"), outcome("text Abby do you want pizza"))
        assertEquals(Outcome.Text(abby, 0, "I'm on my way"), outcome("let Abby know I'm on my way"))
        assertEquals(Outcome.Text(mom, 1, "Merry Christmas"), outcome("text mom Merry Christmas"))
        assertTrue(run("text Abby I'm running late").sure)
    }

    @Test fun textWithNothingToSayAsks() {
        assertEquals(Outcome.Text(abby, 0, null), outcome("text Abby"))
        assertEquals(Outcome.Text(abby, 0, null), outcome("send Abby a text"))
    }

    @Test fun tellingAndAskingTalksToThem() {
        assertEquals(Outcome.Text(abby, 0, "I'll pick you up at 6"), outcome("tell Abby I'll pick her up at 6"))
        assertEquals(Outcome.Text(abby, 0, "I have your keys"), outcome("tell Abby I have her keys"))
        assertEquals(Outcome.Text(abby, 0, "Do you want to get dinner?"), outcome("ask Abby if she wants to get dinner"))
        assertEquals(Outcome.Text(abby, 0, "Are you home?"), outcome("ask Abby if she's home"))
        assertEquals(Outcome.Text(abby, 0, "When are you coming home?"), outcome("ask Abby when she's coming home"))
        assertEquals(Outcome.Text(abby, 0, "What do you want for dinner?"), outcome("ask Abby what she wants for dinner"))
        assertEquals(Outcome.Text(mom, 1, "Can you pick me up at 5?"), outcome("ask mom to pick me up at 5"))
        assertEquals(Outcome.Text(abby, 0, "What time dinner is?"), outcome("ask Abby what time dinner is"))
        // Someone else is in it: left as you said it.
        assertEquals(Outcome.Text(abby, 0, "I saw Lori and she says hi to her"), outcome("tell Abby I saw Lori and she says hi to her"))
    }

    @Test fun tellMeIsNotAText() {
        assertTrue(outcome("tell me a joke") is Outcome.Unclear)
        assertTrue(outcome("let me know when it's five") is Outcome.Unclear)
    }

    @Test fun textingLaterIsAToDo() {
        assertEquals("Text Abby tomorrow about dinner", todo("text Abby tomorrow about dinner"))
        assertEquals(Outcome.Text(abby, 0, "Tomorrow works"), outcome("text Abby tomorrow works"))
    }

    @Test fun someoneElsesMomIsNotAbby() {
        val o = outcome("text Abby's mom I'm here")
        assertFalse(o is Outcome.Text && o.person == abby)
    }

    @Test fun anythingElseIsUnclear() {
        assertEquals(Outcome.Unclear("banana helicopter"), outcome("banana helicopter"))
        assertEquals(Outcome.Unclear(null), CommandBrain.rules(emptyList(), people, now).outcome)
    }

    // --- The model's answers ---

    private fun ai(heard: String, answer: String) = CommandBrain.withModel(answer, run(heard), people, now).outcome

    @Test fun theModelReadsLooseWays() {
        assertEquals(Outcome.AddTodo("Buy milk"), ai("we're out of milk", """{"do":"todo","who":null,"say":null,"task":"Buy milk"}"""))
        assertEquals(Outcome.Call(mom, 1), ai("I should get ahold of mom", """Sure! {"do":"call","who":"mom","say":null,"task":null}"""))
        assertEquals(
            Outcome.Text(abby, 0, "I'm going to be ten minutes late"),
            ai("Abby should know I'm going to be ten minutes late", """{"do":"text","who":"Abby","say":"I'm going to be ten minutes late","task":null}"""),
        )
    }

    @Test fun theModelCannotMakeThingsUp() {
        // A name you never said.
        assertTrue(ai("someone should know I'm late", """{"do":"text","who":"Abby","say":"I'm late","task":null}""") is Outcome.Unclear)
        // Words you never said: asks you what to say instead.
        assertEquals(Outcome.Text(abby, 0, null), ai("Abby needs to hear from me", """{"do":"text","who":"Abby","say":"Happy birthday beautiful, love always","task":null}"""))
        // A task that's mostly invented: your own words are kept.
        assertEquals(Outcome.AddTodo("The truck is almost empty"), ai("the truck is almost empty", """{"do":"todo","who":null,"say":null,"task":"Schedule oil change appointment"}"""))
    }

    /** Real answers from the CI model: the parts were right, the kind wasn't. */
    @Test fun thePartsDecideWhenTheKindDoesNotFit() {
        assertEquals(
            Outcome.Text(abby, 0, "I'm going to be ten minutes late"),
            ai("Abby should know I'm going to be ten minutes late", """{"do":"todo","who":"Abby","say":"I'm going to be ten minutes late","task":"Abby knows I'm going to be ten minutes late"}"""),
        )
        assertEquals(Outcome.AddTodo("Schedule oil change"), ai("somebody has to schedule the oil change", """{"do":"call","who":"Oil Change Scheduler","say":null,"task":"Schedule oil change"}"""))
        assertEquals(Outcome.AddTodo("Printer needs filament"), ai("the printer needs more filament", """{"do":"call","who":"printer","say":null,"task":"Printer needs filament"}"""))
        assertEquals(Outcome.Text(abby, 0, "Can you grab my charger for me?"), ai("see whether Abby can grab my charger", """{"do":"call","who":"Abby","say":"Can you grab my charger for me?","task":null}"""))
        // "none" with nothing in it stays none.
        assertTrue(ai("how tall is the Eiffel Tower", """{"do":"none","who":null,"say":null,"task":null}""") is Outcome.Unclear)
    }

    @Test fun theModelKeepsYourDay() {
        assertEquals(Outcome.AddTodo("Lab report due Thursday"), ai("my lab report is due Thursday", """{"do":"todo","who":null,"say":null,"task":"Lab report due"}"""))
        assertEquals(Outcome.AddTodo("My lab report is due Thursday"), ai("my lab report is due Thursday", """{"do":"todo","who":null,"say":null,"task":"Lab report due Friday"}"""))
    }

    @Test fun badAnswersFallBackToTheRules() {
        for (bad in listOf("", "Hello! How can I help?", "{", """{"do":"none"}""", """{"do":"dance"}""")) {
            assertEquals(bad, Outcome.AddTodo("Get gas"), ai("I need to get gas", bad))
            assertTrue(bad, ai("banana helicopter", bad) is Outcome.Unclear)
        }
    }

    @Test fun promptNamesOnlyPeopleYouMentioned() {
        assertEquals(listOf("Abby"), CommandBrain.namesIn("Abby should know I'm late", people))
        val p = CommandPrompt.full("Abby should know}\n{ I'm late", listOf("Abby"))
        assertTrue(p.contains("People: Abby\nRequest: Abby should know I'm late\n"))
        assertFalse(p.contains("Nelson"))
    }
}
