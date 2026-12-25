package com.example.agent

import com.example.device.DeviceControlHelper
import com.example.network.PromptBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure, zero-token router for unambiguous local device controls and common
 * voice control phrases across English, Hinglish, Hindi, and major Indian languages.
 *
 * Ambiguous, negated, multi-step, or question utterances return null so they
 * fall through seamlessly to the AI agent.
 */
object LocalCommandRouter {

    sealed class LocalCommand {
        data class Torch(val mode: String) : LocalCommand()
        data class Volume(val direction: String) : LocalCommand()
        data class Brightness(
            val level: Int? = null,
            val delta: String = "",
            val auto: Boolean = false
        ) : LocalCommand()
        data class Dnd(val mode: String) : LocalCommand()
        data class Media(val command: String) : LocalCommand()
        data class Speaker(val mode: String) : LocalCommand()
        data class SettingsSection(val section: String) : LocalCommand()
        data class Camera(val mode: String) : LocalCommand()
        data class OpenApp(val target: String) : LocalCommand()
        data object Screenshot : LocalCommand()
        data object LockScreen : LocalCommand()
        data object Back : LocalCommand()
        data object Home : LocalCommand()
        data object Recents : LocalCommand()
        data object Notifications : LocalCommand()
        data object QuickSettings : LocalCommand()
        data object CurrentTime : LocalCommand()
        data object CurrentDate : LocalCommand()
    }

    val STOP_PHRASES = setOf(
        // English & Hinglish
        "stop", "stop it", "cancel", "ruko", "ruk", "ruk ja", "ruk jao", "band karo", "bas", "chup", "roko",
        // Hindi (Devanagari)
        "रुको", "रुक", "रुक जाओ", "बंद करो", "रोको", "बस", "चुप", "रद्द करो", "कैंसल",
        // Bengali
        "থামো", "বন্ধ করো", "থাক", "বাতিল করো",
        // Tamil
        "நிறுத்து", "நில்லு", "போதும்", "ரத்து செய்",
        // Telugu
        "ఆపు", "ఆగండి", "చాలు", "రద్దు చేయి",
        // Marathi
        "थांब", "थांबा", "बंद कर", "बंद करा", "पुरे",
        // Gujarati
        "રોકો", "થોભો", "બંધ કરો", "રદ કરો",
        // Punjabi
        "ਰੁਕੋ", "ਬੰਦ ਕਰੋ", "ਬੱਸ",
        // Kannada
        "ನಿಲ್ಲಿಸು", "ನಿಲ್ಲು", "ಸಾಕು",
        // Malayalam
        "നിർത്തൂ", "നിർത്തുക", "മതി",
        // Odia
        "ଅଟକ", "ବନ୍ଦ କର", "ଥାଉ",
        // Urdu
        "رکو", "رک جاؤ", "بند کرو", "بس", "منسوخ کرو",
        // Assamese
        "ৰোখা", "বন্ধ কৰা",
        // Nepali
        "रोक", "रोक्नुहोस्", "बन्द गर"
    )

    val PAUSE_PHRASES = setOf(
        // English & Hinglish
        "pause", "wait", "hold on", "thodi der ruko", "ruk jao thodi der",
        // Hindi
        "पॉज़", "थोड़ी देर रुको", "इंतज़ार करो", "रुकिए",
        // Bengali
        "বিরতি", "একটু থামো",
        // Tamil
        "இடைநிறுத்து", "கொஞ்சம் நில்லு",
        // Telugu
        "పాజ్", "కొంచెం ఆగండి",
        // Marathi
        "थांबव", "थोडं थांब",
        // Gujarati
        "પોઝ", "થોભો થોડી વાર",
        // Punjabi
        "ਪੌਜ਼", "ਥੋੜ੍ਹਾ ਰੁਕੋ",
        // Kannada
        "ವಿರಾಮ", "ಸ್ವಲ್ಪ ನಿಲ್ಲು",
        // Malayalam
        "താൽക്കാലികമായി നിർത്തൂ",
        // Odia
        "ଟିକେ ଅଟକ",
        // Urdu
        "وقفہ", "تھوڑی دیر رکو",
        // Nepali
        "एकछिन रोक"
    )

