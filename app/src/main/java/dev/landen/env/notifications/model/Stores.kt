package dev.landen.env.notifications.model

/**
 * Apps of shops, restaurants and gas stations. What they send is advertising even when it doesn't sound like
 * it ("Grab a fresh pizza for dinner tonight"), except for news about something you bought or booked.
 * Apps that mostly bring you things (DoorDash, Amazon) aren't on the list: too much of theirs matters.
 */
object Stores {
    private val names = Regex(
        "(?i)^(maveri(c?k)|mcdonald'?s|starbucks|taco bell|taco john'?s|chipotle|chick-?fil-?a|wendy'?s|burger king|arby'?s|dairy queen|dq\\b|kfc|popeyes|panera|panda express|" +
            "raising cane'?s|runza|scooter'?s|casey'?s|dunkin'?|sonic( drive-in)?$|subway$|culver'?s|jimmy john'?s|jersey mike'?s|five guys|freddy'?s|qdoba|crumbl|dutch bros|7brew|caribou coffee|" +
            "domino'?s|pizza hut|papa john'?s|little caesars|7-?eleven|circle k|kum (&|and) go|love'?s|pilot flying|sheetz|wawa|quiktrip|" +
            "kohl'?s|old navy|nike$|adidas$|ulta( beauty)?$|sephora|best buy|gamestop|dollar general|hobby lobby|target$|walmart|sam'?s club|costco|hy-?vee|" +
            "temu|shein|aliexpress|wish$|fetch( rewards|:|$)|ibotta|groupon|shopkick|rakuten)",
    )

    /** About an order, a payment, a prescription, your account: worth seeing. */
    private val yours = Regex(
        "(?i)(\\byour (\\w+ ){0,2}(order|package|item|items|delivery|pick-?up|prescription|refill|appointment|reservation|return|refund|payment|receipt|account|card|booking|cart is ready)\\b|" +
            "\\border (#|no\\.?|number|is|has|was|confirmed|placed|received|ready|shipped|delivered|canceled|cancelled|update|status)|\\b(ready for pick-?up|out for delivery|on (its|the|their) way|delivered|arriv(es|ing|ed)|shipped)\\b|" +
            "\\b(receipt|refund(ed)?|prescription|refill|recall(ed)?|password|sign-?in|log-?in|verification|security alert)\\b|\\byou (paid|were charged)\\b|\\bcharged \\$)",
    )

    fun isStore(appLabel: String?, packageName: String) = (appLabel != null && names.containsMatchIn(appLabel.trim())) || "maverik" in packageName

    fun isAd(appLabel: String?, packageName: String, text: String) = isStore(appLabel, packageName) && !yours.containsMatchIn(text)
}
