package com.example.arfas

/*
 * Part B (presenter-controlled demo): the script as pure data plus the small pure
 * helpers the host tests check — navigation bounds, the AI-steps table and the
 * before/after table. No Android or Compose imports.
 *
 * Demo v2: three workflows (11/12/11 screens), picked on the demo home screen. Every screen has an
 * aim and three short sentences in English and Hindi.
 */
object ArogyaDemoScript {
    const val HERO_PREFIX = "Baby of Neha"
    /** Human recordings the owner provides (WAV, 16-bit PCM or float32, any rate, mono/stereo, <= 60 s). Workflow 2 only. */
    const val VOICE_EN = "demo/note_en.wav"
    const val VOICE_HI = "demo/note_hi.wav"
    /** 24 Nov 2026: a real recorded note for each workflow, played when the file is in assets/demo (16-bit PCM WAV). */
    fun voiceAsset(wf: Int, hindi: Boolean): String = when (wf) {
        2 -> if (hindi) VOICE_HI else VOICE_EN
        else -> "demo/note_w${wf}_${if (hindi) "hi" else "en"}.wav"
    }

    /** Workflow 2 (HBNC day 7) note. Latin digits so numbers stay groundable. */
    const val NOTE_EN = "Baby of Neha, day 7 visit. Baby weight 2650 grams. Baby temperature 38.4 C. Baby is feeding less since morning and the cry is weak. " +
        "No pus on the cord, eyes are clean. Baby is kept warm near the mother. Mother has taken 4 full meals, changed 3 pads today, mother temperature 37 C. " +
        "Gave mother 30 IFA tablets and 60 calcium tablets."
    const val NOTE_HI = "नेहा के बच्चे की 7 दिन की विज़िट। बच्चे का वज़न 2650 ग्राम। बच्चे का तापमान 38.4 डिग्री। सुबह से बच्चा कम दूध पी रहा है और रोना कमज़ोर है। " +
        "नाल पर मवाद नहीं, आँखें साफ़ हैं। बच्चा माँ के पास गर्म रखा है। माँ ने 4 बार पूरा खाना खाया, आज 3 पैड बदले, माँ का तापमान 37 डिग्री। " +
        "माँ को 30 IFA गोलियाँ और 60 calcium गोलियाँ दीं।"

    /** Workflow 1: new pregnancy, first ANC home visit (MCP card ANC page). */
    const val NOTE_W1_EN = "Sarita Yadav, 10 weeks pregnant, first pregnancy, first visit. Pregnancy confirmed with the test; used 1 pregnancy test kit. " +
        "Complains of mild nausea. No bleeding, no headache, no fever. " +
        "ANM checked at VHSND: weight 49 kg, height 152 cm, pulse 82, BP 110/70, Hb 10.2. No pallor, no swelling. " +
        "Urine albumin nil, urine sugar nil. Blood group B positive. HIV test done. ANM gave Td-1 injection. " +
        "Delivery planned at CHC Mishrikh. IFA and calcium start from the next visit, in the second trimester. Next check-up at 14 weeks."
    const val NOTE_W1_HI = "सरिता यादव, 10 हफ़्ते की गर्भवती, पहली गर्भावस्था, पहली विज़िट। टेस्ट से गर्भ पक्का किया; 1 pregnancy test kit इस्तेमाल की। " +
        "शिकायत: हल्की मतली। खून नहीं, सिरदर्द नहीं, बुखार नहीं। " +
        "VHSND पर ANM ने जाँचा: वज़न 49 kg, ऊँचाई 152 cm, नब्ज़ 82, BP 110/70, Hb 10.2। पीलापन नहीं, सूजन नहीं। " +
        "पेशाब में एल्बुमिन नहीं, पेशाब में शुगर नहीं। ब्लड ग्रुप B positive। HIV जाँच हुई। ANM ने Td-1 इंजेक्शन दिया। " +
        "प्रसव CHC मिश्रिख में होगा। IFA और calcium अगली विज़िट से, दूसरी तिमाही में शुरू होंगे। अगली जाँच 14 हफ़्ते पर।"

    /** Workflow 3: sick child with diarrhoea (sick-child form; ORS and zinc leave the kit). */
    const val NOTE_W3_EN = "Child Rohan, 14 months. Loose stools 4 times since yesterday. Drinking well, no blood in stool, not lethargic, no vomiting, no fits. " +
        "Temperature 37.2. Breathing normal. Gave 4 ORS packets and 14 zinc tablets. Not referred. Follow up in 2 days."
    const val NOTE_W3_HI = "बच्चा रोहन, 14 महीने। कल से 4 बार दस्त। ठीक से पी रहा है, मल में खून नहीं, सुस्त नहीं, उल्टी नहीं, दौरे नहीं। " +
        "तापमान 37.2। साँस सामान्य। 4 ORS पैकेट और 14 zinc गोलियाँ दीं। रेफ़र नहीं किया। 2 दिन बाद फिर देखना।"

    /** Workflow 1 person (the registration slip photo carries exactly these details; used typed if the photo is skipped). */
    const val W1_NAME = "Sarita Yadav"
    const val W1_RELATIVE = "Ramesh Yadav"
    const val W1_AGE = "23"
    const val W1_PHONE = "9000000301"
    const val W1_HOUSE = "H-051"
    const val W1_WEEKS = 10L
    /** Workflow 3 person (in the sample village). */
    const val W3_NAME = "Child Rohan"

    /** The slide example (Integrated ASHA Training Module Part B, p.18): answered in both modes. */
    const val QUESTION_EN = "What should be applied on the baby's cord stump?"
    const val QUESTION_HI = "बच्चे की नाल पर क्या लगाना चाहिए?"
    /** The one follow-up on the Ask SOP scene; the runtime session remembers the first question. */
    const val FOLLOWUP_EN = "How often should the cord be checked?"
    const val FOLLOWUP_HI = "नाल की जाँच कितनी बार करनी चाहिए?"
    /** Part D3 gold scene: Hinglish + Hindi paraphrases, answered live (designed for VA-005, Part B p.19). */
    const val GOLD_EN = "baby ko pehla gaadha doodh dena chahiye?"
    const val GOLD_HI = "क्या बच्चे को पहला गाढ़ा दूध देना चाहिए?"