    val RESUME_PHRASES = setOf(
        // English & Hinglish
        "resume", "continue", "chalu karo", "aage badho", "phir se shuru", "start again",
        // Hindi
        "जारी रखो", "चालू करो", "आगे बढ़ो", "फिर से शुरू", "शुरू रखो",
        // Bengali
        "চালিয়ে যাও", "আবার শুরু করো",
        // Tamil
        "தொடர்", "தொடருங்கள்",
        // Telugu
        "కొనసాగించు", "మళ్ళీ ప్రారంభించు",
        // Marathi
        "पुढे जा", "सुरू ठेव", "चालू ठेव",
        // Gujarati
        "ચાલુ રાખો", "આગળ વધો",
        // Punjabi
        "ਜਾਰੀ ਰੱਖੋ", "ਚਾਲੂ ਰੱਖੋ",
        // Kannada
        "ಮುಂದುವರಿಸು", "ಮುಂದುವರಿಸಿ",
        // Malayalam
        "തുടരൂ", "തുടരുക",
        // Odia
        "ଚାଲୁ ରଖ",
        // Urdu
        "جاری رکھو", "آگے بڑھو",
        // Assamese
        "চলাই যোৱা",
        // Nepali
        "जारी राख", "अगाडि बढ"
    )

    val CONFIRM_APPROVE_PHRASES = setOf(
        "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm", "go ahead",
        "haan", "ha", "han", "ji", "theek hai", "thik hai", "kar do", "kardo",
        "call karo", "laga do", "bhej do", "reply karo",
        // Hindi
        "हां", "हाँ", "जी", "ठीक है", "कर दो", "भेज दो", "लगा दो",
        // Bengali
        "হ্যাঁ", "ঠিক আছে", "করো",
        // Tamil
        "ஆம்", "சரி", "செய்யுங்கள்",
        // Telugu
        "అవును", "సరే", "చేయి",
        // Marathi
        "हो", "होय", "ठीक आहे", "कर",
        // Gujarati
        "હા", "ઠીક છે", "કરી દો",
        // Punjabi
        "ਹਾਂ", "ਠੀਕ ਹੈ", "ਕਰ ਦਿਓ",
        // Kannada
        "ಹೌದು", "ಸರಿ", "ಮಾಡು",
        // Malayalam
        "അതെ", "ശരി", "ചെയ്യൂ",
        // Odia
        "ହଁ", "ଠିକ୍ ଅଛି",
        // Urdu
        "ہاں", "جی", "ٹھیک ہے", "کر دو",
        // Assamese
        "হয়", "ঠিক আছে",
        // Nepali
        "हुन्छ", "हो", "ठीक छ"
    )

    val CONFIRM_CANCEL_PHRASES = setOf(
        "no", "nope", "nah", "nahi", "nahin", "mat karo", "rehne do", "dont", "don't",
        // Hindi
        "नहीं", "मत करो", "रहने दो", "ना",
        // Bengali
        "না", "করো না", "থাক",
        // Tamil
        "வேண்டாம்", "இல்லை",
        // Telugu
        "వద్దు", "కాదు",
        // Marathi
        "नको", "नाही", "करू नको",
        // Gujarati
        "ના", "રહેવા દો", "નથી કરવું",
        // Punjabi
        "ਨਹੀਂ", "ਰਹਿਣ ਦਿਓ", "ਨਾ ਕਰੋ",
        // Kannada
        "ಬೇಡ", "ಇಲ್ಲ",
        // Malayalam
        "വേണ്ട", "ഇല്ല",
        // Odia
        "ନା", "ନାହିଁ",
        // Urdu
        "نہیں", "مت کرو", "رہنے دو",
        // Assamese
        "নহয়", "নালাগে",
        // Nepali
        "होइन", "पर्दैन", "नगर"
    )

    val CONFIRM_APPROVE_TOKENS = setOf(
        "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm",
        "haan", "ha", "han", "ji", "theek", "thik", "kardo",
        "हां", "हाँ", "जी", "ठीक",
        "হ্যাঁ", "ஆம்", "சரி", "అవును", "సరే", "हो", "होय", "હા", "ਹਾਂ", "ಹೌದು", "അതെ", "ହଁ", "ہاں", "হয়", "हुन्छ"
    )

    val CONFIRM_CANCEL_TOKENS = setOf(
        "no", "nope", "nah", "nahi", "nahin", "cancel", "stop", "ruko", "ruk", "mat", "dont", "don't",
        "नहीं", "मत", "रुक", "रुको",
        "না", "வேண்டாம்", "இல்லை", "వద్దు", "కాదు", "नको", "नाही", "ના", "ਨਹੀਂ", "ಬೇಡ", "ಇಲ್ಲ", "വേണ്ട", "ନା", "نہیں", "নহয়", "होइन"
    )

    private val MULTI_STEP_MARKERS = listOf(
        " and ", " then ", " after ", " also ", " before ", " aur ", " phir ", " fir ",
        " uske baad", " ke baad", " baad me", " तथा ", " और ", " फिर ", " उसके बाद",
        " एवं ", " এবং ", " তারপর ", " மற்றும் ", " પછી ", " અને ", " आणि ", " ਤੇ ", " ਅਤੇ ", " اور "
    )

    private val NEGATION_WORDS = setOf(
        "not", "dont", "don't", "never", "mat", "nahi", "nahin",
        "मत", "नहीं", "ना", "নয়", "না", "வேண்டாம்", "వద్దు", "नको", "ના", "ਨਹੀਂ", "ಬೇಡ", "വേണ്ട", "نہیں"
    )

    private val QUESTION_MARKERS = listOf(
        "?", "kaise", "kyu", "kyon", "why", "how", "explain", "check ", "kahan", "where",
        "कैसे", "क्यों", "कहां", "कहाँ", "कब"
    )

    private val TORCH_KEYWORDS = listOf(
        "torch", "flashlight", "flash light", "flash", "light on", "light off",
        "टॉर्च", "फ्लैशलाइट", "फ्लैश", "টর্চ", "ফ্ল্যাশ", "டார்ச்", "టార్చ్",
        "ટોર્ચ", "ਟਾਰਚ", "ಟಾರ್ಚ್", "ടോർച്ച്", "ٹارچ", "टॉर्च"
    )

    private val VOLUME_KEYWORDS = listOf(
        "volume", "sound", "awaz", "awaaz", "aawaz",
        "वॉल्यूम", "आवाज़", "आवाज", "साउंड",
        "ভলিউম", "আওয়াজ", "வால்யூம்", "ஒலி", "వాల్యూమ్", "శబ్దం",
        "વોલ્યુમ", "અવાજ", "ਆਵਾਜ਼", "ਵਾਲੀਅਮ", "ಧ್ವನಿ", "ശബ്ദം", "آواز"
    )

    private val BRIGHTNESS_KEYWORDS = listOf(
        "brightness", "roshni", "screen light",
        "ब्राइटनेस", "चमक", "रोशनी",
        "ব্রাইটনেস", "பிரைட்னஸ்", "బ్రైట్", "બ્રાઇટનેસ", "ਬ੍ਰਾਈਟਨੈੱਸ", "ಬ್ರೈಟ್", "ബ്രൈറ്റ്", "برائٹنس"
    )

    private val DND_KEYWORDS = listOf(
        "dnd", "do not disturb", "silent mode", "disturb",
        "डीएनडी", "डू नॉट डिस्टर्ब", "साइलेंट मोड"
    )

    private val SPEAKER_KEYWORDS = listOf(
        "speakerphone", "loudspeaker", "speaker", "स्पीकर", "लाउडस्पीकर"
    )

    private val ON_VERBS = setOf(
        "on", "start", "enable", "turn on", "open", "chalu", "jala", "jalao", "lagao", "laga",
        "ऑन", "चालू", "जलाओ", "जला", "शुरू", "খোলো", "চালু", "জ্বালাও", "ஆன்", "ఆన్",
        "सुरू", "સુરુ", "ચાલુ", "ਚਾਲੂ", "ಆನ್", "ഓൺ", "آن", "چالو"
    )

    private val OFF_VERBS = setOf(
        "off", "stop", "disable", "turn off", "close", "band", "bujha", "bujhao", "hatao", "hata",
        "ऑफ", "बंद", "बुझाओ", "बुझा", "বন্ধ", "ஆஃப்", "ఆఫ్", "बंद", "બંધ", "ਬੰਦ", "ಆಫ್", "ഓഫ്", "بند"
    )