    /**
     * One demo screen. [aim]: what this screen of the app is for (shown first, as "Aim");
     * [narration]: how it is done, read aloud sentence by sentence; [screen]: the app-screen heading.
     */
    data class Scene(val id: String, val title: String, val hi: String, val narration: List<String>, val narrationHi: List<String>,
                     val screen: String = "", val screenHi: String = "", val aim: String = "", val aimHi: String = "")

    /** A complete workflow the presenter picks on the demo home screen. */
    data class Workflow(val id: Int, val title: String, val hi: String, val line: String, val lineHi: String, val scenes: List<Scene>)

    private fun sc(id: String, title: String, hi: String, en: List<String>, hiN: List<String>, screen: String, screenHi: String, aim: String, aimHi: String) =
        Scene(id, title, hi, en, hiN, screen, screenHi, aim, aimHi)

    /** Screen 1 of every workflow: who Sunita is + today's plan (fixed schedules). */
    private fun plan(story: String, storyHi: String) = sc("plan", "Sunita's day begins", "सुनीता का दिन शुरू",
        listOf("Sunita is the ASHA for Rampur, a village of about 1,000 people.", story, "These visits follow the fixed schedules in the government guidelines."),
        listOf("सुनीता रामपुर गाँव की आशा हैं, जहाँ लगभग 1,000 लोग रहते हैं।", storyHi, "ये विज़िट सरकारी दिशानिर्देशों के तय शेड्यूल के अनुसार होती हैं।"),
        "Home · Today's plan", "होम · आज की योजना",
        "Sunita keeps 10 paper registers and plans every visit from memory.", "सुनीता 10 कागज़ी रजिस्टर रखती हैं और हर विज़िट याद से तय करती हैं।")

    private fun formOpens(what: String, whatHi: String) = sc("form", "The right form opens by itself", "सही फ़ॉर्म अपने-आप खुलता है",
        listOf(what, "The app opens that official form, every row exactly as printed.", "No searching through papers."),
        listOf(whatHi, "ऐप वही सरकारी फ़ॉर्म खोलता है, हर पंक्ति छपे फ़ॉर्म जैसी।", "कागज़ों में ढूँढना नहीं पड़ता।"),
        "Visit · Official form", "विज़िट · सरकारी फ़ॉर्म",
        "Finding the right page of the right form takes time in the field.", "फ़ील्ड में सही फ़ॉर्म का सही पन्ना ढूँढने में समय जाता है।")

    private fun voice(form: String, formHi: String) = sc("voice", "Sunita speaks, the form fills", "सुनीता बोलती हैं, फ़ॉर्म भरता है",
        listOf("Sunita speaks one short note about the visit.", "The phone writes down her words and fills the $form, showing where each value came from.", "She checks the values and confirms them."),
        listOf("सुनीता विज़िट के बारे में एक छोटा नोट बोलती हैं।", "फ़ोन उनके शब्द लिखता है और $formHi भरता है, हर मान कहाँ से आया यह दिखाते हुए।", "वे मान जाँचकर पक्का करती हैं।"),
        "Visit · Voice note", "विज़िट · वॉइस नोट",
        "Writing every value by hand, often late at night after the visits.", "हर मान हाथ से लिखना, अक्सर देर रात विज़िट के बाद।")

    private fun danger(en: String, hi: String) = sc("danger", "Danger signs come first", "पहले खतरे के लक्षण",
        listOf("Before anything else, the app checks for danger signs.", "It uses the government's own danger-sign rules.", en),
        listOf("सबसे पहले ऐप खतरे के लक्षण जाँचता है।", "इसके लिए सरकार के अपने खतरे के नियम हैं।", hi),
        "Visit · Danger signs", "विज़िट · खतरे के लक्षण",
        "A danger sign missed or reported late can cost a life.", "छूटा या देर से बताया गया खतरे का लक्षण जान ले सकता है।")

    private fun ask(en: String, hi: String) = sc("sops", "Answers from the official guide", "सरकारी गाइड से जवाब",
        listOf(en, "Instead of searching hundreds of pages, the app answers offline from 68 official SOPs and guidelines.",
            "The answer comes from the original document, and she can open that page to check she is taking the right action."),
        listOf(hi, "सैकड़ों पन्ने खोजने के बजाय, ऐप बिना इंटरनेट 68 सरकारी SOP और दिशानिर्देशों से जवाब देता है।",
            "जवाब मूल दस्तावेज़ से आता है, और वे वह पन्ना खोलकर पक्का कर सकती हैं कि सही कदम उठा रही हैं।"),
        "Ask SOP · Answer from 68 official documents", "SOP · 68 सरकारी दस्तावेज़ों से जवाब",
        "An ASHA must follow hundreds of pages of SOPs and guidelines, impossible to search during a visit.",
        "आशा को सैकड़ों पन्नों के SOP और दिशानिर्देश मानने होते हैं, जिन्हें विज़िट के दौरान खोजना असंभव है।")

    private fun explain(en: String, hi: String) = sc("explain", "Explaining to the family", "परिवार को समझाना",
        listOf(en, "The app can read the guide's words aloud in Hindi.", "The original page is one tap away."),
        listOf(hi, "ऐप गाइड के शब्द हिंदी में पढ़कर सुना सकता है।", "मूल पन्ना एक टैप पर खुलता है।"),
        "Visit · Original passage", "विज़िट · मूल अनुच्छेद",
        "Families trust what they can see and hear, not just what they are told.", "परिवार उस पर भरोसा करते हैं जो वे देख-सुन सकें।")

    private fun save(en: String, hi: String) = sc("saved", "One save updates everything", "एक सेव, सब अपडेट",
        listOf("Sunita saves once.", en, "Each updated record opens with one tap."),
        listOf("सुनीता एक बार सेव करती हैं।", hi, "हर अपडेट रिकॉर्ड एक टैप में खुलता है।"),
        "Visit · Save", "विज़िट · सेव",
        "The same visit is copied into 4 or 5 registers by hand.", "एक ही विज़िट 4-5 रजिस्टरों में हाथ से उतारी जाती है।")

    private fun card(en: String, hi: String) = sc("mcpcard", "The MCP card, filled", "MCP कार्ड, भरा हुआ",
        listOf("This is the official MCP card, in its printed layout.", en, "Today's changes are highlighted in yellow."),
        listOf("यह आधिकारिक MCP कार्ड है, छपे कार्ड जैसा।", hi, "आज के बदलाव पीले रंग में हैं।"),
        "MCP card · Official", "MCP कार्ड · आधिकारिक",
        "Cards are often incomplete, and a family's history gets lost.", "कार्ड अक्सर अधूरे रहते हैं, और परिवार का इतिहास खो जाता है।")

    private val practice = sc("practice", "Learning a little every day", "रोज़ थोड़ा सीखना",
        listOf("At the end of the day, the app asks Sunita three short questions.", "They come from the official guides.", "Each answer shows its source page."),
        listOf("दिन के अंत में ऐप सुनीता से तीन छोटे सवाल पूछता है।", "ये सरकारी गाइड से बनते हैं।", "हर जवाब के साथ उसका स्रोत पन्ना दिखता है।"),
        "Learn · Daily practice", "सीखें · रोज़ अभ्यास",
        "Training happens once a year and is soon forgotten.", "ट्रेनिंग साल में एक बार होती है और जल्दी भूल जाती है।")

    private val summary = sc("summary", "Guidance and monitoring", "मार्गदर्शन और निगरानी",
        listOf("Every saved visit fills the official registers, ready to share with the ANM and block team.", "Due visits, referrals and stock are tracked automatically, so help reaches families on time.", "Most of this runs on the phone, even offline, and patient photos never leave it."),
        listOf("हर सेव विज़िट सरकारी रजिस्टर भरती है, जो ANM और ब्लॉक टीम से साझा करने को तैयार रहते हैं।", "बाकी विज़िट, रेफ़रल और स्टॉक अपने-आप ट्रैक होते हैं, ताकि मदद समय पर पहुँचे।", "ज़्यादातर काम फ़ोन पर, बिना इंटरनेट भी होता है, और मरीज़ की फ़ोटो फ़ोन से बाहर नहीं जाती।"),
        "Monitoring · Impact", "निगरानी · असर",
        "Supervisors see the work weeks later, on paper.", "सुपरवाइज़र को काम हफ़्तों बाद, कागज़ पर दिखता है।")

    val workflow1 = Workflow(1, "A new pregnancy", "नई गर्भावस्था",
        "Sunita learns Sarita is pregnant, registers her from one photo and completes her first antenatal visit.",
        "सुनीता को पता चलता है कि सरिता गर्भवती है, एक फ़ोटो से पंजीकरण करती हैं और पहली ANC विज़िट पूरी करती हैं।", listOf(
        plan("This morning a neighbour tells her that Sarita, a young woman, is pregnant.", "आज सुबह एक पड़ोसी बताती हैं कि युवती सरिता गर्भवती है।"),
        sc("addperson", "Sarita joins the registers from one photo", "एक फ़ोटो से सरिता रजिस्टर में",
            listOf("Sarita shows the registration slip from the ANM, and Sunita takes one photo.", "The phone reads her name, husband, age, mobile and LMP, and removes any Aadhaar number.", "One tap adds Sarita to the village and pregnancy registers."),
            listOf("सरिता ANM की दी हुई पंजीकरण पर्ची दिखाती हैं, और सुनीता एक फ़ोटो लेती हैं।", "फ़ोन नाम, पति, उम्र, मोबाइल और LMP पढ़ता है, और आधार नंबर हटा देता है।", "एक टैप में सरिता गाँव और गर्भवती रजिस्टर में जुड़ जाती हैं।"),
            "Register · Add person", "रजिस्टर · नया व्यक्ति",
            "Copying every detail into several registers by hand, with mistakes.", "हर जानकारी कई रजिस्टरों में हाथ से लिखना, गलतियों के साथ।"),
        formOpens("From her LMP, the app knows Sarita is in her first trimester.", "LMP से ऐप जानता है कि सरिता पहली तिमाही में हैं।"),
        voice("antenatal page", "ANC पेज"),
        danger("Let's see what the rules find in Sarita's note.", "देखते हैं नियमों को सरिता के नोट में क्या मिलता है।"),
        ask("Sarita asks how many iron tablets to take, so Sunita asks the app.", "सरिता पूछती हैं कि आयरन की कितनी गोलियाँ लें, तो सुनीता ऐप से पूछती हैं।"),
        explain("Sunita shows Sarita's family the guide's own words on iron tablets.", "सुनीता सरिता के परिवार को आयरन की गोलियों पर गाइड के अपने शब्द दिखाती हैं।"),
        save("In the background, the antenatal page, MCP card, pregnancy register, stock and next visit date all update together.", "पीछे से ANC पेज, MCP कार्ड, गर्भवती रजिस्टर, स्टॉक और अगली विज़िट की तारीख़ एक साथ अपडेट होते हैं।"),
        card("Sarita's details fill page 3, and today's visit fills page 5.", "सरिता की जानकारी पेज 3 पर, और आज की विज़िट पेज 5 पर भरी है।"),
        practice, summary))