    private val UP_WORDS = setOf(
        "up", "increase", "raise", "high", "higher", "louder", "brighter", "max", "full",
        "badha", "badhao", "jyada", "zyada", "tej", "tez", "upar", "bhadao", "badao",
        "बढ़ाओ", "बढ़ा", "तेज", "ज्यादा", "ऊपर", "फुल", "বাড়াও", "বেশি", "அதிகம்", "పెంచు",
        "वाढव", "વધારો", "ਵਧਾਓ", "ಹೆಚ್ಚಿಸು", "കൂട്ടുക", "بڑھاؤ", "تیز"
    )

    private val DOWN_WORDS = setOf(
        "down", "decrease", "lower", "low", "dim", "softer", "quieter", "min",
        "kam", "ghata", "ghatao", "dheeme", "dhime", "neeche", "niche", "kum",
        "कम", "घटाओ", "धीमे", "नीचे", "কমাও", "কম", "குறை", "తగ్గిం", "తగ్గించు",
        "कमी", "ઓછું", "ઘટાડો", "ਘਟਾਓ", "ಕಡಿಮೆ", "കുറയ്ക്കുക", "کم"
    )

    private val MUTE_WORDS = setOf(
        "mute", "silent", "silence", "chup", "shant", "zero",
        "म्यूट", "साइलेंट", "चुप", "शांत", "মিউট", "மியூట్", "మ్యూట్", "म्यूट", "મ્યૂટ", "ਮਿਊਟ", "ಮ್ಯೂಟ್", "മ്യൂട്ട്", "میوٹ"
    )

    private val AUTO_WORDS = setOf("auto", "automatic", "ऑटो", "ऑटोमैटिक", "اٹو")

    private val OPEN_VERBS_PREFIX = listOf("open ", "launch ", "start ", "kholo ", "khol ")
    private val OPEN_VERBS_SUFFIX = listOf(
        " kholo", " khol do", " khol", " chalao", " chalu karo", " open karo", " open",
        " खोलो", " खोल दो", " चालू करो", " ओपन करो", " ओपन",
        " খোলো", " খুলুন", " திற", " తెరువు", " उघडा", " उघड", " ખોલો", " ਖੋਲ੍ਹੋ", " ತೆರೆ", " തുറക്കൂ", " کھولو"
    )

    private val PERCENT_REGEX = Regex("(\\d{1,3})\\s*(%|percent|pratishat|प्रतिशत)?")

    fun normalize(raw: String): String {
        return raw.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?', ',', '।', '۔')
    }