    val workflow2 = Workflow(2, "A newborn in danger", "खतरे में नवजात",
        "On a day-7 home visit, Sunita catches a danger sign, alerts the ANM in seconds and sends the baby to the PHC.",
        "7वें दिन की विज़िट में सुनीता खतरे का लक्षण पकड़ती हैं, सेकंडों में ANM को बताती हैं और बच्चे को PHC भेजती हैं।", listOf(
        plan("Today Neha's baby, born at home, is 7 days old and due for a home visit.", "आज नेहा का बच्चा, जो घर पर जन्मा, 7 दिन का है और उसकी विज़िट है।"),
        sc("card", "The ANM's entries, from one photo", "एक फ़ोटो से ANM की लिखी बातें",
            listOf("Neha shows the baby's MCP card, where the ANM wrote the birth vaccines.", "Sunita takes a photo, and the phone reads the vaccines and dates.", "She ticks what is correct, and the app's card updates."),
            listOf("नेहा बच्चे का MCP कार्ड दिखाती हैं, जिस पर ANM ने जन्म के टीके लिखे हैं।", "सुनीता फ़ोटो लेती हैं, और फ़ोन टीके और तारीख़ें पढ़ता है।", "वे सही बातों पर निशान लगाती हैं, और ऐप का कार्ड अपडेट होता है।"),
            "MCP card · Photo", "MCP कार्ड · फ़ोटो",
            "Retyping what the ANM wrote on the card.", "ANM की लिखी बातें दोबारा लिखना।"),
        formOpens("The baby is 7 days old, so the home-visit form opens at the day-7 column.", "बच्चा 7 दिन का है, इसलिए गृह भ्रमण फ़ॉर्म 7वें दिन के कॉलम पर खुलता है।"),
        voice("home-visit form", "गृह भ्रमण फ़ॉर्म"),
        danger("Let's see what the rules find in the note on Neha's baby.", "देखते हैं नियमों को नेहा के बच्चे के नोट में क्या मिलता है।"),
        sc("anm", "The ANM knows in seconds", "सेकंडों में ANM को खबर",
            listOf("The ANM must know about the referral at once.", "The app drafts a WhatsApp message from Sunita's own findings.", "She reads it and sends it in one tap."),
            listOf("ANM को रेफ़रल के बारे में तुरंत पता होना चाहिए।", "ऐप सुनीता के अपने निष्कर्षों से WhatsApp संदेश लिखता है।", "वे इसे पढ़कर एक टैप में भेजती हैं।"),
            "Visit · Alert the ANM", "विज़िट · ANM को सूचना",
            "Phone calls that do not connect, and help that comes late.", "फ़ोन कॉल जो नहीं लगते, और मदद जो देर से आती है।"),
        ask("Neha asks which danger signs to watch for, so Sunita asks the app.", "नेहा पूछती हैं कि किन खतरे के लक्षणों पर नज़र रखें, तो सुनीता ऐप से पूछती हैं।"),
        explain("Sunita explains to Neha's family why the baby must go to the PHC today.", "सुनीता नेहा के परिवार को समझाती हैं कि बच्चे को आज PHC क्यों जाना है।"),
        save("In the background, the home-visit form, both MCP cards, the growth chart, the referral and the stock update together.", "पीछे से गृह भ्रमण फ़ॉर्म, दोनों MCP कार्ड, वज़न चार्ट, रेफ़रल और स्टॉक एक साथ अपडेट होते हैं।"),
        card("Today's visit filled the day-7 column, the vaccines and the growth chart.", "आज की विज़िट से 7वें दिन का कॉलम, टीके और वज़न चार्ट भरे।"),
        practice, summary))

    val workflow3 = Workflow(3, "A sick child and the drug kit", "बीमार बच्चा और दवा किट",
        "Sunita treats Rohan's diarrhoea at home, the kit's stock updates itself, and a refill is requested before it runs out.",
        "सुनीता रोहन के दस्त का घर पर इलाज करती हैं, किट का स्टॉक अपने-आप अपडेट होता है, और ख़त्म होने से पहले रिफिल माँगा जाता है।", listOf(
        plan("Today little Rohan's mother calls: he has had loose stools since morning.", "आज छोटे रोहन की माँ बुलाती हैं: उसे सुबह से दस्त हो रहे हैं।"),
        formOpens("Rohan is unwell, so the sick-child form opens.", "रोहन बीमार है, इसलिए बीमार-बच्चा फ़ॉर्म खुलता है।"),
        voice("sick-child form", "बीमार-बच्चा फ़ॉर्म"),
        danger("Let's see what the rules find in Rohan's note.", "देखते हैं नियमों को रोहन के नोट में क्या मिलता है।"),
        ask("Sunita asks the app how to prepare ORS at home.", "सुनीता ऐप से पूछती हैं कि घर पर ORS कैसे बनाएँ।"),
        explain("Rohan's mother learns to make and give ORS, from the guide's own steps.", "रोहन की माँ गाइड के अपने चरणों से ORS बनाना और पिलाना सीखती हैं।"),
        save("In the background, the form, the follow-up date and the stock register update, and the app notices zinc has run out.", "पीछे से फ़ॉर्म, अगली तारीख़ और स्टॉक रजिस्टर अपडेट होते हैं, और ऐप देखता है कि ज़िंक ख़त्म हो गया है।"),
        sc("refill", "A refill in one tap", "एक टैप में रिफिल",
            listOf("The app sees which kit medicines are out or low.", "It writes the refill request with exact balances.", "Sunita sends it to the ANM on WhatsApp."),
            listOf("ऐप देखता है कि किट की कौन सी दवाइयाँ ख़त्म या कम हैं।", "वह सही बचे हुए नंबरों के साथ रिफिल अनुरोध लिखता है।", "सुनीता इसे WhatsApp पर ANM को भेजती हैं।"),
            "Drug kit · Refill", "दवा किट · रिफिल",
            "The kit runs empty before anyone notices.", "किसी के ध्यान देने से पहले किट ख़ाली हो जाती है।"),
        sc("medscan", "New stock from a photo", "फ़ोटो से नया स्टॉक",
            listOf("The refill arrives at the sub-centre.", "Sunita photographs the new strip, and the phone reads its name, batch and expiry.", "It goes straight into the stock register."),
            listOf("रिफिल उप-केंद्र पर पहुँचता है।", "सुनीता नई पट्टी की फ़ोटो लेती हैं, और फ़ोन नाम, बैच और एक्सपायरी पढ़ता है।", "यह सीधे स्टॉक रजिस्टर में जुड़ जाता है।"),
            "Drug kit · Receive", "दवा किट · प्राप्ति",
            "Stock is counted by hand and expiry dates are missed.", "स्टॉक हाथ से गिना जाता है और एक्सपायरी छूट जाती है।"),
        practice, summary))

    val workflows = listOf(workflow1, workflow2, workflow3)