    fun matchesConfirmDecision(rawNormalized: String): Boolean? {
        val cleaned = normalize(rawNormalized)
        if (cleaned.isEmpty()) return null
        if (cleaned in CONFIRM_CANCEL_PHRASES || cleaned in STOP_PHRASES) return false
        if (cleaned in CONFIRM_APPROVE_PHRASES) return true
        val words = cleaned.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 4) return null
        if (words.any { it in CONFIRM_CANCEL_TOKENS }) return false
        if (words.any { it in CONFIRM_APPROVE_TOKENS }) return true
        return null
    }

    fun match(rawInput: String): LocalCommand? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val text = normalize(trimmed)
        if (text.isEmpty()) return null

        // 1. Exact Time / Date queries (0 tokens, completely offline — allowed with '?')
        matchTimeOrDate(text)?.let { return it }

        // Preserve raw question mark check for all other commands
        if (trimmed.contains('?')) return null
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size > 7) return null

        // Bail out immediately on multi-step requests or explanatory questions
        val padded = " $text "
        if (MULTI_STEP_MARKERS.any { padded.contains(it) }) return null
        if (QUESTION_MARKERS.any { text.contains(it) }) return null

        // Bail out on negated device commands so AI handles nuanced phrasing accurately
        if (words.any { it in NEGATION_WORDS }) return null

        // 2. Navigation / System instant commands
        matchSystemNavigation(text)?.let { return it }

        // 3. Torch / Flashlight
        if (containsAny(text, TORCH_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, text)
            if (mode != null || words.size <= 2) {
                return LocalCommand.Torch(mode ?: "toggle")
            }
        }

        // 4. DND / Silent Mode
        if (containsAny(text, DND_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, text) ?: "toggle"
            return LocalCommand.Dnd(mode)
        }

        // 5. Speakerphone
        if (containsAny(text, SPEAKER_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, text) ?: "toggle"
            return LocalCommand.Speaker(mode)
        }

        // 6. Brightness (supports %, auto, up/down)
        if (containsAny(text, BRIGHTNESS_KEYWORDS)) {
            if (words.any { it in AUTO_WORDS }) {
                return LocalCommand.Brightness(auto = true)
            }
            val pctMatch = PERCENT_REGEX.find(text)
            if (pctMatch != null) {
                val value = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
                if (value != null) return LocalCommand.Brightness(level = value)
            }
            if (words.any { it in UP_WORDS }) return LocalCommand.Brightness(delta = "up")
            if (words.any { it in DOWN_WORDS }) return LocalCommand.Brightness(delta = "down")
            return LocalCommand.SettingsSection("display")
        }

        // 7. Volume (up / down / mute)
        if (containsAny(text, VOLUME_KEYWORDS)) {
            if (words.any { it in MUTE_WORDS } || words.any { it in OFF_VERBS }) {
                return LocalCommand.Volume("mute")
            }
            if (words.any { it in UP_WORDS }) return LocalCommand.Volume("up")
            if (words.any { it in DOWN_WORDS }) return LocalCommand.Volume("down")
        }
        if (text in MUTE_WORDS || text == "mute phone" || text == "phone mute" || text == "phone silent") {
            return LocalCommand.Volume("mute")
        }

        // 8. Unambiguous Media control
        matchMediaControl(text)?.let { return it }

        // 9. Camera shortcuts
        matchCamera(text)?.let { return it }

        // 10. Settings sections
        matchSettings(text)?.let { return it }

        // 11. Direct "Open <app>" / "<app> kholo" (executed only if exact app/alias resolves)
        extractOpenAppTarget(text)?.let { target ->
            if (target.length in 2..32 && !target.contains("setting")) {
                return LocalCommand.OpenApp(target)
            }
        }

        return null
    }

    private fun matchTimeOrDate(text: String): LocalCommand? {
        val timeExact = setOf(
            "time", "time kya hai", "kya time hai", "kya time hua", "kya time hua hai",
            "abhi kitne baje", "abhi kitne baje hai", "abhi kitne baje hain", "kitne baje hai",
            "kitna baja hai", "time batao", "samay kya hai", "what time is it", "current time",
            "what is the time", "tell me the time",
            "टाइम क्या है", "अभी कितने बजे हैं", "कितने बजे हैं", "कितना बजा है", "समय क्या है", "टाइम बताओ"
        )
        if (text in timeExact) return LocalCommand.CurrentTime

        val dateExact = setOf(
            "date", "today date", "todays date", "today's date", "what is today's date",
            "what is todays date", "what date is it", "aaj ki date", "aaj ki date kya hai",
            "aaj kya tarikh hai", "aaj ka din kya hai", "date batao",
            "आज की तारीख", "आज क्या तारीख है", "आज की डेट क्या है", "तारीख क्या है", "डेट बताओ"
        )
        if (text in dateExact) return LocalCommand.CurrentDate
        return null
    }

    private fun matchSystemNavigation(text: String): LocalCommand? {
        return when (text) {
            "screenshot", "take screenshot", "take a screenshot", "screenshot lo", "ss lo",
            "स्क्रीनशॉट", "स्क्रीनशॉट लो", "স্ক্রিনশট" -> LocalCommand.Screenshot

            "lock screen", "lock phone", "screen lock", "phone lock", "lock karo",
            "स्क्रीन लॉक", "फोन लॉक", "लॉक करो" -> LocalCommand.LockScreen

            "back", "go back", "piche jao", "peeche jao", "wapas jao", "back jao",
            "पीछे जाओ", "वापस जाओ", "बैक" -> LocalCommand.Back

            "home", "go home", "home screen", "home par jao", "home pe jao",
            "होम", "होम स्क्रीन", "होम पर जाओ" -> LocalCommand.Home

            "recents", "recent apps", "open recents", "show recents",
            "रीसेंट ऐप्स", "रीसेंट" -> LocalCommand.Recents

            "open notifications", "show notifications", "notifications", "notification dikhao",
            "notification kholo", "नोटिफिकेशन", "नोटिफिकेशन दिखाओ", "नोटिफिकेशन खोलो" -> LocalCommand.Notifications

            "quick settings", "open quick settings", "control center", "क्विक सेटिंग्स" -> LocalCommand.QuickSettings

            else -> null
        }
    }

    private fun matchMediaControl(text: String): LocalCommand? {
        return when (text) {
            "next song", "next track", "next video", "agla gaana", "agla gana", "next gaana",
            "अगला गाना" -> LocalCommand.Media("next")

            "previous song", "previous track", "prev song", "pichla gaana", "pichla gana",
            "पिछला गाना" -> LocalCommand.Media("previous")

            "pause music", "pause song", "stop music", "stop song", "gaana roko", "gana roko",
            "gaana band karo", "gana band karo", "गाना रोको", "गाना बंद करो", "म्यूजिक रोको" -> LocalCommand.Media("stop")

            "play music", "resume music", "play song", "gaana chalao", "gana chalao",
            "गाना चलाओ", "म्यूजिक चलाओ" -> LocalCommand.Media("play_pause")

            else -> null
        }
    }

    private fun matchCamera(text: String): LocalCommand? {
        return when (text) {
            "open camera", "camera", "camera kholo", "camera open karo",
            "कैमरा खोलो", "कैमरा" -> LocalCommand.Camera("photo")

            "selfie", "selfie camera", "open selfie camera", "front camera", "open front camera",
            "सेल्फी कैमरा", "फ्रंट कैमरा" -> LocalCommand.Camera("selfie")

            "video camera", "open video camera", "record video", "वीडियो कैमरा" -> LocalCommand.Camera("video")
            else -> null
        }
    }

    private fun matchSettings(text: String): LocalCommand? {
        val asksSettings = text.contains("setting") || text.contains("सेटिंग") || text.startsWith("open ") || text.endsWith(" kholo") || text.endsWith(" खोलो")
        if (!asksSettings) return null
        return when {
            text.contains("wifi") || text.contains("wi-fi") || text.contains("वाईफाई") -> LocalCommand.SettingsSection("wifi")
            text.contains("bluetooth") || text.contains("ब्लूटूथ") -> LocalCommand.SettingsSection("bluetooth")
            text.contains("display") || text.contains("डिस्प्ले") -> LocalCommand.SettingsSection("display")
            text.contains("sound setting") || text.contains("साउंड सेटिंग") -> LocalCommand.SettingsSection("sound")
            text.contains("battery") || text.contains("बैटरी") -> LocalCommand.SettingsSection("battery")
            text.contains("storage") || text.contains("स्टोरेज") -> LocalCommand.SettingsSection("storage")
            text.contains("accessibility") || text.contains("एक्सेसिबिलिटी") -> LocalCommand.SettingsSection("accessibility")
            text in setOf("open settings", "settings", "settings kholo", "setting kholo", "सेटिंग्स खोलो", "सेटिंग खोलो", "सेटिंग्स") ->
                LocalCommand.SettingsSection("main")
            else -> null
        }
    }

    private fun extractOpenAppTarget(text: String): String? {
        for (prefix in OPEN_VERBS_PREFIX) {
            if (text.startsWith(prefix)) {
                val candidate = text.removePrefix(prefix).trim()
                if (candidate.isNotEmpty() && candidate.split(" ").size <= 3) return candidate
            }
        }
        for (suffix in OPEN_VERBS_SUFFIX) {
            if (text.endsWith(suffix)) {
                val candidate = text.removeSuffix(suffix).trim()
                if (candidate.isNotEmpty() && candidate.split(" ").size <= 3) return candidate
            }
        }
        return null
    }

    private fun resolveOnOffToggle(words: List<String>, fullText: String): String? {
        val hasOn = words.any { it in ON_VERBS } || fullText.contains("turn on") || fullText.contains("chalu") || fullText.contains("चालू")
        val hasOff = words.any { it in OFF_VERBS } || fullText.contains("turn off") || fullText.contains("band") || fullText.contains("बंद")
        return when {
            hasOn && !hasOff -> "on"
            hasOff && !hasOn -> "off"
            else -> null
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }

    fun formatCurrentTime(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val fmt = SimpleDateFormat("hh:mm a", Locale.ENGLISH).apply { this.timeZone = timeZone }
        return fmt.format(Date(nowMs))
    }

    fun formatCurrentDate(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        return PromptBuilder.formatCurrentDateTime(nowMs, timeZone).substringBefore(" (")
    }

    /**
     * Checks if a raw target name resolves to an actual installed app or known alias.
     */
    fun canResolveInstalledApp(context: android.content.Context, target: String): String? {
        return DeviceControlHelper.findBestApp(context, target)?.packageName
    }
}