    /** The scenes of workflow [wf] (1–3); anything else falls back to workflow 2. */
    fun flow(wf: Int): List<Scene> = (workflows.firstOrNull { it.id == wf } ?: workflow2).scenes

    /** Backwards-compatible: the original hero workflow (newborn day 7). */
    val scenes: List<Scene> get() = workflow2.scenes

    /** The typed note for workflow [wf] in the chosen language. */
    fun note(wf: Int, hindi: Boolean): String = when (wf) {
        1 -> if (hindi) NOTE_W1_HI else NOTE_W1_EN
        3 -> if (hindi) NOTE_W3_HI else NOTE_W3_EN
        else -> if (hindi) NOTE_HI else NOTE_EN
    }

    /** The Ask SOP question and follow-up for each workflow. */
    // 23 Nov 2026 (project owner: demo only questions the app answers from the right pages). Checked with the app's E5 +
    // re-ranker on the guide DB: the right page is in the top 3 passages for each question and follow-up, English and Hindi.
    // Replaced: 8th-month bleeding (its guide chunk buries the danger-sign list in anaemia text) and newborn visit count
    // (no schedule page reached the top 3). Gemma's answers still to be confirmed on the phone.
    fun question(wf: Int, hindi: Boolean): String = when (wf) {
        1 -> if (hindi) "गर्भवती महिला को IFA की कितनी गोलियाँ और कितने दिन तक लेनी चाहिए?" else
            "How many IFA tablets should a pregnant woman take and for how long?"
        3 -> if (hindi) "घर पर ORS बनाने के गाइड के पन्ने दिखाओ?" else
            "Show me the guideline pages for preparing ORS at home?"
        else -> if (hindi) "नवजात शिशु में खतरे के लक्षण क्या हैं?" else
            "What are the danger signs in a newborn baby?"
    }
    fun followUp(wf: Int, hindi: Boolean): String = when (wf) {
        1 -> if (hindi) "अगर उसे गंभीर खून की कमी हो तो क्या करें?" else "What should be done if she has severe anaemia?"
        3 -> if (hindi) "दस्त वाले बच्चे को कब रेफ़र करना चाहिए?" else "When should a child with diarrhoea be referred?"
        else -> if (hindi) "अगर बच्चे में इनमें से कोई लक्षण हो तो आशा को क्या करना चाहिए?" else
            "What should the ASHA do if the baby has one of these signs?"
    }

    /**
     * Danger check for the demo, by fixed rules only: the danger-sign engine on her own words (newborn /
     * postnatal mother), then the official form's own action rules on the confirmed values. Never AI.
     */
    fun dangerLines(note: String, spec: FormSpec, values: Map<String, String>, visit: ArogyaVisit, hindi: Boolean): List<String> {
        val a = ArogyaDangerSigns.evaluate(note, visit)
        val who = { s: ArogyaDangerSigns.Subject -> when (s) { ArogyaDangerSigns.Subject.INFANT -> if (hindi) "बच्चा: " else "Baby: "; ArogyaDangerSigns.Subject.MOTHER -> if (hindi) "माँ: " else "Mother: "; else -> "" } }
        val rules = a.findings.map { f ->
            (if (f.level == ArogyaDangerSigns.Level.URGENT) "⚠ " else "• ") + who(f.subject) + (if (hindi) f.sign.hi else f.sign.en) +
                (if (f.evidence.isNotBlank()) " — “${f.evidence}”" else "")
        }
        val form = ArogyaOfficialForms.dangers(spec, values).map { "• $it" }
        return (rules + form).distinct()
    }

    /** Rows the danger rules check on this form (shown when nothing is found, so "none" is visibly a checked result). */
    fun dangerChecked(spec: FormSpec, hindi: Boolean): List<String> =
        spec.fields.filter { it.dangerIf.isNotBlank() }.map { if (hindi) it.hi else it.label }.take(8)

    /** 24 Nov 2026 (project owner): spoken and shown once the danger rules have run, from what they actually found. */
    fun dangerResult(dangers: List<String>, hindi: Boolean): String {
        if (dangers.isEmpty()) return if (hindi) "नियमों को कोई खतरे का लक्षण नहीं मिला, इसलिए विज़िट घर पर ही आगे चलेगी।"
            else "The rules found no danger signs, so the visit continues at home."
        // Said aloud: "Baby: Fever / temperature ≥37.5 °C — “38.4”" becomes "fever" (no symbols for the voice to stumble on).
        val names = dangers.map { d -> d.removePrefix("⚠ ").removePrefix("• ").substringBefore(" — ").let { t -> if (t.indexOf(": ") in 1..12) t.substringAfter(": ") else t }
            .substringBefore(" / ").substringBefore(" (").trim().let { t -> if (hindi) t else t.replaceFirstChar { it.lowercase() } } }.filter { it.isNotBlank() }.distinct()
        val top = names.take(3)
        val and = if (hindi) " और " else " and "
        val shown = if (top.size <= 1) top.joinToString() else top.dropLast(1).joinToString(", ") + and + top.last()
        return if (hindi) "नियमों को ${names.size} खतरे के लक्षण मिले: $shown। आज ही रेफ़र करना है।"
            else "The rules found ${names.size} danger sign${if (names.size == 1) "" else "s"}: $shown. Refer today."
    }

    /** The fixed referral advice the family explanation starts from when danger signs were found (rules, not AI). */
    fun referralAdvice(dangers: List<String>): String =
        if (dangers.isEmpty()) "" else "Danger signs found: " + dangers.joinToString("; ") { it.removePrefix("⚠ ").removePrefix("• ") } +
            ". Refer now: take the baby to the PHC today. Keep the baby warm and keep breastfeeding on the way."

    /** A test kit used from the ASHA's drug kit ("used 1 pregnancy test kit") also leaves the stock; "used pads" does not. */
    private val USED_KIT = Regex("(?i)\\bused\\b[^.;]*\\bkits?\\b|kit[^।;]*इस्तेमाल")
    private val GIVE_WORDS = Regex("(?i)\\b(gave|given|give|issued)\\b|दी|दिए|दिया|दीं")

    /**
     * Medicines handed over, read by fixed rules from the sentences of [note] that say "gave":
     * each "N <kit item>" in those sentences. Used where the form has no medicine rows (HBNC).
     */
    fun medicinesGiven(note: String, catalog: List<String>): List<VoiceStockLine> =
        note.split(Regex("(?<!\\d)\\.|\\.(?!\\d)|[।\\n]")).flatMap { it.split(";") }.filter { GIVE_WORDS.containsMatchIn(it) || USED_KIT.containsMatchIn(it) }
            .flatMap { ArogyaVoiceStock.parseRules(it, catalog) }
            .map { it.copy(op = "give") }.distinctBy { it.item }
}

/** One AI step the demo really ran: the feature, the engine that ran it, and how long it took. */
data class ArogyaAiTick(val feature: String, val featureHi: String, val model: String, val ms: Long, val cloud: Boolean)

/** Presenter navigation: scene indexes 0..scenes.size, where scenes.size is the end screen. */
object ArogyaDemoNav {
    fun next(i: Int, n: Int): Int = (i + 1).coerceIn(0, n)
    fun back(i: Int): Int = (i - 1).coerceAtLeast(0)
    fun isEnd(i: Int, n: Int): Boolean = i >= n
    fun label(i: Int, n: Int, hindi: Boolean): String =
        if (isEnd(i, n)) { if (hindi) "डेमो पूरा" else "Demo complete" }
        else { if (hindi) "सीन ${i + 1} / $n" else "Scene ${i + 1} of $n" }
}

/** The "What AI did" and "Before/after" tables, built only from ticks the demo recorded. */
object ArogyaDemoTicks {
    data class Row(val step: String, val benefit: String, val model: String, val cloud: Boolean, val ms: Long)
    data class BeforeAfter(val task: String, val before: String, val afterMs: Long)

    private fun benefit(feature: String, hindi: Boolean): String = when (feature) {
        "speech-to-text" -> if (hindi) "बोलना लिखने से तेज़" else "Speaking beats typing"
        "form filling + evidence check" -> if (hindi) "एक नोट से पूरा फ़ॉर्म" else "One note fills the whole form"
        "guide search + grounded answer" -> if (hindi) "मूल सरकारी SOP पन्ने और संदर्भ" else "Original government SOP pages with references"
        "guide follow-up" -> if (hindi) "दोबारा पूछने पर भी जवाब" else "Follow-ups work too"
        "gold-layer answer" -> if (hindi) "अपने शब्दों में पूछो, हवाले वाला जवाब" else "Ask in her own words, get a cited answer"
        "online check" -> if (hindi) "आधिकारिक वेबसाइट से दोबारा जाँच" else "Official websites double-check"
        "card text reading + extraction" -> if (hindi) "कार्ड नकल नहीं करना पड़ता" else "No copying the card by hand"
        "medicine scan" -> if (hindi) "पत्ता फ़ोटो से स्टॉक में" else "A strip photo becomes stock"
        "SOP retrieval + cited summary" -> if (hindi) "मूल सरकारी SOP पन्ने और संदर्भ" else "Original government SOP pages with references"
        "Hindi for the family" -> if (hindi) "परिवार हिंदी में समझा" else "The family understands in Hindi"
        "medicine scan (online)" -> if (hindi) "पत्ता फ़ोटो से स्टॉक में" else "A strip photo becomes stock"
        "kit count estimate", "SAM 3.1 count" -> if (hindi) "शेल्फ़ गिनने में मदद" else "Counting help for the shelf"
        "ANM message" -> if (hindi) "संदेश लिखने में मदद" else "The message writes itself"
        "family explanation" -> if (hindi) "परिवार हिंदी में समझा" else "The family understands in Hindi"
        "add person from photo" -> if (hindi) "फ़ोटो से नाम जुड़ा" else "A photo registers the newcomer"
        "daily practice" -> if (hindi) "रोज़ अभ्यास, स्रोत के साथ" else "Daily practice, with sources"
        "reading aloud" -> if (hindi) "पढ़ना न आए तब भी चले" else "Works even when reading is hard"
        else -> if (hindi) "सुनीता की मदद" else "Helps Sunita"
    }

    /** Every recorded tick becomes one row; the danger-rules row is ⚙, never AI. */
    fun rows(ticks: List<ArogyaAiTick>, dangerRan: Boolean, hindi: Boolean): List<Row> {
        val out = ticks.map { t ->
            Row(if (hindi) t.featureHi else t.feature, benefit(t.feature, hindi), t.model, t.cloud, t.ms)
        }.toMutableList()
        if (dangerRan) out += Row(if (hindi) "खतरे के नियम" else "Danger rules",
            if (hindi) "तय नियम — तुरंत रेफ़र" else "Fixed rules — refer at once",
            if (hindi) "⚙ तय नियम (AI नहीं)" else "⚙ Fixed rules (not AI)", false, 0)
        return out
    }

    // ── Demo UI pass: the "AI tools" table and the "How AI eased the visit" table ──

    /**
     * One app feature with the tool that runs it on the phone (offline) and in the cloud (online).
     * [metaOffline]/[metaOnline]: legacy highlight flags, all false since the Meta retirement. [keys]: the tick features that prove it ran today.
     * [rule]: fixed government rules, never AI. [phoneOnly]: kept on the phone on purpose (privacy).
     */
    data class Tool(
        val feature: String, val featureHi: String,
        val offline: String, val offlineHi: String, val metaOffline: Boolean,
        val online: String, val onlineHi: String, val metaOnline: Boolean,
        val keys: List<String>, val rule: Boolean = false, val phoneOnly: Boolean = false
    )
    data class ToolRow(val tool: Tool, val ranMs: Long, val ranCloud: Boolean?, val ran: Boolean)

    // BuildHybridAI build: the same features run on Firebase AI Logic hybrid inference (Gemini Nano on the phone,
    // cloud Gemini online); the main app keeps Gemma 3n and Qwen on Groq.
    private val GEMMA get() = if (ArogyaFlags.googleHybrid) "Gemini Nano (Google, Firebase AI Logic)" else "Gemma 3n E2B (Google)"
    private val QWEN get() = if (ArogyaFlags.googleHybrid) "Gemini in the cloud (Firebase AI Logic)" else "Qwen3.8 27B (Groq)"
    private const val OCR = "ML Kit text (Google)"

    /** Every AI feature in the app, with its real tools (as wired in ArogyaVisitAi / MetaModelApi). */
    val tools = listOf(
        Tool("Speech to text", "बोलकर लिखना", "Whisper (OpenAI)", "Whisper (OpenAI)", false,
            "—", "—", false, listOf("speech-to-text")),
        Tool("Form filled from the voice note", "वॉइस नोट से फ़ॉर्म भरना", GEMMA, GEMMA, false, QWEN, QWEN, false,
            listOf("form filling + evidence check")),
        Tool("Danger signs", "खतरे के लक्षण", "Fixed government rules", "तय सरकारी नियम", false,
            "Fixed government rules", "तय सरकारी नियम", false, emptyList(), rule = true),
        Tool("ANM message draft", "ANM संदेश ड्राफ़्ट", GEMMA, GEMMA, false, QWEN, QWEN, false, listOf("ANM message")),
        Tool("Family explanation in Hindi", "परिवार को हिंदी में समझाना", GEMMA, GEMMA, false, QWEN, QWEN, false,
            listOf("family explanation", "Hindi for the family")),
        Tool("Guide search + cited answer", "गाइड खोज + हवाले वाला उत्तर",
            "E5 search + reranker + $GEMMA", "E5 खोज + रीरैंकर + $GEMMA", false,
            if (ArogyaFlags.googleHybrid) "E5 search + reranker (phone) + $QWEN" else QWEN, if (ArogyaFlags.googleHybrid) "E5 खोज + रीरैंकर (फ़ोन) + $QWEN" else QWEN, false,
            listOf("guide search + grounded answer", "guide follow-up", "online check", "SOP retrieval + cited summary")),
        Tool("Add person from a photo", "फ़ोटो से नया व्यक्ति", "$OCR + $GEMMA", "$OCR + $GEMMA", false,
            "Stays on the phone (names never leave)", "फ़ोन पर ही (नाम बाहर नहीं जाते)", false,
            listOf("add person from photo"), phoneOnly = true),
        Tool("MCP card reading", "MCP कार्ड पढ़ना", "$OCR + $GEMMA", "$OCR + $GEMMA", false,
            "Stays on the phone (names never leave)", "फ़ोन पर ही (नाम बाहर नहीं जाते)", false,
            listOf("card text reading + extraction"), phoneOnly = true),
        Tool("Medicine scan", "दवा स्कैन", "$OCR + rules, then $GEMMA", "$OCR + नियम, फिर $GEMMA", false,
            "$QWEN (names removed)", "$QWEN (नाम हटाकर)", false, listOf("medicine scan", "medicine scan (online)")),
        Tool("Drug-kit count", "दवा किट गिनती", "$GEMMA estimate, confirmed by taps", "$GEMMA अनुमान, दबाकर पक्का", false,
            "—", "—", false, listOf("SAM 3.1 count", "kit count estimate")),
        Tool("Daily practice questions", "रोज़ अभ्यास के सवाल", GEMMA, GEMMA, false, QWEN, QWEN, false, listOf("daily practice")),
        Tool("Read aloud", "पढ़कर सुनाना", "Android voice (offline)", "Android आवाज़ (ऑफ़लाइन)", false,
            "Android voice", "Android आवाज़", false, listOf("reading aloud"))
    )

    /** The catalogue with what ran in this demo (first matching tick; danger rules when they ran). */
    fun toolRows(ticks: List<ArogyaAiTick>, dangerRan: Boolean): List<ToolRow> = tools.map { t ->
        val tick = ticks.lastOrNull { it.feature in t.keys }   // latest run (after a Local | Cloud flip)
        when {
            t.rule -> ToolRow(t, 0, null, dangerRan)
            tick != null -> ToolRow(t, tick.ms, tick.cloud, true)
            else -> ToolRow(t, 0, null, false)
        }
    }

    /** Legacy Meta-tool counts (0, 0 since the retirement). */
    fun metaCounts(): Pair<Int, Int> = tools.count { it.metaOffline } to tools.count { it.metaOnline }

    /**
     * A visit task, its rough by-hand time (an ESTIMATE, labelled as such on screen, never measured)
     * and the tick features that measure the AI doing it.
     */
    data class Task(val task: String, val taskHi: String, val handMin: Int, val keys: List<String>)
    val tasks = listOf(
        Task("Fill the Day 7 visit form", "7वें दिन का फ़ॉर्म भरना", 10, listOf("form filling + evidence check")),
        Task("Find official SOP passages", "सरकारी SOP के मूल पन्ने ढूँढना", 15, listOf("guide search + grounded answer", "SOP retrieval + cited summary")),
        Task("Copy the MCP card", "MCP कार्ड नकल करना", 10, listOf("card text reading + extraction")),
        Task("Register a new person", "नया व्यक्ति दर्ज करना", 8, listOf("add person from photo")),
        Task("Write the ANM message", "ANM संदेश लिखना", 5, listOf("ANM message")),
        Task("Prepare the family explanation", "परिवार के लिए समझाना तैयार करना", 5, listOf("family explanation", "Hindi for the family")),
        Task("Enter new stock", "नया स्टॉक दर्ज करना", 3, listOf("medicine scan", "medicine scan (online)")),
        Task("Count the drug kit", "दवा किट गिनना", 5, listOf("SAM 3.1 count", "kit count estimate"))
    )
    data class Impact(val task: Task, val todayMs: Long, val todayCloud: Boolean?, val onlineMs: Long, val offlineMs: Long)

    /**
     * Rows for tasks with any measurement (today, or remembered from an earlier run in either mode).
     * [remembered]: feature → (last online ms, last offline ms), from [timesDecode].
     */
    fun impact(ticks: List<ArogyaAiTick>, remembered: Map<String, Pair<Long, Long>>): List<Impact> = tasks.mapNotNull { t ->
        val tick = ticks.lastOrNull { it.feature in t.keys }
        val mem = t.keys.mapNotNull { remembered[it] }
        val on = mem.maxOfOrNull { it.first } ?: 0L
        val off = mem.maxOfOrNull { it.second } ?: 0L
        if (tick == null && on == 0L && off == 0L) null
        else Impact(t, tick?.ms ?: 0L, tick?.cloud, on, off)
    }

    /** Last measured time per feature and mode, kept across demo runs: "feature|on|off;..." */
    fun timesEncode(map: Map<String, Pair<Long, Long>>): String =
        map.entries.joinToString(";") { (k, v) -> "${k.replace(";", ",").replace("|", "/")}|${v.first}|${v.second}" }

    fun timesDecode(s: String): Map<String, Pair<Long, Long>> = s.split(";").mapNotNull { e ->
        val p = e.split("|")
        if (p.size != 3) null else p[0] to ((p[1].toLongOrNull() ?: 0L) to (p[2].toLongOrNull() ?: 0L))
    }.toMap()

    /** [map] with [tick] recorded under its mode (only measured ticks, ms > 0). */
    fun timesRecord(map: Map<String, Pair<Long, Long>>, tick: ArogyaAiTick): Map<String, Pair<Long, Long>> {
        if (tick.ms <= 0) return map
        val cur = map[tick.feature] ?: (0L to 0L)
        return map + (tick.feature to if (tick.cloud) tick.ms to cur.second else cur.first to tick.ms)
    }

    /** Total hand minutes (estimate) for the rows shown. */
    fun handTotal(rows: List<Impact>): Int = rows.sumOf { it.task.handMin }

    /**
     * Before/after rows only for work this run actually measured. "Before" is never
     * timed (paper), so it always says so; tasks without a tick are left out entirely.
     */
    fun beforeAfter(ticks: List<ArogyaAiTick>, hindi: Boolean): List<BeforeAfter> {
        fun msOf(vararg feats: String) = ticks.firstOrNull { it.feature in feats }?.ms ?: 0
        val paper = if (hindi) "हाथ से — नापा नहीं" else "By hand — not timed"
        return listOf(
            Triple(if (hindi) "7वें दिन का फ़ॉर्म भरना" else "Fill the Day-7 form", paper, msOf("form filling + evidence check")),
            Triple(if (hindi) "SOP के मूल पन्ने ढूँढना" else "Find the original SOP pages", paper, msOf("guide search + grounded answer")),
            Triple(if (hindi) "MCP कार्ड नकल करना" else "Copy the MCP card", paper, msOf("card text reading + extraction")),
            Triple(if (hindi) "ANM संदेश लिखना" else "Write the ANM message", paper, msOf("ANM message")),
            Triple(if (hindi) "परिवार को हिंदी में समझाना" else "Explain to the family in Hindi", paper, msOf("family explanation")),
            Triple(if (hindi) "नया व्यक्ति दर्ज करना" else "Register a new person", paper, msOf("add person from photo")),
            Triple(if (hindi) "अभ्यास के सवाल बनाना" else "Make practice questions", paper, msOf("daily practice"))
        ).filter { it.third > 0 }.map { BeforeAfter(it.first, it.second, it.third) }
    }
}

/**
 * Minimal WAV reader for the demo voice notes: RIFF/WAVE with 16-bit PCM or float32
 * samples, any channel count (mixed to mono) and any rate (linearly resampled to 16 kHz
 * for Whisper). Returns null when the bytes are not a WAV.
 */
object ArogyaWav {
    const val TARGET_RATE = 16000
    const val MAX_SECONDS = 60

    fun decode(bytes: ByteArray): FloatArray? {
        if (bytes.size < 44) return null
        fun tag(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        fun u16(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        fun u32(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or
            ((bytes[at + 2].toInt() and 0xFF) shl 16) or ((bytes[at + 3].toInt() and 0xFF) shl 24)
        if (tag(0) != "RIFF" || tag(8) != "WAVE") return null
        var channels = 0; var rate = 0; var bits = 0; var format = 0
        var dataAt = -1; var dataLen = 0
        var at = 12
        while (at + 8 <= bytes.size) {
            val id = tag(at); val len = u32(at + 4)
            if (len < 0 || at + 8 + len > bytes.size) return null
            when (id) {
                "fmt " -> {
                    if (len < 16) return null
                    format = u16(at + 8); channels = u16(at + 10); rate = u32(at + 12); bits = u16(at + 22)
                }
                "data" -> { dataAt = at + 8; dataLen = len }
            }
            at += 8 + len + (len and 1)
        }
        if (channels !in 1..8 || rate <= 0 || dataAt < 0 || dataLen <= 0) return null
        val bytesPer = when {
            format == 1 && bits == 16 -> 2
            format == 3 && bits == 32 -> 4
            else -> return null
        }
        val frames = dataLen / (bytesPer * channels)
        if (frames <= 0) return null
        val mono = FloatArray(frames) { f ->
            var sum = 0f
            for (ch in 0 until channels) {
                val o = dataAt + (f * channels + ch) * bytesPer
                sum += if (bytesPer == 2) (bytes[o].toInt() or (bytes[o + 1].toInt() shl 8)).toShort() / 32768f
                else Float.fromBits(u32(o))
            }
            (sum / channels).coerceIn(-1f, 1f)
        }
        if (rate == TARGET_RATE) return mono.take(MAX_SECONDS * TARGET_RATE).toFloatArray()
        val outLen = ((mono.size.toLong() * TARGET_RATE) / rate).toInt().coerceAtMost(MAX_SECONDS * TARGET_RATE)
        if (outLen <= 0) return null
        return FloatArray(outLen) { i ->
            val pos = i.toDouble() * mono.size / outLen
            val lo = pos.toInt().coerceIn(0, mono.size - 1)
            val hi = (lo + 1).coerceIn(0, mono.size - 1)
            (mono[lo] + (mono[hi] - mono[lo]) * (pos - lo).toFloat()).coerceIn(-1f, 1f)
        }
    }
}
